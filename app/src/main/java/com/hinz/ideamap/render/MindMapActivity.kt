package com.hinz.ideamap.render

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class MindMapActivity : ComponentActivity() {
    companion object {
        const val TEST_ID = "syntheticTestId"
        const val SESSION_ID = "recordingSessionId"
        const val ROUTE_SOURCE_TO_DETAIL = "routeSourceToDetail"
        const val OFFER_PNG_EXPORT = "offerPngExport"
        const val SOURCE_RECORDING_ID = "sourceRecordingId"
        const val SOURCE_START_MS = "sourceStartMs"
        const val SOURCE_QUOTE = "sourceQuote"
    }

    private lateinit var panel: MindMapPanel
    internal val extras get() = panel.extras

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val sessionId = intent.getStringExtra(SESSION_ID)
        val route = if (sessionId != null && intent.getBooleanExtra(ROUTE_SOURCE_TO_DETAIL, false)) {
            { source: MapSource ->
                setResult(Activity.RESULT_OK, Intent().apply {
                    putExtra(SESSION_ID, sessionId)
                    putExtra(SOURCE_RECORDING_ID, source.recordingId)
                    putExtra(SOURCE_START_MS, checkNotNull(source.startMs))
                    putExtra(SOURCE_QUOTE, source.quote)
                })
                finish()
            }
        } else null
        panel = MindMapPanel(
            this, sessionId, intent.getStringExtra(TEST_ID),
            onSource = route, onBack = ::finish, restoredState = savedInstanceState,
            offerPngExport = sessionId != null && intent.getBooleanExtra(OFFER_PNG_EXPORT, false),
        )
        ViewCompat.setOnApplyWindowInsetsListener(panel.view) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(panel.view)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        panel.save(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onPause() {
        panel.pause()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        panel.resume()
    }

    override fun onDestroy() {
        panel.close()
        super.onDestroy()
    }
}
