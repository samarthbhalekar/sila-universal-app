package com.sila.universal.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sila.universal.SilaApp
import com.sila.universal.ui.LiveDot
import com.sila.universal.ui.theme.SilaAmber
import com.sila.universal.ui.theme.SilaGreen
import com.sila.universal.ui.theme.SilaGrey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Hosts that stay inside the app. Anything else (Drive files, Sheets, mail, phone…) opens outside. */
fun isInAppHost(host: String?): Boolean = host != null && (
    host == "script.google.com" ||
        host.endsWith(".googleusercontent.com") ||
        host == "accounts.google.com" ||
        host == "accounts.youtube.com" ||
        host == "www.google.com" ||
        host.endsWith(".gstatic.com")
    )

const val WEBVIEW_TAG = "dashboard_webview"

/**
 * Full-screen dashboard. The WebView fills all space between a slim toolbar (Back · Home · Refresh)
 * and the bottom of the screen; the toolbar can be hidden for an edge-to-edge view.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ProjectWebScreen(
    app: SilaApp,
    projectId: String,
    onExit: () -> Unit,
    onOffline: () -> Unit,
    onDownloads: () -> Unit = {},
    onPrint: () -> Unit = {},
) {
    val g = app.graph
    val ctx = LocalContext.current
    val project by g.projects.observe(projectId).collectAsState(initial = null)
    val online by g.connectivity.online.collectAsState()
    val syncing by g.syncing.collectAsState()
    val pending by g.offline.openOpCount(projectId).collectAsState(initial = 0)
    val photos by g.offline.pendingPhotoCount(projectId).collectAsState(initial = 0)
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var signInPage by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var fullScreen by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val bridge = remember(projectId) { NativeBridge(app, projectId, scope, onOffline, onPrint) }
    val downloadCount by g.downloads.count(projectId).collectAsState(initial = 0)

    LaunchedEffect(projectId) { g.projects.markOpened(projectId) }

    // ---------- <input type=file> (files / gallery / camera) ----------
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    var pendingChooser by remember { mutableStateOf<WebChromeClient.FileChooserParams?>(null) }
    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }

    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback; fileCallback = null
        val uris = mutableListOf<Uri>()
        if (res.resultCode == Activity.RESULT_OK) {
            res.data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri }
            if (uris.isEmpty()) res.data?.data?.let { uris += it }
            val cam = cameraFile
            if (uris.isEmpty() && cam != null && cam.length() > 0) uris += FileProvider.getUriForFile(ctx, ctx.packageName + ".files", cam)
        }
        cb?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    fun launchChooser(params: WebChromeClient.FileChooserParams) {
        val content = params.createIntent().apply {
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        val extras = mutableListOf<Intent>()
        val wantsImage = params.acceptTypes.isEmpty() || params.acceptTypes.any { it.isBlank() || it.startsWith("image") || it == "*/*" }
        cameraFile = null
        if (wantsImage && ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            val f = File(File(ctx.cacheDir, "capture").apply { mkdirs() }, "cap_${System.currentTimeMillis()}.jpg")
            cameraFile = f
            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
            extras += Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        // Camera first when the page asks for capture (e.g. <input accept="image/*" capture>)
        val intent = if (params.isCaptureEnabled && extras.isNotEmpty()) extras.first()
        else Intent.createChooser(content, "Choose file").apply {
            if (extras.isNotEmpty()) putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
        }
        try { chooser.launch(intent) } catch (e: Exception) { fileCallback?.onReceiveValue(null); fileCallback = null }
    }

    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        pendingChooser?.let { launchChooser(it) }
        pendingChooser = null
        pendingWebPermission?.let { req ->
            if (granted) req.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE)) else req.deny()
        }
        pendingWebPermission = null
    }
    fun cameraGranted() = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    LaunchedEffect(online) {
        bridge.pushStatus()
        if (online && error != null) { error = null; webView?.reload() }
    }
    LaunchedEffect(pending, photos) { bridge.pushStatus() }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onExit()
    }

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, webView) {
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> { webView?.onPause(); CookieManager.getInstance().flush() }
                Lifecycle.Event.ON_RESUME -> webView?.onResume()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            webView?.apply { stopLoading(); destroy() }
        }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).systemBarsPadding().imePadding()
    ) {
        AnimatedVisibility(!fullScreen) {
            Row(
                Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { val w = webView; if (w != null && w.canGoBack()) w.goBack() else onExit() }, modifier = Modifier.testTag("btn_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
                IconButton(onClick = onExit, modifier = Modifier.testTag("btn_home")) { Icon(Icons.Default.Home, "Main menu") }
                Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                    Text(project?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LiveDot(if (online) SilaGreen else SilaGrey, pulse = online)
                        Spacer(Modifier.width(5.dp))
                        Text(
                            (if (online) "Online" else "Offline") + when {
                                syncing -> " · Syncing…"
                                pending > 0 -> " · $pending pending"
                                photos > 0 -> " · $photos photos"
                                else -> ""
                            },
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = onDownloads, modifier = Modifier.testTag("btn_downloads")) {
                    BadgedBox(badge = { if (downloadCount > 0) Badge { Text(downloadCount.toString()) } }) {
                        Icon(Icons.Default.Download, "Downloads")
                    }
                }
                IconButton(onClick = { error = null; webView?.reload() }, modifier = Modifier.testTag("btn_refresh")) { Icon(Icons.Default.Refresh, "Refresh") }
                IconButton(onClick = { fullScreen = true }) { Icon(Icons.Default.Fullscreen, "Full screen") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Download history") }, onClick = { menu = false; onDownloads() })
                        DropdownMenuItem(text = { Text("Offline data & sync") }, onClick = { menu = false; onOffline() })
                        DropdownMenuItem(text = { Text("Sync now") }, onClick = { menu = false; g.syncNow(projectId) })
                        DropdownMenuItem(text = { Text("Open in Chrome") }, onClick = {
                            menu = false
                            project?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.execUrl))) } }
                        })
                        DropdownMenuItem(text = { Text("Back to main menu") }, onClick = { menu = false; onExit() })
                    }
                }
            }
        }
        if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth().height(2.dp))

        Box(Modifier.weight(1f).fillMaxWidth()) {
            val url = project?.execUrl
            if (url != null) key(reloadKey) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().testTag(WEBVIEW_TAG),
                    factory = { c ->
                        WebView(c).apply {
                            // The key fix: fill the space. With WRAP_CONTENT the Apps Script iframe
                            // (height:100%) collapsed and only the top of the dashboard was visible.
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            tag = WEBVIEW_TAG
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(false)
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                setSupportZoom(true)
                                builtInZoomControls = true
                                displayZoomControls = false
                                mediaPlaybackRequiresUserGesture = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                textZoom = 100
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            // Apps Script renders the app inside a googleusercontent.com iframe that needs cookies.
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            bridge.install(this)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val u = request.url
                                    if (u.scheme == "https" && isInAppHost(u.host)) return false
                                    if (u.scheme == "https" && Downloads.looksLikeDownload(u)) {
                                        scope.launch { downloadToHistory(app, projectId, u.toString(), view.settings.userAgentString, null, null) }
                                        return true
                                    }
                                    if (!request.isForMainFrame && u.scheme == "https") return false
                                    try {
                                        val i = if (u.scheme == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME).apply {
                                            addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null
                                        } else Intent(Intent.ACTION_VIEW, u)
                                        c.startActivity(i)
                                    } catch (e: Exception) {
                                        // nothing can handle it; stay on the page
                                    }
                                    return true
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    signInPage = Uri.parse(url ?: "").host == "accounts.google.com"
                                }

                                override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                                    canGoBack = view.canGoBack()
                                }

                                override fun onReceivedError(view: WebView, request: WebResourceRequest, err: WebResourceError) {
                                    if (request.isForMainFrame) error = "Could not load the dashboard (${err.description}). " +
                                        if (!g.connectivity.currentlyOnline()) "You are offline." else "Check the URL or try again."
                                }

                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, resp: WebResourceResponse) {
                                    if (request.isForMainFrame && resp.statusCode >= 400)
                                        error = "Server error ${resp.statusCode}. The Web App may not be deployed, or this account has no access."
                                }

                                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                    if (webView === view) webView = null
                                    (view.parent as? ViewGroup)?.removeView(view)
                                    view.destroy()
                                    reloadKey++
                                    return true
                                }
                            }

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView, newProgress: Int) { progress = newProgress }

                                override fun onShowFileChooser(view: WebView, cb: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                    fileCallback?.onReceiveValue(null)
                                    fileCallback = cb
                                    val wantsImage = params.acceptTypes.isEmpty() || params.acceptTypes.any { it.isBlank() || it.startsWith("image") || it == "*/*" }
                                    if (wantsImage && !cameraGranted()) {
                                        pendingChooser = params
                                        cameraPermission.launch(Manifest.permission.CAMERA)
                                    } else launchChooser(params)
                                    return true
                                }

                                override fun onPermissionRequest(request: PermissionRequest) {
                                    val host = request.origin.host
                                    val wantsCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in request.resources
                                    if (!wantsCamera || !(host == "script.google.com" || host?.endsWith(".googleusercontent.com") == true)) {
                                        request.deny(); return
                                    }
                                    if (cameraGranted()) request.grant(arrayOf(PermissionRequest.RESOURCE_VIDEO_CAPTURE))
                                    else { pendingWebPermission = request; cameraPermission.launch(Manifest.permission.CAMERA) }
                                }
                            }

                            setDownloadListener { dlUrl, ua, disposition, mime, _ ->
                                when {
                                    dlUrl.startsWith("data:") -> scope.launch {
                                        runCatching {
                                            val (m, bytes) = Downloads.decodeDataUrl(dlUrl)
                                            openDownload(app, g.downloads.record(projectId, null, m, bytes))
                                        }
                                    }
                                    dlUrl.startsWith("http") -> scope.launch { downloadToHistory(app, projectId, dlUrl, ua, disposition, mime) }
                                    // blob: links are handled by the page hook (Downloads.PAGE_HOOK)
                                    else -> {}
                                }
                            }
                            webView = this
                            if (g.connectivity.currentlyOnline()) loadUrl(url) else error = "You are offline."
                        }
                    },
                )
            }

            if (fullScreen) SmallFloatingActionButton(
                onClick = { fullScreen = false },
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White,
            ) { Icon(Icons.Default.FullscreenExit, "Show toolbar") }

            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                if (!online && error == null) Banner(
                    "Internet lost. Forms that use the SILA adapter keep saving on this phone and sync automatically.",
                    "Offline forms", onOffline,
                )
                if (signInPage) Banner(
                    "Google may block sign-in inside apps. If sign-in fails, open this dashboard in Chrome or ask for the Web App to be deployed with access 'Anyone' (with the dashboard's own login).",
                    "Open in Chrome", { project?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.execUrl))) } } },
                )
            }

            error?.let { msg ->
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = {
                        error = null
                        val w = webView
                        if (w == null || w.url.isNullOrEmpty() || w.url == "about:blank") project?.let { w?.loadUrl(it.execUrl) } else w.reload()
                    }) { Text("Retry") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOffline) { Text("Open offline mode") }
                    TextButton(onClick = onExit) { Text("Back to main menu") }
                }
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(8.dp).background(SilaAmber, RoundedCornerShape(14.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = Color.White, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (action != null) TextButton(onClick = onAction) { Text(action, color = Color.White, fontWeight = FontWeight.Bold) }
    }
}
