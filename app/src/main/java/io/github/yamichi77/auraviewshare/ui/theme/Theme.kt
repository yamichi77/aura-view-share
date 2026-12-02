package io.github.yamichi77.auraviewshare.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.colorResource
import io.github.yamichi77.auraviewshare.R

private val DarkColors = darkColorScheme(
    primary = Color(0xFFB3C9FF),
    onPrimary = Color(0xFF102951),
    primaryContainer = Color(0xFF243B63),
    onPrimaryContainer = Color(0xFFDCE7FF),
    secondaryContainer = Color(0xFF2B3950),
    onSecondaryContainer = Color(0xFFDCE7FF),
    tertiaryContainer = Color(0xFF4B3516),
    onTertiaryContainer = Color(0xFFFFD995),
    errorContainer = Color(0xFF59252E),
    onErrorContainer = Color(0xFFFFCED2),
    onSurface = Color(0xFFE9EEF8),
    onBackground = Color(0xFFE9EEF8),
    surfaceVariant = Color(0xFF333E50),
    onSurfaceVariant = Color(0xFFBBC6D9),
    surfaceContainer = Color(0xFF1A2230),
    surfaceContainerHigh = Color(0xFF242F40),
    outline = Color(0xFF8593AB),
    outlineVariant = Color(0xFF374357),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFF345A9C),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDFE9FF),
    onPrimaryContainer = Color(0xFF18396D),
    secondaryContainer = Color(0xFFDDE6F9),
    onSecondaryContainer = Color(0xFF223957),
    tertiaryContainer = Color(0xFFFFE7B4),
    onTertiaryContainer = Color(0xFF583B08),
    errorContainer = Color(0xFFFFE0E3),
    onErrorContainer = Color(0xFF871F36),
    onSurface = Color(0xFF182230),
    onBackground = Color(0xFF182230),
    surfaceVariant = Color(0xFFDFE6F1),
    onSurfaceVariant = Color(0xFF475468),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFE9EEF8),
    outline = Color(0xFF65728A),
    outlineVariant = Color(0xFFCFD8E7),
)

@Composable
internal fun AuraViewShareTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val background = colorResource(if (dark) R.color.aura_background_dark else R.color.aura_background_light)
    val colors = if (dark) DarkColors else LightColors
    MaterialTheme(colorScheme = colors.copy(background = background, surface = background), content = content)
}
