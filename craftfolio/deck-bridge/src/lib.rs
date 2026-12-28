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

/// Premultiplied RGBA pixels in row-major order.
#[derive(uniffi::Record)]
pub struct SlideImage {
    pub width: u32,
    pub height: u32,
    pub pixels: Vec<u8>,
}

#[derive(uniffi::Object)]
pub struct Deck {
    presentation: Mutex<Presentation>,
    warnings: Vec<String>,
    legacy_source: bool,
}

#[uniffi::export]
impl Deck {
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

    /// Renders a slide at pixels per point. Size is bounded for mobile devices.
    pub fn render_slide(&self, index: u32, scale: f64) -> Result<SlideImage, DeckError> {
        let doc = self.presentation.lock().map_err(|_| DeckError::State)?;
        if index as usize >= doc.slides.len() {
            return Err(DeckError::Render("Slide does not exist".into()));
        }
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
    fn rejects_invalid_input() {
        assert!(Deck::open(b"not a presentation".to_vec()).is_err());
    }
}
