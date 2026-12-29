//! Presentation import, export and slide rendering for Craftfolio.
use deckcraft_model::Presentation;
use std::sync::{Arc, Mutex};

uniffi::setup_scaffolding!();

/// Registers a font bundled by the Android app for presentation rendering.
#[uniffi::export]
pub fn register_font(bytes: Vec<u8>) -> u32 {
    if bytes.len() > 32 * 1024 * 1024 {
        return 0;
    }
    u32::try_from(deckcraft_fonts::FontDb::global().add_font(bytes)).unwrap_or(u32::MAX)
}

#[derive(Debug, thiserror::Error, uniffi::Error)]
#[uniffi(flat_error)]
pub enum DeckError {
    #[error("{0}")]
    Open(String),
    #[error("{0}")]
    Save(String),
    #[error("Presentation state is unavailable")]
    State,
    #[error("{0}")]
    Render(String),
    #[error("{0}")]
    Edit(String),
}

#[derive(uniffi::Record)]
pub struct DeckInfo {
    pub slide_count: u32,
    pub width_points: f64,
    pub height_points: f64,
    /// Import warnings, including slides the source lists but the importer could not recover.
    pub warnings: Vec<String>,
    pub legacy_source: bool,
}

/// Text in the slide's first title and content placeholders.
#[derive(uniffi::Record)]
pub struct SlideText {
    pub title: Option<String>,
    pub body: Option<String>,
}

/// An editable text object and its position in slide points.
#[derive(Clone, uniffi::Record)]
pub struct TextTarget {
    pub id: u32,
    pub text: String,
    pub x: f64,
    pub y: f64,
    pub width: f64,
    pub height: f64,
    /// UTF-16 selection at the initial tap, and visual caret locations in slide points.
    pub selection: u32,
    pub carets: Vec<TextCaret>,
}

#[derive(Clone, uniffi::Record)]
pub struct TextCaret {
    pub offset: u32,
    pub x: f64,
    pub top: f64,
    pub bottom: f64,
}

/// Formatting shared by every character in the selected range. Mixed styles are false.
#[derive(Clone, Debug, uniffi::Record)]
pub struct TextFormatState {
    pub bold: bool,
    pub italic: bool,
    pub underline: bool,
}

/// Premultiplied RGBA pixels in row-major order.
#[derive(uniffi::Record)]
pub struct SlideImage {
    pub width: u32,
    pub height: u32,
    pub pixels: Vec<u8>,
}

/// Updated pixels after editing text, with their position on the full-size slide.
#[derive(uniffi::Record)]
pub struct TextEditFrame {
    pub image: SlideImage,
    pub x: u32,
    pub y: u32,
    pub geometry: TextTarget,
}

#[derive(uniffi::Record)]
pub struct SlideDetails {
    pub notes: String,
    pub comments: Vec<String>,
    pub hidden: bool,
    pub transition: String,
    pub objects: Vec<SlideObject>,
}

#[derive(uniffi::Record)]
pub struct SlideObject {
    pub id: u32,
    pub name: String,
    pub kind: String,
}

#[derive(uniffi::Record)]
pub struct SlideSearchHit {
    pub slide: u32,
    pub text: String,
}

#[derive(uniffi::Object)]
pub struct Deck {
    presentation: Mutex<Presentation>,
    warnings: Vec<String>,
    legacy_source: bool,
}

#[uniffi::export]
impl Deck {
    pub fn search_slides(&self, query: String) -> Result<Vec<SlideSearchHit>, DeckError> {
        let query = query.trim().to_lowercase();
        if query.is_empty() {
            return Ok(Vec::new());
        }
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let mut hits = Vec::new();
        for (i, slide) in doc.slides.iter().enumerate() {
            let mut found = None;
            deckcraft_model::walk(&slide.shapes, &mut |shape, _| {
                if found.is_none() {
                    if let Some(body) = &shape.text {
                        let text = body.text();
                        if text.to_lowercase().contains(&query) {
                            found = Some(text.chars().take(240).collect());
                        }
                    }
                }
            });
            if let Some(text) = found {
                hits.push(SlideSearchHit {
                    slide: i as u32,
                    text,
                });
            }
        }
        Ok(hits)
    }

