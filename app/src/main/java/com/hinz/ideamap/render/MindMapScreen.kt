package com.hinz.ideamap.render

import android.annotation.SuppressLint
import android.util.Base64
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.hinz.ideamap.data.SyntheticTest
import com.hinz.ideamap.gemini.MapContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream

@Suppress("DEPRECATION")
@SuppressLint("SetJavaScriptEnabled") // Only pinned APK scripts; no native JS bridge or remote content.
@Composable
fun MindMapScreen(test: SyntheticTest, onBack: () -> Unit) {
    var payload by remember(test.id) { mutableStateOf<String?>(null) }
    var error by remember(test.id) { mutableStateOf<String?>(null) }
    var web by remember(test.id) { mutableStateOf<WebView?>(null) }
    BackHandler(onBack = onBack)
    LaunchedEffect(test.id) {
        try {
            payload = withContext(Dispatchers.Default) {
                check(test.status == "SUCCEEDED")
                val valid = MapContract.validate(checkNotNull(test.resultJson), test.inputText)
                val data = JSONObject().put("map", JSONObject(valid.formattedJson)).put("source", test.inputText).toString()
                Base64.encodeToString(data.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            }
        } catch (_: Exception) { error = "This saved result could not be rendered. Go back to inspect its JSON." }
    }
    DisposableEffect(test.id) {
        onDispose { web?.apply { stopLoading(); webChromeClient = null; destroy() }; web = null }
    }
    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            TextButton(onClick = onBack, modifier = Modifier.padding(horizontal = 8.dp)) { Text("← Saved test · no new API call") }
            when {
                error != null -> Text(error!!, modifier = Modifier.padding(20.dp), color = MaterialTheme.colorScheme.error)
                payload == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> AndroidView(modifier = Modifier.fillMaxWidth().weight(1f), factory = { context ->
                    WebView(context).apply {
                        web = this
                        settings.javaScriptEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.allowFileAccessFromFileURLs = false
                        settings.allowUniversalAccessFromFileURLs = false
                        settings.blockNetworkLoads = true
                        settings.blockNetworkImage = true
                        settings.domStorageEnabled = false
                        settings.databaseEnabled = false
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse {
                                val asset = if (request.method == "GET") MapAssetPolicy.resolve(request.url.toString()) else null
                                if (asset != null) try {
                                    return WebResourceResponse(asset.second, "UTF-8", context.assets.open(asset.first))
                                } catch (_: Exception) { }
                                return WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))
                            }
                            override fun onPageFinished(view: WebView, url: String) {
                                if (url == MapAssetPolicy.PAGE) view.evaluateJavascript("window.ideaMap.loadBase64(${JSONObject.quote(payload!!)});", null)
                            }
                            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                                if (request.isForMainFrame) error = "The offline map page could not load. Go back and reopen it."
                            }
                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                error = "Android stopped the map renderer. Go back and reopen the saved map."
                                return true
                            }
                        }
                        loadUrl(MapAssetPolicy.PAGE)
                    }
                })
            }
        }
    }
}
