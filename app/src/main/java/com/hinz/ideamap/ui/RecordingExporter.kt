package com.hinz.ideamap.ui

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.render.RecordingExportUnavailable
import com.hinz.ideamap.render.prepareRecordingExport
import com.hinz.ideamap.render.saveObsidianNote
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class RecordingExportContent { MAP, TRANSCRIPT, BOTH }

internal enum class RecordingExportFormat(internal val mime: String, internal val suffix: String) {
    OBSIDIAN("text/markdown", "md"),
    JSON("application/json", "json"),
    MARKDOWN("text/markdown", "md"),
    MERMAID("application/octet-stream", "mmd"),
}

private val recordingExportSnapshot = Regex("recording-export-[a-f0-9-]{36}\\.tmp")
private const val RECORDING_EXPORT_EXPIRY_MS = 86_400_000L

// A confirmed write stays tied to the app when the recording screen rotates or closes.
private val recordingExportWrites = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
private var writingRecordingExport = false

@Composable
internal fun rememberRecordingExporter(app: IdeaMapApp): (String, RecordingExportContent, RecordingExportFormat) -> Unit {
    val preparationScope = rememberCoroutineScope()
    var preparing by remember { mutableStateOf(false) }
    var pendingFile by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingName by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingObsidian by rememberSaveable { mutableStateOf(false) }

    fun message(text: String) = Toast.makeText(app, text, Toast.LENGTH_LONG).show()

    val destination = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val file = pendingFile?.takeIf(recordingExportSnapshot::matches)?.let { File(app.cacheDir, it) }
            ?: return@rememberLauncherForActivityResult
        val name = pendingName
        val obsidian = pendingObsidian
        pendingFile = null
        pendingName = null
        pendingObsidian = false
        val uri = result.data?.data?.takeIf { result.resultCode == Activity.RESULT_OK }
        writingRecordingExport = true
        recordingExportWrites.launch {
            try {
                if (uri != null && name != null) {
                    val savedName = withContext(Dispatchers.IO) {
                        val resolver = app.contentResolver
                        if (obsidian) {
                            saveObsidianNote(resolver, uri, name, file)
                        } else {
                            file.inputStream().use { input ->
                                checkNotNull(resolver.openOutputStream(uri, "wt")).use { output -> input.copyTo(output) }
                            }
                            null
                        }
                    }
                    message(if (savedName != null) "Saved $savedName to the selected folder" else "Export saved")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message(
                    if (obsidian) "Could not save the Obsidian note. Try again or choose another folder."
                    else "Could not save the export. Try again or choose another location."
                )
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { file.delete() }
                writingRecordingExport = false
            }
        }
    }

    return export@{ sessionId, content, format ->
        if (preparing || pendingFile != null || writingRecordingExport) {
            message("Finish the current export first.")
            return@export
        }
        preparing = true
        preparationScope.launch {
            val file = File(app.cacheDir, "recording-export-${UUID.randomUUID()}.tmp")
            var launched = false
            try {
                val name = withContext(Dispatchers.IO) {
                    val cutoff = System.currentTimeMillis() - RECORDING_EXPORT_EXPIRY_MS
                    app.cacheDir.listFiles()?.forEach { stale ->
                        if (recordingExportSnapshot.matches(stale.name) && stale.lastModified() < cutoff) stale.delete()
                    }
                    val document = prepareRecordingExport(app, sessionId, content, format)
                    file.writeText(document.text)
                    document.name
                }
                val obsidian = format == RecordingExportFormat.OBSIDIAN
                pendingFile = file.name
                pendingName = name
                pendingObsidian = obsidian
                destination.launch(
                    if (obsidian) Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                    else Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(format.mime).putExtra(Intent.EXTRA_TITLE, name)
                )
                launched = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: RecordingExportUnavailable) {
                message(e.message ?: "Could not prepare the export.")
            } catch (_: Exception) {
                message("Could not prepare the export. Try again.")
            } finally {
                if (!launched) {
                    pendingFile = null
                    pendingName = null
                    pendingObsidian = false
                    withContext(NonCancellable + Dispatchers.IO) { file.delete() }
                }
                preparing = false
            }
        }
    }
}
