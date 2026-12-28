package io.github.sid1524.craftfolio

import android.content.ClipData
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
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
import org.json.JSONArray
import org.json.JSONObject

private const val CREATE = "io.github.sid1524.craftfolio.CREATE"
private const val RECENTS_KEY = "selected_files"
private data class RecentFile(val uri: String, val name: String, val mime: String?, val kind: EditorKind)

class MainActivity : ComponentActivity() {
    private val preferences by lazy { getSharedPreferences("craftfolio_home", MODE_PRIVATE) }
    private var recents by mutableStateOf<List<RecentFile>>(emptyList())
    private var problem by mutableStateOf<String?>(null)
    private var hasOpenEditor by mutableStateOf(false)
    private var opening = false
    private val editor = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringExtra("io.github.sid1524.craftfolio.OPEN_ERROR")?.let { problem = it }
        val uri = result.data?.data
        if (result.resultCode == RESULT_OK && uri != null) {
            val flags = persistAccess(uri)
            val mime = runCatching { contentResolver.getType(uri) }.getOrNull()
            val name = displayName(uri)
            val kind = editorFor(name, mime)
            if (flags != null && kind != null) rememberFile(RecentFile(uri.toString(), name, mime, kind))
        }
    }
    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val flags = persistAccess(uri)
            openFile(uri, runCatching { contentResolver.getType(uri) }.getOrNull(), flags ?: Intent.FLAG_GRANT_READ_URI_PERMISSION, flags != null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        recents = loadRecents()
        setContent {
            var showCredits by remember { mutableStateOf(false) }
            BackHandler(enabled = showCredits) { showCredits = false }
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) CraftfolioDark else CraftfolioLight) {
                Surface(Modifier.fillMaxSize()) {
                    if (showCredits) CreditsScreen(onClose = { showCredits = false })
                    else CraftfolioHome(recents, problem, hasOpenEditor, onReturnToEditor = ::returnToEditor,
                        onOpen = { picker.launch(arrayOf("*/*")) }, onNew = ::create,
                        onRecent = { entry -> openRecent(entry) }, onRemoveRecent = { entry -> removeRecent(entry) },
                        onCredits = { showCredits = true })
                }
            }
        }
        if (savedInstanceState == null) handleExternal(intent)
    }

    override fun onResume() {
        super.onResume()
        opening = false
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
        openFile(uri, source.type ?: runCatching { contentResolver.getType(uri) }.getOrNull(), persisted ?: grants, persisted != null)
    }

    private fun create(kind: EditorKind) {
        if (opening) return
        opening = true
        editor.launch(Intent(CREATE).setClassName(this, kind.activity))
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
        val name = displayName(uri)
        val kind = editorFor(name, mime)
        if (kind == null) { problem = "This file type is not supported. Choose a PDF, document, spreadsheet, or presentation."; return }
        if (remember) rememberFile(RecentFile(uri.toString(), name, mime, kind))
        val target = Intent(Intent.ACTION_VIEW).setClassName(this, kind.activity)
            .setDataAndType(uri, mime ?: "application/octet-stream")
            .addFlags(grants or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        target.clipData = ClipData.newRawUri("document", uri)
        opening = true
        problem = null
        editor.launch(target)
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
        saveRecents((listOf(entry) + loadRecents().filterNot { it.uri == entry.uri }).take(30))
    }
    private fun removeRecent(entry: RecentFile) { saveRecents(loadRecents().filterNot { it.uri == entry.uri }) }
    private fun saveRecents(items: List<RecentFile>) {
        val data = JSONArray()
        items.forEach { data.put(JSONObject().put("uri", it.uri).put("name", it.name).put("mime", it.mime)) }
        preferences.edit().putString(RECENTS_KEY, data.toString()).apply()
        recents = items
    }
}

