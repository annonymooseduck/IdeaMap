package com.hinz.ideamap.ui

import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hinz.ideamap.redaction.GgufPrivacy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class GgufModelSelection(
    val verifying: Boolean,
    val error: String?,
    val choose: () -> Unit,
    val unlink: (() -> Unit)?,
)

@Composable
internal fun rememberGgufModelSelector(
    prefs: SharedPreferences,
    busy: Boolean,
    onChanged: () -> Unit,
): GgufModelSelection {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val currentBusy by rememberUpdatedState(busy)
    val sourceChanged by rememberUpdatedState(onChanged)
    var linkedUri by remember(prefs) { mutableStateOf(prefs.getString(GgufPrivacy.URI_KEY, null)) }
    val resolver = context.contentResolver
    var verifying by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        if (currentBusy || verifying) {
            error = "Wait for the current model task to finish and select the file again."
            return@rememberLauncherForActivityResult
        }
        verifying = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) { GgufPrivacy.verify(context, uri) }
                val previous = linkedUri
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                prefs.edit().putString(GgufPrivacy.URI_KEY, uri.toString()).apply()
                linkedUri = uri.toString()
                if (previous != null && previous != uri.toString()) {
                    runCatching {
                        resolver.releasePersistableUriPermission(Uri.parse(previous), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                sourceChanged()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                error = "Could not verify or keep access to this file. Select Qwen3-4B-Q4_K_M.gguf in Downloads/Models."
            } finally {
                verifying = false
            }
        }
    }
    val unlink: (() -> Unit)? = linkedUri?.let { stored ->
        {
            prefs.edit().remove(GgufPrivacy.URI_KEY).apply()
            linkedUri = null
            error = null
            runCatching { resolver.releasePersistableUriPermission(Uri.parse(stored), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            sourceChanged()
        }
    }
    return GgufModelSelection(
        verifying = verifying,
        error = error,
        choose = {
            error = null
            try {
                launcher.launch(arrayOf("*/*"))
            } catch (_: Exception) {
                error = "Could not open the Android file picker."
            }
        },
        unlink = unlink,
    )
}

@Composable
internal fun GgufModelSelector(selector: GgufModelSelection, enabled: Boolean) {
    Column {
        OutlinedButton(onClick = selector.choose, enabled = enabled) {
            Text(if (selector.unlink == null) "Use existing GGUF file" else "Change linked GGUF file")
        }
        if (selector.verifying) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Verifying the model file…")
        } else {
            Text("You can link Qwen3-4B-Q4_K_M.gguf from Downloads/Models without copying it.")
        }
        selector.unlink?.let { unlink ->
            TextButton(onClick = unlink, enabled = enabled) { Text("Unlink GGUF file") }
        }
        selector.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
