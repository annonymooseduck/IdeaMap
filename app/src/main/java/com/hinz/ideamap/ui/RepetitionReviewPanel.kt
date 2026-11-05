package com.hinz.ideamap.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.hinz.ideamap.cleanup.RepetitionSuggestions

@Composable
fun RepetitionReviewPanel(sessionId: String, raw: String, enabled: Boolean,
    saving: Boolean, saveError: String?, savedDraft: String?,
    onSave: (String, String) -> Unit) {
    val suggestions = remember(raw) { RepetitionSuggestions.find(raw) }
    var opened by rememberSaveable(sessionId, raw) { mutableStateOf(false) }
    // One character per decision keeps rotation state small; '-' means unanswered.
    var choices by rememberSaveable(sessionId, raw) { mutableStateOf("-".repeat(suggestions.size)) }
    var index by rememberSaveable(sessionId, raw) { mutableIntStateOf(0) }
    Text("Review repetitions", style = MaterialTheme.typography.titleMedium)
    Text("No model needed. Choose whether to remove each exact repetition. Repetition can be intentional; nothing is removed automatically.")
    if (suggestions.isEmpty()) {
        Text("No eligible adjacent repetitions found. Review the transcript, then save it unchanged to continue to redaction.")
        SelectionContainer { Text(raw) }
        Text("Saving selects this unchanged transcript and replaces any previous cleanup draft. The original recording is kept.", style = MaterialTheme.typography.bodySmall)
        Button(enabled = enabled && !saving, onClick = {
            onSave(raw, "Local repetition review: 0 suggestions; unchanged transcript selected. Raw transcript preserved.")
        }) { Text(if (saving) "Saving transcript…" else "Save unchanged transcript") }
        if (!saving && savedDraft == raw) Text("Unchanged transcript saved. Continue with Prepare private preview below.", color = MaterialTheme.colorScheme.primary)
        saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    } else if (!opened) {
        OutlinedButton(enabled = enabled, onClick = { opened = true }) { Text("Review ${suggestions.size} suggestions") }
    } else {
        Text("${choices.count { it != '-' }}/${suggestions.size} reviewed · review each choice, then save the draft")
        if (index < suggestions.size) {
            val s = suggestions[index]
            val from = (s.start - 70).coerceAtLeast(0)
            val to = (s.end + 70).coerceAtMost(raw.length)
            Text("Suggestion ${index + 1} · crossed-out text is the proposed removal")
            SelectionContainer {
                Text(buildAnnotatedString {
                    if (from > 0) append("…")
                    append(raw.substring(from, s.removeStart))
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, background = MaterialTheme.colorScheme.errorContainer)) {
                        append(raw.substring(s.removeStart, s.end))
                    }
                    append(raw.substring(s.end, to))
                    if (to < raw.length) append("…")
                })
            }
            Text("After removal: ${raw.substring(from, s.removeStart)}${raw.substring(s.end, to)}")
            if (choices[index] != '-') Text(if (choices[index] == 'R') "Current choice: remove" else "Current choice: keep")
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(enabled = enabled, onClick = { choices = choices.replaceRange(index, index + 1, "R"); index++ }) { Text("Remove repetition") }
                OutlinedButton(enabled = enabled, onClick = { choices = choices.replaceRange(index, index + 1, "K"); index++ }) { Text("Keep original") }
            }
        } else {
            val removed = choices.indices.filter { choices[it] == 'R' }.toSet()
            val draft = RepetitionSuggestions.apply(raw, suggestions, removed)
            Text("Draft preview · ${removed.size} removals")
            SelectionContainer { Text(draft) }
            Text("Saving replaces the existing cleanup draft. The raw transcript is always kept.")
            Button(enabled = enabled && '-' !in choices, onClick = {
                onSave(draft, "Local repetition review: ${suggestions.size} suggestions reviewed; ${removed.size} removed; ${suggestions.size - removed.size} kept. Raw transcript preserved.")
            }) { Text(if (saving) "Saving reviewed draft…" else "Save reviewed draft") }
            if (!saving && savedDraft == draft) Text("Reviewed draft saved.", color = MaterialTheme.colorScheme.primary)
            saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        Row {
            TextButton(enabled = index > 0, onClick = { index-- }) { Text("Previous") }
            TextButton(onClick = { opened = false }) { Text("Close review") }
        }
        Text("Choices survive rotation. Leaving this recording may discard unsaved choices.", style = MaterialTheme.typography.bodySmall)
    }
    HorizontalDivider(Modifier.padding(vertical = 8.dp))
}
