package com.expressive.music.ui.settings

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.expressive.music.data.net.Http
import kotlinx.coroutines.delay

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DeezerLoginDialog(
    onArl: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var detected by remember { mutableStateOf(false) }

    fun checkCookies() {
        if (detected) return
        val cookie = runCatching {
            CookieManager.getInstance().getCookie("https://www.deezer.com")
        }.getOrNull().orEmpty()
        val arl = Regex("""(?:^|;\s*)arl=([^;]+)""").find(cookie)?.groupValues?.getOrNull(1)
        if (!arl.isNullOrBlank()) {
            detected = true
            onArl(Uri.decode(arl))
        }
    }

    LaunchedEffect(Unit) {
        while (!detected) {
            checkCookies()
            delay(700)
        }
    }

    WebDialog(title = "Вход в Deezer", onDismiss = onDismiss) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = Http.BROWSER_USER_AGENT
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            checkCookies()
                        }
                    }
                    loadUrl("https://www.deezer.com/login")
                    webView = this
                }
            },
            update = { view -> webView = view },
        )
        if (!detected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator()
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun VkLoginDialog(
    onToken: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var detected by remember { mutableStateOf(false) }

    fun checkUrl(url: String?) {
        if (detected || url.isNullOrBlank()) return
        val fragment = url.substringAfter('#', "")
        val query = url.substringAfter('?', "").substringBefore('#')
        val raw = Regex("""(?:^|&)access_token=([^&]+)""")
            .find(fragment)
            ?.groupValues?.getOrNull(1)
            ?: Regex("""(?:^|&)access_token=([^&]+)""")
                .find(query)
                ?.groupValues?.getOrNull(1)
        if (!raw.isNullOrBlank()) {
            detected = true
            onToken(Uri.decode(raw))
        }
    }

    WebDialog(title = "Вход в VK Музыку", onDismiss = onDismiss) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.userAgentString = Http.BROWSER_USER_AGENT
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            view: WebView?,
                            url: String?,
                        ): Boolean {
                            checkUrl(url)
                            return detected
                        }

                        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                            super.onPageStarted(view, url, favicon)
                            checkUrl(url)
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            checkUrl(url)
                            view?.evaluateJavascript("window.location.href") { value ->
                                checkUrl(value?.trim('"')?.replace("\\/", "/"))
                            }
                        }
                    }
                    loadUrl(
                        "https://oauth.vk.com/authorize" +
                            "?client_id=51778446" +
                            "&scope=audio,offline" +
                            "&redirect_uri=https://oauth.vk.com/blank.html" +
                            "&display=mobile&response_type=token&v=5.199",
                    )
                }
            },
        )
    }
}

@Composable
private fun WebDialog(
    title: String,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 8.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) { Text("Закрыть") }
                }
                Box(modifier = Modifier.weight(1f)) {
                    content()
                }
            }
        }
    }
}