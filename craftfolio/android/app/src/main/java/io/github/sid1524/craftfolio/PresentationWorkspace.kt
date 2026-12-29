package io.github.sid1524.craftfolio

import android.graphics.Bitmap
import io.github.sid1524.craftfolio.design.craftfolioEditorBar

import androidx.activity.compose.BackHandler

import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.BasicTextField

import androidx.compose.foundation.background

import androidx.compose.foundation.border

import androidx.compose.foundation.clickable

import androidx.compose.foundation.layout.*

import androidx.compose.foundation.lazy.LazyColumn

import androidx.compose.foundation.lazy.LazyRow

import androidx.compose.foundation.lazy.items

import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.*

import androidx.compose.runtime.*

import androidx.compose.ui.Alignment

import androidx.compose.ui.Modifier

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange

import androidx.compose.ui.graphics.asImageBitmap

import androidx.compose.ui.layout.ContentScale

import androidx.compose.ui.text.style.TextOverflow

import androidx.compose.ui.unit.dp

import uniffi.craftfolio_deck_bridge.DeckInfo
import uniffi.craftfolio_deck_bridge.TextTarget
import uniffi.craftfolio_deck_bridge.SlideDetails
import uniffi.craftfolio_deck_bridge.SlideSearchHit
import uniffi.craftfolio_deck_bridge.SlideObject

private val Workspace: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant

private val Accent: Color @Composable get() = MaterialTheme.colorScheme.primary

@Composable

