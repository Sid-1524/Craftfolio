// Modified for Craftfolio integration from wordcraft-android; see CRAFTFOLIO-INTEGRATION.md.
package io.github.sid1524.craftfolio.wordcraft.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import io.github.sid1524.craftfolio.wordcraft.core.engineVersion
import io.github.sid1524.craftfolio.wordcraft.ui.editor.EditorScreen
import io.github.sid1524.craftfolio.wordcraft.ui.editor.SettingsScreen
import io.github.sid1524.craftfolio.wordcraft.ui.editor.TextEncodingScreen

/**
 * The app's screens, and its one-time messages. Going on to a screen slides it in from the side
 * over the whole width; going back slides the other way.
 */
@Composable
fun AppRoot(vm: AppViewModel, onOpen: () -> Unit, onReturnToCraftfolio: () -> Unit = {}, onOpenError: (String) -> Unit = {}) {
    val hasShownEditor = remember { mutableStateOf(false) }
    LaunchedEffect(vm.screen) {
        if (vm.screen == Screen.Editor) hasShownEditor.value = true
        if (vm.screen == Screen.Start && hasShownEditor.value) onReturnToCraftfolio()
    }
    val context = LocalContext.current
    LaunchedEffect(vm.message) {
        vm.message?.let {
            if (vm.screen == Screen.Start && !hasShownEditor.value) onOpenError(it)
            else Toast.makeText(context, it, Toast.LENGTH_LONG).show()
            vm.message = null
        }
    }
    Box {
        AnimatedContent(
            targetState = vm.screen,
            transitionSpec = {
                val dir = if (targetState.ordinal > initialState.ordinal) 1 else -1
                slideInHorizontally(tween(Motion.BASIC, easing = Motion.EaseOutSharp)) { it * dir } togetherWith
                    slideOutHorizontally(tween(Motion.BASIC, easing = Motion.EaseOutSharp)) { -it * dir }
            },
            label = "screens",
        ) { screen ->
            when (screen) {
                Screen.Start -> androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                androidx.compose.material3.CircularProgressIndicator()
            }
                Screen.Editor -> EditorScreen(vm)
                Screen.Settings -> SettingsScreen(vm, runCatching { engineVersion() }.getOrDefault(""))
            }
        }
        // a text file's encoding is chosen over whatever screen is showing
        if (vm.encodingChoice != null) TextEncodingScreen(vm)
    }
}
