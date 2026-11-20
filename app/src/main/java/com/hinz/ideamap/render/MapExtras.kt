package com.hinz.ideamap.render

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaPlayer
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.widget.*
import android.webkit.JavascriptInterface
import android.webkit.WebView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.audio.CaptureBus
import com.hinz.ideamap.audio.CapturePhase
import com.hinz.ideamap.cleanup.CleanupBus
import com.hinz.ideamap.stt.AudioRange
import com.hinz.ideamap.stt.TranscriptionBus
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Local UI actions; neither the bridge nor exports can send notes to a server. */
class MapExtras(private val host: MindMapActivity, private val web: () -> WebView?) {
    var json: String? = null
    var transcript: String? = null
    var key = ""
    var audioPath: String? = null
    var ranges: Map<String, AudioRange> = emptyMap()
    private val prefs get() = host.getSharedPreferences("map-views", 0)
    private var pending: String? = null
    private var player: MediaPlayer? = null
    private var playbackDialog: AlertDialog? = null
    private val timer = Handler(Looper.getMainLooper())
    private fun message(s: String) = Toast.makeText(host, s, Toast.LENGTH_LONG).show()
    private val destination = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val name = pending; pending = null
        val file = name?.let { safeFile(it) }
        val uri = result.data?.data
        if (result.resultCode == android.app.Activity.RESULT_OK && uri != null && file != null) {
            host.lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        checkNotNull(host.contentResolver.openOutputStream(uri, "wt")).use { out -> file.inputStream().use { it.copyTo(out) } }
                    }
                    message("Export saved")
                } catch (_: Exception) { message("Could not save the export. Try again or choose another location.") }
                finally { file.delete() }
            }
        } else file?.delete()
    }
    private fun safeFile(name: String): File? = name.takeIf { it.matches(Regex("map-export-[a-f0-9-]+\\.tmp")) }?.let { File(host.cacheDir, it) }
    fun restore(state: Bundle?) {
        pending = state?.getString("mapExport")?.takeIf { safeFile(it)?.isFile == true }
        host.cacheDir.listFiles()?.filter { it.name.startsWith("map-export-") && it.name != pending && it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
    }
    fun save(state: Bundle) { state.putString("mapExport", pending) }
    fun menu() {
        if (json == null) return
        AlertDialog.Builder(host).setTitle("Map tools").setItems(arrayOf("Export map", "Open questions")) { _, which ->
            if (which == 0) exportMenu() else questions()
        }.setNegativeButton("Close", null).show()
    }
    private fun answers(): Map<Int, Pair<String, Boolean>> {
        val count = JSONObject(checkNotNull(json)).getJSONArray("gaps").length()
        return (0 until count).associateWith { prefs.getString("$key:answer:$it", "").orEmpty() to prefs.getBoolean("$key:resolved:$it", false) }
    }
    private fun exportMenu() {
        AlertDialog.Builder(host).setTitle("Export map").setMessage("Exports include restored names. Audio and the private replacement key are excluded. Markdown includes your local question answers. PNG captures only the visible map view; use Fit first if needed.")
            .setPositiveButton("Choose format") { _, _ ->
                AlertDialog.Builder(host).setTitle("Export format").setItems(arrayOf("JSON", "Markdown", "Mermaid", "PNG · visible view")) { _, which -> export(which) }.setNegativeButton("Cancel", null).show()
            }.setNegativeButton("Cancel", null).show()
    }
    internal fun export(which: Int) {
        if (pending != null) { message("Finish the current export first."); return }
        val source = json ?: return
        val name = "map-export-${UUID.randomUUID()}.tmp"
        val file = checkNotNull(safeFile(name))
        try {
            val ext: String; val mime: String
            when (which) {
                0 -> { file.writeText(source); ext = "json"; mime = "application/json" }
                1 -> { file.writeText(MapExports.markdown(source, answers(), transcript)); ext = "md"; mime = "text/markdown" }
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
            pending = name
            destination.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, "IdeaMap.$ext"))
        } catch (_: Exception) { pending = null; file.delete(); message("Could not prepare export. Reload the map and try again.") }
    }
    fun questions() {
        val map = JSONObject(json ?: return); val gaps = map.getJSONArray("gaps"); val nodes = map.getJSONArray("nodes")
        val labels = (0 until nodes.length()).associate { nodes.getJSONObject(it).let { n -> n.getString("id") to n.getString("label") } }
        val column = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
        column.addView(TextView(host).apply { text = if (gaps.length() == 0) "This map has no open questions." else "Answers save automatically on this phone. They do not change the map or send anything. Export Markdown to include them." })
        for (i in 0 until gaps.length()) {
            val gap = gaps.getJSONObject(i)
            column.addView(TextView(host).apply { text = "\n${labels[gap.optString("about_node")].orEmpty()}\n${gap.getString("question")}"; textSize = 18f })
            if (!com.hinz.ideamap.gemini.SourceQuote.matches(transcript.orEmpty(), gap.getString("question")))
                column.addView(TextView(host).apply { text = "AI suggestion · needs review against your note." })
            column.addView(EditText(host).apply {
                hint = "Your answer"; minLines = 2; inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                filters = arrayOf(android.text.InputFilter.LengthFilter(8000))
                setText(prefs.getString("$key:answer:$i", ""))
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { prefs.edit().putString("$key:answer:$i", s.toString()).apply() }
                    override fun afterTextChanged(s: Editable?) {}
                })
            })
            column.addView(CheckBox(host).apply { text = "Resolved"; isChecked = prefs.getBoolean("$key:resolved:$i", false); setOnCheckedChangeListener { _, checked -> prefs.edit().putBoolean("$key:resolved:$i", checked).apply() } })
        }
        AlertDialog.Builder(host).setTitle("Open questions").setView(ScrollView(host).apply { addView(column) }).setPositiveButton("Done", null).show()
    }
    inner class AudioBridge {
        @JavascriptInterface fun play(nodeId: String) { if (nodeId.length <= 200) host.runOnUiThread { playSource(nodeId) } }
    }
    fun stopPlayback() { timer.removeCallbacksAndMessages(null); player?.release(); player = null; playbackDialog?.dismiss(); playbackDialog = null }
    private fun playSource(id: String) {
        if (!host.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) return
        val range = ranges[id] ?: return
        val path = audioPath ?: return
        if (CaptureBus.state.value.phase != CapturePhase.IDLE || TranscriptionBus.state.value.busy || CleanupBus.state.value.busy) { message("Stop recording or local processing before playback."); return }
        stopPlayback()
        try {
            val p = MediaPlayer(); player = p
            p.setDataSource(path)
            val controls = LinearLayout(host).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 16, 24, 16) }
            controls.addView(TextView(host).apply { text = "Matched excerpt ${range.startMs / 1000}s–${range.endMs / 1000}s. Timing is approximate." })
            val pause = Button(host).apply { text = "Loading…"; isEnabled = false }; controls.addView(pause)
            val replay = Button(host).apply { text = "Replay section"; isEnabled = false }; controls.addView(replay)
            fun seekAndPlay() { p.setOnSeekCompleteListener { it.start(); pause.text = "Pause" }; p.seekTo(range.startMs, MediaPlayer.SEEK_CLOSEST) }
            pause.setOnClickListener { if (p.isPlaying) { p.pause(); pause.text = "Resume" } else if (p.currentPosition >= range.endMs) seekAndPlay() else { p.start(); pause.text = "Pause" } }
            replay.setOnClickListener { p.pause(); seekAndPlay() }
            playbackDialog = AlertDialog.Builder(host).setTitle("Play source audio").setView(controls).setNegativeButton("Close", null).create().also { dialog -> dialog.setOnDismissListener { timer.removeCallbacksAndMessages(null); player?.release(); player = null }; dialog.show() }
            p.setOnErrorListener { _, _, _ -> stopPlayback(); message("Could not play this source section."); true }
            p.setOnPreparedListener {
                pause.isEnabled = true; replay.isEnabled = true; seekAndPlay()
                timer.post(object : Runnable { override fun run() { if (player !== p) return; if (p.isPlaying && p.currentPosition >= range.endMs) { p.pause(); pause.text = "Replay" }; timer.postDelayed(this, 100) } })
            }
            p.setOnCompletionListener { pause.text = "Replay" }
            p.prepareAsync()
        } catch (_: Exception) { stopPlayback(); message("Could not open the local recording.") }
    }
}
