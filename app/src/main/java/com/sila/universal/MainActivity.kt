package com.sila.universal

import android.os.Bundle
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.sila.universal.ui.AddEditProjectScreen
import com.sila.universal.ui.DownloadsScreen
import com.sila.universal.ui.PrintPreviewScreen
import com.sila.universal.ui.EntityListScreen
import com.sila.universal.ui.HomeScreen
import com.sila.universal.ui.OfflineFormScreen
import com.sila.universal.ui.OfflineHubScreen
import com.sila.universal.ui.SettingsScreen
import com.sila.universal.ui.theme.SilaTheme
import com.sila.universal.web.ProjectWebScreen

object Routes {
    const val HOME = "home"
    const val EDIT = "edit?id={id}"
    const val RUN = "run/{id}"
    const val OFFLINE = "offline/{id}"
    const val ENTITY = "entity/{id}/{entity}"
    const val FORM = "form/{id}/{entity}?recordId={recordId}"
    const val SETTINGS = "settings"
    const val DOWNLOADS = "downloads/{id}"
    const val PRINT = "print"

    fun downloads(id: String) = "downloads/$id"

    fun edit(id: String? = null) = if (id == null) "edit" else "edit?id=$id"
    fun run(id: String) = "run/$id"
    fun offline(id: String) = "offline/$id"
    fun entity(id: String, entity: String) = "entity/$id/${android.net.Uri.encode(entity)}"
    fun form(id: String, entity: String, recordId: String? = null) =
        "form/$id/${android.net.Uri.encode(entity)}" + (recordId?.let { "?recordId=${android.net.Uri.encode(it)}" } ?: "")
}

/** Session helpers. None of these touch saved projects, pending data, photos or Google data. */
object Sessions {
    /** Exit one project: drop its sync token. */
    fun exitProject(app: SilaApp, projectId: String) = app.graph.secure.clearSession(projectId)

    /** Full logout: drop every project token plus WebView cookies/storage (Google web sessions). */
    suspend fun logoutAll(app: SilaApp) {
        app.graph.db.projects().all().forEach { app.graph.secure.clearSession(it.id) }
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }
}

class MainActivity : ComponentActivity() {
    /** Exposed for on-device tests only. */
    internal var navController: androidx.navigation.NavHostController? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as SilaApp
        enableEdgeToEdge()
        setContent {
            var themeMode by remember { mutableStateOf(app.graph.secure.darkMode) }
            val systemDark = isSystemInDarkTheme()
            val dark = when (themeMode) { "dark" -> true; "light" -> false; else -> systemDark }
            LaunchedEffect(dark) {
                val t = android.graphics.Color.TRANSPARENT
                val style = if (dark) SystemBarStyle.dark(t) else SystemBarStyle.light(t, t)
                enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
            }
            SilaTheme(themeMode) {
                val nav = rememberNavController()
                navController = nav
                NavHost(nav, startDestination = Routes.HOME) {
                    composable(Routes.HOME) {
                        HomeScreen(
                            app = app,
                            onAdd = { nav.navigate(Routes.edit()) },
                            onEdit = { nav.navigate(Routes.edit(it)) },
                            onRun = { nav.navigate(Routes.run(it)) },
                            onOffline = { nav.navigate(Routes.offline(it)) },
                            onSettings = { nav.navigate(Routes.SETTINGS) },
                            onDownloads = { nav.navigate(Routes.downloads(it)) },
                        )
                    }
                    composable(
                        Routes.EDIT,
                        arguments = listOf(navArgument("id") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { e ->
                        AddEditProjectScreen(app, e.arguments?.getString("id"), onDone = { nav.popBackStack() })
                    }
                    composable(Routes.RUN) { e ->
                        val id = e.arguments?.getString("id") ?: return@composable
                        ProjectWebScreen(
                            app = app, projectId = id,
                            onExit = { nav.popBackStack(Routes.HOME, inclusive = false) },
                            onOffline = { nav.navigate(Routes.offline(id)) },
                            onDownloads = { nav.navigate(Routes.downloads(id)) },
                            onPrint = { nav.navigate(Routes.PRINT) { launchSingleTop = true } },
                        )
                    }
                    composable(Routes.OFFLINE) { e ->
                        val id = e.arguments?.getString("id") ?: return@composable
                        OfflineHubScreen(
                            app = app, projectId = id,
                            onBack = { nav.popBackStack() },
                            onOpenEntity = { ent -> nav.navigate(Routes.entity(id, ent)) },
                            onOpenLive = { nav.navigate(Routes.run(id)) { popUpTo(Routes.HOME) } },
                        )
                    }
                    composable(Routes.ENTITY) { e ->
                        val id = e.arguments?.getString("id") ?: return@composable
                        val ent = e.arguments?.getString("entity") ?: return@composable
                        EntityListScreen(
                            app = app, projectId = id, entity = ent,
                            onBack = { nav.popBackStack() },
                            onOpen = { rec -> nav.navigate(Routes.form(id, ent, rec)) },
                        )
                    }
                    composable(
                        Routes.FORM,
                        arguments = listOf(navArgument("recordId") { type = NavType.StringType; nullable = true; defaultValue = null }),
                    ) { e ->
                        val id = e.arguments?.getString("id") ?: return@composable
                        val ent = e.arguments?.getString("entity") ?: return@composable
                        OfflineFormScreen(app, id, ent, e.arguments?.getString("recordId"), onDone = { nav.popBackStack() })
                    }
                    composable(Routes.DOWNLOADS) { e ->
                        val id = e.arguments?.getString("id") ?: return@composable
                        DownloadsScreen(app, id, onBack = { nav.popBackStack() })
                    }
                    composable(Routes.PRINT) {
                        PrintPreviewScreen(onBack = { nav.popBackStack() })
                    }
                    composable(Routes.SETTINGS) {
                        SettingsScreen(app, themeMode, onThemeChange = { themeMode = it; app.graph.secure.darkMode = it }, onBack = { nav.popBackStack() })
                    }
                }
            }
        }
    }
}
