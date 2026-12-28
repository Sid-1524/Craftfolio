package io.github.sid1524.craftfolio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PresentationAccent: Color @Composable get() = MaterialTheme.colorScheme.primary
private val RibbonGray: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
private val IconGray: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

internal enum class RibbonTab(val label: String) {
    HOME("Home"), INSERT("Insert"), DRAW("Draw"), DESIGN("Design"), TRANSITIONS("Transitions"),
    ANIMATIONS("Animations"), SHOW("Slide Show"), REVIEW("Review"), VIEW("View")
}

/** Small outline glyphs drawn in-app so the ribbon remains crisp at any screen density. */
@Composable
internal fun PresentationIcon(name: String, modifier: Modifier = Modifier, color: Color = IconGray) {
    Canvas(modifier) {
        val w = size.width; val h = size.height; val s = minOf(w, h); val sw = s * .075f
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(color, Offset(x1*w,y1*h), Offset(x2*w,y2*h), sw)
        fun box(x: Float, y: Float, bw: Float, bh: Float) = drawRect(color, Offset(x*w,y*h), Size(bw*w,bh*h), style = Stroke(sw))
        when (name) {
            "close" -> { line(.18f,.18f,.82f,.82f); line(.82f,.18f,.18f,.82f) }
            "check" -> { line(.12f,.50f,.39f,.75f); line(.39f,.75f,.88f,.20f) }
            "add" -> { line(.5f,.12f,.5f,.88f); line(.12f,.5f,.88f,.5f) }
            "search", "zoomIn", "zoomOut" -> { drawCircle(color, s*.29f, Offset(w*.39f,h*.39f), style=Stroke(sw)); line(.61f,.61f,.88f,.88f); if(name != "search") { line(.23f,.39f,.55f,.39f); if(name == "zoomIn") line(.39f,.23f,.39f,.55f) } }
            "more" -> { listOf(.2f,.5f,.8f).forEach { drawCircle(color,s*.065f,Offset(w*it,h*.5f)) } }
            "play" -> { val p=Path().apply { moveTo(w*.23f,h*.12f); lineTo(w*.82f,h*.5f); lineTo(w*.23f,h*.88f); close() }; drawPath(p,color,style=Stroke(sw)) }
            "comment" -> { val p=Path().apply { moveTo(w*.15f,h*.15f); lineTo(w*.85f,h*.15f); lineTo(w*.85f,h*.68f); lineTo(w*.5f,h*.68f); lineTo(w*.3f,h*.87f); lineTo(w*.3f,h*.68f); lineTo(w*.15f,h*.68f); close() }; drawPath(p,color,style=Stroke(sw)) }
            "cloud" -> { val p=Path().apply { moveTo(w*.2f,h*.72f); cubicTo(w*.02f,h*.70f,w*.08f,h*.42f,w*.27f,h*.4f); cubicTo(w*.32f,h*.14f,w*.67f,h*.14f,w*.73f,h*.4f); cubicTo(w*.96f,h*.39f,w*.98f,h*.72f,w*.78f,h*.72f) }; drawPath(p,color,style=Stroke(sw)); line(.5f,.86f,.5f,.50f); line(.37f,.62f,.5f,.49f); line(.5f,.49f,.63f,.62f) }
            "share" -> { line(.28f,.5f,.72f,.25f); line(.28f,.5f,.72f,.75f); listOf(Offset(w*.22f,h*.5f),Offset(w*.78f,h*.2f),Offset(w*.78f,h*.8f)).forEach { drawCircle(color,s*.11f,it,style=Stroke(sw)) } }
            "edit", "pen" -> { line(.19f,.78f,.72f,.22f); line(.29f,.86f,.83f,.30f); line(.19f,.78f,.17f,.88f); line(.17f,.88f,.29f,.86f); line(.72f,.22f,.83f,.30f) }
            "up" -> { line(.22f,.63f,.5f,.35f); line(.5f,.35f,.78f,.63f) }
            "down" -> { line(.22f,.37f,.5f,.65f); line(.5f,.65f,.78f,.37f) }
            "notes" -> { box(.2f,.1f,.6f,.8f); listOf(.3f,.45f,.6f,.75f).forEach { line(.32f,it,.68f,it) } }
            "table" -> { box(.12f,.12f,.76f,.76f); line(.12f,.36f,.88f,.36f); line(.12f,.61f,.88f,.61f); line(.38f,.12f,.38f,.88f); line(.63f,.12f,.63f,.88f) }
            "picture" -> { box(.1f,.15f,.8f,.7f); drawCircle(color,s*.07f,Offset(w*.72f,h*.32f)); line(.16f,.72f,.4f,.45f); line(.4f,.45f,.66f,.72f); line(.58f,.63f,.72f,.5f); line(.72f,.5f,.86f,.64f) }
            "text" -> { box(.1f,.15f,.8f,.7f); line(.27f,.72f,.5f,.28f); line(.5f,.28f,.73f,.72f); line(.35f,.58f,.65f,.58f) }
            "slide" -> { box(.1f,.15f,.8f,.7f); line(.1f,.35f,.9f,.35f); line(.35f,.35f,.35f,.85f) }
            "undo" -> { line(.15f,.36f,.4f,.13f); line(.15f,.36f,.4f,.36f); line(.4f,.36f,.7f,.36f); line(.7f,.36f,.83f,.5f); line(.83f,.5f,.72f,.73f); line(.72f,.73f,.58f,.85f) }
            "redo" -> { line(.85f,.36f,.6f,.13f); line(.85f,.36f,.6f,.36f); line(.6f,.36f,.3f,.36f); line(.3f,.36f,.17f,.5f); line(.17f,.5f,.28f,.73f); line(.28f,.73f,.42f,.85f) }
            else -> box(.16f,.16f,.68f,.68f)
        }
    }
}

