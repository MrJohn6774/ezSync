package io.github.mrjohn6774.ezsync.navigation

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import io.github.mrjohn6774.ezsync.container
import io.github.mrjohn6774.ezsync.ui.camera.CameraScreen
import io.github.mrjohn6774.ezsync.ui.camera.CameraViewModel
import io.github.mrjohn6774.ezsync.ui.gallery.GalleryScreen
import io.github.mrjohn6774.ezsync.ui.gallery.GalleryViewModel
import io.github.mrjohn6774.ezsync.ui.live.LiveScreen
import io.github.mrjohn6774.ezsync.ui.live.LiveViewModel
import io.github.mrjohn6774.ezsync.ui.settings.DiagnosticsScreen
import io.github.mrjohn6774.ezsync.ui.settings.ProfileEditorScreen
import io.github.mrjohn6774.ezsync.ui.settings.SettingsScreen
import io.github.mrjohn6774.ezsync.ui.settings.SettingsViewModel
import io.github.mrjohn6774.ezsync.ui.transfers.TransfersScreen
import io.github.mrjohn6774.ezsync.ui.transfers.TransfersViewModel

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    CAMERA("camera", "Camera", Icons.Default.CameraAlt),
    LIVE("live", "Live", Icons.Default.Visibility),
    GALLERY("gallery", "Gallery", Icons.Default.PhotoLibrary),
    TRANSFERS("transfers", "Transfers", Icons.Default.SwapVert),
    SETTINGS("settings", "Settings", Icons.Default.Settings),
}

@Composable
fun AppNavigation() {
    val nav = rememberNavController()
    val c = LocalContext.current.container
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val pending by remember { c.db.tasks().observePendingCount() }.collectAsStateWithLifecycle(0)
    val settingsVm: SettingsViewModel = viewModel { SettingsViewModel(c) }
    // Photo the Camera page asked the Gallery to open; cleared once shown or when the user switches tabs.
    var galleryOpen by rememberSaveable { mutableStateOf<String?>(null) }

    fun go(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }

    Scaffold(
        bottomBar = {
            if (Tab.entries.any { it.route == route }) {
                NavigationBar {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(
                            selected = route == t.route,
                            onClick = { galleryOpen = null; go(t.route) },
                            label = { Text(t.label) },
                            icon = {
                                if (t == Tab.TRANSFERS && pending > 0) {
                                    BadgedBox(badge = { Badge { Text("$pending") } }) { Icon(t.icon, t.label) }
                                } else {
                                    Icon(t.icon, t.label)
                                }
                            },
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(nav, startDestination = Tab.CAMERA.route, modifier = Modifier.padding(padding)) {
            composable(Tab.CAMERA.route) {
                CameraScreen(
                    viewModel { CameraViewModel(c) },
                    onOpenSettings = { nav.navigate("diagnostics") },
                    onOpenInGallery = { id -> galleryOpen = id; go(Tab.GALLERY.route) },
                )
            }
            composable(Tab.LIVE.route) { LiveScreen(viewModel { LiveViewModel(c) }) }
            composable(Tab.GALLERY.route) {
                GalleryScreen(
                    viewModel { GalleryViewModel(c) },
                    openRequest = galleryOpen,
                    onOpenRequestHandled = { galleryOpen = null },
                    onReturn = { go(Tab.CAMERA.route) },
                )
            }
            composable(Tab.TRANSFERS.route) { TransfersScreen(viewModel { TransfersViewModel(c) }) }
            composable(Tab.SETTINGS.route) {
                SettingsScreen(settingsVm, onEditProfile = { id -> nav.navigate("profile/${id ?: "new"}") }, onDiagnostics = { nav.navigate("diagnostics") })
            }
            composable("profile/{id}") { entry ->
                val id = entry.arguments?.getString("id")?.takeUnless { it == "new" }
                ProfileEditorScreen(settingsVm, id, onDone = { nav.popBackStack() })
            }
            composable("diagnostics") { DiagnosticsScreen(settingsVm, onBack = { nav.popBackStack() }) }
        }
    }
}
