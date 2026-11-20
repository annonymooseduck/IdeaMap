package com.hinz.ideamap.render

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.View
import android.view.WindowManager
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.gemini.MapContract
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** A native, independently sized host: renderer failure cannot hide Back/status. */
class MindMapActivity : ComponentActivity() {
    companion object { const val TEST_ID = "syntheticTestId"; const val SESSION_ID = "recordingSessionId" }
    private lateinit var frame: FrameLayout
    private lateinit var status: TextView
    private lateinit var reload: Button
    private lateinit var jsonButton: Button
    private var web: WebView? = null
    private var payload: String? = null
    private var savedJson: String? = null
    internal lateinit var extras: MapExtras
    private var nodeIds:Set<String> = emptySet()
    private var resultFingerprint=""
    private val preferenceKey get() = run { (if(intent.hasExtra(SESSION_ID)) "session:" else "test:") + (intent.getStringExtra(SESSION_ID)?:intent.getStringExtra(TEST_ID).orEmpty()) + ":" + resultFingerprint }
    private inner class ViewPreferences {
        @JavascriptInterface fun save(text:String) {
            runCatching { ViewerSettings.clean(text,nodeIds) }.getOrNull()?.let {
                getSharedPreferences("map-views",0).edit().putString(preferenceKey,it).apply()
            }
        }
    }
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var loaded = false
    private var failed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        extras = MapExtras(this) { web }; extras.restore(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(246, 248, 244))
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        toolbar.addView(Button(this).apply {
            id = R.id.map_back; text = if(intent.hasExtra(SESSION_ID)) "← Recording" else "← Saved test"; isAllCaps = false
            setTextColor(Color.rgb(40, 103, 82)); setOnClickListener { finish() }
        }, LinearLayout.LayoutParams(0, dp(48), 1f))
        jsonButton = Button(this).apply {
            id = R.id.map_json; text = "JSON"; isAllCaps = false; isEnabled = false
            setOnClickListener { showJson() }
        }
        toolbar.addView(jsonButton, LinearLayout.LayoutParams(dp(76), dp(48)))
        reload = Button(this).apply {
            id = R.id.map_reload; text = "Reload"; isAllCaps = false; isEnabled = false
            setOnClickListener { openMap() }
        }
        toolbar.addView(reload, LinearLayout.LayoutParams(dp(88), dp(48)))
        toolbar.addView(Button(this).apply { text = "More"; isAllCaps = false; setOnClickListener { extras.menu() } }, LinearLayout.LayoutParams(dp(72), dp(48)))
        root.addView(toolbar)
        status = TextView(this).apply {
            id = R.id.map_status; text = "Preparing saved map…"; textSize = 14f
            setTextColor(Color.rgb(40, 103, 82)); setPadding(dp(12), dp(6), dp(12), dp(8))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        frame = FrameLayout(this).apply { id = R.id.map_frame }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        lifecycleScope.launch {
            try {
                val app = application as IdeaMapApp
                app.ready.await()
                val (json,source)=withContext(Dispatchers.IO) {
                    val id=intent.getStringExtra(SESSION_ID)
                    if(id!=null) {
                        val draft=checkNotNull(app.redactions.dao.get(id));check(draft.state=="SUCCEEDED")
                        val valid=MapContract.validate(checkNotNull(draft.resultJson),draft.preview)
                        val key=com.hinz.ideamap.redaction.RedactionRules.mapping(draft.mappingJson)
                        com.hinz.ideamap.redaction.RedactionRules.restoreMap(valid.formattedJson,key) to com.hinz.ideamap.redaction.RedactionRules.restore(draft.preview,key)
                    } else {
                        val test=checkNotNull(app.syntheticRepository.get(checkNotNull(intent.getStringExtra(TEST_ID))))
                        check(test.status=="SUCCEEDED")
                        MapContract.validate(checkNotNull(test.resultJson),test.inputText).formattedJson to test.inputText
                    }
                }
                savedJson=json;jsonButton.isEnabled=true
                resultFingerprint=java.security.MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
                val nodes=JSONObject(json).getJSONArray("nodes")
                nodeIds=(0 until nodes.length()).map{nodes.getJSONObject(it).getString("id")}.toSet()
                extras.json = json; extras.transcript = source; extras.key = preferenceKey
                withContext(Dispatchers.IO) {
                    intent.getStringExtra(SESSION_ID)?.let { id -> app.repository.get(id)?.let { session ->
                        extras.audioPath = session.audioPath
                        val sections = com.hinz.ideamap.stt.AudioLinks.read(java.io.File(session.audioPath), session.sampleRate)
                        val fine = com.hinz.ideamap.stt.AudioLinks.read(java.io.File(session.audioPath), session.sampleRate, fine = true)
                        val hasFine = com.hinz.ideamap.stt.AudioLinks.complete(java.io.File(session.audioPath), fine)
                        extras.ranges = (0 until nodes.length()).mapNotNull { i ->
                            val node = nodes.getJSONObject(i)
                            val quote = node.getString("source_quote")
                            if (!com.hinz.ideamap.gemini.SourceQuote.matches(source, quote)) return@mapNotNull null
                            val range = if (hasFine) com.hinz.ideamap.stt.AudioLinks.excerpt(quote, sections, fine, session.sampleRate)
                                else com.hinz.ideamap.stt.AudioLinks.match(quote, sections, session.sampleRate)
                            range?.let { node.getString("id") to it }
                        }.toMap()
                    } }
                }
                payload=withContext(Dispatchers.Default) {
                    val preferences=runCatching{ViewerSettings.clean(getSharedPreferences("map-views",0).getString(preferenceKey,"{}")?:"{}",nodeIds)}.getOrDefault("{}")
                    val data=JSONObject().put("map",JSONObject(json)).put("source",source).put("view",JSONObject(preferences)).put("audioNodes",org.json.JSONArray(extras.ranges.keys.toList())).put("hasRecording",intent.hasExtra(SESSION_ID)).toString()
                    Base64.encodeToString(data.toByteArray(Charsets.UTF_8),Base64.NO_WRAP)
                }
                reload.isEnabled = true
                openMap()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail("MAP_DATA", "This saved result could not be opened. Use JSON if available, or go back.") }
        }
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun fail(code: String, message: String) {
        if (closed || failed) return
        failed = true
        status.setTextColor(Color.rgb(164, 61, 55))
        status.visibility = View.VISIBLE
        status.text = "$code: $message"
    }
    private fun releaseWeb() {
        handler.removeCallbacksAndMessages(null)
        val previous = web; web = null
        previous?.apply { frame.removeView(this); runCatching { stopLoading() }; runCatching { webChromeClient = null; destroy() } }
    }
    private fun showJson() {
        val text = savedJson ?: return
        releaseWeb(); frame.removeAllViews(); failed = false
        status.setTextColor(Color.rgb(40, 103, 82)); status.visibility = View.VISIBLE; status.text = "Saved JSON · offline · tap Reload for the map"
        val scroll = ScrollView(this)
        scroll.addView(TextView(this).apply {
            this.text = text; textSize = 14f; setTextColor(Color.rgb(32, 60, 48))
            setPadding(dp(16), dp(12), dp(16), dp(12)); setTextIsSelectable(true)
        })
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
    }
    @Suppress("DEPRECATION")
    @SuppressLint("SetJavaScriptEnabled")
    private fun openMap() {
        val data = payload ?: return
        releaseWeb(); frame.removeAllViews(); loaded = false; failed = false
        status.setTextColor(Color.rgb(40, 103, 82)); status.visibility = View.VISIBLE; status.text = "Loading offline map…"
        try {
            val view = WebView(this)
            web = view
            view.id = R.id.map_web
            view.addJavascriptInterface(ViewPreferences(),"IdeaMapViewPrefs")
            view.addJavascriptInterface(extras.AudioBridge(), "IdeaMapAudio")
            view.setBackgroundColor(Color.rgb(246, 248, 244))
            view.settings.apply {
                javaScriptEnabled = true; useWideViewPort = true
                // The page already has a device-width viewport; don't apply overview scaling.
                loadWithOverviewMode = false
                allowFileAccess = false; allowContentAccess = false
                allowFileAccessFromFileURLs = false; allowUniversalAccessFromFileURLs = false
                blockNetworkLoads = true; blockNetworkImage = true
                domStorageEnabled = false; databaseEnabled = false
                javaScriptCanOpenWindowsAutomatically = false; setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
            CookieManager.getInstance().setAcceptThirdPartyCookies(view, false)
            view.webChromeClient = object : WebChromeClient() {
                override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                    // Report only a fixed error code, never log model text or settings.
                    if (web === view && !loaded && message.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                        fail("MAP_SCRIPT", "The local renderer reported an error. Try Reload or view JSON.")
                    return true
                }
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                    val asset = if (request.method == "GET") MapAssetPolicy.resolve(request.url.toString()) else null
                    if (asset != null) try {
                        return WebResourceResponse(asset.second, "UTF-8", assets.open(asset.first))
                    } catch (_: Exception) { }
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (web !== view || closed || url != MapAssetPolicy.PAGE) return
                    val currentView=runCatching{ViewerSettings.clean(getSharedPreferences("map-views",0).getString(preferenceKey,"{}")?:"{}",nodeIds)}.getOrDefault("{}")
                    view.evaluateJavascript("window.ideaMap ? (window.ideaMap.loadBase64(${JSONObject.quote(data)}, ${JSONObject.quote(currentView)}), 'started') : 'missing';") { result ->
                        if (web === view && result == "\"missing\"") fail("MAP_SCRIPT", "The local scripts did not initialize. Try Reload or view JSON.")
                    }
                }
                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (web === view && request.isForMainFrame) fail("MAP_PAGE", "The local map page could not load. Try Reload.")
                }
                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (web === view && MapAssetPolicy.resolve(request.url.toString()) != null)
                        fail("MAP_ASSET", "A bundled map file could not load. Try Reload or view JSON.")
                }
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    if (web === view) {
                        releaseWeb()
                        fail("MAP_PROCESS", "Android stopped the renderer. Tap Reload to reopen the saved map.")
                    }
                    return true
                }
            }
            frame.addView(view, FrameLayout.LayoutParams(-1, -1))
            val started = SystemClock.elapsedRealtime()
            val watch = object : Runnable {
                override fun run() {
                    if (closed || web !== view || loaded || failed) return
                    if (SystemClock.elapsedRealtime() - started > 20_000) {
                        fail("MAP_TIMEOUT", "The renderer did not become ready. Try Reload or view JSON."); return
                    }
                    view.evaluateJavascript("document.documentElement.dataset.ready || 'loading';") { result ->
                        if (web !== view || closed || failed) return@evaluateJavascript
                        if (result == "\"true\"") {
                            loaded = true; status.text = "Offline map · screenshots enabled"
                            status.visibility = View.GONE
                        } else if (result == "\"error\"") fail("MAP_RENDER", "This map could not be drawn. View JSON or try Reload.")
                    }
                    handler.postDelayed(this, 300)
                }
            }
            view.loadUrl(MapAssetPolicy.PAGE)
            handler.postDelayed(watch, 300)
        } catch (_: Exception) {
            releaseWeb()
            fail("MAP_WEBVIEW", "The Android map viewer could not start. Your saved JSON is still available.")
        }
    }
    override fun onSaveInstanceState(outState: Bundle) { extras.save(outState); super.onSaveInstanceState(outState) }
    override fun onPause() { extras.stopPlayback(); web?.onPause(); super.onPause() }
    override fun onResume() { super.onResume(); web?.onResume() }
    override fun onDestroy() { closed = true; extras.stopPlayback(); releaseWeb(); super.onDestroy() }
}
