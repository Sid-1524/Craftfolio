package io.github.sid1524.craftfolio

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Offline copies of project credits and license material in this build. */
@Composable
internal fun CreditsScreen(onClose: () -> Unit) {
    val assets = LocalContext.current.assets
    var path by remember { mutableStateOf("credits") }
    var document by remember { mutableStateOf<String?>(null) }
    fun back() {
        if (document != null) document = null
        else if (path != "credits") path = path.substringBeforeLast('/')
        else onClose()
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp)) {
        TextButton(onClick = { back() }, modifier = Modifier.heightIn(min = 48.dp)) { Text("‹ Back") }
        Text(document ?: if (path == "credits") "Credits and licenses" else path.substringAfterLast('/'),
            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        if (document == null) {
            if (path == "credits") Text("Explore project acknowledgements, asset licenses and dependency notices. Available offline.", style = MaterialTheme.typography.bodyMedium)
            val entries = remember(path) { assets.list(path).orEmpty().sortedWith(String.CASE_INSENSITIVE_ORDER) }
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(vertical = 12.dp)) {
                items(entries) { entry ->
                    val child = "$path/$entry"
                    val isDirectory = remember(child) { assets.list(child).orEmpty().isNotEmpty() }
                    ListItem(headlineContent = { Text(entry) }, supportingContent = { Text(if (isDirectory) "Open folder" else "Read notice") },
                        modifier = Modifier.fillMaxWidth().clickable { if (isDirectory) path = child else document = entry })
                    HorizontalDivider()
                }
            }
        } else {
            val content = remember(path, document) {
                runCatching { assets.open("$path/$document").bufferedReader(Charsets.UTF_8).use { it.readText() } }
                    .getOrElse { "This notice could not be opened." }
            }
            Text(content, Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}
