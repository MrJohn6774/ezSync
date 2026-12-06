package io.github.mrjohn6774.ezsync.ui.common

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** Shows [text] above [content] on long-press (and on hover with a mouse). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTooltip(text: String, content: @Composable () -> Unit) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(text) } },
        state = rememberTooltipState(),
        content = content,
    )
}

/**
 * An [IconButton] that explains itself on long-press. Use for every icon-only button, so a new
 * user can find out what it does without trying it. [tooltip] is usually the icon's description.
 */
@Composable
fun TooltipIconButton(
    tooltip: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    WithTooltip(tooltip) { IconButton(onClick = onClick, modifier = modifier, enabled = enabled, content = content) }
}