@Composable
internal fun PresentationIconButton(name: String, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).semantics { contentDescription = description }.clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        PresentationIcon(name, Modifier.size(24.dp), if (enabled) IconGray else MaterialTheme.colorScheme.outline)
    }
}

internal data class RibbonActions(
    val add: () -> Unit, val comment: () -> Unit, val notes: () -> Unit,
    val textBox: () -> Unit, val picture: () -> Unit, val background: () -> Unit,
    val format: (String, Boolean) -> Unit, val formatOptions: () -> Unit, val transitions: () -> Unit, val applyTransition: () -> Unit,
    val hideSlide: () -> Unit, val showBeginning: () -> Unit, val showCurrent: () -> Unit,
    val zoomIn: () -> Unit, val zoomOut: () -> Unit, val fit: () -> Unit,
)

@Composable
private fun RibbonRow(label: String, icon: String, enabled: Boolean = true, arrow: Boolean = false, onClick: () -> Unit = {}) {
    val tint = if (enabled) IconGray else MaterialTheme.colorScheme.outline
    Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surface).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        PresentationIcon(icon, Modifier.size(22.dp), tint)
        Text(label, Modifier.weight(1f).padding(start = 18.dp), color = tint, fontSize = 16.sp, maxLines = 1)
        if (arrow) Text("â€º", color = tint, fontSize = 26.sp)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun PresentationRibbon(
    tab: RibbonTab, expanded: Boolean, hasSelection: Boolean, hidden: Boolean, actions: RibbonActions,
    onTab: (RibbonTab) -> Unit, onExpanded: (Boolean) -> Unit,
) {
    var categories by remember { mutableStateOf(false) }
    if (!expanded) {
        Row(Modifier.fillMaxWidth().height(48.dp).background(RibbonGray), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceEvenly) {
            PresentationIconButton("slide", "New slide", onClick = actions.add)
            PresentationIconButton("comment", "New comment", onClick = actions.comment)
            PresentationIconButton("table", "Insert table", enabled = false, onClick = {})
            PresentationIconButton("picture", "Insert picture", onClick = actions.picture)
            PresentationIconButton("text", "Insert text box", onClick = actions.textBox)
            PresentationIconButton("up", "Expand ribbon", onClick = { onExpanded(true) })
        }
        return
    }
    Column(Modifier.fillMaxWidth().height(350.dp).background(MaterialTheme.colorScheme.surface)) {
        Row(Modifier.fillMaxWidth().height(48.dp).background(RibbonGray), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(Modifier.clickable { categories = true }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tab.label, color = PresentationAccent, fontSize = 18.sp)
                    PresentationIcon("up", Modifier.padding(start = 10.dp).size(22.dp), PresentationAccent)
                }
                DropdownMenu(expanded = categories, onDismissRequest = { categories = false }) {
                    RibbonTab.entries.forEach { item -> DropdownMenuItem(text = { Text(item.label) }, onClick = { categories = false; onTab(item) }) }
                }
            }
            PresentationIconButton("undo", "Undo", enabled = false, onClick = {})
            PresentationIconButton("redo", "Redo", enabled = false, onClick = {})
            PresentationIconButton("down", "Collapse ribbon", onClick = { onExpanded(false) })
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                RibbonTab.HOME -> {
                    item { Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surface), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceAround) {
                        Text("Font", color = MaterialTheme.colorScheme.outline); Text("Font Size", color = MaterialTheme.colorScheme.outline)
                    }; HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
                    item { Row(Modifier.fillMaxWidth().height(48.dp).background(MaterialTheme.colorScheme.surface), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                        listOf(Triple("B", "bold", FontStyle.Normal), Triple("I", "italic", FontStyle.Italic), Triple("U", "underline", FontStyle.Normal)).forEach { (label, id, style) ->
                            Text(label, Modifier.clickable(enabled = hasSelection) { actions.format(id, true) }.padding(8.dp), color = if (hasSelection) IconGray else MaterialTheme.colorScheme.outline, fontSize = 22.sp, fontWeight = if (id == "bold") FontWeight.Bold else FontWeight.Normal, fontStyle = style)
                        }
                        Text("ab", color = MaterialTheme.colorScheme.outline); Text("xâ‚‚", color = MaterialTheme.colorScheme.outline); Text("xÂ²", color = MaterialTheme.colorScheme.outline)
                    }; HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant) }
                    item { RibbonRow("Font Color", "text", enabled = false, arrow = true) }
                    item { RibbonRow("Clear Formatting", "text", enabled = false) }
                    item { RibbonRow("More Formatting", "text", enabled = hasSelection, arrow = true, onClick = actions.formatOptions) }
                    item { RibbonRow("Bullets", "notes", enabled = false) }
                    item { RibbonRow("Numbering", "notes", enabled = false) }
                }
                RibbonTab.INSERT -> {
                    item { RibbonRow("New Slide", "add", onClick = actions.add) }
                    item { RibbonRow("New Comment", "comment", onClick = actions.comment) }
                    item { RibbonRow("Text Box", "text", onClick = actions.textBox) }
                    item { RibbonRow("Table", "table", enabled = false) }
                    item { RibbonRow("Pictures", "picture", arrow = true, onClick = actions.picture) }
                    item { RibbonRow("Videos", "picture", enabled = false, arrow = true) }
                }
                RibbonTab.DRAW -> {
                    item { RibbonRow("Lasso Select", "add", enabled = false) }
                    item { RibbonRow("Eraser", "pen", enabled = false, arrow = true) }
                    item { RibbonRow("Pen", "pen", enabled = false) }
                    item { RibbonRow("Highlighter", "pen", enabled = false) }
                    item { RibbonRow("Color", "picture", enabled = false, arrow = true) }
                }
                RibbonTab.DESIGN -> {
                    item { RibbonRow("Themes", "text", enabled = false, arrow = true) }
                    item { RibbonRow("Slide Size", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Designer", "slide", enabled = false) }
                    item { RibbonRow("Format Background", "picture", arrow = true, onClick = actions.background) }
                }
                RibbonTab.TRANSITIONS -> {
                    item { RibbonRow("Transition Effects", "slide", arrow = true, onClick = actions.transitions) }
                    item { RibbonRow("Effect Options", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Apply To All", "slide", onClick = actions.applyTransition) }
                }
                RibbonTab.ANIMATIONS -> {
                    item { RibbonRow("Entrance Effects", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Emphasis Effects", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Exit Effects", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Effect Options Property", "edit", enabled = false, arrow = true) }
                    item { RibbonRow("Effect Options Color Property", "text", enabled = false, arrow = true) }
                }
                RibbonTab.SHOW -> {
                    item { RibbonRow("From Beginning", "play", onClick = actions.showBeginning) }
                    item { RibbonRow("From Current Slide", "play", onClick = actions.showCurrent) }
                    item { RibbonRow("Custom Slide Show", "slide", enabled = false, arrow = true) }
                    item { RibbonRow(if (hidden) "Unhide Slide" else "Hide Slide", "slide", onClick = actions.hideSlide) }
                    item { RibbonRow("Rehearse with Coach (Preview)", "notes", enabled = false) }
                }
                RibbonTab.REVIEW -> {
                    item { RibbonRow("New Comment", "comment", onClick = actions.comment) }
                    item { RibbonRow("Show Comments", "comment", onClick = actions.comment) }
                    item { RibbonRow("Show Markup", "pen", enabled = false) }
                }
                RibbonTab.VIEW -> {
                    item { RibbonRow("View Direction", "slide", enabled = false, arrow = true) }
                    item { RibbonRow("Zoom In", "zoomIn", onClick = actions.zoomIn) }
                    item { RibbonRow("Zoom Out", "zoomOut", onClick = actions.zoomOut) }
                    item { RibbonRow("Fit to Window", "slide", onClick = actions.fit) }
                }
            }
        }
    }
}
