package id.musenexus.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * High-contrast semantic status colors paired ALWAYS with icon + text label
 * (never color alone) for WCAG AA accessibility across light and dark themes.
 */
object StatusColors {
    @Composable
    fun successContainer(): Color =
        if (isDarkSurface()) Color(0xFF133A29) else Color(0xFFD7F3E3)

    @Composable
    fun onSuccessContainer(): Color =
        if (isDarkSurface()) Color(0xFF9BE6BC) else Color(0xFF0A4728)

    @Composable
    fun warningContainer(): Color =
        if (isDarkSurface()) Color(0xFF423008) else Color(0xFFFFF0C7)

    @Composable
    fun onWarningContainer(): Color =
        if (isDarkSurface()) Color(0xFFFFD885) else Color(0xFF5D4000)

    @Composable
    fun infoContainer(): Color = MaterialTheme.colorScheme.primaryContainer

    @Composable
    fun onInfoContainer(): Color = MaterialTheme.colorScheme.onPrimaryContainer

    @Composable
    fun errorContainer(): Color = MaterialTheme.colorScheme.errorContainer

    @Composable
    fun onErrorContainer(): Color = MaterialTheme.colorScheme.onErrorContainer

    @Composable
    fun neutralContainer(): Color = MaterialTheme.colorScheme.surfaceVariant

    @Composable
    fun onNeutralContainer(): Color = MaterialTheme.colorScheme.onSurfaceVariant

    @Composable
    private fun isDarkSurface(): Boolean {
        val bg = MaterialTheme.colorScheme.background
        val luminance = (0.2126f * bg.red) + (0.7152f * bg.green) + (0.0722f * bg.blue)
        return luminance < 0.5f
    }
}
