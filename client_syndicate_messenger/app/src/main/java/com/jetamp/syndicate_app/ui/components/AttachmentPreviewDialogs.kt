package com.jetamp.syndicate_app.ui.components

import android.graphics.Bitmap
import android.content.Intent
import android.webkit.CookieManager
import android.util.Size
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import com.jetamp.syndicate_app.ui.theme.SyndicColors
import com.jetamp.syndicate_app.ui.theme.SyndicShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.pdf.SandboxedPdfLoader

@Composable
internal fun SandboxedWebPreviewDialog(url: String, onDismiss: () -> Unit) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var pageLoading by remember(url) { mutableStateOf(true) }
    var pageError by remember(url) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    fun openInBrowser() {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { pageError = "Tidak ada browser yang bisa membuka tautan ini." }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 18.dp)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.Canvas)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = if (webView?.canGoBack() == true) Icons.AutoMirrored.Filled.ArrowBack else Icons.Default.OpenInBrowser,
                    contentDescription = "Kembali",
                    tint = SyndicColors.Ice,
                    modifier = Modifier.size(21.dp).clip(CircleShape).clickableIf(true) {
                        if (webView?.canGoBack() == true) webView?.goBack() else openInBrowser()
                    }
                )
                Text(
                    text = url,
                    color = SyndicColors.MutedIce,
                    fontSize = 12.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup pratinjau",
                    tint = SyndicColors.Ice,
                    modifier = Modifier.size(22.dp).clip(CircleShape).clickableIf(true, onDismiss)
                )
            }
            AndroidView(
                modifier = Modifier.fillMaxSize().clip(SyndicShapes.Field),
                factory = { context ->
                    WebView(context).apply {
                        settings.apply {
                            // Renderer is isolated by Android WebView; allow page
                            // scripts so modern pages can render, while storage,
                            // file/content access, popups, and mixed content stay off.
                            javaScriptEnabled = true
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(false)
                            domStorageEnabled = false
                            databaseEnabled = false
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            if (android.os.Build.VERSION.SDK_INT >= 26) safeBrowsingEnabled = true
                        }
                        CookieManager.getInstance().setAcceptCookie(false)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
                        webViewClient = object : WebViewClient() {
                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                pageLoading = true
                                pageError = null
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                pageLoading = false
                            }

                            override fun onReceivedError(
                                view: WebView,
                                request: WebResourceRequest,
                                error: android.webkit.WebResourceError
                            ) {
                                if (request.isForMainFrame) {
                                    pageLoading = false
                                    pageError = "Pratinjau tidak dapat dimuat. Buka tautan di browser."
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                request.url.scheme !in setOf("http", "https")

                            @Suppress("DEPRECATION")
                            override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean =
                                android.net.Uri.parse(url).scheme !in setOf("http", "https")

                            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                                if (request.url.scheme in setOf("http", "https")) return null
                                return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), "".byteInputStream())
                            }
                        }
                        setBackgroundColor(android.graphics.Color.rgb(5, 11, 22))
                        loadUrl(url)
                    }.also { webView = it }
                }
            )
            if (pageLoading || pageError != null) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (pageLoading) CircularProgressIndicator(color = SyndicColors.Ice)
                    pageError?.let { error ->
                        Text(error, color = SyndicColors.Ice, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Buka di browser",
                            color = SyndicColors.Ice,
                            modifier = Modifier.clip(CircleShape)
                                .background(Color(0xFF087FE5)).clickableIf(true, ::openInBrowser)
                                .padding(horizontal = 18.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView?.apply {
                stopLoading()
                webChromeClient = null
                webViewClient = WebViewClient()
                loadUrl("about:blank")
                removeAllViews()
                destroy()
            }
        }
    }
}

@Composable
internal fun PdfAttachmentPreviewDialog(file: File, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var pageCount by remember(file.absolutePath) { mutableStateOf<Int?>(null) }
    var pdfDocument by remember(file.absolutePath) { mutableStateOf<androidx.pdf.PdfDocument?>(null) }
    LaunchedEffect(file.absolutePath) {
        val loaded = runCatching {
            SandboxedPdfLoader(context.applicationContext, Dispatchers.IO)
                .openDocument(Uri.fromFile(file), password = null)
        }.getOrNull()
        pdfDocument = loaded
        pageCount = loaded?.pageCount ?: 0
    }
    DisposableEffect(file.absolutePath) {
        onDispose {
            pdfDocument?.close()
            pdfDocument = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 22.dp)
                .clip(SyndicShapes.Sheet)
                .background(SyndicColors.Canvas)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(file.name, color = SyndicColors.Ice, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    Text(pageCount?.let { if (it > 0) "$it halaman" else "PDF tidak dapat dibuka" } ?: "Membuka PDF…", color = SyndicColors.MutedIce, fontSize = 12.sp)
                }
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Tutup pratinjau PDF",
                    tint = SyndicColors.Ice,
                    modifier = Modifier.size(24.dp).clip(CircleShape).clickableIf(true, onDismiss)
                )
            }
            when {
                pageCount == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = SyndicColors.Accent)
                }
                pageCount == 0 -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("PDF tidak dapat dibuka", color = SyndicColors.MutedIce)
                }
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(pageCount ?: 0) { pageIndex ->
                        pdfDocument?.let { PdfPage(document = it, pageIndex = pageIndex) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PdfPage(document: androidx.pdf.PdfDocument, pageIndex: Int) {
    var bitmap by remember(document, pageIndex) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(document, pageIndex) { mutableStateOf(false) }
    LaunchedEffect(document, pageIndex) {
        val rendered = runCatching {
            withContext(Dispatchers.IO) {
                val info = document.getPageInfo(pageIndex)
                val width = 1100
                val height = (width.toFloat() * info.height / info.width).toInt().coerceAtLeast(1)
                document.getPageBitmapSource(pageIndex).use { source ->
                    source.getBitmap(Size(width, height))
                }
            }
        }.getOrNull()
        bitmap = rendered
        failed = rendered == null
    }
    val image = bitmap
    if (image == null && failed) {
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp).clip(SyndicShapes.Field).background(SyndicColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) { Text("Halaman PDF tidak dapat dirender", color = SyndicColors.MutedIce) }
    } else if (image == null) {
        Box(
            modifier = Modifier.fillMaxWidth().height(180.dp).clip(SyndicShapes.Field).background(SyndicColors.SurfaceElevated),
            contentAlignment = Alignment.Center
        ) { CircularProgressIndicator(color = SyndicColors.Accent, modifier = Modifier.size(24.dp)) }
    } else {
        Image(
            bitmap = image.asImageBitmap(),
            contentDescription = "Halaman ${pageIndex + 1}",
            modifier = Modifier.fillMaxWidth().clip(SyndicShapes.Field),
            contentScale = androidx.compose.ui.layout.ContentScale.FillWidth
        )
    }
}

private fun Modifier.clickableIf(enabled: Boolean, onClick: () -> Unit): Modifier =
    if (enabled) clickable(onClick = onClick) else this
