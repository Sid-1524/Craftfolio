package io.github.sid1524.craftfolio

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalDensity
import io.github.sid1524.craftfolio.design.CraftfolioDesign
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val CREATE = "io.github.sid1524.craftfolio.CREATE"
private const val SCAN = "io.github.sid1524.craftfolio.SCAN"
private const val RECENTS_KEY = "selected_files"
private data class RecentFile(val uri: String, val name: String, val mime: String?, val kind: EditorKind)

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("craftfolio_home", MODE_PRIVATE) }
    private var recents by mutableStateOf<List<RecentFile>>(emptyList())
    private var problem by mutableStateOf<String?>(null)
    private var hasOpenEditor by mutableStateOf(false)
    private var opening = false
    private var resolvingFile = false
    private val editor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringExtra("io.github.sid1524.craftfolio.OPEN_ERROR")?.let { problem = it }
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            lifecycleScope.launch {
                val recent = withContext(Dispatchers.IO) {
                    val flags = persistAccess(uri)
                    val mime = runCatching { contentResolver.getType(uri) }.getOrNull()
                    val name = displayName(uri)
                    val kind = editorFor(name, mime)
                    if (flags != null && kind != null) RecentFile(uri.toString(), name, mime, kind) else null
                }
                if (recent != null) rememberFile(recent)
            }
        }
    }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val flags = persistAccess(uri)
            openFile(uri, null, flags ?: Intent.FLAG_GRANT_READ_URI_PERMISSION, flags != null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        recents = loadRecents()
        setContent {
            var showCredits by remember { mutableStateOf(false) }
            BackHandler(enabled = showCredits) { showCredits = false }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) CraftfolioDark else CraftfolioLight) {
                Surface(Modifier.fillMaxSize()) {
                    if (showCredits) CreditsScreen(onClose = { showCredits = false })
                    else CraftfolioHome(recents, problem, hasOpenEditor, onReturnToEditor = ::returnToEditor,
                        onOpen = { picker.launch(arrayOf("*/*")) }, onNew = ::create, onScan = ::scan,
                        onRecent = { entry -> openRecent(entry) }, onRemoveRecent = { entry -> removeRecent(entry) },
                        onCredits = { showCredits = true })
                }
            }
        }
        if (savedInstanceState == null) handleExternal(intent)
    }

    override fun onResume() {
        super.onResume()
        if (!resolvingFile) opening = false
        hasOpenEditor = CraftfolioApplication.mostRecentEditor() != null
        recents = loadRecents()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleExternal(intent)
    }

    private fun handleExternal(intent: Intent?) {
        val source = intent ?: return
        val uri = when (source.action) {
            Intent.ACTION_VIEW, Intent.ACTION_EDIT -> source.data
            Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(source, Intent.EXTRA_STREAM, Uri::class.java)
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(source, Intent.EXTRA_STREAM, Uri::class.java)?.firstOrNull()
            else -> null
        } ?: return
        val grants = source.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        val persisted = if (source.flags and Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION != 0) persistAccess(uri) else null
        openFile(uri, source.type, persisted ?: grants, persisted != null)
    }

    private fun create(kind: EditorKind) {
        if (opening) return
        opening = true
        editor.launch(Intent(CREATE).setClassName(this, kind.activity))
    }

    private fun scan() {
        if (opening) return
        opening = true
        try {
            val dir = java.io.File(cacheDir, "camera").apply { mkdirs() }
            val photo = java.io.File(dir, "scan-${System.nanoTime()}.jpg")
            editor.launch(Intent().setClassName(this, "io.github.sid1524.craftfolio.pdfcraft.ScanCameraActivity")
                .putExtra("scan_output", photo.absolutePath).putExtra("scan_direct_review", true))
        }
        catch (_: Exception) { opening = false; problem = "Couldn't start the scanner." }
    }

    private fun openRecent(entry: RecentFile) {
        val uri = Uri.parse(entry.uri)
        val permission = contentResolver.persistedUriPermissions.firstOrNull { it.uri == uri && it.isReadPermission }
        if (permission == null) { problem = "Access to this file has expired. Open it again to restore access."; return }
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        openFile(uri, entry.mime, flags, true)
    }

    private fun openFile(uri: Uri, mime: String?, grants: Int, remember: Boolean) {
        if (opening) return
        CraftfolioApplication.editorForFile(uri)?.let { existing ->
            bringEditorToFront(existing)
            return
        }
        opening = true
        resolvingFile = true
        problem = null
        lifecycleScope.launch {
            val (name, resolvedMime) = withContext(Dispatchers.IO) {
                displayName(uri) to (mime ?: runCatching { contentResolver.getType(uri) }.getOrNull())
            }
            resolvingFile = false
            val kind = editorFor(name, resolvedMime)
            if (kind == null) {
                opening = false
                problem = "This file type is not supported. Choose a PDF, document, spreadsheet, or presentation."
                return@launch
            }
            if (remember) rememberFile(RecentFile(uri.toString(), name, resolvedMime, kind))
            val target = Intent(Intent.ACTION_VIEW).setClassName(this@MainActivity, kind.activity)
                .setDataAndType(uri, resolvedMime ?: "application/octet-stream")
                .addFlags(grants or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            target.clipData = ClipData.newRawUri("document", uri)
            try { editor.launch(target) }
            catch (_: Exception) { opening = false; problem = "Could not open this file." }
        }
    }

    private fun returnToEditor() {
        val current = CraftfolioApplication.mostRecentEditor()
        if (current == null) {
            hasOpenEditor = false
            return
        }
        bringEditorToFront(current)
    }

    private fun bringEditorToFront(activity: android.app.Activity) {
        if (!CraftfolioApplication.canReorderTo(activity)) {
            problem = "This document is already open. Return to it using Back before editing it again."
            return
        }
        // Launch from the existing editor so Android reorders it in its own task. A blank intent
        // is essential: none of the editors should open a new file in the existing session.
        runCatching {
            activity.startActivity(Intent(activity, activity.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }.onFailure { problem = "Couldn't return to the open document. Use your recent apps to return to it." }
    }

    /** Persist only the access actually granted by the picker or source app. */
    private fun persistAccess(uri: Uri): Int? {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val both = read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try { contentResolver.takePersistableUriPermission(uri, both); both }
        catch (_: SecurityException) {
            try { contentResolver.takePersistableUriPermission(uri, read); read } catch (_: SecurityException) { null }
        }
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "Document"

    private fun loadRecents(): List<RecentFile> = runCatching {
        val data = JSONArray(preferences.getString(RECENTS_KEY, "[]"))
        (0 until data.length()).mapNotNull { i ->
            val item = data.optJSONObject(i) ?: return@mapNotNull null
            val uri = item.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = item.optString("name").ifBlank { "Document" }
            val mime = item.optString("mime").takeIf { it.isNotBlank() }
            val kind = editorFor(name, mime) ?: return@mapNotNull null
            RecentFile(uri, name, mime, kind)
        }
    }.getOrDefault(emptyList())

    private fun rememberFile(entry: RecentFile) {
        saveRecents((listOf(entry) + recents.filterNot { it.uri == entry.uri }).take(30))
    }
    private fun removeRecent(entry: RecentFile) { saveRecents(loadRecents().filterNot { it.uri == entry.uri }) }
    private fun saveRecents(items: List<RecentFile>) {
        val data = JSONArray()
        items.forEach { data.put(JSONObject().put("uri", it.uri).put("name", it.name).put("mime", it.mime)) }
        preferences.edit().putString(RECENTS_KEY, data.toString()).apply()
        recents = items
    }
}

internal val CraftfolioLight = CraftfolioDesign.Light
internal val CraftfolioDark = CraftfolioDesign.Dark

@Composable
private fun CraftfolioHome(
    recents: List<RecentFile>, problem: String?, hasOpenEditor: Boolean,
    onReturnToEditor: () -> Unit, onOpen: () -> Unit, onNew: (EditorKind) -> Unit, onScan: () -> Unit,
    onRecent: (RecentFile) -> Unit, onRemoveRecent: (RecentFile) -> Unit, onCredits: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    val visible = remember(recents, query, selected) {
        recents.filter { (selected == null || it.kind.name == selected) && it.name.contains(query.trim(), ignoreCase = true) }
    }
    val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.fillMaxHeight().widthIn(max = 680.dp).fillMaxWidth().statusBarsPadding(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(38.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                val ink = MaterialTheme.colorScheme.onPrimary
                                Canvas(Modifier.size(22.dp)) {
                                    val line = 1.6.dp.toPx()
                                    drawRoundRect(ink.copy(alpha = .65f), Offset(size.width * .12f, size.height * .08f),
                                        Size(size.width * .62f, size.height * .72f), CornerRadius(2.dp.toPx()), style = Stroke(line))
                                    drawRoundRect(ink, Offset(size.width * .28f, size.height * .22f),
                                        Size(size.width * .6f, size.height * .7f), CornerRadius(2.dp.toPx()), style = Stroke(line))
                                    drawLine(ink, Offset(size.width * .4f, size.height * .45f), Offset(size.width * .76f, size.height * .45f), line)
                                    drawLine(ink, Offset(size.width * .4f, size.height * .58f), Offset(size.width * .76f, size.height * .58f), line)
                                }
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Craftfolio", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("Your document workspace", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }, modifier = Modifier.semantics { contentDescription = "More options" }) {
                                Text("⋯", style = MaterialTheme.typography.headlineSmall)
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                                DropdownMenuItem(text = { Text("Credits and licenses") }, onClick = { showMenu = false; onCredits() })
                            }
                        }
                    }
                }
                item {
                    Column {
                        Text("Everything in one place", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(4.dp))
                        Text("Pick up where you left off, or start something new.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, modifier = Modifier.fillMaxWidth(),
                        singleLine = true, shape = RoundedCornerShape(16.dp),
                        label = { Text("Search recent files") },
                        trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { query = "" }) { Text("Clear") } },
                    )
                }
                item {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onOpen, modifier = Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                            Text("Open file")
                        }
                        if (hasOpenEditor) OutlinedButton(onClick = onReturnToEditor, modifier = Modifier.weight(1f).heightIn(min = 52.dp), shape = RoundedCornerShape(14.dp)) {
                            Text("Return to editor", maxLines = 1)
                        }
                    }
                }
                if (problem != null) item {
                    Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(14.dp)) {
                        Text(problem, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                item {
                    Spacer(Modifier.height(4.dp))
                    Text("Recent files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                }
                item {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(selected = selected == null, onClick = { selected = null }, label = { Text("All") })
                        listOf(EditorKind.PDF, EditorKind.DOCUMENT, EditorKind.SPREADSHEET, EditorKind.PRESENTATION).forEach { kind ->
                            FilterChip(selected = selected == kind.name, onClick = { selected = kind.name }, label = { Text(shortKind(kind)) })
                        }
                    }
                }
                if (visible.isEmpty()) item {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), shape = RoundedCornerShape(16.dp)) {
                        Column(Modifier.fillMaxWidth().padding(20.dp)) {
                            Text(if (recents.isEmpty()) "No recent files yet" else "No matching files", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            Text(if (recents.isEmpty()) "Open a file to find it here next time." else "Try another search or format.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(visible, key = { it.uri }) { entry ->
                    RecentRow(entry, onOpen = { onRecent(entry) }, onRemove = { onRemoveRecent(entry) })
                }
            }
        }
    if (!keyboardVisible) BottomCreateBar(onNew = onNew, onScan = onScan)
    }
}

private fun shortKind(kind: EditorKind) = when (kind) {
    EditorKind.DOCUMENT -> "Document"
    EditorKind.SPREADSHEET -> "Sheet"
    EditorKind.PRESENTATION -> "Slides"
    EditorKind.PDF -> "PDF"
}

private fun kindColor(kind: EditorKind) = when (kind) {
    EditorKind.DOCUMENT -> Color(0xFF305BA8)
    EditorKind.SPREADSHEET -> Color(0xFF187B58)
    EditorKind.PRESENTATION -> Color(0xFFAD5438)
    EditorKind.PDF -> Color(0xFFB43F42)
}

@Composable
private fun FormatBadge(kind: EditorKind, modifier: Modifier = Modifier) {
    Surface(modifier.size(42.dp), shape = RoundedCornerShape(12.dp), color = kindColor(kind)) {
        Box(contentAlignment = Alignment.Center) {
            FormatIcon(kind, Color.White, Modifier.size(25.dp))
        }
    }
}

/** Simple, distinct document symbols shared by the home shortcuts and recent files. */
@Composable
private fun FormatIcon(kind: EditorKind, ink: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val line = 1.7.dp.toPx()
        fun mark(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(ink, Offset(w * x1, h * y1), Offset(w * x2, h * y2), line, StrokeCap.Round)
        when (kind) {
            EditorKind.PRESENTATION -> {
                drawRoundRect(ink, Offset(w * .1f, h * .14f), Size(w * .8f, h * .58f), CornerRadius(2.dp.toPx()), style = Stroke(line))
                mark(.5f, .72f, .5f, .88f)
                mark(.34f, .88f, .66f, .88f)
                mark(.26f, .56f, .26f, .47f)
                mark(.39f, .56f, .39f, .35f)
                mark(.52f, .56f, .52f, .27f)
            }
            else -> {
                drawRoundRect(ink, Offset(w * .17f, h * .08f), Size(w * .66f, h * .84f), CornerRadius(2.dp.toPx()), style = Stroke(line))
                when (kind) {
                    EditorKind.DOCUMENT -> {
                        mark(.3f, .33f, .7f, .33f); mark(.3f, .47f, .7f, .47f)
                        mark(.3f, .61f, .7f, .61f); mark(.3f, .75f, .55f, .75f)
                    }
                    EditorKind.SPREADSHEET -> {
                        mark(.3f, .3f, .7f, .3f); mark(.3f, .5f, .7f, .5f); mark(.3f, .7f, .7f, .7f)
                        mark(.3f, .3f, .3f, .7f); mark(.5f, .3f, .5f, .7f); mark(.7f, .3f, .7f, .7f)
                    }
                    EditorKind.PDF -> {
                        mark(.3f, .33f, .7f, .33f); mark(.3f, .46f, .62f, .46f)
                        mark(.3f, .72f, .42f, .59f); mark(.42f, .59f, .53f, .73f); mark(.53f, .73f, .71f, .62f)
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun BottomCreateBar(onNew: (EditorKind) -> Unit, onScan: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            Row(Modifier.fillMaxWidth().widthIn(max = 680.dp).heightIn(min = 72.dp).padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                listOf(EditorKind.DOCUMENT, EditorKind.SPREADSHEET).forEach { kind ->
                    BottomFormatAction(kind, Modifier.weight(1f)) { onNew(kind) }
                }
                Column(Modifier.weight(1f).heightIn(min = 64.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "Scan document to PDF" }
                    .clickable(role = Role.Button, onClick = onScan),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primary, modifier = Modifier.size(40.dp)) {
                        val ink = MaterialTheme.colorScheme.onPrimary
                        Canvas(Modifier.padding(10.dp).fillMaxSize()) {
                            val stroke = 2.dp.toPx()
                            drawRoundRect(ink, topLeft = Offset(size.width * .06f, size.height * .25f),
                                size = Size(size.width * .88f, size.height * .6f), cornerRadius = CornerRadius(stroke * 1.5f), style = Stroke(stroke))
                            drawCircle(ink, radius = size.minDimension * .16f, center = Offset(size.width * .5f, size.height * .55f), style = Stroke(stroke))
                            drawLine(ink, Offset(size.width * .32f, size.height * .25f), Offset(size.width * .4f, size.height * .13f), stroke)
                            drawLine(ink, Offset(size.width * .4f, size.height * .13f), Offset(size.width * .62f, size.height * .13f), stroke)
                        }
                    }
                    Text("Scan", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                listOf(EditorKind.PRESENTATION, EditorKind.PDF).forEach { kind ->
                    BottomFormatAction(kind, Modifier.weight(1f)) { onNew(kind) }
                }
            }
        }
    }
}

@Composable
private fun BottomFormatAction(kind: EditorKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 64.dp)
        .semantics(mergeDescendants = true) { contentDescription = "New ${kind.label}" }
        .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        val ink = MaterialTheme.colorScheme.onSurfaceVariant
        FormatIcon(kind, ink, Modifier.size(26.dp))
        Spacer(Modifier.height(4.dp))
        Text(shortKind(kind), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun RecentRow(entry: RecentFile, onOpen: () -> Unit, onRemove: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).clickable(onClick = onOpen).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            FormatBadge(entry.kind)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                Text(entry.kind.label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.semantics { contentDescription = "Options for ${entry.name}" }) {
                Text("⋯", style = MaterialTheme.typography.titleLarge)
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Remove from recent") }, onClick = { menu = false; onRemove() })
            }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
}
