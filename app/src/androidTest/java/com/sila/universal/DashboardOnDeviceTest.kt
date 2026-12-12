package com.sila.universal

import android.webkit.WebView
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sila.universal.ui.UiFlags
import com.sila.universal.web.WEBVIEW_TAG
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Runs on a real Android 14 emulator in CI: installs the APK, opens a dashboard in the WebView and
 * checks it fills the screen (regression test for the "only the top of the dashboard is visible" bug),
 * then uses Home to return to the main menu.
 */
@RunWith(AndroidJUnit4::class)
class DashboardOnDeviceTest {
    @get:Rule
    val rule = createEmptyComposeRule()
    private lateinit var scenario: ActivityScenario<MainActivity>
    private val app get() = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as SilaApp

    @Before
    fun setUp() {
        UiFlags.animations = false
        runBlocking {
            app.graph.db.projects().all().forEach { app.graph.projects.remove(it.id) }
            app.graph.projects.save(null, "Device Test", "https://script.google.com/macros/s/AKfycbDeviceTest/exec")
        }
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun tearDown() { scenario.close() }

    @Test
    fun dashboardWebView_fillsTheScreen_andHomeReturnsToMenu() {
        rule.waitUntil(15_000) { rule.onAllNodes(hasTestTag("project_Device Test")).fetchSemanticsNodes().isNotEmpty() }
        rule.waitUntil(15_000) { app.graph.connectivity.online.value }   // emulator has internet
        rule.onNodeWithTag("project_Device Test").performClick()
        rule.waitUntil(20_000) { rule.onAllNodes(hasTestTag(WEBVIEW_TAG)).fetchSemanticsNodes().isNotEmpty() }
        Thread.sleep(6_000) // let the page load

        var webH = 0; var rootH = 0; var innerH = -1
        val latch = CountDownLatch(1)
        scenario.onActivity { a ->
            val root = a.window.decorView
            val web = root.findViewWithTag<WebView>(WEBVIEW_TAG)
            webH = web.height; rootH = root.height
            web.evaluateJavascript("window.innerHeight") { v -> innerH = v.toDoubleOrNull()?.toInt() ?: -1; latch.countDown() }
        }
        latch.await(10, TimeUnit.SECONDS)
        println("SILA-TEST webViewHeight=$webH rootHeight=$rootH innerHeight=$innerH")
        assertTrue("WebView must fill the screen: $webH of $rootH px", webH > rootH * 0.75)
        assertTrue("Page viewport must be full height, was $innerH css px", innerH > 400)

        rule.onNodeWithTag("btn_home").performClick()
        rule.waitUntil(10_000) { rule.onAllNodes(hasText("Central Project Hub")).fetchSemanticsNodes().isNotEmpty() }
    }
}