    pub fn add_text_box(&self, index: u32, x: f64, y: f64) -> Result<(), DeckError> {
        if !x.is_finite() || !y.is_finite() {
            return Err(DeckError::Edit("Invalid text box position".into()));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= doc.slides.len() {
            return Err(DeckError::Edit("Slide does not exist".into()));
        }
        let id = doc
            .alloc_id()
            .ok_or_else(|| DeckError::Edit("No more shape IDs are available".into()))?;
        let size = doc.slide_size;
        let mut body = deckcraft_model::text::TextBody::from_text("Tap to edit");
        body.body.wrap = Some(true);
        body.body.autofit = Some(deckcraft_model::text::AutoFit::Shape);
        let shape = deckcraft_model::Shape {
            id: deckcraft_model::ShapeId(id),
            name: "Text box".into(),
            xfrm: Some(deckcraft_geom::Xfrm::new(
                x.clamp(0.0, size.width * 0.6),
                y.clamp(0.0, size.height * 0.85),
                size.width * 0.4,
                size.height * 0.15,
            )),
            text_box: true,
            text: Some(body),
            geom: deckcraft_model::Geom::preset("rect"),
            ..Default::default()
        };
        Arc::make_mut(&mut doc.slides[index as usize])
            .shapes
            .push(shape);
        Ok(())
    }

    pub fn add_picture(&self, index: u32, bytes: Vec<u8>) -> Result<(), DeckError> {
        if bytes.len() > 20 * 1024 * 1024 {
            return Err(DeckError::Edit("The picture is larger than 20 MB".into()));
        }
        let (name, mime) = if bytes.starts_with(b"\x89PNG\r\n\x1a\n") {
            ("picture.png", "image/png")
        } else if bytes.starts_with(&[0xff, 0xd8]) {
            ("picture.jpg", "image/jpeg")
        } else {
            return Err(DeckError::Edit("Choose a PNG or JPEG picture".into()));
        };
        let decoded = deckcraft_render::decode_image(&bytes)
            .ok_or_else(|| DeckError::Edit("Could not read the picture".into()))?;
        let (iw, ih) = decoded.dimensions();
        if iw == 0 || ih == 0 {
            return Err(DeckError::Edit("Picture has no size".into()));
        }
        let mut current = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= current.slides.len() {
            return Err(DeckError::Edit("Slide does not exist".into()));
        }
        let mut doc = current.clone();
        let size = doc.slide_size;
        let scale = (size.width * 0.7 / iw as f64).min(size.height * 0.7 / ih as f64);
        let (w, h) = (iw as f64 * scale, ih as f64 * scale);
        let media = doc
            .add_media(name, mime, bytes)
            .ok_or_else(|| DeckError::Edit("No more media IDs are available".into()))?;
        let id = doc
            .alloc_id()
            .ok_or_else(|| DeckError::Edit("No more shape IDs are available".into()))?;
        let shape = deckcraft_model::Shape {
            id: deckcraft_model::ShapeId(id),
            name: "Picture".into(),
            descr: name.into(),
            xfrm: Some(deckcraft_geom::Xfrm::new(
                (size.width - w) / 2.0,
                (size.height - h) / 2.0,
                w,
                h,
            )),
            kind: deckcraft_model::ShapeKind::Picture {
                fill: deckcraft_model::style::PictureFill {
                    media,
                    ..Default::default()
                },
            },
            ..Default::default()
        };
        Arc::make_mut(&mut doc.slides[index as usize])
            .shapes
            .push(shape);
        *current = doc;
        Ok(())
    }

    /// Add a native editable chart with one series of user-provided values.
    pub fn add_chart(
        &self,
        index: u32,
        kind: String,
        categories: Vec<String>,
        values: Vec<f64>,
    ) -> Result<(), DeckError> {
        use deckcraft_model::chart::{Chart, ChartType, Series};
        let kind = match kind.as_str() {
            "column" => ChartType::Column,
            "bar" => ChartType::Bar,
            "line" => ChartType::Line,
            "pie" => ChartType::Pie,
            _ => return Err(DeckError::Edit("Unsupported chart type".into())),
        };
        if categories.is_empty()
            || categories.len() > 30
            || categories.len() != values.len()
            || categories
                .iter()
                .any(|s| s.trim().is_empty() || s.len() > 200)
            || values.iter().any(|v| !v.is_finite())
        {
            return Err(DeckError::Edit(
                "Enter matching labels and numbers (up to 30)".into(),
            ));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= doc.slides.len() {
            return Err(DeckError::Edit("Slide does not exist".into()));
        }
        let id = doc
            .alloc_id()
            .ok_or_else(|| DeckError::Edit("No more shape IDs are available".into()))?;
        let size = doc.slide_size;
        let chart = Chart {
            kind,
            categories,
            series: vec![Series {
                name: "Series 1".into(),
                values: values.into_iter().map(Some).collect(),
                ..Default::default()
            }],
            ..Default::default()
        };
        let shape = deckcraft_model::Shape {
            id: deckcraft_model::ShapeId(id),
            name: "Chart".into(),
            xfrm: Some(deckcraft_geom::Xfrm::new(
                size.width * 0.1,
                size.height * 0.1,
                size.width * 0.8,
                size.height * 0.8,
            )),
            kind: deckcraft_model::ShapeKind::Chart(Box::new(chart)),
            ..Default::default()
        };
        Arc::make_mut(&mut doc.slides[index as usize])
            .shapes
            .push(shape);
        Ok(())
    }

    /// Delete a supported top-level object, without altering groups or locked shapes.
    pub fn delete_object(&self, index: u32, id: u32) -> Result<(), DeckError> {
        use deckcraft_model::ShapeKind;
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        );
        let at = slide
            .shapes
            .iter()
            .position(|s| s.id == deckcraft_model::ShapeId(id))
            .ok_or_else(|| DeckError::Edit("Object does not exist".into()))?;
        let shape = &slide.shapes[at];
        if shape.locked
            || !matches!(
                shape.kind,
                ShapeKind::Picture { .. } | ShapeKind::Chart(_) | ShapeKind::Shape
            )
        {
            return Err(DeckError::Edit("This object cannot be deleted here".into()));
        }
        slide.shapes.remove(at);
        Ok(())
    }

    pub fn set_background(&self, index: u32, rgb: u32) -> Result<(), DeckError> {
        if rgb > 0x00ff_ffff {
            return Err(DeckError::Edit("Invalid background colour".into()));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        );
        let colour = deckcraft_model::Rgba::rgb((rgb >> 16) as u8, (rgb >> 8) as u8, rgb as u8);
        slide.background = Some(deckcraft_model::Background::Fill {
            fill: deckcraft_model::Fill::solid(deckcraft_model::ColorRef::rgb(colour)),
        });
        Ok(())
    }

    /// Resolve the selection's styles, including paragraph, layout and master inheritance.
    pub fn text_format_state(
        &self,
        index: u32,
        id: u32,
        start: u32,
        end: u32,
    ) -> Result<TextFormatState, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = doc
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let shape = slide
            .shapes
            .iter()
            .find(|s| s.id.0 == id)
            .ok_or_else(|| DeckError::Edit("Text box does not exist".into()))?;
        let body = shape
            .text
            .as_ref()
            .ok_or_else(|| DeckError::Edit("Text box has no text".into()))?;
        let ctx = deckcraft_model::resolve::Ctx::for_slide(&doc, slide)
            .ok_or_else(|| DeckError::Edit("Slide layout is unavailable".into()))?;
        let total = body.text().encode_utf16().count() as u32;
        if start >= end || end > total {
            return Err(DeckError::Edit("Invalid text selection".into()));
        }
        let mut result = TextFormatState {
            bold: true,
            italic: true,
            underline: true,
        };
        let mut has_text = false;
        let mut offset = 0u32;
        for (i, paragraph) in body.paragraphs.iter().enumerate() {
            for run in &paragraph.runs {
                let next = offset + run.content().encode_utf16().count() as u32;
                if start < next && end > offset {
                    let props = deckcraft_model::resolve::run(&ctx, shape, paragraph, &run.props);
                    result.bold &= props.bold == Some(true);
                    result.italic &= props.italic == Some(true);
                    result.underline &= props.underline.as_deref().is_some_and(|v| v != "none");
                    has_text = true;
                }
                offset = next;
            }
            if i + 1 < body.paragraphs.len() {
                offset += 1;
            }
        }
        if !has_text {
            return Err(DeckError::Edit("Select text to format".into()));
        }
        Ok(result)
    }

