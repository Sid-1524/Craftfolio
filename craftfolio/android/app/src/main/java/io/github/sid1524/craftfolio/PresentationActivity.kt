package io.github.sid1524.craftfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import android.provider.OpenableColumns
import android.util.LruCache
import uniffi.craftfolio_deck_bridge.Deck
import uniffi.craftfolio_deck_bridge.DeckInfo
import uniffi.craftfolio_deck_bridge.TextTarget
import uniffi.craftfolio_deck_bridge.TextFormatState
import uniffi.craftfolio_deck_bridge.SlideDetails
import uniffi.craftfolio_deck_bridge.SlideSearchHit
import kotlinx.coroutines.channels.Channel
import uniffi.craftfolio_deck_bridge.registerFont

private const val MAX_DECK_BYTES = 100 * 1024 * 1024

class PresentationActivity : ComponentActivity() {
    companion object {
        private var fontsLoaded = false
        @Synchronized private fun installFonts(activity: PresentationActivity) {
            if (fontsLoaded) return
            val names = activity.assets.list("docfonts").orEmpty().filter { it.endsWith(".ttf", ignoreCase = true) || it.endsWith(".otf", ignoreCase = true) }
            for (name in names) activity.assets.open("docfonts/$name").use { registerFont(it.readBytes()) }
            fontsLoaded = true
        }
    }
    private val deckLock = Mutex()
    // The renderer keeps thread-local caches; using one thread also avoids repeated setup per key.
    private val renderDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "presentation-render")
    }.asCoroutineDispatcher()
    private val previews = object : LruCache<Int, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    private val thumbnails = object : LruCache<Int, Bitmap>(6 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: Bitmap) = value.byteCount
    }
    private var revision by mutableIntStateOf(0)
    private var detailsRevision by mutableIntStateOf(0)
    private var slideDetails by mutableStateOf<SlideDetails?>(null)
    private var visibleSlides by mutableStateOf<List<Int>>(emptyList())
    private var searchResults by mutableStateOf<List<SlideSearchHit>>(emptyList())
    private var selection by mutableStateOf(0 to 0)
    private var textFormatState by mutableStateOf<TextFormatState?>(null)
    private var textFormatLoading by mutableStateOf(false)
    private var formatRevision by mutableIntStateOf(0)
    private var documentTitle by mutableStateOf("Presentation")
    private var deck: Deck? = null
    private var info by mutableStateOf<DeckInfo?>(null)
    private var image by mutableStateOf<Bitmap?>(null)
    private var index by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var dirty by mutableStateOf(false)
    private var confirmDiscard by mutableStateOf(false)
    private var showAddSlide by mutableStateOf(false)
    private var activeText by mutableStateOf<TextTarget?>(null)
    private var textPending by mutableStateOf(false)
    private var textFailed by mutableStateOf(false)
    private var editVersion = 0L
    private var patchBaseValid = true
    private data class TextChange(val slide: Int, val id: UInt, val value: String, val version: Long)
    private val textChanges = Channel<TextChange>(Channel.CONFLATED)
    private var pendingAction: (() -> Unit)? = null
    private var message by mutableStateOf<String?>(null)
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.presentationml.presentation")) { uri -> uri?.let(::saveCopy) }
    private val choosePicture = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let(::insertPicture) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        lifecycleScope.launch { processTextChanges() }
        when (intent?.action) {
            android.content.Intent.ACTION_VIEW -> intent.data?.let(::open)
            "io.github.sid1524.craftfolio.CREATE" -> newDeck()
        }
        setContent {
            LaunchedEffect(index, activeText?.id, activeText?.text, selection, formatRevision, textPending) {
                val target = activeText
                val current = deck
                if (target == null || current == null || target.text.isEmpty()) {
                    textFormatState = null
                    textFormatLoading = false
                    return@LaunchedEffect
                }
                textFormatLoading = true
                if (textPending) return@LaunchedEffect
                val start = minOf(selection.first, selection.second).coerceIn(0, target.text.length)
                val end = maxOf(selection.first, selection.second).coerceIn(0, target.text.length)
                val from = if (start == end) 0 else start
                val to = if (start == end) target.text.length else end
                val slide = index
                textFormatState = withContext(renderDispatcher) {
                    runCatching { deckLock.withLock { current.textFormatState(slide.toUInt(), target.id, from.toUInt(), to.toUInt()) } }.getOrNull()
                }
                textFormatLoading = false
            }
            LaunchedEffect(index, detailsRevision, info?.slideCount) {
                val current = deck ?: return@LaunchedEffect
                val selected = index
                val details = withContext(Dispatchers.IO) {
                    runCatching { deckLock.withLock { current.slideDetails(selected.toUInt()) to current.visibleSlides().map { it.toInt() } } }.getOrNull()
                }
                if (selected == index) { slideDetails = details?.first; visibleSlides = details?.second.orEmpty() }
            }
            val isDark = isSystemInDarkTheme()
            LaunchedEffect(isDark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !isDark
                    isAppearanceLightNavigationBars = !isDark
                }
            }
            MaterialTheme(colorScheme = if (isDark) CraftfolioDark else CraftfolioLight) {
                BackHandler(enabled = busy || dirty) { if (!busy) requestDiscard { finish() } }
                if (confirmDiscard) {
                    AlertDialog(onDismissRequest = { confirmDiscard = false; pendingAction = null },
                        title = { Text("Discard unsaved changes?") },
                        text = { Text("Save a PPTX copy first to keep your changes.") },
                        confirmButton = { TextButton(onClick = { confirmDiscard = false; val action = pendingAction; pendingAction = null; action?.invoke() }) { Text("Discard") } },
                        dismissButton = { TextButton(onClick = { confirmDiscard = false; pendingAction = null }) { Text("Keep editing") } })
                }
                if (showAddSlide) {
                    var title by remember { mutableStateOf("") }
                    var body by remember { mutableStateOf("") }
                    AlertDialog(onDismissRequest = { showAddSlide = false }, title = { Text("Add slide") },
                        text = { Column { OutlinedTextField(title, { title = it }, label = { Text("Title") }); OutlinedTextField(body, { body = it }, label = { Text("Content") }) } },
                        confirmButton = { TextButton(onClick = { showAddSlide = false; addSlide(title, body) }) { Text("Add") } },
                        dismissButton = { TextButton(onClick = { showAddSlide = false }) { Text("Cancel") } })
                }
                PresentationWorkspace(
                    title = documentTitle, info = info, image = image, index = index,
                    busy = busy, textPending = textPending || textFailed, textFailed = textFailed, dirty = dirty, message = message, revision = revision,
                    activeText = activeText,
                    slideDetails = slideDetails, visibleSlides = visibleSlides,
                    searchResults = searchResults, onSearch = ::searchSlides,
                    onInsertText = { x, y -> info?.let { details ->
                        updateSlide(redraw = true) { addTextBox(index.toUInt(), x * details.widthPoints, y * details.heightPoints) }
                    } },
                    onInsertPicture = { choosePicture.launch("image/*") },
                    onInsertChart = { kind, labels, values ->
                        updateSlide(redraw = true) { addChart(index.toUInt(), kind, labels, values) }
                    },
                    onDeleteObject = { id -> updateSlide(redraw = true) { deleteObject(index.toUInt(), id) } },
                    onBackground = { rgb -> updateSlide(redraw = true) { setBackground(index.toUInt(), rgb) } },
                    hasSelection = !activeText?.text.isNullOrEmpty(), formatReady = !textFormatLoading,
                    textFormatState = textFormatState,
                    onSelectionChanged = { start, end -> selection = start to end },
                    onFormat = ::formatActiveText,
                    onNotes = { value -> updateSlide { setNotes(index.toUInt(), value) } },
                    onComment = { value -> updateSlide { addComment(index.toUInt(), value, java.time.Instant.now().toString()) } },
                    onHidden = { value -> updateSlide { setSlideHidden(index.toUInt(), value) } },
                    onTransition = { kind, all -> updateSlide { setTransition(index.toUInt(), kind, all) } },
                    onClose = { requestDiscard { finish() } }, onSelect = ::render,
                    onTextTap = ::selectTextAt, onTextChange = ::changeText, onEndText = { activeText = null }, onAdd = { showAddSlide = true },
                    onSave = { save.launch("Presentation.pptx") }, onShare = ::shareCopy, loadSlide = ::loadPreview,
                )
            }
        }
    }

    private fun formatActiveText(style: String, enabled: Boolean) {
        val current = deck ?: return
        val details = info ?: return
        val target = activeText ?: return
        if (busy || textPending || textFailed) return
        val start = minOf(selection.first, selection.second).coerceIn(0, target.text.length)
        val end = maxOf(selection.first, selection.second).coerceIn(0, target.text.length)
        val from = if (start == end) 0 else start
        val to = if (start == end) target.text.length else end
        if (from >= to) return
        val slide = index
        val previousFormat = textFormatState
        // Update the pressed style immediately; restore it if the document edit fails.
        textFormatState = previousFormat?.let { state ->
            when (style) {
                "bold" -> state.copy(bold = enabled)
                "italic" -> state.copy(italic = enabled)
                "underline" -> state.copy(underline = enabled)
                else -> state
            }
        }
        busy = true
        // A successful format is a document change even if the preview later fails.
        dirty = true
        lifecycleScope.launch {
            val result = withContext(renderDispatcher) { runCatching {
                deckLock.withLock {
                    current.formatText(slide.toUInt(), target.id, from.toUInt(), to.toUInt(), style, enabled)
                    val geometry = current.textGeometry(slide.toUInt(), target.id)
                    val scale = minOf(1200.0 / details.widthPoints, 1200.0 / details.heightPoints)
                    val frame = current.renderSlide(slide.toUInt(), scale)
                    val bitmap = Bitmap.createBitmap(frame.width.toInt(), frame.height.toInt(), Bitmap.Config.ARGB_8888).apply {
                        copyPixelsFromBuffer(ByteBuffer.wrap(frame.pixels))
                    }
                    geometry to bitmap
                }
            } }
            busy = false
            result.onSuccess { (geometry, bitmap) ->
                invalidatePreviews()
                previews.put(slide, bitmap)
                if (index == slide) { image = bitmap; activeText = geometry }
                detailsRevision++
                formatRevision++
                message = null
            }.onFailure {
                textFormatState = previousFormat
                message = it.localizedMessage ?: "Could not format the text."
            }
        }
    }

    private fun updateSlide(redraw: Boolean = false, action: Deck.() -> Unit) {
        val current = deck ?: return
        if (busy || textPending || textFailed) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { deckLock.withLock { current.action() } } }
            busy = false
            result.onSuccess {
                dirty = true; detailsRevision++; message = null
                if (redraw) { activeText = null; invalidatePreviews(); render(index) }
            }
                .onFailure { message = it.localizedMessage ?: "Could not update the slide." }
        }
    }

    private fun searchSlides(query: String) {
        val current = deck ?: return
        lifecycleScope.launch {
            val results = withContext(Dispatchers.IO) { runCatching { deckLock.withLock { current.searchSlides(query) } } }
            results.onSuccess { searchResults = it }.onFailure { message = it.localizedMessage ?: "Could not search the presentation." }
        }
    }

    private fun insertPicture(uri: Uri) {
        if (busy || textPending || textFailed) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                contentResolver.openInputStream(uri)?.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(output.size().toLong() + count <= 20 * 1024 * 1024) { "Picture is larger than 20 MB." }
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                } ?: error("Could not read the picture.")
            } }
            busy = false
            result.onSuccess { bytes -> updateSlide(redraw = true) { addPicture(index.toUInt(), bytes) } }
                .onFailure { message = it.localizedMessage ?: "Could not insert the picture." }
        }
    }

    private fun requestDiscard(action: () -> Unit) {
        if (dirty) { pendingAction = action; confirmDiscard = true } else action()
    }

    private fun newDeck() {
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { val opened = Deck.newBlank(); try { opened to opened.info() } catch (e: Exception) { opened.close(); throw e } } }
            busy = false
            result.onSuccess { (opened, details) ->
                deck?.close()
                deck = opened
                invalidatePreviews()
                info = details
                index = 0
                image = null
                dirty = true
                message = null
                if (details.slideCount > 0u) render(0)
            }.onFailure { message = it.localizedMessage ?: "Could not create a presentation." }
        }
    }

    private fun selectTextAt(slide: Int, x: Float, y: Float) {
        val current = deck ?: return
        val details = info ?: return
        if (busy || textPending || textFailed) return
        activeText = null
        if (index != slide) {
            image = previews.get(slide)
        }
        index = slide
        if (image == null) image = previews.get(slide)
        busy = true
        lifecycleScope.launch {
            val rendered = loadPreview(slide, false)
            val result = withContext(Dispatchers.IO) {
                runCatching { deckLock.withLock { current.textAt(slide.toUInt(), x.toDouble() * details.widthPoints, y.toDouble() * details.heightPoints) } }
            }
            busy = false
            if (rendered != null) image = rendered
            result.onSuccess { target ->
                activeText = target
                val caret = target?.selection?.toInt() ?: 0
                selection = caret to caret
                message = if (target == null) "No editable text at this position." else null
            }
                .onFailure { message = it.localizedMessage ?: "Could not select text." }
        }
    }

    private fun changeText(value: String) {
        val target = activeText ?: return
        dirty = true
        textFailed = false
        textPending = true
        editVersion++
        textChanges.trySend(TextChange(index, target.id, value, editVersion))
    }

    private suspend fun processTextChanges() {
        for (change in textChanges) {
            val current = deck ?: continue
            val details = info ?: continue
            // Apply every native edit in order, but reuse the prior slide bitmap outside the
            // affected area. The conflated channel drops superseded keystrokes while rendering.
            val previous = image
            val expectedWidth = (details.widthPoints * minOf(1200.0 / details.widthPoints, 1200.0 / details.heightPoints)).roundToInt()
            val expectedHeight = (details.heightPoints * minOf(1200.0 / details.widthPoints, 1200.0 / details.heightPoints)).roundToInt()
            val forceFull = !patchBaseValid || previous == null || previous.width != expectedWidth || previous.height != expectedHeight
            val result = withContext(renderDispatcher) {
                runCatching {
                    deckLock.withLock {
                        val scale = minOf(1200.0 / details.widthPoints, 1200.0 / details.heightPoints)
                        val frame = current.editTextFrame(change.slide.toUInt(), change.id, change.value, scale, forceFull)
                        val patch = Bitmap.createBitmap(frame.image.width.toInt(), frame.image.height.toInt(), Bitmap.Config.ARGB_8888).apply {
                            copyPixelsFromBuffer(ByteBuffer.wrap(frame.image.pixels))
                        }
                        val fullWidth = expectedWidth
                        val fullHeight = expectedHeight
                        val bitmap = if (frame.x == 0u && frame.y == 0u && patch.width == fullWidth && patch.height == fullHeight) {
                            patch
                        } else {
                            require(previous != null && previous.width == fullWidth && previous.height == fullHeight) { "The slide preview is unavailable." }
                            val updated = previous.copy(Bitmap.Config.ARGB_8888, true) ?: error("Could not update the slide preview.")
                            val replace = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC) }
                            Canvas(updated).drawBitmap(patch, frame.x.toFloat(), frame.y.toFloat(), replace)
                            updated
                        }
                        bitmap to frame.geometry
                    }
                }
            }
            result.onSuccess { (bitmap, geometry) ->
                patchBaseValid = true
                previews.put(change.slide, bitmap)
                thumbnails.remove(change.slide)
                if (index == change.slide) image = bitmap
                if (change.version == editVersion) {
                    if (activeText?.id == change.id && index == change.slide) activeText = geometry
                    textPending = false; textFailed = false; message = null
                }
            }.onFailure {
                patchBaseValid = false
                if (change.version == editVersion) {
                    textPending = false
                    textFailed = true
                    message = "Could not update the slide. Change the text to retry, or discard your changes."
                }
            }
        }
    }

    private fun addSlide(title: String, body: String) {
        val current = deck ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { deckLock.withLock { current.addSlide(title, body) to current.info() } } }
            busy = false
            result.onSuccess { (added, details) -> info = details; dirty = true; invalidatePreviews(); render(added.toInt()) }
                .onFailure { message = it.localizedMessage ?: "Could not add the slide." }
        }
    }

    private fun open(uri: Uri) {
        documentTitle = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()?.substringBeforeLast('.') ?: "Presentation"
        if (busy) return
        busy = true
        message = null
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = contentResolver.openInputStream(uri)?.use { input ->
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            require(output.size().toLong() + n <= MAX_DECK_BYTES) { "Presentation is larger than 100 MB." }
                            output.write(buffer, 0, n)
                        }
                        output.toByteArray()
                    } ?: error("Could not read this presentation.")
                    val opened = Deck.open(bytes)
                    try { opened to opened.info() } catch (e: Exception) { opened.close(); throw e }
                }
            }
            busy = false
            result.onSuccess { (opened, details) ->
                deck?.close()
                deck = opened
                invalidatePreviews()
                info = details
                image = null
                dirty = false
                index = 0
                if (details.slideCount > 0u) render(0)
            }.onFailure { message = it.localizedMessage ?: "Could not open the presentation." }
        }
    }

    private fun invalidatePreviews() {
        previews.evictAll()
        thumbnails.evictAll()
        revision++
    }

    private suspend fun loadPreview(target: Int, thumbnail: Boolean): Bitmap? {
        val current = deck ?: return null
        val details = info ?: return null
        previews.get(target)?.let { return it }
        if (thumbnail) thumbnails.get(target)?.let { return it }
        return try {
            withContext(renderDispatcher) {
                deckLock.withLock {
                    previews.get(target) ?: (if (thumbnail) thumbnails.get(target) else null) ?: run {
                        installFonts(this@PresentationActivity)
                        val limit = if (thumbnail) 320.0 else 1200.0
                        val scale = minOf(limit / details.widthPoints, limit / details.heightPoints)
                        val slide = current.renderSlide(target.toUInt(), scale)
                        Bitmap.createBitmap(slide.width.toInt(), slide.height.toInt(), Bitmap.Config.ARGB_8888).apply {
                            copyPixelsFromBuffer(ByteBuffer.wrap(slide.pixels))
                            if (thumbnail) thumbnails.put(target, this) else previews.put(target, this)
                        }
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { null }
    }

    private fun render(target: Int) {
        if (busy || textPending || textFailed || target < 0 || target >= (info?.slideCount?.toInt() ?: 0)) return
        activeText = null
        index = target
        image = previews.get(target)
        busy = true
        lifecycleScope.launch {
            val rendered = loadPreview(target, false)
            busy = false
            if (rendered != null) { image = rendered; message = null }
            else message = "Could not render slide ${target + 1}."
        }
    }

    private fun saveCopy(uri: Uri) {
        val current = deck ?: return
        if (busy || textPending || textFailed) return
        runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = deckLock.withLock { current.exportPptx() }
                    contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Could not write the copy.")
                }
            }
            busy = false
            if (result.isSuccess) {
                dirty = false
                setResult(RESULT_OK, android.content.Intent().setData(uri))
            }
            message = result.exceptionOrNull()?.localizedMessage ?: if (result.isSuccess) "PPTX copy saved." else "Could not save the copy."
        }
    }

    private fun shareCopy() {
        val current = deck ?: return
        if (busy || textPending || textFailed) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching {
                val bytes = deckLock.withLock { current.exportPptx() }
                val directory = java.io.File(cacheDir, "share").apply { mkdirs() }
                val file = java.io.File(directory, "Presentation.pptx")
                file.writeBytes(bytes)
                androidx.core.content.FileProvider.getUriForFile(this@PresentationActivity, "$packageName.files", file)
            } }
            busy = false
            result.onSuccess { uri ->
                val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                    putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(android.content.Intent.createChooser(intent, "Share presentation"))
            }.onFailure { message = it.localizedMessage ?: "Could not prepare the presentation for sharing." }
        }
    }

    override fun onDestroy() {
        val closing = deck
        deck = null
        CoroutineScope(Dispatchers.IO).launch {
            deckLock.withLock { closing?.close() }
            renderDispatcher.close()
        }
        super.onDestroy()
    }
}
