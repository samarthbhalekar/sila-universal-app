package com.sila.universal.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.print.PrintAttributes
import android.print.PrintManager
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.sila.universal.web.PrintJobs
import kotlin.math.roundToInt

enum class PaperSize(val label: String, val wMm: Int, val hMm: Int, val media: PrintAttributes.MediaSize) {
    A4("A4", 210, 297, PrintAttributes.MediaSize.ISO_A4),
    A3("A3", 297, 420, PrintAttributes.MediaSize.ISO_A3),
    A5("A5", 148, 210, PrintAttributes.MediaSize.ISO_A5),
    LETTER("Letter", 216, 279, PrintAttributes.MediaSize.NA_LETTER),
    LEGAL("Legal", 216, 356, PrintAttributes.MediaSize.NA_LEGAL),
}

private fun mmToPx(mm: Int) = (mm * 96 / 25.4).roundToInt()

/** Page geometry in CSS pixels for the chosen paper and orientation. */
fun pageSizePx(size: PaperSize, landscape: Boolean): Pair<Int, Int> {
    val w = mmToPx(if (landscape) size.hMm else size.wMm)
    val h = mmToPx(if (landscape) size.wMm else size.hMm)
    return w to h
}

/**
 * Adds print page settings to the report without changing its own formatting:
 * an @page rule (paper + orientation) for printing, and a screen-only "paper sheet" look with
 * page-break guides for the preview. The report's own @media print rules are left untouched.
 */
fun buildPreviewHtml(html: String, size: PaperSize, landscape: Boolean): String {
    val (w, h) = pageSizePx(size, landscape)
    val wMm = if (landscape) size.hMm else size.wMm
    val hMm = if (landscape) size.wMm else size.hMm
    val inject = """
        <meta name="viewport" content="width=${w + 40}">
        <style id="sila-print-setup">
          @page { size: ${wMm}mm ${hMm}mm; margin: 10mm; }
          @media screen {
            html { background: #6b7280 !important; }
            body { width: ${w}px !important; min-height: ${h}px; margin: 20px auto !important; box-sizing: border-box;
                   padding: 38px !important; background-color: #fff !important;
                   background-image: repeating-linear-gradient(to bottom, transparent 0, transparent ${h - 2}px, #9ca3af ${h - 2}px, #9ca3af ${h}px) !important;
                   box-shadow: 0 2px 14px rgba(0,0,0,.35); }
          }
        </style>
    """.trimIndent()
    val head = Regex("<head[^>]*>", RegexOption.IGNORE_CASE).find(html)
    return if (head != null) html.substring(0, head.range.last + 1) + inject + html.substring(head.range.last + 1)
    else "<head>$inject</head>$html"
}

/**
 * In-app Print Preview: full report, page size, portrait/landscape, zoom, page navigation.
 * "Select printer & print" opens Android's native print framework, which lists the printers
 * available to this phone (Wi-Fi / network printers via print services, Bluetooth or USB printers via
 * their maker's print service app, and "Save as PDF").
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrintPreviewScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val req = remember { PrintJobs.pending }
    var size by remember { mutableStateOf(PaperSize.A4) }
    var landscape by remember { mutableStateOf(false) }
    var sizeMenu by remember { mutableStateOf(false) }
    var pages by remember { mutableIntStateOf(1) }
    var page by remember { mutableIntStateOf(1) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var printed by remember { mutableStateOf(false) }

    Scaffold(topBar = {
        TopAppBar(
            title = {
                Column {
                    Text("Print Preview")
                    Text(req?.title ?: "", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        if (req == null) {
            Column(Modifier.padding(pad).padding(24.dp)) {
                Text("Nothing to print. Use the Print View option in a dashboard.")
                TextButton(onClick = onBack) { Text("Back") }
            }
            return@Scaffold
        }
        Column(Modifier.fillMaxSize().padding(pad)) {
            // ---- page setup row
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box {
                    OutlinedButton(onClick = { sizeMenu = true }, modifier = Modifier.testTag("page_size")) { Text("Page: ${size.label}") }
                    DropdownMenu(sizeMenu, onDismissRequest = { sizeMenu = false }) {
                        PaperSize.entries.forEach { s ->
                            DropdownMenuItem(text = { Text(s.label) }, onClick = { size = s; sizeMenu = false })
                        }
                    }
                }
                FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") },
                    modifier = Modifier.testTag("orientation_portrait"))
                FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") },
                    modifier = Modifier.testTag("orientation_landscape"))
                IconButton(onClick = { webView?.zoomOut() }) { Icon(Icons.Default.ZoomOut, "Zoom out") }
                IconButton(onClick = { webView?.zoomIn() }) { Icon(Icons.Default.ZoomIn, "Zoom in") }
            }

            // ---- the report
            Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
                AndroidView(
                    modifier = Modifier.fillMaxSize().testTag("print_preview"),
                    factory = { c ->
                        WebView(c).apply {
                            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                            settings.javaScriptEnabled = true      // page scripts are removed; used only to count pages
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.setSupportZoom(true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
                                override fun onPageFinished(view: WebView, url: String?) {
                                    val (_, h) = pageSizePx(size, landscape)
                                    view.evaluateJavascript("Math.max(1, Math.ceil((document.body.scrollHeight - 1) / $h))") { v ->
                                        pages = v?.toDoubleOrNull()?.toInt()?.coerceAtLeast(1) ?: 1
                                        page = 1
                                    }
                                }
                            }
                            webView = this
                        }
                    },
                )
                LaunchedEffect(size, landscape, webView) {
                    webView?.loadDataWithBaseURL(
                        req.baseUrl ?: "https://script.google.com/", buildPreviewHtml(req.html, size, landscape),
                        "text/html", "UTF-8", null,
                    )
                }
            }

            // ---- page navigation + print
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(enabled = page > 1, onClick = { page--; scrollToPage(webView, page, size, landscape) }) {
                    Icon(Icons.Default.ChevronLeft, "Previous page")
                }
                Text("Page $page of $pages", modifier = Modifier.testTag("page_info"))
                IconButton(enabled = page < pages, onClick = { page++; scrollToPage(webView, page, size, landscape) }) {
                    Icon(Icons.Default.ChevronRight, "Next page")
                }
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onBack) { Text("Cancel") }
            }
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Button(
                    onClick = {
                        val w = webView ?: return@Button
                        val pm = ctx.getSystemService(PrintManager::class.java)
                        val media = if (landscape) size.media.asLandscape() else size.media.asPortrait()
                        val attrs = PrintAttributes.Builder().setMediaSize(media).setColorMode(PrintAttributes.COLOR_MODE_COLOR).build()
                        val job = req.title.ifBlank { "Report" }
                        pm.print(job, w.createPrintDocumentAdapter(job), attrs)
                        printed = true
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp).testTag("print_button"),
                ) {
                    Icon(Icons.Default.Print, null); Spacer(Modifier.width(8.dp)); Text("Select printer & Print")
                }
                Text(
                    "Next screen is Android's print dialog: choose a Wi-Fi, network or Bluetooth printer (needs the printer's print service app) or Save as PDF.",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = {
                    runCatching { ctx.startActivity(Intent("android.settings.ACTION_PRINT_SETTINGS")) }
                }) { Text("Add / manage printers") }
                if (printed) Text("Print job sent to Android printing.", fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

private fun scrollToPage(w: WebView?, page: Int, size: PaperSize, landscape: Boolean) {
    val (_, h) = pageSizePx(size, landscape)
    w?.evaluateJavascript("window.scrollTo(0, ${(page - 1) * h + 20})", null)
}
