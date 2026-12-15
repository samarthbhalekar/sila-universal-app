package com.sila.universal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.sila.universal.ui.DownloadsScreen
import com.sila.universal.ui.theme.SilaTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

/** Download History screen: S.No, name, date, time, type; Rename and Delete through the UI. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class DownloadsUiTest {
    @get:Rule
    val rule = createComposeRule()

    private fun waitText(t: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(t, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun listShowsDetails_andRenameDeleteWork() {
        val app = ApplicationProvider.getApplicationContext<TestApp>()
        val (pid, other) = runBlocking {
            val p = app.graph.projects.save(null, "Transition Dashboard", "https://script.google.com/macros/s/T/exec")
            val o = app.graph.projects.save(null, "Other", "https://script.google.com/macros/s/O/exec")
            app.graph.downloads.record(p.id, "Site Report.pdf", "application/pdf", "pdf".toByteArray())
            app.graph.downloads.record(o.id, "Other Project.pdf", "application/pdf", "o".toByteArray())
            p.id to o.id
        }
        rule.setContent { SilaTheme { DownloadsScreen(app, pid, onBack = {}) } }

        waitText("Site Report.pdf")
        rule.onNodeWithTag("download_Site Report.pdf").assertIsDisplayed()
        waitText("1.")
        waitText("Date:")
        waitText("Time:")
        waitText("PDF")
        assertEquals(0, rule.onAllNodes(hasText("Other Project.pdf")).fetchSemanticsNodes().size)   // separated

        // Rename
        rule.onNodeWithTag("rename_Site Report.pdf").performClick()
        rule.onNodeWithTag("rename_field").performTextClearance()
        rule.onNodeWithTag("rename_field").performTextInput("June Site Report")
        rule.onNodeWithTag("rename_confirm").performClick()
        waitText("June Site Report.pdf")
        val renamed = runBlocking { app.graph.downloads.list(pid).single() }
        assertEquals("June Site Report.pdf", renamed.fileName)
        assertTrue(File(renamed.localPath).exists())

        // Delete (wait until the list itself shows the new name, not just the snackbar)
        rule.waitUntil(10_000) { rule.onAllNodes(hasTestTag("delete_June Site Report.pdf")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("delete_June Site Report.pdf").performClick()
        rule.onNodeWithTag("delete_confirm").performClick()
        waitText("No downloads yet")
        assertTrue(runBlocking { app.graph.downloads.list(pid) }.isEmpty())
        assertEquals(1, runBlocking { app.graph.downloads.list(other) }.size)
    }
}
