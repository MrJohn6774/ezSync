package io.github.mrjohn6774.ezsync

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mrjohn6774.ezsync.core.settings.AppSettings
import io.github.mrjohn6774.ezsync.navigation.AppNavigation
import io.github.mrjohn6774.ezsync.ui.theme.EzSyncTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsFlow = container.settings.settings
        setContent {
            val settings by settingsFlow.collectAsStateWithLifecycle(AppSettings())
            EzSyncTheme(settings.theme) {
                NotificationPermissionPrompt()
                AppNavigation()
            }
        }
    }
}

/** Explains why before asking (spec 11). Only Android 13+ needs this runtime permission. */
@Composable
private fun NotificationPermissionPrompt() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { asked = true }
    if (!granted && !asked) {
        AlertDialog(
            onDismissRequest = { asked = true },
            title = { Text("Allow notifications?") },
            text = { Text("While syncing, ezSync shows an ongoing notification with progress and a Stop button, and alerts you if the camera disconnects.") },
            confirmButton = { TextButton(onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { asked = true }) { Text("Not now") } },
        )
    }
}
