package com.hinz.ideamap.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.hinz.ideamap.R

@Composable
internal fun RecordingDestinations(
    librarySelected: Boolean,
    enabled: Boolean,
    onOtherDestination: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth()) {
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RecordingDestination(
                    label = "Home",
                    icon = R.drawable.ic_home,
                    selected = !librarySelected,
                    enabled = enabled,
                    onOtherDestination = onOtherDestination,
                    modifier = Modifier.weight(1f),
                )
                RecordingDestination(
                    label = "Library",
                    icon = R.drawable.ic_library,
                    selected = librarySelected,
                    enabled = enabled,
                    onOtherDestination = onOtherDestination,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun RecordingDestination(
    label: String,
    @DrawableRes icon: Int,
    selected: Boolean,
    enabled: Boolean,
    onOtherDestination: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val foreground = if (selected) colors.primary else colors.onSurfaceVariant
    val tint = if (enabled || selected) foreground else foreground.copy(alpha = 0.38f)
    Row(
        modifier = modifier
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) colors.surfaceContainerHigh else Color.Transparent)
            .selectable(
                selected = selected,
                enabled = enabled || selected,
                role = Role.Tab,
                onClick = { if (!selected) onOtherDestination() },
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
        Text(label, color = tint, style = MaterialTheme.typography.labelLarge)
    }
}