internal fun PresentationWorkspace(

    title: String, info: DeckInfo?, image: Bitmap?, index: Int, busy: Boolean, textPending: Boolean, textFailed: Boolean,

    dirty: Boolean, message: String?, revision: Int, activeText: TextTarget?,
    slideDetails: SlideDetails?, visibleSlides: List<Int>,
    searchResults: List<SlideSearchHit>, onSearch: (String) -> Unit, onInsertText: (Float, Float) -> Unit,
    onInsertPicture: () -> Unit,
    onInsertChart: (String, List<String>, List<Double>) -> Unit, onDeleteObject: (UInt) -> Unit,
    onBackground: (UInt) -> Unit,
    hasSelection: Boolean, formatReady: Boolean, textFormatState: uniffi.craftfolio_deck_bridge.TextFormatState?, onSelectionChanged: (Int, Int) -> Unit, onFormat: (String, Boolean) -> Unit,
    onNotes: (String) -> Unit, onComment: (String) -> Unit, onHidden: (Boolean) -> Unit,
    onTransition: (String, Boolean) -> Unit,

    onClose: () -> Unit, onSelect: (Int) -> Unit, onTextTap: (Int, Float, Float) -> Unit, onTextChange: (String) -> Unit, onEndText: () -> Unit,

    onAdd: () -> Unit, onSave: () -> Unit, onShare: () -> Unit,

    loadSlide: suspend (Int, Boolean) -> Bitmap?,

) {

    var editing by remember { mutableStateOf(false) }

    var menu by remember { mutableStateOf(false) }

    var presenting by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf<String?>(null) }
    var deleteObject by remember { mutableStateOf<SlideObject?>(null) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var placingText by remember { mutableStateOf(false) }
    var ribbonExpanded by remember { mutableStateOf(false) }
    var ribbonTab by remember { mutableStateOf(RibbonTab.HOME) }
    val focus = LocalFocusManager.current

    BackHandler(enabled = (editing || presenting) && !busy && !textPending) { if (placingText) placingText = false else if (activeText != null) { focus.clearFocus(); onEndText() } else if (ribbonExpanded) ribbonExpanded = false else if (presenting) presenting = false else editing = false }

    val count = info?.slideCount?.toInt() ?: 0

    val ratio = info?.let { (it.widthPoints / it.heightPoints).toFloat() }?.takeIf { it.isFinite() && it > 0f } ?: (16f / 9f)

    fun startShow(fromBeginning: Boolean) {
        val first = if (fromBeginning || index !in visibleSlides) visibleSlides.firstOrNull() else index
        if (first != null) { placingText = false; focus.clearFocus(); onEndText(); if (first != index) onSelect(first); controlsVisible = false; presenting = true }
    }
    fun moveShow(forward: Boolean) {
        val pos = visibleSlides.indexOf(index)
        val next = if (forward) pos + 1 else pos - 1
        if (next in visibleSlides.indices) onSelect(visibleSlides[next])
    }

    if (panel == "notes") {
        var notes by remember(index, slideDetails?.notes) { mutableStateOf(slideDetails?.notes.orEmpty()) }
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Speaker notes") },
            text = { OutlinedTextField(notes, { notes = it }, label = { Text("Notes") }, modifier = Modifier.fillMaxWidth(), minLines = 4) },
            confirmButton = { TextButton(onClick = { onNotes(notes); panel = null }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "comments") {
        var comment by remember(index) { mutableStateOf("") }
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Comments") },
            text = { Column { (slideDetails?.comments ?: emptyList()).forEach { Text(it, Modifier.padding(bottom = 8.dp)) }; if (slideDetails?.comments.isNullOrEmpty()) Text("No comments yet."); OutlinedTextField(comment, { comment = it }, label = { Text("New comment") }) } },
            confirmButton = { TextButton(enabled = comment.isNotBlank(), onClick = { onComment(comment); panel = null }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { panel = null }) { Text("Close") } })
    }
    if (panel == "transitions") {
        var chosen by remember(index, slideDetails?.transition) { mutableStateOf(slideDetails?.transition ?: "none") }
        var all by remember { mutableStateOf(false) }
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Transition effects") },
            text = { Column { Text("Effects are saved in the presentation. Playback in Craftfolio is currently instant.", style = MaterialTheme.typography.bodySmall); listOf("none" to "None", "fade" to "Fade", "push" to "Push", "wipe" to "Wipe", "split" to "Split", "cut" to "Cut").forEach { (id, label) -> Row(Modifier.fillMaxWidth().clickable { chosen = id }, verticalAlignment = Alignment.CenterVertically) { RadioButton(selected = chosen == id, onClick = { chosen = id }); Text(label) } }; Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(all, { all = it }); Text("Apply to all slides") } } },
            confirmButton = { TextButton(onClick = { onTransition(chosen, all); panel = null }) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "search") {
        var query by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Find in presentation") },
            text = { Column { OutlinedTextField(query, { query = it }, label = { Text("Search text") }, singleLine = true); TextButton(enabled = query.isNotBlank(), onClick = { onSearch(query) }) { Text("Search") }; LazyColumn(Modifier.heightIn(max = 300.dp)) { items(searchResults) { hit -> Column(Modifier.fillMaxWidth().clickable { panel = null; editing = true; onSelect(hit.slide.toInt()) }.padding(vertical = 8.dp)) { Text("Slide ${hit.slide + 1u}", color = Accent); Text(hit.text, maxLines = 3, overflow = TextOverflow.Ellipsis) } } } } },
            confirmButton = { TextButton(onClick = { panel = null }) { Text("Close") } })
    }
    if (panel == "background") {
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Format background") },
            text = { Column { listOf("White" to 0xffffffu, "Light gray" to 0xeeeeeeu, "Black" to 0x000000u, "Light blue" to 0xdceef8u, "Light yellow" to 0xfff4ccu).forEach { (label, color) -> TextButton(onClick = { onBackground(color); panel = null }) { Text(label) } } } },
            confirmButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "format") {
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Format selected text") },
            text = { Column { listOf("bold" to "Bold", "italic" to "Italic", "underline" to "Underline").forEach { (style, label) -> Row(verticalAlignment = Alignment.CenterVertically) { Text(label, Modifier.weight(1f)); TextButton(onClick = { onFormat(style, true); panel = null }) { Text("Apply") }; TextButton(onClick = { onFormat(style, false); panel = null }) { Text("Remove") } } } } },
            confirmButton = { TextButton(onClick = { panel = null }) { Text("Close") } })
    }
    if (panel == "fontSize") {
        var size by remember { mutableStateOf("24") }
        val points = size.toDoubleOrNull()
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Font size") },
            text = { Column {
                Text("Applies to selected text, or the whole text box if nothing is selected.")
                OutlinedTextField(size, { size = it }, label = { Text("Size in points (6–200)") }, singleLine = true)
            } },
            confirmButton = { TextButton(enabled = points != null && points.isFinite() && points in 6.0..200.0,
                onClick = { onFormat("size:$points", true); panel = null }) { Text("Apply") } },
            dismissButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "fontFamily") {
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Font") },
            text = { Column { Text("Applies to selected text or the whole text box.")
                listOf("Carlito", "Caladea", "Liberation Sans", "Liberation Serif", "Liberation Mono").forEach { font ->
                    TextButton(onClick = { onFormat("font:$font", true); panel = null }) { Text(font) }
                }
            } }, confirmButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "fontColor") {
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Text color") },
            text = { Column { Text("Applies to selected text or the whole text box.")
                listOf("Black" to 0x000000u, "White" to 0xffffffu, "Red" to 0xc62828u,
                    "Blue" to 0x1565c0u, "Green" to 0x197049u).forEach { (label, color) ->
                    TextButton(onClick = { onFormat("color:$color", true); panel = null }) { Text(label) }
                }
            } }, confirmButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "chart") {
        var chartType by remember { mutableStateOf("column") }
        var labels by remember { mutableStateOf("A, B, C") }
        var numbers by remember { mutableStateOf("10, 20, 15") }
        val categories = labels.split(',').map { it.trim() }
        val values = numbers.split(',').map { it.trim().toDoubleOrNull() }
        val valid = categories.size in 1..30 && categories.all { it.isNotEmpty() && it.length <= 100 } &&
            values.size == categories.size && values.all { it != null && it.isFinite() }
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Insert chart") },
            text = { Column { Text("Enter matching comma-separated labels and values.")
                Row { listOf("column" to "Column", "bar" to "Bar", "line" to "Line", "pie" to "Pie").forEach { (id, label) ->
                    TextButton(onClick = { chartType = id }, contentPadding = PaddingValues(horizontal = 5.dp)) {
                        Text(label, color = if (chartType == id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } }
                OutlinedTextField(labels, { labels = it }, label = { Text("Labels") }, singleLine = true)
                OutlinedTextField(numbers, { numbers = it }, label = { Text("Values") }, singleLine = true)
            } }, confirmButton = { TextButton(enabled = valid, onClick = {
                onInsertChart(chartType, categories, values.filterNotNull()); panel = null
            }) { Text("Insert") } }, dismissButton = { TextButton(onClick = { panel = null }) { Text("Cancel") } })
    }
    if (panel == "objects") {
        AlertDialog(onDismissRequest = { panel = null }, title = { Text("Slide objects") },
            text = { LazyColumn(Modifier.heightIn(max = 320.dp)) {
                val objects = slideDetails?.objects.orEmpty()
                if (objects.isEmpty()) item { Text("No editable objects on this slide.") }
                items(objects, key = { it.id.toLong() }) { item ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(item.name.ifBlank { item.kind }); Text(item.kind, style = MaterialTheme.typography.bodySmall) }
                        TextButton(onClick = { deleteObject = item; panel = null }) { Text("Delete") }
                    }
                }
            } }, confirmButton = { TextButton(onClick = { panel = null }) { Text("Close") } })
    }
    deleteObject?.let { item ->
        AlertDialog(onDismissRequest = { deleteObject = null }, title = { Text("Delete ${item.kind.lowercase()}?") },
            text = { Text("This removes ${item.name.ifBlank { item.kind }} from the slide. This action cannot be undone.") },
            confirmButton = { TextButton(onClick = { onDeleteObject(item.id); deleteObject = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteObject = null }) { Text("Cancel") } })
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {

        if ((!presenting || controlsVisible) && !(editing && ribbonExpanded)) Row(Modifier.craftfolioEditorBar().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {

            PresentationIconButton(if (editing || presenting) "check" else "close", if (editing || presenting) "Done" else "Close", enabled = !busy && (!textPending || textFailed)) { if (textFailed) onClose() else { focus.clearFocus(); onEndText(); if (presenting) presenting = false else if (editing) editing = false else onClose() } }

            if (!editing) Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
            else Spacer(Modifier.weight(1f))

            if (!presenting) {
                if (!editing) PresentationIconButton("edit", "Edit", enabled = info != null && !busy && !textPending) { focus.clearFocus(); onEndText(); editing = true }
                if (!editing) PresentationIconButton("share", "Share", enabled = info != null && !busy && !textPending, onClick = onShare)
                PresentationIconButton("search", "Search", enabled = info != null && !busy && !textPending) { onSearch(""); panel = "search" }
                if (editing) PresentationIconButton("play", "Start slide show", enabled = visibleSlides.isNotEmpty() && !busy && !textPending) { startShow(false) }

                Box {
                    PresentationIconButton("more", "More options") { menu = true }

                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {

                        DropdownMenuItem(text = { Text("Save a copy") }, enabled = info != null && !busy && !textPending, onClick = { menu = false; onSave() })

                        DropdownMenuItem(text = { Text("Manage slide objects") }, enabled = info != null && !busy && !textPending, onClick = { menu = false; panel = "objects" })

                        DropdownMenuItem(text = { Text("Present from beginning") }, enabled = visibleSlides.isNotEmpty() && !busy && !textPending, onClick = { menu = false; startShow(true) })

                    }

                }

            }

        }

        // Reserve the indicator's space so the slide doesn't jump on every update.
        Box(Modifier.fillMaxWidth().height(4.dp)) {
            if (busy && !editing) LinearProgressIndicator(Modifier.fillMaxSize())
        }

        message?.let { Text(it, Modifier.fillMaxWidth().padding(8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        info?.warnings?.forEach { Text("Import warning: $it", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        if (info?.legacySource == true) Text("Legacy presentation; save a copy as PPTX.", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)

        if (!presenting || controlsVisible) Box(Modifier.fillMaxWidth().height(20.dp).padding(horizontal = 16.dp)) {
            if (dirty) Text("Unsaved changes", color = Accent, style = MaterialTheme.typography.labelSmall)
        }

        if (info == null) {

            Box(Modifier.weight(1f).fillMaxWidth().background(Workspace), contentAlignment = Alignment.Center) { if (busy) CircularProgressIndicator() else Text(message ?: "No presentation open") }

        } else if (editing || presenting) {

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().background(Workspace).clipToBounds()
                    .then(if (presenting) Modifier.pointerInput(index, count, busy) {
                        detectTapGestures { tap ->
                            when {
                                tap.x < size.width / 3f -> if (!busy) moveShow(false)
                                tap.x > size.width * 2f / 3f -> if (!busy) moveShow(true)
                                else -> controlsVisible = !controlsVisible
                            }
                        }
                    } else Modifier).padding(8.dp), contentAlignment = Alignment.Center
            ) {
                image?.let { bitmap ->
                    BoxWithConstraints(Modifier.width(minOf(maxWidth, maxHeight * ratio)).aspectRatio(ratio).graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                        Image(bitmap.asImageBitmap(), "Slide ${index + 1}", Modifier.fillMaxSize()
                            .then(if (!presenting) Modifier.pointerInput(index, busy, textPending, placingText) {
                                detectTapGestures { tap ->
                                    if (!busy && !textPending) {
                                        focus.clearFocus()
                                        if (placingText) { placingText = false; onInsertText(tap.x / size.width, tap.y / size.height) }
                                        else onTextTap(index, tap.x / size.width, tap.y / size.height)
                                    }
                                }
                            } else Modifier), contentScale = ContentScale.Fit)
                        if (!presenting && activeText != null) {
                            SlideTextEditor(index, info, activeText, textPending, onTextChange, onSelectionChanged, onTextTap)
                        }
                    }
                }
                if (placingText) Surface(Modifier.align(Alignment.TopCenter).padding(8.dp), shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 3.dp) { Text("Tap the slide to place a text box", Modifier.padding(10.dp), color = MaterialTheme.colorScheme.onSurface) }
            }
            if (presenting) {
                if (controlsVisible) Text("${index + 1} / $count", Modifier.align(Alignment.CenterHorizontally).padding(12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                if (!ribbonExpanded) {
                    Row(Modifier.fillMaxWidth().background(Workspace).padding(end = 16.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                        PresentationIconButton("notes", "Notes", enabled = !busy && !textPending) { panel = "notes" }
                        Text("Notes", Modifier.clickable(enabled = !busy && !textPending) { panel = "notes" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(24.dp))
                        PresentationIconButton("comment", "Comments", enabled = !busy && !textPending) { panel = "comments" }
                        Text("Comments", Modifier.clickable(enabled = !busy && !textPending) { panel = "comments" }, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    LazyRow(Modifier.fillMaxWidth().background(Workspace), contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(count) { slide ->
                            Column(Modifier.width(108.dp).clickable(enabled = !busy && !textPending) { focus.clearFocus(); onEndText(); onSelect(slide) }) {
                                SlidePreview(slide, revision, ratio, loadSlide, Modifier.fillMaxWidth().border(if (slide == index) 2.dp else 0.dp, if (slide == index) Accent else Color.Transparent), thumbnail = true, bitmapOverride = if (slide == index) image else null)
                                Text("${slide + 1}", Modifier.fillMaxWidth().background(if (slide == index) Accent else Workspace).padding(start = 4.dp), color = if (slide == index) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        item { PresentationIconButton("add", "New slide", enabled = !busy && !textPending, onClick = onAdd) }
                    }
                }
                val actions = RibbonActions(
                    add = onAdd, comment = { panel = "comments" }, notes = { panel = "notes" },
                    textBox = { focus.clearFocus(); onEndText(); ribbonExpanded = false; placingText = true },
                    picture = { focus.clearFocus(); onEndText(); onInsertPicture() }, background = { panel = "background" },
                    format = onFormat, formatOptions = { panel = "format" }, transitions = { panel = "transitions" },
                    applyTransition = { onTransition(slideDetails?.transition ?: "none", true) },
                    hideSlide = { onHidden(slideDetails?.hidden != true) },
                    showBeginning = { startShow(true) }, showCurrent = { startShow(false) },
                    zoomIn = { zoom = (zoom + .25f).coerceAtMost(2f) }, zoomOut = { zoom = (zoom - .25f).coerceAtLeast(.5f) }, fit = { zoom = 1f },
                    fontSize = { panel = "fontSize" }, fontFamily = { panel = "fontFamily" }, fontColor = { panel = "fontColor" },
                    chart = { panel = "chart" }, objects = { panel = "objects" },
                )
                PresentationRibbon(ribbonTab, ribbonExpanded, hasSelection, formatReady && !busy && !textPending, textFormatState, slideDetails?.hidden == true, actions,
                    onTab = { ribbonTab = it }, onExpanded = { ribbonExpanded = it })

            }

        } else {

            Box(Modifier.weight(1f).fillMaxWidth().background(Workspace)) {

                LazyColumn(contentPadding = PaddingValues(bottom = 76.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {

                    items((0 until count).toList(), key = { it }) { slide ->

                        SlidePreview(slide, revision, ratio, loadSlide, Modifier.fillMaxWidth().border(if (slide == index) 2.dp else 0.dp, if (slide == index) Accent else Color.Transparent).pointerInput(slide, busy, textPending) {
                            detectTapGestures { tap -> if (!busy && !textPending) { editing = true; onTextTap(slide, tap.x / size.width, tap.y / size.height) } }
                        })

                    }

                }

                Surface(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp), shape = RoundedCornerShape(40.dp), shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surface) {

                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {

                        PresentationIconButton("play", "Start slide show", enabled = visibleSlides.isNotEmpty() && !busy && !textPending) { startShow(false) }
                        Spacer(Modifier.width(8.dp))
                        PresentationIconButton("comment", "Comments", enabled = !busy && !textPending) { panel = "comments" }
                        Spacer(Modifier.width(8.dp))
                        PresentationIconButton("share", "Share", enabled = !busy && !textPending, onClick = onShare)

                    }

                }

            }

        }

    }

}

@Composable
private fun SlidePreview(
    slide: Int, revision: Int, ratio: Float, load: suspend (Int, Boolean) -> Bitmap?,
    modifier: Modifier = Modifier, thumbnail: Boolean = false, bitmapOverride: Bitmap? = null,
) {
    val preview = if (bitmapOverride != null) {
        true to bitmapOverride
    } else {
        val loaded by produceState<Pair<Boolean, Bitmap?>>(false to null, slide, revision, thumbnail) {
            value = true to load(slide, thumbnail)
        }
        loaded
    }
    Box(modifier.aspectRatio(ratio).background(Color.White), contentAlignment = Alignment.Center) {
        preview.second?.let { Image(it.asImageBitmap(), "Slide ${slide + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            ?: Text(if (preview.first) "Could not render slide ${slide + 1}" else "Loading slide ${slide + 1}...", color = Color.DarkGray)
    }
}
