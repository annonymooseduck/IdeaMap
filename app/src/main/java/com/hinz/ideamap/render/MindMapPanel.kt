package com.hinz.ideamap.render

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Base64
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.*
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.hinz.ideamap.IdeaMapApp
import com.hinz.ideamap.R
import com.hinz.ideamap.gemini.MapContract
import kotlinx.coroutines.*
import com.hinz.ideamap.merge.objects
import org.json.JSONObject
import java.io.ByteArrayInputStream

/** Reuses the offline WebView and native map actions in full-width and recording-detail hosts. */
internal class MindMapPanel(
    private val host: ComponentActivity,
    private val sessionId: String?,
    private val testId: String? = null,
    private val onOpenFull: (() -> Unit)? = null,
    private val onSource: ((MapSource) -> Unit)? = null,
    onSelection: ((MapSource?) -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    restoredState: Bundle? = null,
    panelKey: String? = null,
    offerPngExport: Boolean = false,
) {
    val view: View
    private val embedded = onOpenFull != null
    private val frame: FrameLayout
    private val status: TextView
    private val reload: Button
    private val pngButton: Button?
    private val toolbar: LinearLayout
    private var split = false
    private val jsonButton: Button
    private var web: WebView? = null
    private var payload: String? = null
    private var savedJson: String? = null
    private val stateKey = if (onBack == null) "embedded-map:$sessionId:$panelKey" else null
    internal val extras = MapExtras(
        host, { web }, ::loadMap, onSource, onSelection, ::showSourceMessage,
        stateKey, stateKey?.let(host.savedStateRegistry::consumeRestoredStateForKey) ?: restoredState,
        standaloneExport = sessionId == null,
    )
    private var loadJob: Job? = null
    private var nodeIds:Set<String> = emptySet()
    private var resultFingerprint=""
    private val preferenceKey get() = if (sessionId != null) "session:$sessionId:$resultFingerprint"
        else "test:$testId:$resultFingerprint"
    private val preferences get() = host.getSharedPreferences("map-views", 0)

    private inner class ViewPreferences(private val owner: WebView) {
        @JavascriptInterface fun save(text: String) {
            if (text.length > 32_000) return
            host.runOnUiThread {
                if (web !== owner || closed) return@runOnUiThread
                runCatching { ViewerSettings.clean(text, nodeIds) }.getOrNull()?.let {
                    preferences.edit().putString(preferenceKey, it).apply()
                }
            }
        }

        @JavascriptInterface fun saveViewport(text: String) {
            if (text.length > 1_024) return
            host.runOnUiThread {
                if (web !== owner || closed) return@runOnUiThread
                cleanViewport(text)?.let { preferences.edit().putString("$preferenceKey:viewport", it).apply() }
            }
        }
    }

    private fun cleanViewport(text: String): String? = runCatching {
        val viewport = JSONObject(text)
        val x = (viewport.opt("x") as? Number)?.toDouble()
        val y = (viewport.opt("y") as? Number)?.toDouble()
        val k = (viewport.opt("k") as? Number)?.toDouble()
        require(x != null && x in -10_000_000.0..10_000_000.0)
        require(y != null && y in -10_000_000.0..10_000_000.0)
        require(k != null && k in 0.05..32.0)
        val clean = JSONObject().put("x", x).put("y", y).put("k", k)
        (viewport.opt("nodeId") as? String)?.takeIf { it in nodeIds }?.let { clean.put("nodeId", it) }
        (viewport.opt("direction") as? String)?.takeIf { it == "vertical" || it == "horizontal" }
            ?.let { clean.put("direction", it) }
        clean.toString()
    }.getOrNull()
    private val handler = Handler(Looper.getMainLooper())
    private var closed = false
    private var loaded = false
    private var failed = false
    private val checkViewport = Runnable {
        val current = web ?: return@Runnable
        if (loaded && !closed && !failed && current.isAttachedToWindow && current.width > 0 && current.height > 0) {
            current.evaluateJavascript("window.ideaMap?.requestViewportCheck();", null)
        }
    }

    private inner class EmbeddedActions(private val owner: WebView) {
        @JavascriptInterface fun openFullWidth() {
            host.runOnUiThread {
                if (!closed && split && loaded && web === owner && owner.isAttachedToWindow) onOpenFull?.invoke()
            }
        }
    }

    private fun requestViewportCheck() {
        if (!embedded || !loaded) return
        handler.removeCallbacks(checkViewport)
        handler.post(checkViewport)
    }

    init {
        stateKey?.let { key ->
            host.savedStateRegistry.registerSavedStateProvider(key) { Bundle().also(extras::save) }
        }
        extras.pruneOldExports()
        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(11, 19, 36))
        }
        toolbar = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        val height = LinearLayout.LayoutParams.WRAP_CONTENT
        if (onBack != null) {
            toolbar.addView(toolbarButton().apply {
                id = R.id.map_back
                text = if (sessionId != null) "← Recording" else "← Saved test"
                isAllCaps = false
                setOnClickListener { onBack() }
            }, LinearLayout.LayoutParams(0, height, 1f))
        } else if (onOpenFull != null) {
            toolbar.addView(toolbarButton().apply {
                text = "Full-width map"
                isAllCaps = false
                setOnClickListener { onOpenFull() }
            }, LinearLayout.LayoutParams(0, height, 1f))
        }
        jsonButton = toolbarButton().apply {
            id = R.id.map_json
            text = "JSON"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { showJson() }
        }
        if (onBack != null && !offerPngExport) toolbar.addView(jsonButton, LinearLayout.LayoutParams(height, height))
        pngButton = if (offerPngExport) {
            toolbarButton().apply {
                text = "Save PNG"
                isAllCaps = false
                isEnabled = false
                setOnClickListener { extras.export(3) }
            }.also { toolbar.addView(it, LinearLayout.LayoutParams(height, height)) }
        } else null
        reload = toolbarButton().apply {
            id = R.id.map_reload
            text = "Reload"
            isAllCaps = false
            isEnabled = false
            setOnClickListener { openMap() }
        }
        if (onBack != null) toolbar.addView(reload, LinearLayout.LayoutParams(height, height))
        val more = toolbarButton().apply {
            text = "More"
            isAllCaps = false
            setOnClickListener {
                if (onBack != null) extras.menu()
                else extras.menu(listOf("View JSON" to ::showJson, "Reload" to ::openMap))
            }
        }
        toolbar.addView(more, LinearLayout.LayoutParams(height, height))
        root.addView(toolbar, LinearLayout.LayoutParams(-1, height))
        status = TextView(host).apply {
            id = R.id.map_status; text = "Preparing saved map…"; textSize = 14f
            setTextColor(Color.rgb(141, 216, 255)); setPadding(dp(12), dp(6), dp(12), dp(8))
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        root.addView(status, LinearLayout.LayoutParams(-1, -2))
        frame = FrameLayout(host).apply { id = R.id.map_frame }
        root.addView(frame, LinearLayout.LayoutParams(-1, 0, 1f))
        extras.sourcePlayerView?.let { root.addView(it, LinearLayout.LayoutParams(-1, -2)) }
        view = root
        loadMap()
    }

    fun showEmbedded(inSplit: Boolean) {
        if (!embedded) return
        (view as ViewGroup).descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        if (split == inSplit) return
        split = inSplit
        updateToolbarVisibility()
        web?.evaluateJavascript("window.ideaMap?.setEmbeddedMode($split);", null)
    }

    fun releaseEmbeddedFocus() {
        if (!embedded) return
        (view as ViewGroup).descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        // Clear native focus while the holder is still attached, before Compose applies pane removal.
        view.findFocus()?.clearFocus()
    }

    private fun updateToolbarVisibility() {
        toolbar.visibility = if (split && loaded && !failed) View.GONE else View.VISIBLE
        pngButton?.isEnabled = loaded && !failed
    }

    fun refresh() = loadMap()

    private fun loadMap() {
        if (closed) return
        loadJob?.cancel()
        releaseWeb()
        frame.removeAllViews()
        failed = false
        loaded = false
        updateToolbarVisibility()
        status.setTextColor(Color.rgb(141, 216, 255))
        status.text = "Preparing saved map…"
        status.visibility = View.VISIBLE
        jsonButton.isEnabled = false
        reload.isEnabled = false
        savedJson = null
        payload = null
        extras.clearMap()
        loadJob = host.lifecycleScope.launch {
            try {
                val app = host.application as IdeaMapApp
                app.ready.await()
                val mergeTarget = sessionId?.let { app.merges.target(it) }
                val (json, source) = if (mergeTarget != null) {
                    mergeTarget.map.json to mergeTarget.baseTranscript
                } else {
                    val test = checkNotNull(app.syntheticRepository.get(checkNotNull(testId)))
                    check(test.status == "SUCCEEDED")
                    MapContract.validate(checkNotNull(test.resultJson), test.inputText).formattedJson to test.inputText
                }
                savedJson = json; jsonButton.isEnabled = true
                resultFingerprint = mapFingerprint(mergeTarget?.baseJson ?: json)
                val nodes = JSONObject(json).getJSONArray("nodes").objects()
                nodeIds = nodes.map { it.getString("id") }.toSet()
                extras.json = json; extras.transcript = source; extras.key = preferenceKey
                if (mergeTarget != null) withContext(Dispatchers.IO) { extras.loadSources(app, mergeTarget, nodes) }
                payload=withContext(Dispatchers.Default) {
                    val preferences=runCatching{ViewerSettings.clean(preferences.getString(preferenceKey,"{}")?:"{}",nodeIds)}.getOrDefault("{}")
                    val data = JSONObject().put("map", JSONObject(json)).put("source", source).put("view", JSONObject(preferences))
                        .put("audioNodes", org.json.JSONArray(extras.playableNodes.toList()))
                        .put("mergedQuoteNodes", org.json.JSONArray(extras.mergedQuoteNodes.toList()))
                        .put("groundedMergeQuestions", org.json.JSONArray(extras.groundedMergeQuestions.toList()))
                        .put("resolvedMergeQuestions", org.json.JSONArray(extras.resolvedMergeQuestions.toList()))
                        .put("hasRecording", sessionId != null)
                        .put("sharedAudioTimeline", onSource != null).toString()
                    Base64.encodeToString(data.toByteArray(Charsets.UTF_8),Base64.NO_WRAP)
                }
                reload.isEnabled = true
                openMap()
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { fail("MAP_DATA", "This saved result could not be opened. Use JSON if available, or go back.") }
        }
    }
    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).toInt()
    private fun fail(code: String, message: String) {
        if (closed || failed) return
        failed = true
        updateToolbarVisibility()
        status.setTextColor(Color.rgb(255, 180, 170))
        status.visibility = View.VISIBLE
        status.text = "$code: $message"
    }
    private fun releaseWeb() {
        extras.stopPlayback()
        handler.removeCallbacksAndMessages(null)
        val previous = web; web = null
        previous?.apply { frame.removeView(this); runCatching { stopLoading() }; runCatching { webChromeClient = null; destroy() } }
    }
    private fun showJson() {
        val text = savedJson ?: return
        releaseWeb(); frame.removeAllViews(); loaded = false; failed = false
        updateToolbarVisibility()
        status.setTextColor(Color.rgb(141, 216, 255)); status.visibility = View.VISIBLE; status.text = "Saved JSON · offline · tap Reload for the map"
        val scroll = ScrollView(host)
        scroll.addView(TextView(host).apply {
            this.text = text; textSize = 14f; setTextColor(Color.rgb(241, 245, 252))
            setPadding(dp(16), dp(12), dp(16), dp(12)); setTextIsSelectable(true)
        })
        frame.addView(scroll, FrameLayout.LayoutParams(-1, -1))
    }
    @Suppress("DEPRECATION")
    @SuppressLint("SetJavaScriptEnabled")
    private fun openMap() {
        val data = payload ?: return
        releaseWeb(); frame.removeAllViews(); loaded = false; failed = false
        updateToolbarVisibility()
        status.setTextColor(Color.rgb(141, 216, 255)); status.visibility = View.VISIBLE; status.text = "Loading offline map…"
        try {
            val view = WebView(host)
            web = view
            view.id = R.id.map_web
            view.addJavascriptInterface(ViewPreferences(view), "IdeaMapViewPrefs")
            if (embedded) view.addJavascriptInterface(EmbeddedActions(view), "IdeaMapEmbedded")
            view.addJavascriptInterface(extras.AudioBridge { web === view }, "IdeaMapAudio")
            view.setBackgroundColor(Color.rgb(11, 19, 36))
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
                        return WebResourceResponse(asset.second, "UTF-8", host.assets.open(asset.first))
                    } catch (_: Exception) { }
                    return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                }
                override fun onPageFinished(view: WebView, url: String) {
                    if (web !== view || closed || url != MapAssetPolicy.PAGE) return
                    val currentView=runCatching{ViewerSettings.clean(preferences.getString(preferenceKey,"{}")?:"{}",nodeIds)}.getOrDefault("{}")
                    val viewport = preferences.getString("$preferenceKey:viewport", null)?.let(::cleanViewport)
                    val viewportJson = JSONObject.quote(viewport ?: "null")
                    if (embedded) {
                        view.evaluateJavascript("window.ideaMap?.setEmbeddedMode($split);", null)
                    }
                    val script = "window.ideaMap ? (window.ideaMap.loadBase64(${JSONObject.quote(data)}, ${JSONObject.quote(currentView)}, JSON.parse($viewportJson)), 'started') : 'missing';"
                    view.evaluateJavascript(script) { result ->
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
            if (embedded) {
                view.setOnTouchListener { target, event ->
                    if (split) {
                        when (event.actionMasked) {
                            MotionEvent.ACTION_DOWN -> target.parent?.requestDisallowInterceptTouchEvent(true)
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                target.parent?.requestDisallowInterceptTouchEvent(false)
                        }
                    }
                    false
                }
                view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) = requestViewportCheck()
                    override fun onViewDetachedFromWindow(v: View) {
                        handler.removeCallbacks(checkViewport)
                    }
                })
                view.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
                    if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) requestViewportCheck()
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
                            updateToolbarVisibility()
                            requestViewportCheck()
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
    private fun toolbarButton() = Button(host).apply {
        minimumWidth = dp(48)
        backgroundTintList = ColorStateList.valueOf(Color.rgb(28, 47, 70))
        setTextColor(ColorStateList(
            arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()),
            intArrayOf(Color.rgb(152, 172, 195), Color.rgb(210, 237, 255)),
        ))
    }

    private fun showSourceMessage(message: String?) {
        if (closed || failed) return
        if (message == null) {
            if (loaded) status.visibility = View.GONE
            return
        }
        status.text = message
        status.setTextColor(Color.rgb(255, 180, 170))
        status.visibility = View.VISIBLE
    }

    fun save(outState: Bundle) = extras.save(outState)

    fun pause() {
        extras.stopPlayback()
        web?.onPause()
    }

    fun resume() {
        web?.onResume()
    }

    fun close() {
        if (closed) return
        closed = true
        loadJob?.cancel()
        releaseWeb()
        stateKey?.let(host.savedStateRegistry::unregisterSavedStateProvider)
        extras.close()
    }
}
