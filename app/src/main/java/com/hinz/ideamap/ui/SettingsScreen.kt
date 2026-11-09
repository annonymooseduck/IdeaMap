package com.hinz.ideamap.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.queue.MapQueue

@Composable
fun SettingsScreen(app: IdeaMapApp, onBack: () -> Unit, onModels: () -> Unit, onGoogle: () -> Unit, canConfigure: Boolean) {
    BackHandler { onBack() }
    val queue = remember(app) { MapQueue(app) }
    var dailyLimit by rememberSaveable { mutableStateOf(queue.limit().toString()) }
    var message by rememberSaveable { mutableStateOf<String?>(null) }
    Scaffold { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item {
                TextButton(onClick = onBack) { Text("← Back") }
                Text("Settings", style = MaterialTheme.typography.headlineLarge)
            }
            item {
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("On-device models", style = MaterialTheme.typography.titleMedium)
                    Text("Download and choose the models used for transcription and private name checks.")
                    OutlinedButton(onClick = onModels) { Text("Manage local models") }
                } }
            }
            item {
                Card(Modifier.fillMaxWidth()) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Google Gemini", style = MaterialTheme.typography.titleMedium)
                    Text(if(app.geminiSettings.hasKey()) "API key saved · ${app.geminiSettings.model()}" else "Set up your API key to create maps from approved previews.")
                    OutlinedButton(onClick = onGoogle, enabled = canConfigure) { Text("API settings & test lab") }
                } }
            }
            item {
                Text("Sending limits", style = MaterialTheme.typography.titleLarge)
                Text("${queue.used()} of ${queue.limit()} attempts used today on this phone, including retries.")
                OutlinedTextField(value = dailyLimit, onValueChange = { dailyLimit = it.filter(Char::isDigit).take(3); message = null },
                    label = { Text("Daily attempt limit (1–500)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(onClick = {
                    val value = dailyLimit.toIntOrNull()
                    if(value != null && value in 1..500) { queue.prefs.edit().putInt("limit", value).apply(); message = "Daily limit saved." }
                    else message = "Enter a number from 1 to 500."
                }) { Text("Save daily limit") }
                message?.let { Text(it) }
            }
            item {
                Text("Privacy", style = MaterialTheme.typography.titleLarge)
                Text("Recordings and transcripts stay on this phone. Only an explicitly approved preview is queued for Google. Local models require a download before offline use.")
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}