    pub fn format_text(
        &self,
        index: u32,
        id: u32,
        start: u32,
        end: u32,
        style: String,
        enabled: bool,
    ) -> Result<(), DeckError> {
        if start == end {
            return Err(DeckError::Edit("Select some text first".into()));
        }
        let size = style
            .strip_prefix("size:")
            .and_then(|s| s.parse::<f64>().ok())
            .filter(|s| s.is_finite() && (6.0..=200.0).contains(s));
        let color = style
            .strip_prefix("color:")
            .and_then(|s| s.parse::<u32>().ok())
            .filter(|c| *c <= 0x00ff_ffff);
        let font = style
            .strip_prefix("font:")
            .filter(|s| !s.trim().is_empty() && s.len() <= 100);
        if !["bold", "italic", "underline"].contains(&style.as_str())
            && size.is_none()
            && color.is_none()
            && font.is_none()
        {
            return Err(DeckError::Edit("Unsupported text format".into()));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        );
        let shape = slide
            .shape_mut(deckcraft_model::ShapeId(id))
            .ok_or_else(|| DeckError::Edit("Text box does not exist".into()))?;
        let body = shape
            .text
            .as_mut()
            .ok_or_else(|| DeckError::Edit("Text box has no text".into()))?;
        fn pos(body: &deckcraft_model::TextBody, offset: u32) -> Result<(usize, usize), DeckError> {
            let mut units = 0u32;
            for (i, para) in body.paragraphs.iter().enumerate() {
                for (ch, c) in para.text().chars().enumerate() {
                    if units == offset {
                        return Ok((i, ch));
                    }
                    units += c.len_utf16() as u32;
                    if units > offset {
                        return Err(DeckError::Edit("Selection splits a character".into()));
                    }
                }
                if units == offset {
                    return Ok((i, para.char_len()));
                }
                if i + 1 < body.paragraphs.len() {
                    units += 1;
                }
            }
            Err(DeckError::Edit("Selection is outside the text".into()))
        }
        let a = pos(body, start)?;
        let b = pos(body, end)?;
        deckcraft_model::edit::format(body, a, b, &|props| match style.as_str() {
            "bold" => props.bold = Some(enabled),
            "italic" => props.italic = Some(enabled),
            "underline" => props.underline = Some(if enabled { "sng" } else { "none" }.into()),
            _ if size.is_some() => props.size = size,
            _ if color.is_some() => {
                let c = color.unwrap();
                props.fill = Some(deckcraft_model::Fill::solid(
                    deckcraft_model::ColorRef::rgb(deckcraft_model::Rgba::rgb(
                        (c >> 16) as u8,
                        (c >> 8) as u8,
                        c as u8,
                    )),
                ));
            }
            _ if font.is_some() => props.font = font.map(str::to_owned),
            _ => {}
        });
        Ok(())
    }
    pub fn visible_slides(&self) -> Result<Vec<u32>, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        Ok(doc
            .slides
            .iter()
            .enumerate()
            .filter_map(|(i, s)| (!s.hidden).then_some(i as u32))
            .collect())
    }
    pub fn slide_details(&self, index: u32) -> Result<SlideDetails, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = doc
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        Ok(SlideDetails {
            notes: slide.notes.text(),
            comments: slide
                .comments
                .iter()
                .map(|c| format!("{}: {}", c.author, c.text))
                .collect(),
            hidden: slide.hidden,
            transition: slide
                .transition
                .as_ref()
                .map_or_else(|| "none".into(), |t| t.kind.clone()),
            objects: slide
                .shapes
                .iter()
                .filter_map(|shape| {
                    let kind = match &shape.kind {
                        deckcraft_model::ShapeKind::Picture { .. } => "Picture",
                        deckcraft_model::ShapeKind::Chart(_) => "Chart",
                        deckcraft_model::ShapeKind::Shape if shape.text.is_some() => "Text box",
                        deckcraft_model::ShapeKind::Shape => "Shape",
                        _ => return None,
                    };
                    if shape.locked {
                        return None;
                    }
                    Some(SlideObject {
                        id: shape.id.0,
                        name: shape.name.clone(),
                        kind: kind.into(),
                    })
                })
                .collect(),
        })
    }

    pub fn set_notes(&self, index: u32, text: String) -> Result<(), DeckError> {
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        );
        if slide.notes.text() != text {
            slide.notes = deckcraft_model::text::TextBody::from_text(&text);
            slide.has_notes_slide = true;
        }
        Ok(())
    }

    pub fn add_comment(&self, index: u32, text: String, date: String) -> Result<(), DeckError> {
        if text.trim().is_empty() {
            return Err(DeckError::Edit("Enter a comment first".into()));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        );
        slide.comments.push(deckcraft_model::Comment {
            author: "Craftfolio".into(),
            initials: "C".into(),
            text,
            date,
            ..Default::default()
        });
        Ok(())
    }

    pub fn set_slide_hidden(&self, index: u32, hidden: bool) -> Result<(), DeckError> {
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        Arc::make_mut(
            doc.slides
                .get_mut(index as usize)
                .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?,
        )
        .hidden = hidden;
        Ok(())
    }

    pub fn set_transition(&self, index: u32, kind: String, all: bool) -> Result<(), DeckError> {
        if !["none", "fade", "push", "wipe", "split", "cut"].contains(&kind.as_str()) {
            return Err(DeckError::Edit("Unsupported transition".into()));
        }
        let mut doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= doc.slides.len() {
            return Err(DeckError::Edit("Slide does not exist".into()));
        }
        for (i, slide) in doc.slides.iter_mut().enumerate() {
            if all || i == index as usize {
                Arc::make_mut(slide).transition = if kind == "none" {
                    None
                } else {
                    Some(deckcraft_model::anim::Transition {
                        kind: kind.clone(),
                        ..Default::default()
                    })
                };
            }
        }
        Ok(())
    }
    /// Creates a new presentation with the standard title slide.
    #[uniffi::constructor]
    pub fn new_blank() -> Arc<Self> {
        Arc::new(Self {
            presentation: Mutex::new(Presentation::default()),
            warnings: Vec::new(),
            legacy_source: false,
        })
    }

    /// Opens PPTX or legacy PPT by content, retaining import warnings for the caller.
    #[uniffi::constructor]
    pub fn open(bytes: Vec<u8>) -> Result<Arc<Self>, DeckError> {
        let (presentation, warnings, legacy_source) = if deckcraft_ppt::sniff(&bytes) {
            let (doc, lost) = deckcraft_ppt::import_checked(&bytes)
                .map_err(|error| DeckError::Open(error.to_string()))?;
            (doc, lost, true)
        } else {
            let (doc, lost, warnings) = deckcraft_pptx::import_report(&bytes)
                .map_err(|error| DeckError::Open(error.to_string()))?;
            (doc, lost.into_iter().chain(warnings).collect(), false)
        };
        Ok(Arc::new(Self {
            presentation: Mutex::new(presentation),
            warnings,
            legacy_source,
        }))
    }

    pub fn info(&self) -> Result<DeckInfo, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        Ok(DeckInfo {
            slide_count: u32::try_from(doc.slides.len()).map_err(|_| DeckError::State)?,
            width_points: doc.slide_size.width,
            height_points: doc.slide_size.height,
            warnings: self.warnings.clone(),
            legacy_source: self.legacy_source,
        })
    }

    /// Appends a title-and-content slide. Existing slide objects are left intact.
    pub fn add_slide(&self, title: String, body: String) -> Result<u32, DeckError> {
        use deckcraft_model::{LayoutType, PhType, defaults, text::TextBody};
        let mut current = self.presentation.lock().map_err(|_| DeckError::State)?;
        // A failed edit must not consume IDs or otherwise change the document.
        let mut candidate = current.clone();
        let layout =
            defaults::layout_of_kind(&candidate, LayoutType::TitleAndContent).ok_or_else(|| {
                DeckError::Edit("This presentation has no title-and-content layout".into())
            })?;
        let mut slide = defaults::new_slide(&mut candidate, layout)
            .ok_or_else(|| DeckError::Edit("No more slide object IDs are available".into()))?;
        let title_slot = slide
            .shapes
            .iter_mut()
            .find(|shape| shape.ph_type().is_some_and(|kind| kind.is_title()));
        match title_slot {
            Some(shape) => shape.text = Some(TextBody::from_text(&title)),
            None if !title.is_empty() => {
                return Err(DeckError::Edit(
                    "The slide layout has no title placeholder".into(),
                ));
            }
            None => {}
        }
        let body_slot = slide.shapes.iter_mut().find(|shape| {
            matches!(
                shape.ph_type(),
                Some(PhType::Body | PhType::Obj | PhType::SubTitle)
            )
        });
        match body_slot {
            Some(shape) => shape.text = Some(TextBody::from_text(&body)),
            None if !body.is_empty() => {
                return Err(DeckError::Edit(
                    "The slide layout has no content placeholder".into(),
                ));
            }
            None => {}
        }
        let index = u32::try_from(candidate.slides.len()).map_err(|_| DeckError::State)?;
        if let Some(section) = candidate.sections.last_mut() {
            section.slides.push(slide.id);
        }
        candidate.slides.push(Arc::new(slide));
        *current = candidate;
        Ok(index)
    }

    /// Reads text from the first title and content placeholders, when present.
    pub fn slide_text(&self, index: u32) -> Result<SlideText, DeckError> {
        use deckcraft_model::PhType;
        let current = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = current
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let title = slide
            .shapes
            .iter()
            .find(|s| s.ph_type().is_some_and(|k| k.is_title()))
            .map(|s| s.text.as_ref().map_or_else(String::new, |t| t.text()));
        let body = slide
            .shapes
            .iter()
            .find(|s| {
                matches!(
                    s.ph_type(),
                    Some(PhType::Body | PhType::Obj | PhType::SubTitle)
                ) && s.text.is_some()
            })
            .map(|s| s.text.as_ref().map_or_else(String::new, |t| t.text()));
        Ok(SlideText { title, body })
    }

    /// Replaces changed placeholder text. Changed placeholders lose their text formatting.
    pub fn set_slide_text(
        &self,
        index: u32,
        title: Option<String>,
        body: Option<String>,
    ) -> Result<(), DeckError> {
        use deckcraft_model::{PhType, text::TextBody};
        let mut current = self.presentation.lock().map_err(|_| DeckError::State)?;
        let mut candidate = current.clone();
        let slide = candidate
            .slides
            .get_mut(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let slide = Arc::make_mut(slide);
        if let Some(value) = title {
            let shape = slide
                .shapes
                .iter_mut()
                .find(|s| s.ph_type().is_some_and(|k| k.is_title()))
                .ok_or_else(|| DeckError::Edit("This slide has no title placeholder".into()))?;
            if shape.text.as_ref().map_or_else(String::new, |t| t.text()) != value {
                shape.text = Some(TextBody::from_text(&value));
            }
        }
        if let Some(value) = body {
            let shape = slide
                .shapes
                .iter_mut()
                .find(|s| {
                    matches!(
                        s.ph_type(),
                        Some(PhType::Body | PhType::Obj | PhType::SubTitle)
                    ) && s.text.is_some()
                })
                .ok_or_else(|| {
                    DeckError::Edit("This slide has no text content placeholder".into())
                })?;
            if shape.text.as_ref().map_or_else(String::new, |t| t.text()) != value {
                shape.text = Some(TextBody::from_text(&value));
            }
        }
        *current = candidate;
        Ok(())
    }

    /// Finds the topmost editable, unrotated text object at a slide position.
    pub fn text_at(&self, index: u32, x: f64, y: f64) -> Result<Option<TextTarget>, DeckError> {
        let current = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = current
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let ctx = deckcraft_model::resolve::Ctx::for_slide(&current, slide)
            .ok_or_else(|| DeckError::Edit("Slide layout is unavailable".into()))?;
        for shape in slide.shapes.iter().rev() {
            if shape.hidden
                || shape.locked
                || !matches!(shape.kind, deckcraft_model::ShapeKind::Shape)
            {
                continue;
            }
            let Some(text) = &shape.text else { continue };
            let transform = deckcraft_model::resolve::xfrm(&ctx, shape);
            // The editor overlay is axis-aligned. Avoid editing a differently positioned object.
            if transform.rot != 0.0
                || transform.flip_h
                || transform.flip_v
                || transform.w <= 0.0
                || transform.h <= 0.0
            {
                continue;
            }
            if x >= transform.x
                && x <= transform.x + transform.w
                && y >= transform.y
                && y <= transform.y + transform.h
            {
                return Ok(Some(text_target(&ctx, shape, text, Some((x, y)))?));
            }
        }
        Ok(None)
    }

    /// Recalculate the visual caret locations after changing a text object.
    pub fn text_geometry(&self, index: u32, id: u32) -> Result<TextTarget, DeckError> {
        let current = self.presentation.lock().map_err(|_| DeckError::State)?;
        let slide = current
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let ctx = deckcraft_model::resolve::Ctx::for_slide(&current, slide)
            .ok_or_else(|| DeckError::Edit("Slide layout is unavailable".into()))?;
        let shape = slide
            .shapes
            .iter()
            .find(|shape| shape.id.0 == id)
            .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
        let body = shape
            .text
            .as_ref()
            .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
        text_target(&ctx, shape, body, None)
    }

    /// Updates an existing text object while retaining formatting outside the changed span.
    pub fn set_text_object(&self, index: u32, id: u32, value: String) -> Result<(), DeckError> {
        let mut current = self.presentation.lock().map_err(|_| DeckError::State)?;
        set_object_text(&mut current, index, id, &value)
    }

    /// Apply an edit and redraw only its affected area when the slide has no complex effects.
    /// A full-size frame is returned when clipping could change the rendered result.
    pub fn edit_text_frame(
        &self,
        index: u32,
        id: u32,
        value: String,
        scale: f64,
        force_full: bool,
    ) -> Result<TextEditFrame, DeckError> {
        let mut current = self.presentation.lock().map_err(|_| DeckError::State)?;
        let (full_w, full_h) = validated_size(&current, scale)?;
        let old = target_for_object(&current, index, id)?;
        let old_slide = current
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let old_simple = !deckcraft_render::needs_filters(&current, old_slide)
            && simple_text_effects(&current, index, id);
        set_object_text(&mut current, index, id, &value)?;
        let geometry = target_for_object(&current, index, id)?;
        let slide = current
            .slides
            .get(index as usize)
            .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
        let partial = !force_full
            && old_simple
            && !deckcraft_render::needs_filters(&current, slide)
            && simple_text_effects(&current, index, id);
        let (x, y, w, h) = if partial {
            edit_region(&old, &geometry, scale, full_w, full_h)
        } else {
            (0, 0, full_w, full_h)
        };
        let before = deckcraft_render::panics_caught();
        let image = deckcraft_render::render_slide(
            &current,
            index as usize,
            &deckcraft_render::RenderOpts {
                scale,
                offset: (-(x as f64), -(y as f64)),
                size: Some((w, h)),
                ..Default::default()
            },
        );
        if deckcraft_render::panics_caught() != before {
            return Err(DeckError::Render("The slide could not be rendered".into()));
        }
        Ok(TextEditFrame {
            image: SlideImage {
                width: image.width,
                height: image.height,
                pixels: image.pixels,
            },
            x,
            y,
            geometry,
        })
    }

    /// Renders a slide at pixels per point. Size is bounded for mobile devices.
    pub fn render_slide(&self, index: u32, scale: f64) -> Result<SlideImage, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= doc.slides.len() {
            return Err(DeckError::Render("Slide does not exist".into()));
        }
        validated_size(&doc, scale)?;
        let before = deckcraft_render::panics_caught();
        let image = deckcraft_render::render_slide(
            &doc,
            index as usize,
            &deckcraft_render::RenderOpts {
                scale,
                ..Default::default()
            },
        );
        if deckcraft_render::panics_caught() != before {
            return Err(DeckError::Render("The slide could not be rendered".into()));
        }
        Ok(SlideImage {
            width: image.width,
            height: image.height,
            pixels: image.pixels,
        })
    }

    /// Exports PPTX. Legacy PPT sources must be saved under a new PPTX name.
    pub fn export_pptx(&self) -> Result<Vec<u8>, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        deckcraft_pptx::export(&doc).map_err(|error| DeckError::Save(error.to_string()))
    }
}

