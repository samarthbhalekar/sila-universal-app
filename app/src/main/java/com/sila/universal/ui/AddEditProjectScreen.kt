package com.sila.universal.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.sila.universal.SilaApp
import com.sila.universal.net.PingResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val EXEC_URL = Regex("^https://script\\.google\\.com/(a/macros/[^/]+/|macros/)s/[A-Za-z0-9_-]+/(exec|dev)/?(\\?.*)?$")

/** Returns an error message, or null when the URL is a valid Apps Script Web App URL. */
fun validateExecUrl(url: String): String? {
    val u = url.trim()
    return when {
        u.isBlank() -> "Web App URL is required"
        !u.startsWith("https://") -> "URL must start with https://"
        !EXEC_URL.matches(u) -> "Expected https://script.google.com/macros/s/XXXX/exec"
        else -> null
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddEditProjectScreen(app: SilaApp, projectId: String?, onDone: () -> Unit) {
    val g = app.graph
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var icon by remember { mutableStateOf("dashboard") }
    var color by remember { mutableIntStateOf(0) }
    var nameErr by remember { mutableStateOf<String?>(null) }
    var urlErr by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var test by remember { mutableStateOf<PingResult?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(projectId) {
        projectId?.let { g.projects.get(it) }?.let {
            name = it.name; url = it.execUrl; description = it.description; icon = it.icon; color = it.color
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (projectId == null) "Add New Project" else "Edit Project") },
            navigationIcon = { IconButton(onClick = onDone) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).imePadding().padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProjectIconTile(icon, color, 64)
                Spacer(Modifier.size(14.dp))
                Text(name.ifBlank { "Project preview" }, style = MaterialTheme.typography.titleLarge)
            }
            OutlinedTextField(
                value = name, onValueChange = { name = it; nameErr = null },
                label = { Text("Project Name *") }, placeholder = { Text("SILA Facility Dashboard") },
                isError = nameErr != null, supportingText = { nameErr?.let { Text(it) } },
                singleLine = true, modifier = Modifier.fillMaxWidth().testTag("field_name"),
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it.trim(); urlErr = null; test = null },
                label = { Text("Apps Script Web App URL *") },
                placeholder = { Text("https://script.google.com/macros/s/XXXXX/exec") },
                isError = urlErr != null, supportingText = { urlErr?.let { Text(it) } },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                minLines = 2, modifier = Modifier.fillMaxWidth().testTag("field_url"),
            )
            OutlinedTextField(
                value = description, onValueChange = { description = it },
                label = { Text("Project Description") }, placeholder = { Text("e.g. Daily transition tracker for Worli sites") },
                minLines = 2, modifier = Modifier.fillMaxWidth().testTag("field_description"),
            )

            Text("Icon", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ProjectIcons.forEach { (key, _) ->
                    Box(
                        Modifier.clip(RoundedCornerShape(16.dp))
                            .border(if (key == icon) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else BorderStroke(0.dp, Color.Transparent), RoundedCornerShape(16.dp))
                            .clickable { icon = key }.padding(3.dp)
                    ) { ProjectIconTile(key, color, 44) }
                }
            }
            Text("Colour", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProjectColors.forEachIndexed { i, c ->
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).background(c).clickable { color = i }
                            .border(if (i == color) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    )
                }
            }

            test?.let {
                Card(Modifier.fillMaxWidth()) {
                    Text((if (it.reachable) "✅ " else "❌ ") + it.message, modifier = Modifier.padding(14.dp))
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    enabled = !testing,
                    onClick = {
                        urlErr = validateExecUrl(url)
                        if (urlErr == null) scope.launch { testing = true; test = g.api.ping(url); testing = false }
                    },
                    modifier = Modifier.weight(1f).height(52.dp),
                ) { if (testing) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text("Test URL") }
                Button(
                    onClick = {
                        nameErr = if (name.isBlank()) "Project name is required" else null
                        urlErr = validateExecUrl(url)
                        if (nameErr == null && urlErr == null) scope.launch {
                            val p = g.projects.save(projectId, name, url, description, icon, color)
                            test?.let { g.projects.setOfflineCapable(p.id, it.offlineCapable) }
                            g.syncNow(p.id)
                            withContext(Dispatchers.Main) { onDone() }   // navigation must run on the main thread
                        }
                    },
                    modifier = Modifier.weight(1f).height(52.dp).testTag("save_project"),
                ) { Text("Save") }
            }
            TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
            Text(
                "Sheet and Drive settings stay inside your Apps Script. The app never changes your script or URL.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
