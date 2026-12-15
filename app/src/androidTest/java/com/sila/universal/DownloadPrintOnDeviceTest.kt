package com.sila.universal

import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.sila.universal.ui.UiFlags
import com.sila.universal.web.NativeBridge
import com.sila.universal.web.PrintJobs
import com.sila.universal.web.PrintRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * On a real Android 14 emulator:
 *  1. A page with the same download/print code dashboards use (blob PDF download + window.open('') Print View)
 *     goes through the real WebView hooks and bridge → Download History + Print Preview hand-off.
 *  2. Print Preview opens Android's native print dialog (printer selection).
 */
@RunWith(AndroidJUnit4::class)
class DownloadPrintOnDeviceTest {
    @get:Rule
    val rule = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SilaApp
    private lateinit var pid: String

    @Before
    fun setUp() {
        UiFlags.animations = false
        runBlocking {
            app.graph.db.projects().all().forEach { app.graph.projects.remove(it.id) }
            pid = app.graph.projects.save(null, "Report Project", "https://script.google.com/macros/s/AKfycbReport/exec").id
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() { scenario.close() }

    private val testPage = """
        <html><head><title>Dashboard</title></head><body><h2>Dashboard</h2>
        <script>
          window.addEventListener('load', function () {
            setTimeout(function () {
              var b = new Blob(['%PDF-1.4 device test'], { type: 'application/pdf' });
              var a = document.createElement('a');
              a.href = URL.createObjectURL(b); a.download = 'Monthly-Report.pdf';
              document.body.appendChild(a); a.click();
              // FileSaver.js style: detached link + dispatchEvent
              setTimeout(function () {
                var x = new Blob(['PK excel bytes'], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' });
                var a2 = document.createElement('a');
                a2.href = URL.createObjectURL(x); a2.download = 'Attendance.xlsx';
                a2.dispatchEvent(new MouseEvent('click'));
              }, 300);
              // navigation to a blob the WebView treats as a download
              setTimeout(function () {
                var c = new Blob(['a,b\n1,2'], { type: 'application/octet-stream' });
                var f = document.createElement('iframe'); f.style.display = 'none';
                f.src = URL.createObjectURL(c); document.body.appendChild(f);
              }, 600);
              setTimeout(function () {
                var w = window.open('', '_blank');
                w.document.write('<html><head><title>Print View</title></head><body><h1>REPORT-MARKER</h1><table><tr><td>Row 1</td></tr></table></body></html>');
                w.document.close();
                w.print();
              }, 1200);
            }, 800);
          });
        </script></body></html>
    """.trimIndent()

    @Test
    fun dashboardDownloadAndPrintView_reachTheApp() {
        val printed = CountDownLatch(1)
        scenario.onActivity { a ->
            val web = WebView(a)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            val bridge = NativeBridge(
                app, pid, CoroutineScope(Dispatchers.Main), onOpenOffline = {},
                onOpenPrint = { printed.countDown() },
                origins = setOf("https://appassets.androidplatform.net"),
            )
            assertTrue("WebView must support the message bridge", bridge.install(web))
            web.setDownloadListener { u, ua, cd, m, _ -> bridge.onDownloadStart(u, ua, cd, m) }
            web.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                    if (request.url.host == "appassets.androidplatform.net")
                        WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(testPage.toByteArray()))
                    else null
            }
            a.addContentView(web, ViewGroup.LayoutParams(600, 600))
            web.loadUrl("https://appassets.androidplatform.net/dashboard.html")
        }

        assertTrue("Print View should reach the app", printed.await(30, TimeUnit.SECONDS))
        val req = PrintJobs.pending!!
        assertTrue(req.html.contains("REPORT-MARKER"))
        assertEquals("Print View", req.title)

        var list = emptyList<com.sila.universal.data.DownloadEntity>()
        for (i in 0 until 40) {
            list = runBlocking { app.graph.downloads.list(pid) }
            if (list.size >= 3) break
            Thread.sleep(500)
        }
        println("SILA-TEST downloads=" + list.map { it.fileName })
        val names = list.map { it.fileName }
        assertTrue("link download recorded: $names", "Monthly-Report.pdf" in names)
        assertTrue("FileSaver-style download recorded: $names", "Attendance.xlsx" in names)
        assertEquals("all three download styles recorded: $names", 3, list.size)
        assertTrue(File(list.first { it.fileName == "Monthly-Report.pdf" }.localPath).readText().startsWith("%PDF"))
    }

    @Test
    fun printPreview_opensAndroidPrinterSelection() {
        PrintJobs.pending = PrintRequest(
            pid,
            "<html><head><title>Print Test</title></head><body><h1>Facility Report</h1><table border=1><tr><td>Site</td><td>Status</td></tr></table></body></html>",
            "Facility Report", null,
        )
        scenario.onActivity { it.navController?.navigate("print") }
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("print_button")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(15_000) { rule.onAllNodes(hasText("Page 1 of", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("orientation_landscape").performClick()
        Thread.sleep(1500)
        rule.onNodeWithTag("print_button").performClick()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val shown = device.wait(Until.hasObject(By.pkg("com.android.printspooler")), 20_000)
        println("SILA-TEST printDialogShown=$shown")
        assertTrue("Android print dialog (printer selection) should open", shown)
        device.pressBack()
    }
}