fn validated_size(doc: &Presentation, scale: f64) -> Result<(u32, u32), DeckError> {
    let w = doc.slide_size.width * scale;
    let h = doc.slide_size.height * scale;
    if !scale.is_finite()
        || scale <= 0.0
        || !w.is_finite()
        || !h.is_finite()
        || w < 1.0
        || h < 1.0
        || w > 4096.0
        || h > 4096.0
        || w * h > 8_000_000.0
    {
        return Err(DeckError::Render(
            "Requested slide size is outside the supported range".into(),
        ));
    }
    Ok((w.round() as u32, h.round() as u32))
}

fn set_object_text(
    current: &mut Presentation,
    index: u32,
    id: u32,
    value: &str,
) -> Result<(), DeckError> {
    let slide = current
        .slides
        .get_mut(index as usize)
        .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
    let shape = deckcraft_model::find_shape_mut(
        &mut Arc::make_mut(slide).shapes,
        deckcraft_model::ShapeId(id),
    )
    .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
    if shape.locked || shape.hidden || !matches!(shape.kind, deckcraft_model::ShapeKind::Shape) {
        return Err(DeckError::Edit("This text object cannot be edited".into()));
    }
    let text = shape
        .text
        .as_mut()
        .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
    replace_text_preserving_format(text, value);
    Ok(())
}

