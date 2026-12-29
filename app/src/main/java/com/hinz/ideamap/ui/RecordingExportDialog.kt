package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
internal fun RecordingExportDialog(
    hasMap: Boolean,
    hasTranscript: Boolean,
    onExport: (RecordingExportContent, RecordingExportFormat) -> Unit,
    onPng: () -> Unit,
    onDismiss: () -> Unit,
) {
    var requestedContent by rememberSaveable { mutableStateOf<String?>(null) }
    var choosingMapFormat by rememberSaveable { mutableStateOf(false) }
    var requestedFormat by rememberSaveable { mutableStateOf(MapExportChoice.OBSIDIAN.name) }

    val available = RecordingExportContent.entries.filter { it.isAvailable(hasMap, hasTranscript) }
    val content = available.find { it.name == requestedContent } ?: available.lastOrNull()
    val showMapFormats = choosingMapFormat && content == RecordingExportContent.MAP
    val format = MapExportChoice.valueOf(requestedFormat)
    val confirmLabel = when {
        showMapFormats -> when (format) {
            MapExportChoice.OBSIDIAN -> "Choose vault folder"
            MapExportChoice.PNG -> "Open map preview"
            else -> "Save file"
        }
        content == RecordingExportContent.MAP -> "Choose format"
        else -> "Choose vault folder"
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (showMapFormats) "Map format" else "Export recording") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Column(Modifier.selectableGroup()) {
                    if (showMapFormats) {
                        MapExportChoice.entries.forEach { choice ->
                            ExportRadioRow(choice.label, choice == format, enabled = true) {
                                requestedFormat = choice.name
                            }
                        }
                    } else {
                        RecordingExportContent.entries.forEach { choice ->
                            val label = when (choice) {
                                RecordingExportContent.MAP -> "Map"
                                RecordingExportContent.TRANSCRIPT -> "Reviewed transcript"
                                RecordingExportContent.BOTH -> "Map and transcript"
                            }
                            ExportRadioRow(label, choice == content, choice in available) {
                                requestedContent = choice.name
                            }
                        }
                    }
                }
                if (!showMapFormats) {
                    Text(
                        when (content) {
                            RecordingExportContent.MAP -> "Choose Obsidian or another map file format."
                            RecordingExportContent.TRANSCRIPT -> "Reviewed text with verified timestamps."
                            RecordingExportContent.BOTH -> "One Markdown note with separate map and transcript sections."
                            null -> "Save a map or reviewed transcript to export."
                        },
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = content != null,
                onClick = {
                    if (content != null) {
                        when {
                            showMapFormats -> {
                                val exportFormat = format.format
                                if (exportFormat != null) onExport(content, exportFormat) else onPng()
                            }
                            content == RecordingExportContent.MAP -> choosingMapFormat = true
                            else -> onExport(content, RecordingExportFormat.OBSIDIAN)
                        }
                    }
                },
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = {
                if (showMapFormats) choosingMapFormat = false else onDismiss()
            }) { Text(if (showMapFormats) "Back" else "Cancel") }
        },
    )
}

private fun RecordingExportContent.isAvailable(hasMap: Boolean, hasTranscript: Boolean): Boolean = when (this) {
    RecordingExportContent.MAP -> hasMap
    RecordingExportContent.TRANSCRIPT -> hasTranscript
    RecordingExportContent.BOTH -> hasMap && hasTranscript
}

private enum class MapExportChoice(val label: String, val format: RecordingExportFormat?) {
    OBSIDIAN("Obsidian · Markdown note", RecordingExportFormat.OBSIDIAN),
    JSON("JSON", RecordingExportFormat.JSON),
    MARKDOWN("Markdown", RecordingExportFormat.MARKDOWN),
    MERMAID("Mermaid", RecordingExportFormat.MERMAID),
    PNG("PNG · visible view", null),
}

@Composable
private fun ExportRadioRow(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        val color = MaterialTheme.colorScheme.onSurface
        Text(label, color = if (enabled) color else color.copy(alpha = 0.38f))
    }
}
