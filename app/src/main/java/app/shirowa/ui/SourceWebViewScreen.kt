package app.shirowa.ui

import android.annotation.SuppressLint
import android.os.Build
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.shirowa.data.SourceReaderPolicy

/** A chapter that could not be extracted natively is still rendered inside Shirowa. */
data class WebReaderTarget(
    val title: String,
    val url: String,
    val sourceUrl: String,
    val sourceName: String
)

/**
 * Embedded source reader used as the fallback when native page extraction is
 * unavailable, unverified, or blocked. Navigation stays in-app and is restricted to
 * the configured source host; downloads, arbitrary schemes and non-HTTPS redirects
 * are rejected rather than handed to an external browser.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SourceWebViewScreen(
    target: WebReaderTarget,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val webViewRef = remember { mutableStateOf<WebView?>(null) }
    val progress = remember { mutableIntStateOf(0) }
    val loadError = remember { mutableStateOf<String?>(null) }

    fun leave() {
        val view = webViewRef.value
        if (view != null && view.canGoBack()) view.goBack() else onBack()
    }

    BackHandler { leave() }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef.value?.destroy()
            webViewRef.value = null
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    Column(modifier.fillMaxSize().background(Color(0xFF101116))) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF1A1C24)).padding(horizontal = 4.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { leave() }) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Close source reader")
            }
            Column(Modifier.weight(1f)) {
                Text(target.title, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text("${target.sourceName} · in-app source reader", color = Color(0xFF9A9BA8),
                    style = MaterialTheme.typography.labelSmall, maxLines = 1)
            }
            IconButton(onClick = { webViewRef.value?.reload() }) {
                Icon(Icons.Default.Refresh, contentDescription = "Reload chapter")
            }
        }
        if (progress.intValue in 1..99) {
            LinearProgressIndicator(
                progress = progress.intValue / 100f,
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }
        loadError.value?.let { error ->
            Text(error, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color(0xFFE0B66D), style = MaterialTheme.typography.bodySmall)
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { factoryContext ->
                WebView(factoryContext).apply {
                    webViewRef.value = this
                    settings.apply {
                        javaScriptEnabled = true // Required by JS-rendered manga readers.
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        setSupportZoom(true)
                        mediaPlaybackRequiresUserGesture = true
                        allowFileAccess = false
                        allowContentAccess = false
                        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        cacheMode = WebSettings.LOAD_DEFAULT
                        userAgentString = SourceReaderPolicy.BROWSER_USER_AGENT
                        setGeolocationEnabled(false)
                    }
                    runCatching { CookieManager.getInstance().setAcceptCookie(true) }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                        runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(this, true) }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val address = request.url.toString()
                            if (SourceReaderPolicy.isBlockedUrl(address) ||
                                SourceReaderPolicy.inAppUrl(address, target.sourceUrl) == null
                            ) {
                                loadError.value = "External links are blocked inside the reader."
                                return true
                            }
                            loadError.value = null
                            return false
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: WebResourceError
                        ) {
                            if (request.isForMainFrame) {
                                loadError.value = "Could not load this chapter: ${error.description}"
                            }
                        }

                        override fun onReceivedHttpError(
                            view: WebView,
                            request: WebResourceRequest,
                            errorResponse: android.webkit.WebResourceResponse
                        ) {
                            if (request.isForMainFrame) {
                                loadError.value = "Source returned HTTP ${errorResponse.statusCode} for this chapter."
                            }
                        }

                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
                            handler.cancel()
                            loadError.value = "The source presented an invalid HTTPS certificate."
                        }

                        @Deprecated("Deprecated for API 24+, kept for older devices")
                        override fun shouldOverrideUrlLoading(view: WebView, url: String?): Boolean {
                            if (SourceReaderPolicy.isBlockedUrl(url) ||
                                SourceReaderPolicy.inAppUrl(url, target.sourceUrl) == null
                            ) {
                                loadError.value = "External links are blocked inside the reader."
                                return true
                            }
                            return false
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView, newProgress: Int) {
                            progress.intValue = newProgress
                        }
                    }
                }
            },
            update = { view ->
                val requested = SourceReaderPolicy.inAppUrl(target.url, target.sourceUrl)
                if (requested != null && view.tag != requested) {
                    view.tag = requested
                    loadError.value = null
                    progress.intValue = 0
                    val headers = mutableMapOf(
                        "User-Agent" to SourceReaderPolicy.BROWSER_USER_AGENT,
                        "Accept-Language" to SourceReaderPolicy.ACCEPT_LANGUAGE,
                        "Referer" to target.sourceUrl
                    )
                    view.loadUrl(requested, headers)
                }
            }
        )
    }
}