fn target_for_object(current: &Presentation, index: u32, id: u32) -> Result<TextTarget, DeckError> {
    let slide = current
        .slides
        .get(index as usize)
        .ok_or_else(|| DeckError::Edit("Slide does not exist".into()))?;
    let ctx = deckcraft_model::resolve::Ctx::for_slide(current, slide)
        .ok_or_else(|| DeckError::Edit("Slide layout is unavailable".into()))?;
    let shape = slide
        .shapes
        .iter()
        .find(|shape| shape.id.0 == id)
        .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
    let body = shape
        .text
        .as_ref()
        .ok_or_else(|| DeckError::Edit("Text object no longer exists".into()))?;
    text_target(&ctx, shape, body, None)
}

// Text effects, warped text and filters can reach beyond the text's normal bounds.
fn simple_text_effects(current: &Presentation, index: u32, id: u32) -> bool {
    let Some(slide) = current.slides.get(index as usize) else {
        return false;
    };
    let Some(ctx) = deckcraft_model::resolve::Ctx::for_slide(current, slide) else {
        return false;
    };
    let Some(shape) = slide.shapes.iter().find(|shape| shape.id.0 == id) else {
        return false;
    };
    let Some(body) = shape.text.as_ref() else {
        return false;
    };
    if deckcraft_model::resolve::body(&ctx, shape).warp.is_some() {
        return false;
    }
    body.paragraphs.iter().all(|para| {
        if matches!(
            deckcraft_model::resolve::para(&ctx, shape, para).bullet,
            Some(
                deckcraft_model::text::Bullet::Char { .. }
                    | deckcraft_model::text::Bullet::AutoNum { .. }
                    | deckcraft_model::text::Bullet::Picture { .. }
            )
        ) {
            return false;
        }
        para.runs.iter().all(|run| {
            let p = deckcraft_model::resolve::run(&ctx, shape, para, &run.props);
            p.outline.is_none()
                && p.shadow.is_none()
                && p.inner_shadow.is_none()
                && p.glow.is_none()
                && p.reflection.is_none()
                && p.soft_edge.is_none()
        })
    })
}

fn edit_region(
    old: &TextTarget,
    new: &TextTarget,
    scale: f64,
    full_w: u32,
    full_h: u32,
) -> (u32, u32, u32, u32) {
    // Only text pixels change: the shape fill, outline, and all other objects are unchanged.
    // Include both layouts so deleting text also clears the old glyphs.
    let mut left = f64::INFINITY;
    let mut top = f64::INFINITY;
    let mut right = f64::NEG_INFINITY;
    let mut bottom = f64::NEG_INFINITY;
    let mut pad = 16.0_f64;
    for c in old.carets.iter().chain(&new.carets) {
        left = left.min(c.x);
        right = right.max(c.x);
        top = top.min(c.top);
        bottom = bottom.max(c.bottom);
        pad = pad.max((c.bottom - c.top).abs() * 1.5);
    }
    if ![left, top, right, bottom, pad]
        .iter()
        .all(|v| v.is_finite())
    {
        return (0, 0, full_w, full_h);
    }
    let x0 = ((left - pad) * scale).floor().clamp(0.0, full_w as f64) as u32;
    let y0 = ((top - pad) * scale).floor().clamp(0.0, full_h as f64) as u32;
    let x1 = ((right + pad) * scale).ceil().clamp(0.0, full_w as f64) as u32;
    let y1 = ((bottom + pad) * scale).ceil().clamp(0.0, full_h as f64) as u32;
    if x1 <= x0 || y1 <= y0 {
        return (0, 0, full_w, full_h);
    }
    (x0, y0, x1 - x0, y1 - y0)
}

