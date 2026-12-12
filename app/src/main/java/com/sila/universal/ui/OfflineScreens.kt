package com.sila.universal.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sila.universal.SilaApp
import com.sila.universal.data.OpStatus
import com.sila.universal.data.PendingOpEntity
import com.sila.universal.sync.SyncWorker
import com.sila.universal.ui.theme.SilaAmber
import com.sila.universal.ui.theme.SilaRed
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val timeFmt = SimpleDateFormat("dd MMM HH:mm", Locale.getDefault())

/** Per-project hub: status, offline forms, pending queue with conflict handling, sync log. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineHubScreen(app: SilaApp, projectId: String, onBack: () -> Unit, onOpenEntity: (String) -> Unit, onOpenLive: () -> Unit) {
    val g = app.graph
    val project by g.projects.observe(projectId).collectAsState(initial = null)
    val online by g.connectivity.online.collectAsState()
    val schemas by g.offline.schemas(projectId).collectAsState(initial = emptyList())
    val ops by g.offline.openOps(projectId).collectAsState(initial = emptyList())
    val photos by g.offline.pendingPhotoCount(projectId).collectAsState(initial = 0)
    val logs by g.offline.logs(projectId).collectAsState(initial = emptyList())
    val synced by g.offline.recentSynced(projectId).collectAsState(initial = emptyList())
    val syncing by g.syncing.collectAsState()
    var showLog by remember { mutableStateOf(false) }
    var conflictOp by remember { mutableStateOf<PendingOpEntity?>(null) }
    var showLogin by remember { mutableStateOf(false) }
    var sessionUser by remember { mutableStateOf(g.secure.user(projectId)) }
    val scope = rememberCoroutineScope()

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(project?.name ?: "Project", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton(onClick = { app.graph.syncNow(projectId) }) { Icon(Icons.Default.Sync, "Sync now") } },
        )
    }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp)) {
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OnlineChip(online)
                            SyncChips(project?.lastSyncStatus ?: "", ops.size, photos)
                        }
                        Text("Pending records: ${ops.size}   •   Pending photos: $photos")
                        project?.let {
                            Text(
                                "Last sync: " + (if (it.lastSyncAt > 0) timeFmt.format(Date(it.lastSyncAt)) else "never") +
                                    (it.lastSyncMessage?.let { m -> " – $m" } ?: ""),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { app.graph.syncNow(projectId) }, enabled = online) { Text("Sync now") }
                            if (online) OutlinedButton(onClick = onOpenLive) { Text("Open live dashboard") }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (sessionUser != null) "Sync login: $sessionUser" else "Sync login: not signed in (only needed if the script uses PIN mode)",
                                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { showLogin = true }, enabled = online) { Text(if (sessionUser != null) "Change" else "Login") }
                        }
                        if (!online) Text("Offline – data you enter is saved on this device and syncs automatically when internet returns.",
                            style = MaterialTheme.typography.bodySmall, color = SilaAmber)
                    }
                }
            }

            item { SectionTitle("Offline forms") }
            if (schemas.isEmpty()) item {
                Text(
                    if (project?.offlineCapable == true) "No forms downloaded yet. Connect to the internet once and sync to download them."
                    else "This Apps Script has not enabled offline mode yet. Add SilaSync.gs and the SILA Offline Adapter to the script (see README) – the live dashboard still works online.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(schemas, key = { it.entity }) { s ->
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpenEntity(s.entity) }) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Description, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(12.dp))
                        Text(s.label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        Text("Open ›", color = MaterialTheme.colorScheme.primary)
                    }
                }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(if (syncing) "Pending queue · syncing…" else "Pending queue")
                    Spacer(Modifier.weight(1f))
                    if (ops.any { it.status == OpStatus.FAILED }) TextButton(
                        onClick = { scope.launch { g.offline.retryAllFailed(projectId); app.graph.syncNow(projectId) } },
                    ) { Text("Retry all failed") }
                }
            }
            if (ops.isEmpty()) item { Text("Nothing waiting. Everything is synced.", style = MaterialTheme.typography.bodyMedium) }
            items(ops, key = { it.seq }) { op -> OpRow(op, onResolve = { conflictOp = op }, onRetry = { scope.launch { g.offline.retryFailed(op.seq); app.graph.syncNow(projectId) } }) }

            if (synced.isNotEmpty()) {
                item { SectionTitle("Recently synced") }
                items(synced, key = { "done_" + it.seq }) { op -> OpRow(op, onResolve = {}, onRetry = {}) }
            }

            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Sync log")
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showLog = !showLog }) { Text(if (showLog) "Hide" else "Show") }
                }
            }
            if (showLog) items(logs, key = { it.id }) { l ->
                Text("${timeFmt.format(Date(l.at))}  ${l.level}  ${l.message}", style = MaterialTheme.typography.bodySmall,
                    color = if (l.level == "ERROR") SilaRed else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(vertical = 2.dp))
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    if (showLogin) {
        var user by remember { mutableStateOf("") }
        var pin by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf<String?>(null) }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { showLogin = false },
            title = { Text("Sync login") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(pin, { pin = it }, label = { Text("PIN") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                    msg?.let { Text(it, color = SilaRed, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(enabled = !busy && user.isNotBlank(), onClick = {
                    scope.launch {
                        busy = true
                        val p = project
                        if (p != null) try {
                            val res = g.api.call(p.execUrl, "authenticateUser",
                                JSONObject().put("username", user.trim()).put("pin", pin), null, g.secure.deviceId)
                            g.secure.saveSession(projectId, res.getString("token"), res.optString("user", user.trim()))
                            sessionUser = g.secure.user(projectId)
                            showLogin = false
                            app.graph.syncNow(projectId)
                        } catch (e: Exception) { msg = e.message ?: "Login failed" }
                        busy = false
                    }
                }) { Text("Login") }
            },
            dismissButton = { TextButton(onClick = { showLogin = false }) { Text("Cancel") } },
        )
    }

    conflictOp?.let { op ->
        AlertDialog(
            onDismissRequest = { conflictOp = null },
            title = { Text("Conflict: ${op.entity}") },
            text = {
                Column {
                    Text("This record was changed on the server after you edited it offline. Choose which version to keep. Nothing is overwritten until you decide.")
                    Spacer(Modifier.height(8.dp))
                    Text("Your version:", fontWeight = FontWeight.SemiBold)
                    Text(prettyData(op.dataJson), style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(6.dp))
                    Text("Server version:", fontWeight = FontWeight.SemiBold)
                    Text(prettyData(op.conflictServerJson?.let { JSONObject(it).optJSONObject("data")?.toString() } ?: "{}"), style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = { scope.launch { g.offline.resolveConflict(op.seq, keepServer = false); app.graph.syncNow(projectId); conflictOp = null } }) { Text("Use mine") }
            },
            dismissButton = {
                TextButton(onClick = { scope.launch { g.offline.resolveConflict(op.seq, keepServer = true); conflictOp = null } }) { Text("Keep server") }
            },
        )
    }
}

private fun prettyData(json: String): String = runCatching {
    val o = JSONObject(json)
    o.keys().asSequence().joinToString("\n") { k -> "$k: ${o.opt(k)}" }
}.getOrDefault(json)

@Composable
private fun OpRow(op: PendingOpEntity, onResolve: () -> Unit, onRetry: () -> Unit) {
    Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${op.op.uppercase()} • ${op.entity}", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                when (op.status) {
                    OpStatus.CONFLICT -> StatusChip("Conflict", SilaRed)
                    OpStatus.FAILED -> StatusChip("Failed", SilaRed)
                    OpStatus.IN_FLIGHT -> StatusChip("Syncing", MaterialTheme.colorScheme.primary)
                    OpStatus.DONE -> StatusChip("Synced", com.sila.universal.ui.theme.SilaGreen)
                    else -> StatusChip("Pending", SilaAmber)
                }
            }
            Text("${op.recordId.take(14)}…  ${timeFmt.format(Date(op.createdAt))}", style = MaterialTheme.typography.bodySmall)
            op.lastError?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = SilaRed) }
            if (op.status == OpStatus.CONFLICT) TextButton(onClick = onResolve) { Text("Resolve conflict") }
            if (op.status == OpStatus.FAILED) TextButton(onClick = onRetry) { Text("Retry") }
        }
    }
}

/** Locally available records for one entity (cached from server + created offline). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EntityListScreen(app: SilaApp, projectId: String, entity: String, onBack: () -> Unit, onOpen: (String?) -> Unit) {
    val g = app.graph
    val records by g.offline.records(projectId, entity).collectAsState(initial = emptyList())
    val schemas by g.offline.schemas(projectId).collectAsState(initial = emptyList())
    val schema = schemas.firstOrNull { it.entity == entity }
    val fields = remember(schema) { schema?.let { parseFields(it.fieldsJson) } ?: emptyList() }
    var toDelete by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(schema?.label ?: entity) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { onOpen(null) }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("New record") })
        },
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp)) {
            if (records.isEmpty()) item { Text("No records on this device yet.", modifier = Modifier.padding(8.dp)) }
            items(records, key = { it.recordId }) { r ->
                val data = remember(r.dataJson) { runCatching { JSONObject(r.dataJson) }.getOrDefault(JSONObject()) }
                val title = fields.filter { it.type != "photo" }.take(2).joinToString(" • ") { data.optString(it.name) }.ifBlank { r.recordId }
                Card(Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { onOpen(r.recordId) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(timeFmt.format(Date(r.updatedAt)), style = MaterialTheme.typography.bodySmall)
                        }
                        if (r.hasPendingChanges) StatusChip("Pending", SilaAmber)
                        else StatusChip("Synced", com.sila.universal.ui.theme.SilaGreen)
                        IconButton(onClick = { toDelete = r.recordId }) { Icon(Icons.Default.Delete, "Delete") }
                    }
                }
            }
        }
    }

    toDelete?.let { id ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text("Delete record?") },
            text = { Text("The delete is queued and sent to the server on the next sync (soft delete). Records that never reached the server are removed right away.") },
            confirmButton = { Button(onClick = { scope.launch { g.offline.delete(projectId, entity, id); app.graph.syncNow(projectId); toDelete = null } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } },
        )
    }
}

data class FieldDef(
    val name: String,
    val label: String,
    val type: String,
    val required: Boolean,
    val options: List<String>,
)

fun parseFields(json: String): List<FieldDef> = runCatching {
    val a = JSONArray(json)
    (0 until a.length()).map { i ->
        val f = a.getJSONObject(i)
        val opts = f.optJSONArray("options")
        FieldDef(
            name = f.getString("name"),
            label = f.optString("label", f.getString("name")),
            type = f.optString("type", "text").lowercase(),
            required = f.optBoolean("required"),
            options = if (opts == null) emptyList() else (0 until opts.length()).map { opts.getString(it) },
        )
    }.filter { !it.name.startsWith("_") }
}.getOrDefault(emptyList())