internal val CraftfolioLight = lightColorScheme(
    primary = Color(0xFF006B62), onPrimary = Color.White,
    primaryContainer = Color(0xFFBCEDE3), onPrimaryContainer = Color(0xFF003731),
    secondaryContainer = Color(0xFFDBE8E4), onSecondaryContainer = Color(0xFF263D39),
    tertiaryContainer = Color(0xFFFFDDBD), onTertiaryContainer = Color(0xFF3C1C00),
    background = Color(0xFFF5F8F6), onBackground = Color(0xFF17211F),
    surface = Color(0xFFF5F8F6), onSurface = Color(0xFF17211F),
    surfaceVariant = Color(0xFFDBE5E1), onSurfaceVariant = Color(0xFF3F4946),
)
internal val CraftfolioDark = darkColorScheme(
    primary = Color(0xFF70D8C9), onPrimary = Color(0xFF003731),
    primaryContainer = Color(0xFF005048), onPrimaryContainer = Color(0xFFBCEDE3),
    secondaryContainer = Color(0xFF354B47), onSecondaryContainer = Color(0xFFCEE6DE),
    tertiaryContainer = Color(0xFF633F1B), onTertiaryContainer = Color(0xFFFFDDBD),
    background = Color(0xFF101A18), onBackground = Color(0xFFDFE9E5),
    surface = Color(0xFF101A18), onSurface = Color(0xFFDFE9E5),
    surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFBEC9C5),
)

@Composable
private fun CraftfolioHome(recents: List<RecentFile>, problem: String?, hasOpenEditor: Boolean, onReturnToEditor: () -> Unit, onOpen: () -> Unit, onNew: (EditorKind) -> Unit, onRecent: (RecentFile) -> Unit, onRemoveRecent: (RecentFile) -> Unit, onCredits: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxHeight().widthIn(max = 680.dp).fillMaxWidth().statusBarsPadding().navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text("Craftfolio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(4.dp))
                Text("Your workspace", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Text("All your files, ready when you are.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onCredits) { Text("Credits and open-source licenses") }
            }
            item {
                Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp), shape = RoundedCornerShape(16.dp)) {
                    Text("Open a file", style = MaterialTheme.typography.titleSmall)
                }
            }
            if (hasOpenEditor) item {
                OutlinedButton(onClick = onReturnToEditor, modifier = Modifier.fillMaxWidth()) {
                    Text("Return to open document")
                }
            }
            if (problem != null) item {
                Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(12.dp)) {
                    Text(problem, Modifier.fillMaxWidth().padding(16.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                Column {
                    Spacer(Modifier.height(4.dp))
                    Text("Create new", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("Choose a format to get started", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(EditorKind.DOCUMENT, EditorKind.SPREADSHEET).forEach { kind ->
                        CreateTile(kind, Modifier.weight(1f), onClick = { onNew(kind) })
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(EditorKind.PRESENTATION, EditorKind.PDF).forEach { kind ->
                        CreateTile(kind, Modifier.weight(1f), onClick = { onNew(kind) })
                    }
                }
            }
            item {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Text("Recent files", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text("Pick up where you left off", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (recents.isEmpty()) item {
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
                    Text("Files you open will appear here when access can be saved.", Modifier.fillMaxWidth().padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                }
            }
            items(recents, key = { it.uri }) { entry ->
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).clickable { onRecent(entry) }.padding(vertical = 12.dp)) {
                            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(2.dp))
                            Text(entry.kind.label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { onRemoveRecent(entry) }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Remove") }
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateTile(kind: EditorKind, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val tileColor = when (kind) {
        EditorKind.DOCUMENT, EditorKind.PRESENTATION -> colors.primaryContainer
        EditorKind.SPREADSHEET -> colors.secondaryContainer
        EditorKind.PDF -> colors.tertiaryContainer
    }
    val ink = when (kind) {
        EditorKind.DOCUMENT, EditorKind.PRESENTATION -> colors.onPrimaryContainer
        EditorKind.SPREADSHEET -> colors.onSecondaryContainer
        EditorKind.PDF -> colors.onTertiaryContainer
    }
    Surface(onClick = onClick, modifier = modifier.heightIn(min = 96.dp), color = tileColor, contentColor = ink, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text("+", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Text(kind.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        }
    }
}
