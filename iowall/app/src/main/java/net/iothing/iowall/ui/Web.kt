package net.iothing.iowall.ui

import android.annotation.SuppressLint
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView

/* A web page on the wall itself: a headline's article, read where it was published and followed where its links
 * lead, without leaving the wall (so a locked tablet stays locked). It is a page to read, not a browser: there is no
 * address to type, only http and https are followed (a link to an app, a phone number or a file goes nowhere), the
 * page gets no files, no place and no microphone, and nothing is downloaded. */

private fun hostOf(address: String): String = address.substringAfter("://").substringBefore('/').removePrefix("www.")

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPanel(address: String, onClose: () -> Unit) {
    var view by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(hostOf(address)) }
    var canBack by remember { mutableStateOf(false) }
    var loaded by remember { mutableIntStateOf(0) }

    fun back() {
        val v = view
        if (v != null && v.canGoBack()) v.goBack() else onClose()
    }
    BackHandler(onBack = ::back)
    DisposableEffect(Unit) {
        onDispose {
            view?.apply {
                stopLoading()
                loadUrl("about:blank")
                destroy()
            }
        }
    }
    // taps beside the page's own controls go nowhere: the wall under it is not touched through it
    Column(Modifier.fillMaxSize().background(Color(0xFF0B0F16)).clickable(indication = null, interactionSource = null) {}.imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = p(16), vertical = p(8)), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(p(12))) {
            Btn(if (canBack) "‹ Back" else "‹ Headlines") { back() }
            Column(Modifier.weight(1f)) {
                Line(title.ifEmpty { host }, 24)
                Line(host, 18, DIM)
            }
            Btn("Again") { view?.reload() }
            Btn("Close") { onClose() }
        }
        Box(Modifier.fillMaxWidth().height(p(3))) {
            if (loaded in 1..99) Box(Modifier.fillMaxWidth(loaded / 100f).fillMaxHeight().background(ACCENT))
        }
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            WebView(c).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setGeolocationEnabled(false)
                settings.setSupportMultipleWindows(false)
                settings.mediaPlaybackRequiresUserGesture = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.builtInZoomControls = true
                settings.displayZoomControls = false
                webViewClient = object : WebViewClient() {
                    // true: not followed. Only the web is: no app, no phone number, no file.
                    override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.url.scheme != "https" && r.url.scheme != "http"

                    override fun doUpdateVisitedHistory(v: WebView, url: String?, isReload: Boolean) {
                        canBack = v.canGoBack()
                        if (url != null && url.startsWith("http")) host = hostOf(url)
                    }
                }
                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(v: WebView, progress: Int) {
                        loaded = progress
                    }

                    override fun onReceivedTitle(v: WebView, t: String?) {
                        title = t.orEmpty()
                    }
                }
                loadUrl(address)
                view = this
            }
        })
    }
}
