package io.github.sid1524.craftfolio

import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.craftfolio_deck_bridge.Deck
import uniffi.craftfolio_deck_bridge.DeckInfo
import uniffi.craftfolio_deck_bridge.SlideText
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
    private var deck: Deck? = null
    private var info by mutableStateOf<DeckInfo?>(null)
    private var image by mutableStateOf<Bitmap?>(null)
    private var index by mutableIntStateOf(0)
    private var busy by mutableStateOf(false)
    private var dirty by mutableStateOf(false)
    private var confirmDiscard by mutableStateOf(false)
    private var showAddSlide by mutableStateOf(false)
    private var editText by mutableStateOf<SlideText?>(null)
    private var pendingAction: (() -> Unit)? = null
    private var message by mutableStateOf<String?>(null)
    private val save = registerForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.presentationml.presentation")) { uri -> uri?.let(::saveCopy) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent?.action) {
            android.content.Intent.ACTION_VIEW -> intent.data?.let(::open)
            "io.github.sid1524.craftfolio.CREATE" -> newDeck()
        }
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) CraftfolioDark else CraftfolioLight) {
                BackHandler(enabled = busy || dirty) { if (!busy) requestDiscard { finish() } }
                if (confirmDiscard) {
                    AlertDialog(onDismissRequest = { confirmDiscard = false; pendingAction = null },
                        title = { Text("Discard unsaved changes?") },
                        text = { Text("Save a PPTX copy first to keep your changes.") },
                        confirmButton = { TextButton(onClick = { confirmDiscard = false; val action = pendingAction; pendingAction = null; action?.invoke() }) { Text("Discard") } },
                        dismissButton = { TextButton(onClick = { confirmDiscard = false; pendingAction = null }) { Text("Keep editing") } })
                }
                editText?.let { text ->
                    var title by remember(text) { mutableStateOf(text.title.orEmpty()) }
                    var body by remember(text) { mutableStateOf(text.body.orEmpty()) }
                    AlertDialog(onDismissRequest = { editText = null }, title = { Text("Edit slide text") },
                        text = { Column {
                            Text("Changing a placeholder resets its text formatting. Other slide objects are kept.")
                            if (text.title != null) OutlinedTextField(title, { title = it }, label = { Text("Title") })
                            if (text.body != null) OutlinedTextField(body, { body = it }, label = { Text("Content") })
                        } },
                        confirmButton = { TextButton(onClick = { editText = null; saveSlideText(text.title?.let { title }, text.body?.let { body }) }) { Text("Apply") } },
                        dismissButton = { TextButton(onClick = { editText = null }) { Text("Cancel") } })
                }
                if (showAddSlide) {
                    var title by remember { mutableStateOf("") }
                    var body by remember { mutableStateOf("") }
                    AlertDialog(onDismissRequest = { showAddSlide = false }, title = { Text("Add slide") },
                        text = { Column { OutlinedTextField(title, { title = it }, label = { Text("Title") }); OutlinedTextField(body, { body = it }, label = { Text("Content") }) } },
                        confirmButton = { TextButton(onClick = { showAddSlide = false; addSlide(title, body) }) { Text("Add") } },
                        dismissButton = { TextButton(onClick = { showAddSlide = false }) { Text("Cancel") } })
                }
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 52.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(enabled = !busy, onClick = { requestDiscard { finish() } }) { Text("Back to Craftfolio") }
                        Text("Presentation", style = MaterialTheme.typography.headlineMedium)
                        info?.let { current ->
                            Text("Slide ${if (current.slideCount == 0u) 0 else index + 1} of ${current.slideCount}")
                            if (current.legacySource) Text("Legacy PPT: save a copy as PPTX.")
                            current.warnings.forEach { Text("Import warning: $it", color = MaterialTheme.colorScheme.error) }
                            image?.let { Image(it.asImageBitmap(), contentDescription = "Slide ${index + 1}", modifier = Modifier.fillMaxWidth()) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(enabled = !busy && index > 0, onClick = { render(index - 1) }) { Text("Previous") }
                                OutlinedButton(enabled = !busy && index + 1 < current.slideCount.toLong(), onClick = { render(index + 1) }) { Text("Next") }
                            }
                            OutlinedButton(enabled = !busy && current.slideCount > 0u, onClick = { loadSlideText() }) { Text("Edit slide text") }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(enabled = !busy, onClick = { showAddSlide = true }) { Text("Add slide") }
                                OutlinedButton(enabled = !busy, onClick = { save.launch("Presentation.pptx") }) { Text("Save PPTX copy") }
                            }
                            if (dirty) Text("Unsaved changes. Save a copy; recovery after the app closes is not available.")
                        }
                        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        message?.let { Text(it) }
                    }
                }
            }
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
                info = details
                index = 0
                image = null
                dirty = true
                message = null
                if (details.slideCount > 0u) render(0)
            }.onFailure { message = it.localizedMessage ?: "Could not create a presentation." }
        }
    }

    private fun loadSlideText() {
        val current = deck ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { current.slideText(index.toUInt()) } }
            busy = false
            result.onSuccess { text ->
                if (text.title == null && text.body == null) message = "This slide has no editable title or content placeholders." else editText = text
            }.onFailure { message = it.localizedMessage ?: "Could not read slide text." }
        }
    }

    private fun saveSlideText(title: String?, body: String?) {
        val current = deck ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { current.setSlideText(index.toUInt(), title, body) } }
            busy = false
            result.onSuccess { dirty = true; render(index) }
                .onFailure { message = it.localizedMessage ?: "Could not update the slide." }
        }
    }

    private fun addSlide(title: String, body: String) {
        val current = deck ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { current.addSlide(title, body) to current.info() } }
            busy = false
            result.onSuccess { (added, details) -> info = details; dirty = true; render(added.toInt()) }
                .onFailure { message = it.localizedMessage ?: "Could not add the slide." }
        }
    }

    private fun open(uri: Uri) {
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
                info = details
                image = null
                dirty = false
                index = 0
                if (details.slideCount > 0u) render(0)
            }.onFailure { message = it.localizedMessage ?: "Could not open the presentation." }
        }
    }

    private fun render(target: Int) {
        val current = deck ?: return
        val details = info ?: return
        if (busy) return
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    installFonts(this@PresentationActivity)
                    val scale = minOf(1200.0 / details.widthPoints, 1200.0 / details.heightPoints)
                    val slide = current.renderSlide(target.toUInt(), scale)
                    Bitmap.createBitmap(slide.width.toInt(), slide.height.toInt(), Bitmap.Config.ARGB_8888).apply {
                        copyPixelsFromBuffer(ByteBuffer.wrap(slide.pixels))
                    }
                }
            }
            busy = false
            result.onSuccess { image = it; index = target; message = null }
                .onFailure { message = it.localizedMessage ?: "Could not render this slide." }
        }
    }

    private fun saveCopy(uri: Uri) {
        val current = deck ?: return
        if (busy) return
        runCatching { contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        busy = true
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = current.exportPptx()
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

    override fun onDestroy() {
        deck?.close()
        deck = null
        super.onDestroy()
    }
}
