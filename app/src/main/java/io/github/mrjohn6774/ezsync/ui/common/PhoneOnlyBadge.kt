package io.github.mrjohn6774.ezsync.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mrjohn6774.ezsync.ui.theme.StatusColors

/**
 * Marks a photo that was imported and then deleted in the camera: only the phone has it. Not a
 * tick, because it is no longer in sync with the camera.
 */
@Composable
fun PhoneOnlyBadge(modifier: Modifier = Modifier, size: Dp = 20.dp, description: String? = "On phone only, deleted from camera") {
    Icon(
        Icons.Default.PhoneAndroid, description,
        modifier.size(size).background(Color.White, CircleShape).padding(size / 10),
        tint = StatusColors.phoneOnly,
    )
}
