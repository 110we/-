package com.kalidroid.ui.websec

import android.graphics.Bitmap
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.net.http.SslError
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class BrowserAuditEvent(
    val time: String,
    val kind: String,
    val detail: String
)

/**
 * Embedded Android System WebView browser with passive, privacy-preserving
 * request metadata observation. It never replays requests or injects payloads.
 */
@Composable
fun WebSecBrowserScreen() {
    val context = LocalContext.current
    var address by rememberSaveable { mutableStateOf("https://192.168.2.250/login.php") }
    var pageTitle by rememberSaveable { mutableStateOf("尚未打开网页") }
    var currentHost by rememberSaveable { mutableStateOf("") }
    var auditHost by rememberSaveable { mutableStateOf("") }
    var pageStatus by rememberSaveable { mutableStateOf("就绪") }
    var showEvents by rememberSaveable { mutableStateOf(false) }
    val events = remember { mutableStateListOf<BrowserAuditEvent>() }
    val webViewState = remember { mutableStateOf<WebView?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun addEvent(kind: String, detail: String, host: String? = null) {
        if (auditHost.isNotBlank() && host != null && !host.equals(auditHost, ignoreCase = true)) return
        mainHandler.post {
            val stamp = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
            events.add(0, BrowserAuditEvent(stamp, kind, detail.take(220)))
            while (events.size > 100) events.removeAt(events.lastIndex)
        }
    }

    fun navigate() {
        val raw = address.trim()
        if (raw.isEmpty()) return
        val candidate = if (raw.startsWith("http://", true) || raw.startsWith("https://", true)) raw else "https://$raw"
        val uri = runCatching { Uri.parse(candidate) }.getOrNull()
        if (uri == null || (uri.scheme != "http" && uri.scheme != "https") || uri.host.isNullOrBlank()) {
            pageStatus = "地址无效：仅允许 HTTP / HTTPS"
            return
        }
        address = uri.toString()
        pageStatus = "正在加载…"
        webViewState.value?.loadUrl(uri.toString())
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text("WebSec Browser", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Android System WebView · 被动请求观察 · 不自动发送测试载荷",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                label = { Text("网址 / 内网 IP") },
                placeholder = { Text("https://192.168.2.250/login.php") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { navigate() })
            )
            Button(onClick = { navigate() }, modifier = Modifier.padding(top = 8.dp)) {
                Text("打开")
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            TextButton(onClick = { webViewState.value?.goBack() }) { Text("后退") }
            TextButton(onClick = { webViewState.value?.goForward() }) { Text("前进") }
            TextButton(onClick = { webViewState.value?.reload() }) { Text("刷新") }
            TextButton(onClick = {
                auditHost = currentHost
                events.clear()
                pageStatus = if (auditHost.isBlank()) "请先打开目标网页" else "被动审计目标：$auditHost"
            }) { Text("设为审计目标") }
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(pageTitle, style = MaterialTheme.typography.titleSmall)
                Text(pageStatus, style = MaterialTheme.typography.bodySmall)
                Text(
                    if (auditHost.isBlank()) "审计范围：未设置（仅浏览）" else "审计范围：$auditHost",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { viewContext ->
                WebView(viewContext).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView?, title: String?) {
                            pageTitle = title?.take(120) ?: "网页"
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            url?.let {
                                address = it
                                currentHost = Uri.parse(it).host.orEmpty()
                            }
                            pageStatus = "页面加载中"
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            pageStatus = "页面已加载"
                            url?.let { currentHost = Uri.parse(it).host.orEmpty() }
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val uri = request?.url ?: return true
                            return uri.scheme != "http" && uri.scheme != "https"
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): android.webkit.WebResourceResponse? {
                            request?.let {
                                val uri = it.url
                                val path = uri.path.orEmpty().take(120)
                                addEvent("请求", "${it.method} $path", uri.host)
                            }
                            return null
                        }

                        override fun onReceivedHttpError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            errorResponse: android.webkit.WebResourceResponse?
                        ) {
                            if (request?.isForMainFrame == true) {
                                val host = request.url.host
                                addEvent("HTTP ${errorResponse?.statusCode ?: "?"}", request.url.path.orEmpty(), host)
                                pageStatus = "HTTP ${errorResponse?.statusCode ?: "错误"}"
                            }
                        }

                        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
                            handler?.cancel()
                            addEvent("TLS 错误", "证书验证失败；已阻止继续访问：${error?.primaryError ?: "unknown"}", error?.url?.let { Uri.parse(it).host })
                            pageStatus = "TLS 证书验证失败，连接已阻止"
                        }

                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
                            if (request?.isForMainFrame == true) {
                                addEvent("网络错误", error?.description?.toString() ?: "加载失败", request.url.host)
                                pageStatus = "加载失败：${error?.description ?: "网络错误"}"
                            }
                        }
                    }
                    webViewState.value = this
                }
            },
            update = { webViewState.value = it }
        )

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("被动事件：${events.size}", style = MaterialTheme.typography.labelMedium)
            Row {
                TextButton(onClick = { showEvents = !showEvents }) {
                    Text(if (showEvents) "收起事件" else "查看事件")
                }
                TextButton(onClick = { events.clear() }) { Text("清空") }
                TextButton(onClick = {
                    val report = buildString {
                        appendLine("WebSec Browser 被动观察报告")
                        appendLine("目标主机：${auditHost.ifBlank { currentHost.ifBlank { "未设置" } }}")
                        appendLine("事件数：${events.size}")
                        appendLine("说明：仅含请求方法/路径与主文档错误元数据，不含请求正文、Cookie、Authorization 或密码。")
                        appendLine()
                        events.forEach { appendLine("${it.time} [${it.kind}] ${it.detail}") }
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "WebSec 被动审计记录")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    context.startActivity(Intent.createChooser(send, "分享审计记录"))
                }) { Text("分享报告") }
            }
        }
        if (showEvents) {
            LazyColumn(modifier = Modifier.height(150.dp)) {
                items(events) { event ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text("${event.time} · ${event.kind}", style = MaterialTheme.typography.labelMedium)
                        Text(event.detail, style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider()
                    }
                }
            }
        }
        Text(
            "说明：仅记录目标主机的请求方法、路径和主文档错误状态；不读取请求正文、Cookie、Authorization 或密码。被动观察不能单独证明 SQL 注入是否存在。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewState.value?.apply {
                stopLoading()
                loadUrl("about:blank")
                clearHistory()
                removeAllViews()
                destroy()
            }
            webViewState.value = null
        }
    }
}
