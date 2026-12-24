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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.hinz.ideamap.models.ModelCatalog
import com.hinz.ideamap.redaction.GgufPrivacy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class GgufPrivacySelection(
    val verifying: Boolean,
    val error: String?,
    val choose: () -> Unit,
)

@Composable
internal fun rememberGgufPrivacySelector(
    prefs: SharedPreferences,
    busy: Boolean,
    onSelected: () -> Unit,
): GgufPrivacySelection {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val currentBusy by rememberUpdatedState(busy)
    val selectedChanged by rememberUpdatedState(onSelected)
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
                val resolver = context.contentResolver
                val previous = prefs.getString(GgufPrivacy.URI_KEY, null)
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                prefs.edit()
                    .putString(GgufPrivacy.URI_KEY, uri.toString())
                    .putString(ModelCatalog.privacyPreference, ModelCatalog.ggufPrivacy.id)
                    .apply()
                if (previous != null && previous != uri.toString()) {
                    runCatching {
                        resolver.releasePersistableUriPermission(Uri.parse(previous), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                }
                selectedChanged()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                error = "Could not verify or keep access to this file. Select Qwen3-4B-Q4_K_M.gguf in Downloads/Models."
            } finally {
                verifying = false
            }
        }
    }
    return GgufPrivacySelection(verifying, error) {
        error = null
        try {
            launcher.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            error = "Could not open the Android file picker."
        }
    }
}

@Composable
internal fun GgufPrivacySelector(selector: GgufPrivacySelection, selected: Boolean, enabled: Boolean) {
    Column {
        OutlinedButton(onClick = selector.choose, enabled = enabled) {
            Text(if (selected) "GGUF selected for privacy scans" else "Use GGUF for privacy scans")
        }
        if (selector.verifying) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text("Verifying the model file…")
        } else {
            Text("Experimental Qwen3 4B via OpenCL. Select the GGUF file in Downloads/Models and review every name scan before sending.")
        }
        selector.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}
