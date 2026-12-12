package com.sila.universal.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sila.universal.SilaApp
import com.sila.universal.net.SilaApiClient
import com.sila.universal.sync.SyncWorker
import kotlinx.coroutines.launch

private val EXEC_URL = Regex("^https://script\\.google\\.com/(a/macros/[^/]+|macros)/s/[A-Za-z0-9_-]+/(exec|dev)/?(\\?.*)?$")

fun validateExecUrl(url: String): String? = when {
    url.isBlank() -> "Web App URL is required"
    !url.startsWith("https://") -> "URL must start with https://"
    !EXEC_URL.matches(url.trim()) -> "Expected https://script.google.com/macros/s/XXXX/exec"
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddEditProjectScreen(app: SilaApp, projectId: String?, onDone: () -> Unit) {
    val g = app.graph
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var nameErr by remember { mutableStateOf<String?>(null) }
    var urlErr by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<SilaApiClient.PingResult?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(projectId) {
        projectId?.let { g.projects.get(it) }?.let { name = it.name; url = it.execUrl }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (projectId == null) "Add Google Script" else "Edit project") },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            OutlinedTextField(
                value = name, onValueChange = { name = it; nameErr = null },
                label = { Text("Project Name") }, placeholder = { Text("SILA Facility Dashboard") },
                isError = nameErr != null, supportingText = { nameErr?.let { Text(it) } },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim(); urlErr = null; test = null },
                label = { Text("Google Apps Script Web App URL") },
                placeholder = { Text("https://script.google.com/macros/s/XXXXX/exec") },
                isError = urlErr != null, supportingText = { urlErr?.let { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                minLines = 2, modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Sheet and Drive folder settings stay inside your Apps Script – nothing else is needed here.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            test?.let {
                Card(Modifier.fillMaxWidth()) {
                    Text(
                        (if (it.reachable) "✅ " else "❌ ") + it.message,
                        modifier = Modifier.padding(14.dp), style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !testing,
                    onClick = {
                        urlErr = validateExecUrl(url)
                        if (urlErr == null) scope.launch {
                            testing = true; test = g.api.ping(url); testing = false
                        }
                    },
                    modifier = Modifier.weight(1f).height(50.dp),
                ) {
                    if (testing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Test URL")
                }
                Button(
                    onClick = {
                        nameErr = if (name.isBlank()) "Project name is required" else null
                        urlErr = validateExecUrl(url)
                        if (nameErr == null && urlErr == null) scope.launch {
                            val p = g.projects.save(projectId, name, url)
                            test?.let { g.projects.setOfflineCapable(p.id, it.offlineCapable) }
                            SyncWorker.enqueue(app, p.id)
                            onDone()
                        }
                    },
                    modifier = Modifier.weight(1f).height(50.dp),
                ) { Text("Save") }
            }
            TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            Spacer(Modifier.height(24.dp))
        }
    }
}
