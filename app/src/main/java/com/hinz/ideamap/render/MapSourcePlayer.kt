package com.hinz.ideamap.render

import android.graphics.Color
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.hinz.ideamap.R
import com.hinz.ideamap.stt.AudioRange
import java.util.Locale

/** Plays a matched local excerpt without leaving or blocking the map. */
internal class MapSourcePlayer(
    private val host: MindMapActivity,
    private val canPlay: () -> Boolean,
) {
    private class Playback(val player: MediaPlayer) {
        var start = 0L
        var end = 0L
        val ready get() = end > start
        var wantsPlayback = true
        var scrubbing = false
        var atEnd = false
        var seeking: Long? = null
        var queuedSeek: Long? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var active: Playback? = null
    private val textColor = Color.rgb(32, 60, 48)
    private val title = TextView(host).apply {
        setTextColor(this@MapSourcePlayer.textColor)
        textSize = 14f
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }
    private val position = TextView(host).apply {
        setTextColor(this@MapSourcePlayer.textColor)
        textSize = 12f
        maxLines = 1
    }
    private val pause = button("Loading…", ::togglePlayback)
    private val replay = button("Replay section", ::replayExcerpt)
    private val seek = SeekBar(host).apply {
        id = R.id.map_source_seek
        contentDescription = "Seek within source excerpt"
        minimumHeight = dp(48)
        isEnabled = false
    }
    private val controls = LinearLayout(host).apply {
        id = R.id.map_source_player
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setPadding(dp(8), 0, dp(8), 0)
        setBackgroundColor(Color.rgb(230, 239, 232))
        addView(LinearLayout(host).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                addView(title)
                addView(position)
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(button("Close", ::stop).apply { contentDescription = "Close source audio" })
        })
        addView(LinearLayout(host).apply {
            gravity = android.view.Gravity.CENTER_VERTICAL
            addView(pause)
            addView(seek, LinearLayout.LayoutParams(0, -2, 1f))
            addView(replay)
        })
    }
    val view: View get() = controls

    private val tick = object : Runnable {
        override fun run() {
            val clip = active ?: return
            withActive(clip) {
                val current = clip.player.currentPosition.toLong()
                if (current >= clip.end) finishExcerpt(clip)
                else {
                    showPosition(clip, current)
                    handler.postDelayed(this, 50)
                }
            }
        }
    }

    init {
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                val clip = active ?: return
                withActive(clip) {
                    clip.scrubbing = true
                    handler.removeCallbacks(tick)
                    if (clip.player.isPlaying) clip.player.pause()
                }
            }

            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                val clip = active ?: return
                if (!fromUser || !clip.ready) return
                withActive(clip) {
                    val target = clip.start + progress
                    if (clip.scrubbing) showTime(target, clip.end)
                    else seekTo(clip, target)
                }
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                val clip = active ?: return
                withActive(clip) {
                    clip.scrubbing = false
                    seekTo(clip, clip.start + bar.progress)
                }
            }
        })
    }

    fun play(path: String, range: AudioRange, sourceName: String) {
        if (!canPlay()) { playbackBlocked(); return }
        stop()
        try {
            check(range.startMs >= 0 && range.endMs > range.startMs)
            val clip = Playback(MediaPlayer())
            active = clip
            title.text = sourceName.ifBlank { "Source audio" }
            position.text = "Loading matched excerpt…"
            pause.text = "Loading…"
            pause.isEnabled = false
            replay.isEnabled = false
            seek.isEnabled = false
            seek.progress = 0
            controls.visibility = View.VISIBLE
            clip.player.apply {
                setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build())
                setOnErrorListener { _, _, _ ->
                    if (active === clip) fail("Could not play this source section.")
                    true
                }
                setOnPreparedListener { player ->
                    withActive(clip) {
                        clip.start = range.startMs
                        clip.end = minOf(range.endMs, player.duration.toLong())
                        check(clip.ready)
                        seek.max = (clip.end - clip.start).toInt()
                        seek.isEnabled = true
                        pause.isEnabled = true
                        replay.isEnabled = true
                        seekTo(clip, clip.start)
                    }
                }
                setOnSeekCompleteListener { withActive(clip) { seekComplete(clip) } }
                setOnCompletionListener {
                    withActive(clip) {
                        if (clip.seeking == null && !clip.scrubbing) finishExcerpt(clip)
                    }
                }
                setDataSource(path)
                prepareAsync()
            }
        } catch (_: Exception) {
            fail("Could not open the local recording.")
        }
    }

    fun stop() {
        handler.removeCallbacks(tick)
        val previous = active
        active = null
        previous?.player?.release()
        controls.visibility = View.GONE
    }

    private fun togglePlayback() {
        val clip = active?.takeIf { it.ready } ?: return
        withActive(clip) {
            if (clip.atEnd) {
                clip.wantsPlayback = true
                seekTo(clip, clip.start)
            } else {
                clip.wantsPlayback = !clip.wantsPlayback
                applyPlaybackIntent(clip)
            }
        }
    }

    private fun replayExcerpt() {
        val clip = active?.takeIf { it.ready } ?: return
        withActive(clip) {
            clip.wantsPlayback = true
            seekTo(clip, clip.start)
        }
    }

    private fun seekTo(clip: Playback, position: Long) {
        val target = position.coerceIn(clip.start, clip.end)
        handler.removeCallbacks(tick)
        if (clip.player.isPlaying) clip.player.pause()
        clip.atEnd = target == clip.end
        if (clip.atEnd) clip.wantsPlayback = false
        showPosition(clip, target)
        updatePauseLabel(clip)
        if (clip.seeking == null) issueSeek(clip, target)
        else clip.queuedSeek = target
    }

    private fun issueSeek(clip: Playback, target: Long) {
        clip.seeking = target
        clip.player.seekTo(target, MediaPlayer.SEEK_CLOSEST)
    }

    private fun seekComplete(clip: Playback) {
        val completed = clip.seeking ?: return
        val next = clip.queuedSeek
        clip.seeking = null
        clip.queuedSeek = null
        if (next != null && next != completed) issueSeek(clip, next)
        else applyPlaybackIntent(clip)
    }

    private fun applyPlaybackIntent(clip: Playback) {
        handler.removeCallbacks(tick)
        if (clip.seeking == null && !clip.scrubbing && !clip.atEnd) {
            if (clip.wantsPlayback) {
                if (clip.player.currentPosition >= clip.end) finishExcerpt(clip)
                else {
                    if (!clip.player.isPlaying) clip.player.start()
                    handler.post(tick)
                }
            } else if (clip.player.isPlaying) {
                clip.player.pause()
                showPosition(clip, clip.player.currentPosition.toLong())
            }
        }
        updatePauseLabel(clip)
    }

    private fun finishExcerpt(clip: Playback) {
        handler.removeCallbacks(tick)
        if (clip.player.isPlaying) clip.player.pause()
        clip.wantsPlayback = false
        clip.atEnd = true
        showPosition(clip, clip.end)
        updatePauseLabel(clip)
    }

    private fun showPosition(clip: Playback, current: Long) {
        val bounded = current.coerceIn(clip.start, clip.end)
        seek.progress = (bounded - clip.start).toInt()
        showTime(bounded, clip.end)
    }

    private fun showTime(current: Long, end: Long) {
        val text = "${clock(current)} / ${clock(end)}"
        if (position.text != text) position.text = text
    }

    private fun clock(ms: Long): String {
        val seconds = ms / 1000
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
    }

    private fun updatePauseLabel(clip: Playback) {
        val label = when {
            clip.atEnd -> "Replay"
            clip.wantsPlayback -> "Pause"
            else -> "Resume"
        }
        if (pause.text != label) pause.text = label
    }

    private inline fun withActive(clip: Playback, action: () -> Unit) {
        if (active !== clip) return
        if (!canPlay()) { playbackBlocked(); return }
        try { action() }
        catch (_: IllegalStateException) { fail("Could not play this source section.") }
        catch (_: IllegalArgumentException) { fail("Could not play this source section.") }
    }

    private fun playbackBlocked() {
        fail("Stop recording or local processing before playback.")
    }

    private fun fail(message: String) {
        stop()
        Toast.makeText(host, message, Toast.LENGTH_LONG).show()
    }

    private fun button(label: String, action: () -> Unit) = Button(host).apply {
        text = label
        isAllCaps = false
        setTextColor(this@MapSourcePlayer.textColor)
        minHeight = dp(48)
        setOnClickListener { action() }
    }

    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).toInt()
}
