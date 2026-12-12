package com.sila.universal.web

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.webkit.CookieManager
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
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.sila.universal.Sessions
import com.sila.universal.SilaApp
import com.sila.universal.sync.SyncWorker
import com.sila.universal.ui.OnlineChip
import com.sila.universal.ui.SyncChips
import com.sila.universal.ui.theme.SilaAmber
import java.io.File

private fun isInAppHost(host: String?): Boolean = host != null && (
    host == "script.google.com" ||
        host.endsWith(".googleusercontent.com") ||
        host == "accounts.google.com" ||
        host == "accounts.youtube.com" ||
        host == "www.google.com" ||
        host.endsWith(".gstatic.com")
    )

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ProjectWebScreen(app: SilaApp, projectId: String, onExit: () -> Unit, onOffline: () -> Unit) {
    val g = app.graph
    val ctx = LocalContext.current
    val project by g.projects.observe(projectId).collectAsState(initial = null)
    val online by g.connectivity.online.collectAsState()
    val pending by g.offline.openOpCount(projectId).collectAsState(initial = 0)
    val photos by g.offline.pendingPhotoCount(projectId).collectAsState(initial = 0)
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    var signInPage by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    val scope = rememberCoroutineScope()
    val bridge = remember(projectId) { NativeBridge(app, projectId, scope, onOffline) }

    // ---- <input type=file> support (gallery/files + camera) ----
    var fileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    var cameraFile by remember { mutableStateOf<File?>(null) }
    val chooser = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val cb = fileCallback; fileCallback = null
        val data = res.data
        val uris = mutableListOf<Uri>()
        if (res.resultCode == Activity.RESULT_OK) {
            data?.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris += clip.getItemAt(i).uri }
            if (uris.isEmpty()) data?.data?.let { uris += it }
            val cam = cameraFile
            if (uris.isEmpty() && cam != null && cam.length() > 0) {
                uris += FileProvider.getUriForFile(ctx, ctx.packageName + ".files", cam)
            }
        }
        cb?.onReceiveValue(if (uris.isEmpty()) null else uris.toTypedArray())
    }

    LaunchedEffect(online) {
        bridge.pushStatus()
        if (online && error != null) { error = null; webView?.reload() }
    }
    LaunchedEffect(pending, photos) { bridge.pushStatus() }

    BackHandler {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack() else onExit()
    }

    // Pause/resume WebView timers with the screen lifecycle; destroy on leave.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, webView) {
        val obs = LifecycleEventObserver { _, ev ->
            when (ev) {
                Lifecycle.Event.ON_PAUSE -> webView?.onPause()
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

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text(project?.name ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OnlineChip(online)
                        SyncChips(project?.lastSyncStatus ?: "", pending, photos)
                    }
                }
            },
            navigationIcon = { IconButton(onClick = onExit) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Main menu") } },
            actions = {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Reload") }, onClick = { menu = false; error = null; webView?.reload() })
                    DropdownMenuItem(text = { Text("Offline forms & pending") }, onClick = { menu = false; onOffline() })
                    DropdownMenuItem(text = { Text("Sync now") }, onClick = { menu = false; SyncWorker.enqueue(app, projectId) })
                    DropdownMenuItem(text = { Text("Open in browser") }, onClick = {
                        menu = false
                        project?.let { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it.execUrl))) } }
                    })
                    DropdownMenuItem(text = { Text("Logout / Exit project") }, onClick = {
                        menu = false
                        Sessions.exitProject(app, projectId)
                        webView?.apply { clearHistory(); loadUrl("about:blank") }
                        onExit()
                    })
                }
            },
        )
    }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            val url = project?.execUrl
            if (url != null) key(reloadKey) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        WebView(c).apply {
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                databaseEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(false)
                                loadWithOverviewMode = true
                                useWideViewPort = true
                                builtInZoomControls = true
                                displayZoomControls = false
                                mediaPlaybackRequiresUserGesture = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            // Apps Script renders the app inside a googleusercontent.com iframe; it needs its cookies.
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            bridge.install(this)

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                    val u = request.url
                                    if (u.scheme == "https" && isInAppHost(u.host)) return false
                                    if (!request.isForMainFrame && u.scheme == "https") return false
                                    // Everything else (Drive files, Sheets, mailto:, tel:, intent:) opens outside.
                                    try {
                                        val i = if (u.scheme == "intent") Intent.parseUri(u.toString(), Intent.URI_INTENT_SCHEME).apply {
                                            addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null
                                        } else Intent(Intent.ACTION_VIEW, u)
                                        c.startActivity(i)
                                    } catch (e1: ActivityNotFoundException) {
                                    } catch (e2: Exception) {
                                    }
                                    return true
                                }

                                override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                    signInPage = Uri.parse(url ?: "").host == "accounts.google.com"
                                }

                                override fun onReceivedError(view: WebView, request: WebResourceRequest, err: WebResourceError) {
                                    if (request.isForMainFrame) error = "Could not load the Web App (${err.description}). " +
                                        if (!g.connectivity.currentlyOnline()) "You are offline." else "Check the URL or server."
                                }

                                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, resp: WebResourceResponse) {
                                    if (request.isForMainFrame && resp.statusCode >= 400)
                                        error = "Server error ${resp.statusCode}. The Web App may not be deployed or you may not have access."
                                }

                                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                    if (webView === view) webView = null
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
                                    val content = params.createIntent().apply {
                                        if (params.mode == FileChooserParams.MODE_OPEN_MULTIPLE) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                                    }
                                    val extras = mutableListOf<Intent>()
                                    val wantsImage = params.acceptTypes.any { it.isBlank() || it.startsWith("image") || it == "*/*" }
                                    val camGranted = ContextCompat.checkSelfPermission(c, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                                    cameraFile = null
                                    if (wantsImage && camGranted) {
                                        val f = File(File(c.cacheDir, "capture").apply { mkdirs() }, "cap_${System.currentTimeMillis()}.jpg")
                                        cameraFile = f
                                        val uri = FileProvider.getUriForFile(c, c.packageName + ".files", f)
                                        extras += Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, uri)
                                            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                                    }
                                    val chooserIntent = Intent.createChooser(content, "Select file").apply {
                                        if (extras.isNotEmpty()) putExtra(Intent.EXTRA_INITIAL_INTENTS, extras.toTypedArray())
                                    }
                                    return try { chooser.launch(chooserIntent); true } catch (e: Exception) {
                                        fileCallback = null; false
                                    }
                                }
                            }

                            setDownloadListener { dlUrl, _, _, _, _ ->
                                runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(dlUrl))) }
                            }
                            webView = this
                            if (g.connectivity.currentlyOnline()) loadUrl(url)
                            else error = "You are offline."
                        }
                    },
                )
            }

            if (progress in 1..99) LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())

            if (!online && error == null) Banner(
                "Internet lost. Forms in this page that use the SILA adapter will queue data on the device.",
                action = "Offline forms", onAction = onOffline, modifier = Modifier.align(Alignment.BottomCenter),
            )
            if (signInPage) Banner(
                "Google may block sign-in inside apps. If sign-in fails, use 'Open in browser', or deploy the Web App with access 'Anyone' and use the SILA login.",
                action = null, onAction = {}, modifier = Modifier.align(Alignment.BottomCenter),
            )

            error?.let { msg ->
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(msg, style = MaterialTheme.typography.bodyLarge)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { error = null; if (webView?.url.isNullOrEmpty() || webView?.url == "about:blank") project?.let { webView?.loadUrl(it.execUrl) } else webView?.reload() }) { Text("Retry") }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onOffline) { Text("Open offline mode") }
                }
            }
        }
    }
}

@Composable
private fun Banner(text: String, action: String?, onAction: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().background(SilaAmber).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = androidx.compose.ui.graphics.Color.White, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
        if (action != null) Button(onClick = onAction) { Text(action) }
    }
}
