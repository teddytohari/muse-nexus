package id.musenexus.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val NexusDarkColorScheme = darkColorScheme(
    primary = Color(0xFF9ACBFF),
    onPrimary = Color(0xFF003258),
    secondary = Color(0xFFB7C8E0),
    background = Color(0xFF0F141A),
    surface = Color(0xFF161D26),
    onBackground = Color(0xFFE3E8EF),
    onSurface = Color(0xFFE3E8EF)
)

private val NexusLightColorScheme = lightColorScheme(
    primary = Color(0xFF005FA3),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF4B607A),
    background = Color(0xFFF6F8FB),
    surface = Color(0xFFFFFFFF),
    onBackground = Color(0xFF161D26),
    onSurface = Color(0xFF161D26)
)

@Composable
fun MuseNexusTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> NexusDarkColorScheme
        else -> NexusLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content
    )
}
