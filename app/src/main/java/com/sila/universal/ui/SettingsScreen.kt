package com.sila.universal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.sila.universal.BuildConfig
import com.sila.universal.Sessions
import kotlinx.coroutines.launch
import com.sila.universal.SilaApp
import com.sila.universal.sync.SyncWorker

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(app: SilaApp, themeMode: String, onThemeChange: (String) -> Unit, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    var done by remember { mutableStateOf(false) }
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Settings") },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState())) {
            SectionTitle("Appearance")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("light" to "Light", "dark" to "Dark", "system" to "System").forEach { (k, l) ->
                    FilterChip(selected = themeMode == k, onClick = { onThemeChange(k) }, label = { Text(l) })
                }
            }
            SectionTitle("Synchronisation")
            Text("Sync starts immediately when internet returns, after every offline save, and every 15 minutes in the background (Android may delay background runs to save battery).",
                style = MaterialTheme.typography.bodySmall)
            Button(onClick = { app.graph.syncNow() }, modifier = Modifier.padding(top = 8.dp)) { Text("Sync all projects now") }

            SectionTitle("Dashboard sign-in")
            Text("Each dashboard keeps its own login (cookies are saved). Use this to sign out of every dashboard on this phone. Projects and offline data are kept.",
                style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { scope.launch { Sessions.logoutAll(app); done = true } }, modifier = Modifier.padding(top = 8.dp)) {
                Text(if (done) "Signed out ✓" else "Sign out of all dashboards")
            }

            SectionTitle("Offline mode for your Apps Script")
            Text(
                "The live dashboard works for any Web App URL. For offline data entry, the Apps Script project must include " +
                    "SilaSync.gs and the SILA Offline Adapter (shipped with this app's source in the apps-script folder) and be " +
                    "deployed with access 'Anyone'. Your Sheet and Drive folder settings stay in the script.",
                style = MaterialTheme.typography.bodySmall,
            )

            SectionTitle("About")
            Text("SAM – Central Script ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
            Text("Device ID: ${app.graph.secure.deviceId.take(8)}…", style = MaterialTheme.typography.bodySmall)
        }
    }
}
