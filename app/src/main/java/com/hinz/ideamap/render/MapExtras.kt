package com.hinz.ideamap.render

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.gemini.SourceQuote
import com.hinz.ideamap.merge.MergeEvidence
import com.hinz.ideamap.merge.MergeMapActivity
import com.hinz.ideamap.merge.MergeTarget
import com.hinz.ideamap.merge.displayName
import com.hinz.ideamap.merge.objects
import com.hinz.ideamap.stt.AudioLinks
import com.hinz.ideamap.stt.TimedSection
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.stt.AudioRange
import com.hinz.ideamap.stt.TranscriptionBus
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class MapSource(val recordingId: String, val quote: String, val startMs: Long?)

/** Local UI actions; neither the bridge nor exports can send notes to a server. */
private data class SourcePlayback(
    val recordingId: String?,
    val name: String,
    val path: String?,
    val range: AudioRange?,
    val quote: String,
) {
    fun source() = recordingId?.let { MapSource(it, quote, range?.startMs) }
}

internal class MapExtras(
    private val host: ComponentActivity,
    private val web: () -> WebView?,
    private val onDataChanged: () -> Unit,
    private val onSource: ((MapSource) -> Unit)?,
    private val onSelection: ((MapSource?) -> Unit)?,
    private val onSourceMessage: (String?) -> Unit,
    private val registrationId: String?,
    restoredState: Bundle?,
) {
    var json: String? = null
    var transcript: String? = null
    var key = ""
    var audioPath: String? = null
    var ranges: Map<String, AudioRange> = emptyMap()
    private var mergeTarget: MergeTarget? = null
    private var sources: Map<String, List<SourcePlayback>> = emptyMap()
    private var resolutionSources: Map<Int, SourcePlayback> = emptyMap()
    internal var mergedQuoteNodes: Set<String> = emptySet()
        private set
    internal var groundedMergeQuestions: Set<Int> = emptySet()
        private set
    internal val resolvedMergeQuestions get() = mergeTarget?.map?.resolutions?.keys.orEmpty()
    internal val playableNodes get() = sources.filterValues { clips -> clips.any { it.range != null } }.keys + ranges.keys
    private val prefs get() = host.getSharedPreferences("map-views", 0)
    private data class PendingExport(val cacheName: String, val obsidianName: String?)

    private var pending = restoredState?.let { state ->
        state.getString("mapExport")?.takeIf { safeFile(it)?.isFile == true }
            ?.let { PendingExport(it, state.getString("mapExportObsidianName")) }
    }
    private var savingExport = false
    private var closed = false
    private val sourcePlayer = (host as? MindMapActivity)?.takeIf { onSource == null }
        ?.let { MapSourcePlayer(it, ::playbackAvailable) }
    internal val sourcePlayerView get() = sourcePlayer?.view
    private fun message(s: String) = Toast.makeText(host, s, Toast.LENGTH_LONG).show()

    private fun registerAction(name: String, callback: (ActivityResult) -> Unit) =
        if (registrationId != null) host.activityResultRegistry.register(
            "$registrationId:$name",
            ActivityResultContracts.StartActivityForResult(),
            callback,
        ) else host.registerForActivityResult(ActivityResultContracts.StartActivityForResult(), callback)

    private val merge = registerAction("merge") { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            host.window.decorView.post { if (!closed) onDataChanged() }
        }
    }
    private val destination = registerAction("export") { result ->
        finishExport(result, toObsidian = false)
    }
    private val obsidianFolder = registerAction("exportObsidian") { result ->
        finishExport(result, toObsidian = true)
    }

    private fun finishExport(result: ActivityResult, toObsidian: Boolean) {
        val export = pending ?: return
        if ((export.obsidianName != null) != toObsidian) return
        pending = null
        val file = safeFile(export.cacheName) ?: return
        val uri = result.data?.data
        if (closed || result.resultCode != android.app.Activity.RESULT_OK || uri == null) {
            file.delete()
            return
        }
        savingExport = true
        host.lifecycleScope.launch {
            try {
                val savedName = withContext(Dispatchers.IO) {
                    val resolver = host.contentResolver
                    if (export.obsidianName != null) {
                        saveObsidianNote(resolver, uri, export.obsidianName, file)
                    } else {
                        checkNotNull(resolver.openOutputStream(uri, "wt")).use { out -> file.inputStream().use { it.copyTo(out) } }
                        null
                    }
                }
                message(if (savedName == null) "Export saved" else "Saved $savedName to the selected folder")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message(
                    if (toObsidian) "Could not save the Obsidian note. Try again or choose another folder."
                    else "Could not save the export. Try again or choose another location."
                )
            } finally {
                file.delete()
                savingExport = false
            }
        }
    }
    private fun safeFile(name: String): File? = name.takeIf { it.matches(Regex("map-export-[a-f0-9-]+\\.tmp")) }?.let { File(host.cacheDir, it) }
    fun pruneOldExports() {
        host.cacheDir.listFiles()?.filter { it.name.startsWith("map-export-") && it.name != pending?.cacheName && it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
    }
    fun save(state: Bundle) {
        state.putString("mapExport", pending?.cacheName)
        state.putString("mapExportObsidianName", pending?.obsidianName)
    }

    fun close() {
        closed = true
        if (registrationId != null) {
            merge.unregister()
            destination.unregister()
            obsidianFolder.unregister()
        }
        if (!host.isChangingConfigurations && (registrationId != null || host.isFinishing)) {
            pending?.let { safeFile(it.cacheName)?.delete() }
        }
    }

    fun clearMap() {
        json = null
        transcript = null
        mergeTarget = null
        sources = emptyMap()
        resolutionSources = emptyMap()
        mergedQuoteNodes = emptySet()
        groundedMergeQuestions = emptySet()
    }
    internal suspend fun loadSources(app: IdeaMapApp, target: MergeTarget, nodes: List<JSONObject>) {
        data class AudioIndex(val session: com.hinz.ideamap.data.Session, val sections: List<TimedSection>, val fine: List<TimedSection>, val refined: Boolean)
        val indices = (listOf(target.id) + target.sourceIds).distinct().associateWith { id ->
            app.repository.get(id)?.let { session ->
                val file = File(session.audioPath)
                val fine = AudioLinks.read(file, session.sampleRate, fine = true)
                AudioIndex(session, AudioLinks.read(file, session.sampleRate), fine, AudioLinks.complete(file, fine))
            }
        }
        fun clip(evidence: MergeEvidence): SourcePlayback {
            val index = indices[evidence.recordingId]
            val range = index?.let {
                if (it.refined) AudioLinks.excerpt(evidence.quote, it.sections, it.fine, it.session.sampleRate)
                else AudioLinks.match(evidence.quote, it.sections, it.session.sampleRate)
            }
            return SourcePlayback(index?.session?.id, index?.session?.displayName() ?: "Deleted recording",
                index?.session?.audioPath, range, evidence.quote)
        }
        val base = JSONObject(target.baseJson)
        val baseNodes = base.getJSONArray("nodes").objects().map { it.getString("id") }.toSet()
        val baseCount = base.getJSONArray("gaps").length()
        mergedQuoteNodes = nodes.map { it.getString("id") }.filterNot { it in baseNodes }.toSet()
        groundedMergeQuestions = (baseCount until JSONObject(target.map.json).getJSONArray("gaps").length()).toSet()
        sources = nodes.associate { node ->
            val id = node.getString("id")
            val quote = node.getString("source_quote")
            val original = if (id in baseNodes && SourceQuote.matches(target.baseTranscript, quote)) listOf(MergeEvidence(target.id, quote)) else emptyList()
            id to (original + target.map.evidence[id].orEmpty()).distinct().map { clip(it) }
        }
        resolutionSources = target.map.resolutions.mapValues { (_, evidence) -> clip(evidence) }
        mergeTarget = target
    }

    fun menu(viewActions: List<Pair<String, () -> Unit>> = emptyList()) {
        if (json == null) return
        val target = mergeTarget
        val actions = buildList<Pair<String, () -> Unit>> {
            addAll(viewActions)
            add("Export map" to { exportMenu() })
            add("Open questions" to { questions() })
            if (target != null) {
                add("Add recording" to {
                    merge.launch(Intent(host, MergeMapActivity::class.java).putExtra(MergeMapActivity.TARGET, target.id))
                })
                if (target.latest != null) add("Undo latest merge" to { confirmUndo(target) })
            }
        }
        AlertDialog.Builder(host).setTitle("Map tools").setItems(actions.map { it.first }.toTypedArray()) { _, which ->
            actions[which].second()
        }.setNegativeButton("Close", null).show()
    }

    private fun confirmUndo(target: MergeTarget) {
        AlertDialog.Builder(host).setTitle("Undo latest merge?")
            .setMessage("Restore the previous map, including its sources and open questions. Your recordings will be kept.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Undo merge") { _, _ ->
                host.lifecycleScope.launch {
                    try {
                        (host.application as IdeaMapApp).merges.undo(target)
                        onDataChanged()
                    } catch (e: CancellationException) { throw e }
                    catch (_: Exception) { message("Could not undo this merge. Reopen the map and try again.") }
                }
            }.show()
    }

    private fun answerId(index: Int, gap: JSONObject): String =
        mapQuestionId(index, gap, isMerged = index in groundedMergeQuestions)

    private fun answers(): Map<Int, Pair<String, Boolean>> {
        val gaps = JSONObject(checkNotNull(json)).getJSONArray("gaps").objects()
        val resolutions = mergeTarget?.map?.resolutions.orEmpty()
        return gaps.mapIndexed { index, gap ->
            val id = answerId(index, gap)
            val saved = prefs.getString("$key:answer:$id", "").orEmpty()
            val resolution = resolutions[index]
            index to (saved.ifBlank { resolution?.quote.orEmpty() } to (index in resolutions || prefs.getBoolean("$key:resolved:$id", false)))
        }.toMap()
    }
    private fun exportMenu() {
        AlertDialog.Builder(host).setTitle("Export map").setMessage("Exports include restored names. Audio and the private replacement key are excluded. Markdown includes your local question answers. For Obsidian, choose a folder inside your vault. PNG captures only the visible map view. Use Fit first if needed.")
            .setPositiveButton("Choose format") { _, _ ->
                AlertDialog.Builder(host).setTitle("Export format").setItems(arrayOf("JSON", "Markdown", "Mermaid", "PNG · visible view", "Obsidian · Markdown note")) { _, which -> export(which) }.setNegativeButton("Cancel", null).show()
            }.setNegativeButton("Cancel", null).show()
    }
    internal fun export(which: Int) {
        if (closed) return
        if (pending != null || savingExport) { message("Finish the current export first."); return }
        val source = json ?: return
        val name = "map-export-${UUID.randomUUID()}.tmp"
        val file = checkNotNull(safeFile(name))
        try {
            val ext: String; val mime: String
            when (which) {
                0 -> { file.writeText(source); ext = "json"; mime = "application/json" }
                1, 4 -> { file.writeText(MapExports.markdown(source, answers(), transcript, groundedMergeQuestions)); ext = "md"; mime = "text/markdown" }
                2 -> { file.writeText(MapExports.mermaid(source)); ext = "mmd"; mime = "application/octet-stream" }
                3 -> {
                    val view = checkNotNull(web()) { "Reload the map before exporting an image." }
                    check(view.width > 0 && view.height > 0)
                    val scale = minOf(1.0, 2048.0 / maxOf(view.width, view.height))
                    val bitmap = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1), (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    try {
                        val canvas = Canvas(bitmap); canvas.scale(scale.toFloat(), scale.toFloat()); view.draw(canvas)
                        file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                    } finally { bitmap.recycle() }
                    ext = "png"; mime = "image/png"
                }
                else -> return
            }
            val obsidianName = if (which == 4) obsidianNoteName(JSONObject(source).getString("title")) else null
            pending = PendingExport(name, obsidianName)
            if (obsidianName != null) {
                obsidianFolder.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE))
            } else {
                destination.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, "IdeaMap.$ext"))
            }
        } catch (_: Exception) { pending = null; file.delete(); message("Could not prepare export. Reload the map and try again.") }
    }
    fun questions() {
        val map = JSONObject(json ?: return); val gaps = map.getJSONArray("gaps"); val nodes = map.getJSONArray("nodes")
        val labels = (0 until nodes.length()).associate { nodes.getJSONObject(it).let { n -> n.getString("id") to n.getString("label") } }
        val column = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        val dialog = AlertDialog.Builder(host).setTitle("Open questions")
            .setView(ScrollView(host).apply { addView(column) }).setPositiveButton("Done", null).create()
        column.addView(TextView(host).apply { text = if (gaps.length() == 0) "This map has no open questions." else "Answers save automatically on this phone. They do not change the map or send anything. Export Markdown to include them." })
        for (i in 0 until gaps.length()) {
            val gap = gaps.getJSONObject(i)
            val answerId = answerId(i, gap)
            column.addView(TextView(host).apply { text = "\n${labels[gap.optString("about_node")].orEmpty()}\n${gap.getString("question")}"; textSize = 18f })
            if (i !in groundedMergeQuestions && !SourceQuote.matches(transcript.orEmpty(), gap.getString("question")))
                column.addView(TextView(host).apply { text = "AI suggestion · needs review against your note." })
            resolutionSources[i]?.let { evidence ->
                column.addView(TextView(host).apply { text = "Resolved from a recording · " + evidence.quote })
                if (evidence.range != null) column.addView(Button(host).apply {
                    text = "Play answer source"
                    setOnClickListener { if (playClip(evidence)) dialog.dismiss() }
                })
            }
            column.addView(EditText(host).apply {
                hint = "Your answer"; minLines = 2; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                filters = arrayOf(android.text.InputFilter.LengthFilter(8000))
                setText(prefs.getString("$key:answer:$answerId", ""))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { prefs.edit().putString("$key:answer:$answerId", s.toString()).apply() }
                    override fun afterTextChanged(s: Editable?) {}
                })
            })
            column.addView(CheckBox(host).apply { text = "Resolved"; isChecked = i in resolvedMergeQuestions || prefs.getBoolean("$key:resolved:$answerId", false); isEnabled = i !in resolvedMergeQuestions; setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("$key:resolved:$answerId", checked).apply() } })
        }
        dialog.show()
    }
    inner class AudioBridge(private val isCurrentView: () -> Boolean = { true }) {
        @JavascriptInterface fun play(nodeId: String) {
            if (nodeId.length <= 200) host.runOnUiThread { if (isCurrentView()) playSource(nodeId) }
        }

        @JavascriptInterface fun select(nodeId: String) {
            if (nodeId.length <= 200) host.runOnUiThread {
                if (isCurrentView() && resumed()) {
                    onSelection?.invoke(sources[nodeId].orEmpty().firstNotNullOfOrNull { it.source() })
                }
            }
        }
    }
    fun stopPlayback() { sourcePlayer?.stop() }

    private fun resumed() = host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)

    private fun playbackAvailable() = resumed() && CaptureBus.state.value.phase == CapturePhase.IDLE &&
        !TranscriptionBus.state.value.busy && !CleanupBus.state.value.busy

    private fun playSource(id: String) {
        if (!resumed()) return
        val matched = sources[id].orEmpty().filter { it.range != null }
        if (matched.size > 1) {
            val options = matched.map { clip -> clip.name + "\n" + clip.quote }.toTypedArray()
            AlertDialog.Builder(host).setTitle("Choose source audio").setItems(options) { _, which ->
                playClip(matched[which])
            }.setNegativeButton("Close", null).show()
            return
        }
        val fallback = ranges[id]?.let { SourcePlayback(null, "", audioPath, it, "") }
        val clip = matched.firstOrNull() ?: fallback
        if (clip == null) onSourceMessage("No matching audio is available for this source.")
        else playClip(clip)
    }

    private fun playClip(clip: SourcePlayback): Boolean {
        val range = clip.range ?: return false
        if (!resumed()) return false
        val path = clip.path
        if (path == null || !File(path).isFile) {
            onSourceMessage("The source recording could not be opened.")
            return false
        }
        if (!playbackAvailable()) {
            onSourceMessage("Stop recording or local processing before playback.")
            return false
        }
        onSourceMessage(null)
        if (onSource != null) {
            val source = clip.source() ?: return false
            onSource(source)
        } else {
            sourcePlayer?.play(path, range, clip.name) ?: return false
        }
        return true
    }
}
