package io.github.mrjohn6774.ezsync.ui.theme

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
import io.github.mrjohn6774.ezsync.core.settings.ThemeMode

private val Light = lightColorScheme(primary = Color(0xFF1F5F8B), secondary = Color(0xFF4F6070), tertiary = Color(0xFF2E7D32))
private val Dark = darkColorScheme(primary = Color(0xFF8FCBFF), secondary = Color(0xFFB7C8DA), tertiary = Color(0xFF81C784))

/** Status colours used for badges, independent of dynamic colour. */
object StatusColors {
    val imported = Color(0xFF2E7D32)
    val pending = Color(0xFFF9A825)
    val failed = Color(0xFFC62828)
    /** Imported, but deleted in the camera: on the phone only. */
    val phoneOnly = Color(0xFF1565C0)
}

@Composable
fun EzSyncTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    MaterialTheme(colorScheme = scheme, content = content)
}