// Use the renderer's own text layout for both tap hit testing and the visible caret.
fn text_target(
    ctx: &deckcraft_model::resolve::Ctx<'_>,
    shape: &deckcraft_model::Shape,
    body: &deckcraft_model::text::TextBody,
    tap: Option<(f64, f64)>,
) -> Result<TextTarget, DeckError> {
    use deckcraft_geom::Point;
    use deckcraft_model::text::RunKind;
    if body
        .paragraphs
        .iter()
        .flat_map(|p| &p.runs)
        .any(|r| matches!(r.kind, RunKind::Field { .. } | RunKind::Math { .. }))
    {
        return Err(DeckError::Edit(
            "Text containing fields or equations cannot yet be edited on the slide.".into(),
        ));
    }
    let transform = deckcraft_model::resolve::xfrm(ctx, shape);
    let rect = deckcraft_render::shape_geometry(shape, transform.w, transform.h).text_rect;
    let layout = deckcraft_text::layout(
        ctx,
        shape,
        body,
        &deckcraft_text::Opts {
            rect,
            fields: &deckcraft_text::NoFields,
            prompt_color: None,
            no_shrink: false,
        },
    );
    if layout.rotation != 0.0 {
        return Err(DeckError::Edit(
            "Rotated text cannot yet be edited on the slide.".into(),
        ));
    }
    let matrix = deckcraft_render::text_transform(transform.affine(), rect, layout.rotation);
    let text = body.text();
    // Build mappings from Unicode scalar positions to UTF-16 indices used by Android.
    let mut para_offsets = Vec::with_capacity(body.paragraphs.len());
    let mut total = 0usize;
    for (pi, para) in body.paragraphs.iter().enumerate() {
        if pi > 0 {
            total += 1;
        }
        let mut offsets = vec![total];
        for ch in para.text().chars() {
            total += ch.len_utf16();
            offsets.push(total);
        }
        para_offsets.push(offsets);
    }
    let mut carets = Vec::new();
    for line in &layout.lines {
        for (i, x) in line.caret_x.iter().enumerate() {
            if i < line.boundary.len() && !line.boundary[i] {
                continue;
            }
            let Some(offset) = para_offsets
                .get(line.para)
                .and_then(|p| p.get(line.start + i))
            else {
                continue;
            };
            let top = matrix * Point::new(*x, line.top);
            let bottom = matrix * Point::new(*x, line.bottom);
            carets.push(TextCaret {
                offset: u32::try_from(*offset).map_err(|_| DeckError::State)?,
                x: top.x,
                top: top.y,
                bottom: bottom.y,
            });
        }
    }
    let selection = if let Some((x, y)) = tap {
        let local = matrix.inverse() * Point::new(x, y);
        let hit = layout.hit(local);
        para_offsets
            .get(hit.para)
            .and_then(|p| p.get(hit.ch))
            .copied()
            .unwrap_or(total)
    } else {
        total
    };
    Ok(TextTarget {
        id: shape.id.0,
        text,
        x: transform.x,
        y: transform.y,
        width: transform.w,
        height: transform.h,
        selection: u32::try_from(selection).map_err(|_| DeckError::State)?,
        carets,
    })
}

