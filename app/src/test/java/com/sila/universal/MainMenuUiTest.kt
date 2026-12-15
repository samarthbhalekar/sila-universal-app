package com.sila.universal

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** UI flow on the JVM: main menu without login, add / edit / delete project, counter, persistence. */
@RunWith(AndroidJUnit4::class)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class MainMenuUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = rule.activity.application as TestApp

    private fun waitForText(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitGone(text: String) =
        rule.waitUntil(10_000) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }

    @Test
    fun mainMenuOpensDirectly_withoutAnyLogin() {
        rule.onNodeWithTag("app_title").assertIsDisplayed()
        rule.onNodeWithText("SAM").assertIsDisplayed()
        rule.onNodeWithTag("add_project").assertIsDisplayed()
        assertEquals(0, rule.onAllNodes(hasText("Password", substring = true, ignoreCase = true)).fetchSemanticsNodes().size)
        assertEquals(0, rule.onAllNodes(hasText("Sign in", ignoreCase = true)).fetchSemanticsNodes().size)
    }

    @Test
    fun addEditDeleteProject_andCounter() {
        // ---- add
        rule.onNodeWithTag("add_project").performClick()
        rule.onNodeWithTag("field_name").performTextInput("Transition Dashboard")
        rule.onNodeWithTag("field_url").performTextInput("https://script.google.com/macros/s/AKfycbTest123/exec")
        rule.onNodeWithTag("field_description").performTextInput("Worli sites")
        rule.onNodeWithTag("save_project").performClick()
        waitForText("All projects (1)")
        rule.onNodeWithTag("project_Transition Dashboard").assertIsDisplayed()
        val saved = runBlocking { app.graph.db.projects().all() }
        assertEquals(1, saved.size)                                   // persisted in Room
        assertEquals("Worli sites", saved[0].description)

        // ---- invalid URL is rejected
        rule.onNodeWithTag("add_project").performClick()
        rule.onNodeWithTag("field_name").performTextInput("Bad")
        rule.onNodeWithTag("field_url").performTextInput("https://example.com/page")
        rule.onNodeWithTag("save_project").performClick()
        waitForText("Expected https://script.google.com")
        rule.onNodeWithText("Cancel").performClick()
        waitForText("All projects (1)")

        // ---- edit
        rule.onNodeWithTag("more_Transition Dashboard").performClick()
        rule.onNodeWithTag("menu_edit").performClick()
        waitForText("Edit Project")
        rule.waitUntil(5_000) {
            rule.onAllNodes(hasTestTag("field_name") and hasText("Transition Dashboard")).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag("field_name").performTextClearance()
        rule.onNodeWithTag("field_name").performTextInput("Transition Tracker")
        rule.onNodeWithTag("save_project").performClick()
        waitForText("All projects (1)")
        rule.onNodeWithTag("project_Transition Tracker").assertIsDisplayed()

        // ---- delete
        rule.onNodeWithTag("more_Transition Tracker").performClick()
        rule.onNodeWithTag("menu_delete").performClick()
        rule.onNodeWithTag("confirm_delete").performClick()
        waitGone("Transition Tracker")
        assertTrue(runBlocking { app.graph.db.projects().all() }.isEmpty())
        waitForText("No projects yet")
    }
}
