package com.sila.universal

import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sila.universal.data.AppDatabase
import com.sila.universal.data.DownloadRepository
import com.sila.universal.ui.PaperSize
import com.sila.universal.ui.buildPreviewHtml
import com.sila.universal.ui.fileTypeLabel
import com.sila.universal.web.Downloads
import com.sila.universal.web.NativeBridge
import com.sila.universal.web.PrintJobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Project-wise Download Management + Print View hand-off. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34])
class DownloadAndPrintTest {
    private lateinit var app: TestApp
    private val g get() = app.graph

    @Before
    fun setUp() { app = ApplicationProvider.getApplicationContext() }

    private fun pdfDataUrl(text: String) =
        "data:application/pdf;base64," + Base64.encodeToString(("%PDF-1.4 $text").toByteArray(), Base64.NO_WRAP)

    @Test
    fun downloadsAreRecordedPerProject_andNeverMix() = runBlocking {
        val a = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val b = g.projects.save(null, "B", "https://script.google.com/macros/s/B/exec")
        g.downloads.record(a.id, "Monthly Report", "application/pdf", "a".toByteArray())
        g.downloads.record(a.id, "Attendance.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "x".toByteArray())
        g.downloads.record(b.id, "Monthly Report", "application/pdf", "b".toByteArray())

        val la = g.downloads.list(a.id); val lb = g.downloads.list(b.id)
        assertEquals(2, la.size); assertEquals(1, lb.size)
        assertTrue(la.all { it.projectId == a.id && it.localPath.contains("/downloads/${a.id}/") })
        assertEquals("b", File(lb[0].localPath).readText())
        assertEquals(setOf("Monthly Report.pdf", "Attendance.xlsx"), la.map { it.fileName }.toSet())
        assertEquals(setOf("PDF", "Excel"), la.map { fileTypeLabel(it) }.toSet())
    }

    @Test
    fun sameNameTwice_getsAUniqueStoredName() = runBlocking {
        val p = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val d1 = g.downloads.record(p.id, "Report.pdf", "application/pdf", "1".toByteArray())
        val d2 = g.downloads.record(p.id, "Report.pdf", "application/pdf", "2".toByteArray())
        assertEquals("Report.pdf", d1.fileName)
        assertEquals("Report (1).pdf", d2.fileName)
        assertEquals("1", File(d1.localPath).readText())
    }

    @Test
    fun unnamedDownload_getsProjectNameAndTime() = runBlocking {
        val p = g.projects.save(null, "Transition Dashboard", "https://script.google.com/macros/s/A/exec")
        val d1 = g.downloads.record(p.id, null, "application/pdf", "x".toByteArray())
        val d2 = g.downloads.record(p.id, "d31c4263-f6e0-4d27-be45-57d4e3c30bef.pdf", "application/pdf", "y".toByteArray())
        assertTrue(d1.fileName, d1.fileName.matches(Regex("Transition Dashboard \\d{4}-\\d{2}-\\d{2} \\d{2}-\\d{2}-\\d{2}\\.pdf")))
        assertTrue(d2.fileName, d2.fileName.startsWith("Transition Dashboard "))
    }

    @Test
    fun rename_changesTheRealStoredFile_andKeepsExtension() = runBlocking {
        val p = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val d = g.downloads.record(p.id, "Report.pdf", "application/pdf", "data".toByteArray())
        val r = g.downloads.rename(d.id, "June Facility Report")
        assertEquals("June Facility Report.pdf", r.fileName)
        assertTrue(File(r.localPath).exists())
        assertEquals("data", File(r.localPath).readText())
        assertFalse(File(d.localPath).exists())
        assertEquals("June Facility Report.pdf", g.downloads.get(d.id)!!.fileName)   // persisted
    }

    @Test
    fun delete_removesFileAndHistoryEntry() = runBlocking {
        val p = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val d = g.downloads.record(p.id, "Report.pdf", "application/pdf", "data".toByteArray())
        g.downloads.delete(d.id)
        assertFalse(File(d.localPath).exists())
        assertTrue(g.downloads.list(p.id).isEmpty())
    }

    @Test
    fun historySurvivesAppRestart() = runBlocking {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        ctx.deleteDatabase("dl_restart.db")
        val db1 = AppDatabase.build(ctx, "dl_restart.db")
        DownloadRepository(db1, ctx, false).record("P", "Kept.pdf", "application/pdf", "k".toByteArray())
        db1.close()
        val db2 = AppDatabase.build(ctx, "dl_restart.db")
        assertEquals("Kept.pdf", DownloadRepository(db2, ctx, false).list("P").single().fileName)
        db2.close()
    }

    @Test
    fun removingAProject_removesOnlyItsDownloads() = runBlocking {
        val a = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val b = g.projects.save(null, "B", "https://script.google.com/macros/s/B/exec")
        val da = g.downloads.record(a.id, "a.pdf", "application/pdf", "a".toByteArray())
        g.downloads.record(b.id, "b.pdf", "application/pdf", "b".toByteArray())
        g.projects.remove(a.id)
        assertTrue(g.downloads.list(a.id).isEmpty())
        assertFalse(File(da.localPath).exists())
        assertEquals(1, g.downloads.list(b.id).size)
    }

    @Test
    fun pageDownload_throughBridge_landsInThatProjectsHistory() = runBlocking {
        val p = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        val bridge = NativeBridge(app, p.id, CoroutineScope(Dispatchers.Main), onOpenOffline = {})
        val res = bridge.handle("saveFile", JSONObject().put("name", "Site Report").put("mime", "").put("dataUrl", pdfDataUrl("x"))) as JSONObject
        assertEquals("Site Report.pdf", res.getString("saved"))
        val d = g.downloads.list(p.id).single()
        assertTrue(File(d.localPath).readText().startsWith("%PDF"))
    }

    @Test
    fun printView_isHandedToThePreview() = runBlocking {
        val p = g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec")
        var opened = false
        val bridge = NativeBridge(app, p.id, CoroutineScope(Dispatchers.Main), onOpenOffline = {}, onOpenPrint = { opened = true })
        bridge.handle("print", JSONObject().put("html", "<html><head></head><body>REPORT</body></html>").put("title", "Daily Report").put("baseUrl", "https://n-1-script.googleusercontent.com/x"))
        assertTrue(opened)
        val req = PrintJobs.pending
        assertNotNull(req)
        assertEquals("Daily Report", req!!.title)
        assertEquals(p.id, req.projectId)
    }

    @Test
    fun previewHtml_setsPaperAndOrientation_butKeepsTheReport() {
        val html = "<html><head><style>.t{color:red}</style></head><body><table class='t'><tr><td>Row</td></tr></table></body></html>"
        val portrait = buildPreviewHtml(html, PaperSize.A4, landscape = false)
        val landscape = buildPreviewHtml(html, PaperSize.A4, landscape = true)
        assertTrue(portrait.contains("size: 210mm 297mm"))
        assertTrue(landscape.contains("size: 297mm 210mm"))
        assertTrue(portrait.contains("<table class='t'><tr><td>Row</td></tr></table>"))
        assertTrue(portrait.contains(".t{color:red}"))
        assertTrue(buildPreviewHtml("<p>no head</p>", PaperSize.LETTER, false).contains("<p>no head</p>"))
    }

    @Test
    fun downloadLinks_areRecognised() {
        fun u(s: String) = android.net.Uri.parse(s)
        assertTrue(Downloads.looksLikeDownload(u("https://drive.google.com/uc?export=download&id=abc")))
        assertTrue(Downloads.looksLikeDownload(u("https://docs.google.com/spreadsheets/d/abc/export?format=xlsx")))
        assertTrue(Downloads.looksLikeDownload(u("https://example.com/files/report.pdf")))
        assertFalse(Downloads.looksLikeDownload(u("https://script.google.com/macros/s/abc/exec")))
        assertFalse(Downloads.looksLikeDownload(u("https://drive.google.com/drive/folders/abc")))
        assertTrue(Downloads.looksLikeDownload(u("https://drive.google.com/file/d/1AbC_xyz-9/view?usp=drivesdk")))
    }

    @Test
    fun driveViewLink_becomesDirectDownload() {
        assertEquals("https://drive.google.com/uc?export=download&id=1AbC_xyz-9",
            Downloads.directDownloadUrl("https://drive.google.com/file/d/1AbC_xyz-9/view?usp=drivesdk"))
        assertEquals("https://example.com/a.pdf", Downloads.directDownloadUrl("https://example.com/a.pdf"))
    }

    @Test
    fun dataUrlDownloadStart_isRecorded() {
        val p = runBlocking { g.projects.save(null, "A", "https://script.google.com/macros/s/A/exec") }
        val bridge = NativeBridge(app, p.id, CoroutineScope(Dispatchers.Main), onOpenOffline = {})
        bridge.onDownloadStart(pdfDataUrl("nav"), null, null, "application/pdf")
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        var list = runBlocking { g.downloads.list(p.id) }
        for (i in 0 until 50) {
            if (list.isNotEmpty()) break
            Thread.sleep(100); org.robolectric.shadows.ShadowLooper.idleMainLooper()
            list = runBlocking { g.downloads.list(p.id) }
        }
        assertEquals(1, list.size)
        assertTrue(list[0].fileName.endsWith(".pdf"))
    }
}
