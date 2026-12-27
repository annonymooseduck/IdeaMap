package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.hinz.ideamap.redaction.NameSuggestions
import com.hinz.ideamap.redaction.PreviewApproval
import com.hinz.ideamap.redaction.RedactionDraft
import com.hinz.ideamap.redaction.RedactionRules

@Composable
internal fun PrivacyReview(
    draft: RedactionDraft,
    model: String,
    enabled: Boolean,
    onHide: (String) -> Unit,
    onRemove: (String) -> Unit,
    onConfirm: (PreviewApproval) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
) {
    val snapshot = remember(draft.sessionId, draft.revision, draft.preview, model) {
        PreviewApproval(draft.sessionId, draft.revision, draft.preview, model)
    }
    val editable = enabled && draft.state == "PREVIEW" && draft.attemptedAt == null
    var reviewed by remember(snapshot, editable) { mutableStateOf(false) }
    var confirming by remember(snapshot, editable) { mutableStateOf(false) }
    var phrase by rememberSaveable(draft.sessionId, draft.revision) { mutableStateOf("") }
    var showManualEdit by rememberSaveable(draft.sessionId, draft.revision) { mutableStateOf(false) }
    val manualEdit = remember { BringIntoViewRequester() }
    var keptNames by remember(draft.sessionId, draft.revision) { mutableStateOf(emptySet<String>()) }
    val mapping = remember(draft.mappingJson) { RedactionRules.mapping(draft.mappingJson) }
    val suggestions = remember(draft.preview, mapping) { NameSuggestions.find(draft.preview, mapping) }
    val visibleSuggestions = suggestions.filterNot(keptNames::contains)
    val canReview = editable && phrase.isBlank()
    val canConfirm = canReview && reviewed
    val uri = LocalUriHandler.current
    val windowHeight = LocalWindowInfo.current.containerSize.height
    val previewHeight = with(LocalDensity.current) { windowHeight.toDp() * 0.30f }
        .coerceIn(96.dp, 300.dp)

    fun resetApproval() {
        reviewed = false
        confirming = false
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        ReviewSection("What will be sent") {
            Text("Exact note text to send to Google", style = MaterialTheme.typography.labelLarge)
            Text(
                "The request includes this note, fixed map instructions and a JSON schema. Audio and the replacement key stay on this phone.",
                style = MaterialTheme.typography.bodySmall,
            )
            Column(
                Modifier.fillMaxWidth().heightIn(max = previewHeight).verticalScroll(rememberScrollState()),
            ) {
                ExactPreviewText(draft.preview)
            }
            TextButton(enabled = editable, onClick = { showManualEdit = !showManualEdit }) {
                Text(if (showManualEdit) "Close manual redaction" else "Hide more text")
            }
            if (showManualEdit) {
                OutlinedTextField(
                    value = phrase,
                    onValueChange = {
                        phrase = it.take(500)
                        resetApproval()
                    },
                    label = { Text("Additional name or phrase to hide") },
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth().bringIntoViewRequester(manualEdit),
                )
                OutlinedButton(enabled = editable && phrase.isNotBlank(), onClick = {
                    resetApproval()
                    onHide(phrase)
                }) {
                    Text("Hide every occurrence")
                }
                LaunchedEffect(Unit) { manualEdit.bringIntoView() }
            }
            HorizontalDivider()
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

            Row(
                modifier = Modifier.fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .toggleable(
                        value = reviewed,
                        enabled = canReview,
                        role = Role.Checkbox,
                        onValueChange = { reviewed = it },
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Checkbox(checked = reviewed, onCheckedChange = null, enabled = canReview)
                Text("I reviewed the entire preview, including names and indirect identifiers, and approve this text for Google.")
            }
            if (phrase.isNotBlank()) {
                Text("Hide the entered phrase or clear the field before approving.", style = MaterialTheme.typography.bodySmall)
            }
            Button(
                enabled = canConfirm,
                onClick = { confirming = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Approve and queue")
            }
        }

        ReviewSection("Privacy edits") {
            if (visibleSuggestions.isNotEmpty()) {
                Text("Check these names elsewhere in the preview.", style = MaterialTheme.typography.bodyMedium)
                for (name in visibleSuggestions) {
                    Text(name, style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = editable,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                resetApproval()
                                onHide(name)
                            },
                        ) {
                            Text("Hide $name")
                        }
                        TextButton(
                            enabled = editable,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                resetApproval()
                                keptNames = keptNames + name
                            },
                        ) {
                            Text("Keep visible")
                        }
                    }
                }
                HorizontalDivider()
            }

            ReplacementKey(
                draft,
                enabled = editable,
                onRemove = {
                    resetApproval()
                    onRemove(it)
                },
            )
        }

        TextButton(onClick = { uri.openUri("https://ai.google.dev/gemini-api/terms") }) {
            Text("Google API data terms")
        }
    }

    if (confirming && canConfirm) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Queue this preview for Google?") },
            text = {
                Column(
                    Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Google Gemini · ${snapshot.model}")
                    Text("The approved note queues until online. Temporary failures can use up to 3 attempts. Your API project's billing and quota apply.")
                    Text("The request includes the text below, fixed map instructions and a JSON schema. Audio and the replacement key stay on this phone.")
                    ExactPreviewText(snapshot.text)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    resetApproval()
                    onConfirm(snapshot)
                }) {
                    Text("Queue approved note")
                }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun OutgoingPreview(text: String, title: String) {
    ReviewSection(title) {
        ExactPreviewText(text)
    }
}

@Composable
internal fun ReplacementKey(draft: RedactionDraft, enabled: Boolean = false, onRemove: ((String) -> Unit)? = null) {
    val mapping = remember(draft.mappingJson) { RedactionRules.mapping(draft.mappingJson) }
    var expanded by remember(draft.sessionId, draft.revision) { mutableStateOf(false) }
    TextButton(onClick = { expanded = !expanded }) {
        Text(if (expanded) "Hide local replacement key" else "Inspect replacement key · stays on phone")
    }
    if (expanded) {
        if (mapping.isEmpty()) Text("This preview has no replacements.")
        for ((key, value) in mapping) {
            SelectionContainer { Text("$key = $value", style = MaterialTheme.typography.bodyMedium) }
            if (onRemove != null && key.startsWith("[PRIVATE_")) {
                TextButton(enabled = enabled, onClick = { onRemove(key) }) {
                    Text("Remove hiding for this phrase")
                }
            }
        }
    }
}

@Composable
private fun ExactPreviewText(text: String) {
    val highlight = MaterialTheme.colorScheme.secondaryContainer
    val highlightedText = remember(text, highlight) {
        buildAnnotatedString {
            var cursor = 0
            for (match in RedactionRules.token.findAll(text)) {
                append(text.substring(cursor, match.range.first))
                withStyle(SpanStyle(background = highlight)) { append(match.value) }
                cursor = match.range.last + 1
            }
            append(text.substring(cursor))
        }
    }
    SelectionContainer {
        Text(highlightedText, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ReviewSection(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
