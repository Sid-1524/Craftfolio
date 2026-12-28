package io.github.sid1524.craftfolio.design

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/** Shared semantic colors used by the workspace and each document editor. */
object CraftfolioDesign {
    val Light: ColorScheme = lightColorScheme(
        primary = Color(0xFF006B62), onPrimary = Color.White,
        primaryContainer = Color(0xFFBCEDE3), onPrimaryContainer = Color(0xFF003731),
        secondaryContainer = Color(0xFFDBE8E4), onSecondaryContainer = Color(0xFF263D39),
        tertiaryContainer = Color(0xFFFFDDBD), onTertiaryContainer = Color(0xFF3C1C00),
        background = Color(0xFFF5F8F6), onBackground = Color(0xFF17211F),
        surface = Color(0xFFF5F8F6), onSurface = Color(0xFF17211F),
        surfaceVariant = Color(0xFFDBE5E1), onSurfaceVariant = Color(0xFF3F4946),
        outlineVariant = Color(0xFFC0CDC8),
    )
    val Dark: ColorScheme = darkColorScheme(
        primary = Color(0xFF70D8C9), onPrimary = Color(0xFF003731),
        primaryContainer = Color(0xFF005048), onPrimaryContainer = Color(0xFFBCEDE3),
        secondaryContainer = Color(0xFF354B47), onSecondaryContainer = Color(0xFFCEE6DE),
        tertiaryContainer = Color(0xFF633F1B), onTertiaryContainer = Color(0xFFFFDDBD),
        background = Color(0xFF101A18), onBackground = Color(0xFFDFE9E5),
        surface = Color(0xFF101A18), onSurface = Color(0xFFDFE9E5),
        surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFBEC9C5),
        outlineVariant = Color(0xFF465650),
    )
    fun colors(dark: Boolean) = if (dark) Dark else Light
}

/** Common editor header dimensions, surface and divider; content remains format-specific. */
@Composable
fun Modifier.craftfolioEditorBar(): Modifier {
    val colors = MaterialTheme.colorScheme
    return fillMaxWidth().height(56.dp).background(colors.surface).drawBehind {
        drawLine(colors.outlineVariant, Offset(0f, size.height - 1.dp.toPx()),
            Offset(size.width, size.height - 1.dp.toPx()), 1.dp.toPx())
    }
}