// Apply only the changed character span so edits retain the original formatting.
fn replace_text_preserving_format(body: &mut deckcraft_model::text::TextBody, value: &str) {
    let value = value.replace("\r\n", "\n").replace('\r', "\n");
    let old: Vec<char> = body.text().chars().collect();
    let new: Vec<char> = value.chars().collect();
    let prefix = old.iter().zip(&new).take_while(|(a, b)| a == b).count();
    let suffix = old
        .iter()
        .rev()
        .zip(new.iter().rev())
        .take(old.len().min(new.len()) - prefix)
        .take_while(|(a, b)| a == b)
        .count();
    fn position(body: &deckcraft_model::text::TextBody, mut offset: usize) -> (usize, usize) {
        for (i, paragraph) in body.paragraphs.iter().enumerate() {
            let len = paragraph.char_len();
            if offset <= len {
                return (i, offset);
            }
            offset -= len + 1;
        }
        deckcraft_model::edit::end(body)
    }
    let start = position(body, prefix);
    let end = position(body, old.len() - suffix);
    let props = deckcraft_model::edit::props_at(body, start);
    let at = deckcraft_model::edit::delete(body, start, end);
    let inserted: String = new[prefix..new.len() - suffix].iter().collect();
    if !inserted.is_empty() {
        deckcraft_model::edit::insert(body, at, &inserted, Some(props));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pptx_round_trip_preserves_slide_count() -> Result<(), Box<dyn std::error::Error>> {
        let original = Presentation::default();
        let bytes = deckcraft_pptx::export(&original)?;
        let deck = Deck::open(bytes)?;
        let saved = deck.export_pptx()?;
        let reopened = Deck::open(saved)?;
        assert_eq!(deck.info()?.slide_count, reopened.info()?.slide_count);
        Ok(())
    }

    #[test]
    fn renders_a_slide() -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::open(deckcraft_pptx::export(&Presentation::default())?)?;
        let image = deck.render_slide(0, 0.5)?;
        assert!(image.width > 0 && image.height > 0);
        assert_eq!(
            image.pixels.len(),
            image.width as usize * image.height as usize * 4
        );
        Ok(())
    }

    #[test]
    fn rejects_invalid_slide_and_scale() -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::open(deckcraft_pptx::export(&Presentation::default())?)?;
        assert!(deck.render_slide(u32::MAX, 1.0).is_err());
        assert!(deck.render_slide(0, f64::NAN).is_err());
        Ok(())
    }

    #[test]
    fn adding_a_slide_survives_pptx_export() -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let before = deck.info()?.slide_count;
        let added = deck.add_slide("A title".into(), "A body".into())?;
        assert_eq!(added, before);
        deck.set_slide_text(
            added,
            Some("Changed title".into()),
            Some("Changed body".into()),
        )?;
        let saved = Deck::open(deck.export_pptx()?)?;
        assert_eq!(saved.info()?.slide_count, before + 1);
        let text = saved.slide_text(added)?;
        assert_eq!(text.title.as_deref(), Some("Changed title"));
        assert_eq!(text.body.as_deref(), Some("Changed body"));
        Ok(())
    }

    #[test]
    fn text_hit_edit_and_export_preserve_format() -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let slide_index = deck.add_slide("Hello".into(), "Body".into())?;
        let (x, y, shape_id) = {
            let mut doc = deck.presentation.lock().map_err(|_| "lock")?;
            let slide = Arc::make_mut(&mut doc.slides[slide_index as usize]);
            let shape = slide
                .shapes
                .iter_mut()
                .find(|s| s.ph_type().is_some_and(|k| k.is_title()))
                .ok_or("title")?;
            shape.text.as_mut().ok_or("text")?.paragraphs[0].runs[0]
                .props
                .bold = Some(true);
            let id = shape.id.0;
            let slide = &doc.slides[slide_index as usize];
            let ctx = deckcraft_model::resolve::Ctx::for_slide(&doc, slide).ok_or("layout")?;
            let shape = slide.shapes.iter().find(|s| s.id.0 == id).ok_or("shape")?;
            let t = deckcraft_model::resolve::xfrm(&ctx, shape);
            (t.x + t.w / 2.0, t.y + t.h / 2.0, id)
        };
        let target = deck.text_at(slide_index, x, y)?.ok_or("hit")?;
        assert_eq!(target.id, shape_id);
        deck.set_text_object(slide_index, shape_id, "World".into())?;
        let reopened = Deck::open(deck.export_pptx()?)?;
        assert_eq!(
            reopened.text_at(slide_index, x, y)?.ok_or("hit")?.text,
            "World"
        );
        let doc = reopened.presentation.lock().map_err(|_| "lock")?;
        let shape = deckcraft_model::find_shape(
            &doc.slides[slide_index as usize].shapes,
            deckcraft_model::ShapeId(shape_id),
        )
        .ok_or("shape")?;
        assert_eq!(
            shape.text.as_ref().ok_or("text")?.paragraphs[0].runs[0]
                .props
                .bold,
            Some(true)
        );
        Ok(())
    }

    #[test]
    fn slide_text_hit_uses_rendered_carets_and_utf16_offsets()
    -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let slide = deck.add_slide("A\u{1f600} BC".into(), "".into())?;
        let id = {
            let doc = deck.presentation.lock().map_err(|_| "lock")?;
            doc.slides[slide as usize]
                .shapes
                .iter()
                .find(|s| s.ph_type().is_some_and(|p| p.is_title()))
                .ok_or("title")?
                .id
                .0
        };
        let target = deck.text_geometry(slide, id)?;
        let after_emoji = target
            .carets
            .iter()
            .find(|c| c.offset == 3)
            .ok_or("UTF-16 caret")?;
        let selected = deck
            .text_at(
                slide,
                after_emoji.x,
                (after_emoji.top + after_emoji.bottom) / 2.0,
            )?
            .ok_or("hit")?;
        assert_eq!(selected.id, id);
        assert_eq!(selected.selection, 3);
        assert!(selected.selection < selected.text.encode_utf16().count() as u32);
        deck.set_text_object(slide, id, "A\u{1f600}X BC".into())?;
        let changed = deck.text_geometry(slide, id)?;
        assert_eq!(changed.text, "A\u{1f600}X BC");
        assert!(changed.carets.iter().any(|c| c.offset == 4));
        let reopened = Deck::open(deck.export_pptx()?)?;
        assert_eq!(reopened.text_geometry(slide, id)?.text, changed.text);
        Ok(())
    }

    #[test]
    fn edited_region_matches_a_complete_render() -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let index = deck.add_slide("A title".into(), "A separate body".into())?;
        let id = {
            let doc = deck.presentation.lock().map_err(|_| "lock")?;
            doc.slides[index as usize]
                .shapes
                .iter()
                .find(|s| s.ph_type().is_some_and(|p| p.is_title()))
                .ok_or("title")?
                .id
                .0
        };
        let scale = 1.0;
        let mut composed = deck.render_slide(index, scale)?;
        let mut had_partial = false;
        for text in [
            "A longer title",
            "A",
            "A title that wraps across several words in its text box",
            "",
        ] {
            let frame = deck.edit_text_frame(index, id, text.into(), scale, false)?;
            had_partial |=
                frame.image.width < composed.width || frame.image.height < composed.height;
            for row in 0..frame.image.height as usize {
                let src = row * frame.image.width as usize * 4;
                let dst =
                    ((frame.y as usize + row) * composed.width as usize + frame.x as usize) * 4;
                let len = frame.image.width as usize * 4;
                composed.pixels[dst..dst + len]
                    .copy_from_slice(&frame.image.pixels[src..src + len]);
            }
            let full = deck.render_slide(index, scale)?;
            assert_eq!(
                composed.pixels, full.pixels,
                "partial render differs after {text:?}"
            );
        }
        assert!(had_partial, "simple slide should use a partial render");
        Ok(())
    }

    #[test]
    fn rejects_invalid_input() {
        assert!(Deck::open(b"not a presentation".to_vec()).is_err());
    }

    #[test]
    fn notes_comments_visibility_and_transitions_survive_export()
    -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let first = deck.add_slide("First".into(), "".into())?;
        let second = deck.add_slide("Second".into(), "".into())?;
        deck.set_notes(first, "Presenter notes".into())?;
        deck.add_comment(first, "Review this".into(), "2026-12-29T00:00:00Z".into())?;
        deck.set_slide_hidden(second, true)?;
        deck.set_transition(first, "fade".into(), true)?;
        deck.add_text_box(first, 20.0, 20.0)?;
        deck.set_background(first, 0xf1f2f3)?;
        deck.add_picture(
            first,
            vec![
                137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 2, 0, 0, 0,
                2, 8, 2, 0, 0, 0, 253, 212, 154, 115, 0, 0, 0, 16, 73, 68, 65, 84, 120, 156, 99,
                252, 207, 0, 2, 76, 96, 146, 1, 0, 13, 29, 1, 3, 130, 201, 113, 255, 0, 0, 0, 0,
                73, 69, 78, 68, 174, 66, 96, 130,
            ],
        )?;
        let reopened = Deck::open(deck.export_pptx()?)?;
        let details = reopened.slide_details(first)?;
        assert_eq!(details.notes, "Presenter notes");
        assert!(details.comments.iter().any(|c| c.contains("Review this")));
        assert_eq!(details.transition, "fade");
        assert!(reopened.slide_details(second)?.hidden);
        assert!(!reopened.visible_slides()?.contains(&second));
        assert!(
            reopened
                .search_slides("tap to edit".into())?
                .iter()
                .any(|hit| hit.slide == first)
        );
        assert!(
            reopened.presentation.lock().map_err(|_| "lock")?.slides[first as usize]
                .background
                .is_some()
        );
        assert!(
            reopened.presentation.lock().map_err(|_| "lock")?.slides[first as usize]
                .shapes
                .iter()
                .any(|shape| matches!(shape.kind, deckcraft_model::ShapeKind::Picture { .. }))
        );
        Ok(())
    }

    #[test]
    fn selection_formatting_respects_utf16_and_round_trips()
    -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let index = deck.add_slide("A😀BC".into(), "".into())?;
        let id = {
            let doc = deck.presentation.lock().map_err(|_| "lock")?;
            doc.slides[index as usize]
                .shapes
                .iter()
                .find(|s| s.ph_type().is_some_and(|p| p.is_title()))
                .ok_or("title")?
                .id
                .0
        };
        assert!(
            deck.format_text(index, id, 2, 4, "bold".into(), true)
                .is_err()
        );
        deck.format_text(index, id, 1, 4, "bold".into(), true)?;
        let reopened = Deck::open(deck.export_pptx()?)?;
        let doc = reopened.presentation.lock().map_err(|_| "lock")?;
        let body = doc.slides[index as usize]
            .shape(deckcraft_model::ShapeId(id))
            .and_then(|s| s.text.as_ref())
            .ok_or("text")?;
        assert!(
            body.paragraphs[0]
                .runs
                .iter()
                .any(|r| r.text == "😀B" && r.props.bold == Some(true))
        );
        assert!(
            body.paragraphs[0]
                .runs
                .iter()
                .any(|r| r.text == "C" && r.props.bold != Some(true))
        );
        Ok(())
    }

    #[test]
    fn formatting_state_tracks_toggles_mixed_ranges_and_export()
    -> Result<(), Box<dyn std::error::Error>> {
        let source = Deck::new_blank();
        let index = source.add_slide("A😀BC".into(), "".into())?;
        let deck = Deck::open(source.export_pptx()?)?;
        let id = {
            let doc = deck.presentation.lock().map_err(|_| "lock")?;
            doc.slides[index as usize]
                .shapes
                .iter()
                .find(|s| s.ph_type().is_some_and(|p| p.is_title()))
                .ok_or("title")?
                .id
                .0
        };
        let before = deck.text_format_state(index, id, 0, 1)?;
        for (style, enabled) in [
            ("bold", !before.bold),
            ("italic", !before.italic),
            ("underline", !before.underline),
        ] {
            deck.format_text(index, id, 1, 4, style.into(), enabled)?;
        }
        let selected = deck.text_format_state(index, id, 1, 4)?;
        assert_eq!(
            (selected.bold, selected.italic, selected.underline),
            (!before.bold, !before.italic, !before.underline)
        );
        let mixed = deck.text_format_state(index, id, 0, 4)?;
        assert!(!mixed.bold && !mixed.italic && !mixed.underline);
        let reopened = Deck::open(deck.export_pptx()?)?;
        let saved = reopened.text_format_state(index, id, 1, 4)?;
        assert_eq!(
            (saved.bold, saved.italic, saved.underline),
            (selected.bold, selected.italic, selected.underline)
        );
        for (style, enabled) in [
            ("bold", before.bold),
            ("italic", before.italic),
            ("underline", before.underline),
        ] {
            reopened.format_text(index, id, 1, 4, style.into(), enabled)?;
        }
        let toggled_off = reopened.text_format_state(index, id, 1, 4)?;
        assert_eq!(
            (toggled_off.bold, toggled_off.italic, toggled_off.underline),
            (before.bold, before.italic, before.underline)
        );
        Ok(())
    }

    #[test]
    fn text_size_font_and_color_survive_export() -> Result<(), Box<dyn std::error::Error>> {
        let source = Deck::new_blank();
        let index = source.add_slide("A😀BC".into(), "".into())?;
        // Exercise a text box imported from an existing PPTX, not just one created in memory.
        let deck = Deck::open(source.export_pptx()?)?;
        let id = {
            let doc = deck.presentation.lock().map_err(|_| "lock")?;
            doc.slides[index as usize]
                .shapes
                .iter()
                .find(|s| s.ph_type().is_some_and(|p| p.is_title()))
                .ok_or("title")?
                .id
                .0
        };
        deck.format_text(index, id, 1, 4, "size:32".into(), true)?;
        deck.format_text(index, id, 1, 4, "font:Carlito".into(), true)?;
        deck.format_text(index, id, 1, 4, "color:16711680".into(), true)?;
        assert!(
            deck.format_text(index, id, 1, 4, "size:999".into(), true)
                .is_err()
        );
        let reopened = Deck::open(deck.export_pptx()?)?;
        let doc = reopened.presentation.lock().map_err(|_| "lock")?;
        let body = doc.slides[index as usize]
            .shape(deckcraft_model::ShapeId(id))
            .and_then(|s| s.text.as_ref())
            .ok_or("text")?;
        assert!(body.paragraphs[0].runs.iter().any(|r| r.text == "😀B"
            && r.props.size == Some(32.0)
            && r.props.font.as_deref() == Some("Carlito")
            && r.props.fill.is_some()));
        assert!(
            body.paragraphs[0]
                .runs
                .iter()
                .any(|r| r.text == "C" && r.props.size != Some(32.0))
        );
        Ok(())
    }

    #[test]
    fn chart_and_picture_can_be_inserted_and_deleted_through_pptx()
    -> Result<(), Box<dyn std::error::Error>> {
        let deck = Deck::new_blank();
        let index = deck.add_slide("Objects".into(), "".into())?;
        assert!(
            deck.add_chart(index, "column".into(), vec!["A".into()], vec![])
                .is_err()
        );
        deck.add_chart(
            index,
            "column".into(),
            vec!["A".into(), "B".into()],
            vec![2.0, 5.0],
        )?;
        deck.add_picture(
            index,
            vec![
                137, 80, 78, 71, 13, 10, 26, 10, 0, 0, 0, 13, 73, 72, 68, 82, 0, 0, 0, 2, 0, 0, 0,
                2, 8, 2, 0, 0, 0, 253, 212, 154, 115, 0, 0, 0, 16, 73, 68, 65, 84, 120, 156, 99,
                252, 207, 0, 2, 76, 96, 146, 1, 0, 13, 29, 1, 3, 130, 201, 113, 255, 0, 0, 0, 0,
                73, 69, 78, 68, 174, 66, 96, 130,
            ],
        )?;
        let reopened = Deck::open(deck.export_pptx()?)?;
        let objects = reopened.slide_details(index)?.objects;
        let chart = objects
            .iter()
            .find(|o| o.kind == "Chart")
            .ok_or("chart")?
            .id;
        let picture = objects
            .iter()
            .find(|o| o.kind == "Picture")
            .ok_or("picture")?
            .id;
        {
            let doc = reopened.presentation.lock().map_err(|_| "lock")?;
            let shape = doc.slides[index as usize]
                .shape(deckcraft_model::ShapeId(chart))
                .ok_or("chart shape")?;
            let deckcraft_model::ShapeKind::Chart(chart) = &shape.kind else {
                return Err("not a chart".into());
            };
            assert_eq!(chart.categories, vec!["A", "B"]);
            assert_eq!(chart.series[0].values, vec![Some(2.0), Some(5.0)]);
        }
        reopened.delete_object(index, chart)?;
        reopened.delete_object(index, picture)?;
        let final_deck = Deck::open(reopened.export_pptx()?)?;
        assert!(
            !final_deck
                .slide_details(index)?
                .objects
                .iter()
                .any(|o| o.kind == "Chart" || o.kind == "Picture")
        );
        Ok(())
    }
}
