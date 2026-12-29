package io.github.sid1524.craftfolio

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import uniffi.craftfolio_deck_bridge.DeckInfo
import uniffi.craftfolio_deck_bridge.TextCaret
import uniffi.craftfolio_deck_bridge.TextTarget
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private val EditAccent = Color(0xffb9472f)

/** The IME edits text, while the rendered slide supplies all touch and caret geometry. */
@Composable
internal fun BoxWithConstraintsScope.SlideTextEditor(
    slide: Int,
    info: DeckInfo,
    target: TextTarget,
    pending: Boolean,
    onTextChange: (String) -> Unit,
    onSelectionChanged: (Int, Int) -> Unit,
    onTextTap: (Int, Float, Float) -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val slideWidth = maxWidth
    val slideHeight = maxHeight
    val requester = remember(slide, target.id) { FocusRequester() }
    var value by remember(slide, target.id) {
        mutableStateOf(TextFieldValue(target.text, TextRange(target.selection.toInt().coerceIn(0, target.text.length))))
    }
    var preferredCaret by remember(slide, target.id) { mutableStateOf<TextCaret?>(null) }
    var dragAnchor by remember(slide, target.id) { mutableIntStateOf(-1) }
    val latestTarget by rememberUpdatedState(target)
    val latestPending by rememberUpdatedState(pending)
    LaunchedEffect(value.selection) { onSelectionChanged(value.selection.start, value.selection.end) }

    fun caretAt(x: Float, y: Float, width: Float, height: Float): TextCaret? {
        if (width <= 0 || height <= 0) return null
        val sx = x / width * info.widthPoints
        val sy = y / height * info.heightPoints
        return latestTarget.carets.minWithOrNull(compareBy<TextCaret>(
            { max(0.0, max(it.top - sy, sy - it.bottom)) },
            { abs(it.x - sx) },
        ))
    }

    Box(Modifier.fillMaxSize()) {
        // Only the input connection is used. Compose's unrelated text layout must not paint a caret.
        BasicTextField(
            value = value,
            onValueChange = { next ->
                val changed = next.text != value.text
                value = next
                if (changed) onTextChange(next.text)
            },
            modifier = Modifier.offset(
                x = slideWidth * (target.x / info.widthPoints).toFloat(),
                y = slideHeight * (target.y / info.heightPoints).toFloat(),
            ).size(1.dp).alpha(0f).focusRequester(requester),
            textStyle = TextStyle(color = Color.Transparent),
            cursorBrush = SolidColor(Color.Transparent),
        )
        Canvas(
            Modifier.fillMaxSize()
                .pointerInput(slide, target.id) {
                    detectTapGestures { point ->
                        if (!latestPending) {
                            val sx = point.x / size.width * info.widthPoints
                            val sy = point.y / size.height * info.heightPoints
                            val current = latestTarget
                            if (sx >= current.x && sx <= current.x + current.width && sy >= current.y && sy <= current.y + current.height) {
                                requester.requestFocus()
                                keyboard?.show()
                                caretAt(point.x, point.y, size.width.toFloat(), size.height.toFloat())?.let { caret ->
                                    preferredCaret = caret
                                    value = value.copy(selection = TextRange(caret.offset.toInt().coerceIn(0, value.text.length)))
                                }
                            } else {
                                onTextTap(slide, point.x / size.width, point.y / size.height)
                            }
                        }
                    }
                }
                .pointerInput(slide, target.id) {
                    var point = Offset.Zero
                    detectDragGestures(
                        onDragStart = { start ->
                            point = start
                            dragAnchor = if (latestPending) -1 else caretAt(start.x, start.y, size.width.toFloat(), size.height.toFloat())?.offset?.toInt() ?: -1
                        },
                        onDragEnd = { dragAnchor = -1 },
                        onDragCancel = { dragAnchor = -1 },
                        onDrag = { change, amount ->
                            if (dragAnchor >= 0 && !latestPending) {
                                point += amount
                                requester.requestFocus()
                                keyboard?.show()
                                caretAt(point.x, point.y, size.width.toFloat(), size.height.toFloat())?.let { caret ->
                                    preferredCaret = caret
                                    value = value.copy(selection = TextRange(dragAnchor.coerceIn(0, value.text.length), caret.offset.toInt().coerceIn(0, value.text.length)))
                                }
                                change.consume()
                            }
                        },
                    )
                }
        ) {
            val sx = size.width / info.widthPoints.toFloat()
            val sy = size.height / info.heightPoints.toFloat()
            drawRect(EditAccent, topLeft = Offset(target.x.toFloat() * sx, target.y.toFloat() * sy), size = Size(target.width.toFloat() * sx, target.height.toFloat() * sy), style = Stroke(width = 1.dp.toPx()))
            val from = min(value.selection.start, value.selection.end)
            val to = max(value.selection.start, value.selection.end)
            if (from != to) {
                target.carets.zipWithNext().forEach { (a, b) ->
                    if (a.offset.toInt() >= from && b.offset.toInt() <= to && b.offset > a.offset && abs(a.top - b.top) < 0.1) {
                        drawRect(EditAccent.copy(alpha = 0.25f), topLeft = Offset(min(a.x, b.x).toFloat() * sx, a.top.toFloat() * sy), size = Size(abs(b.x - a.x).toFloat() * sx, (a.bottom - a.top).toFloat() * sy))
                    }
                }
            }
            if (value.selection.collapsed) {
                val candidates = target.carets.filter { it.offset.toInt() == value.selection.end }
                val caret = preferredCaret?.let { preferred -> candidates.minByOrNull { abs(it.top - preferred.top) } }
                    ?: candidates.lastOrNull()
                    ?: target.carets.minByOrNull { abs(it.offset.toInt() - value.selection.end) }
                caret?.let { drawLine(EditAccent, Offset(it.x.toFloat() * sx, it.top.toFloat() * sy), Offset(it.x.toFloat() * sx, it.bottom.toFloat() * sy), strokeWidth = 2.dp.toPx()) }
            }
        }
    }
    LaunchedEffect(requester) { requester.requestFocus() }
}
