package com.sila.universal.ui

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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Logout
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.sila.universal.Sessions
import com.sila.universal.SilaApp
import com.sila.universal.data.ProjectEntity
import com.sila.universal.sync.SyncWorker
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    app: SilaApp,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onRun: (String) -> Unit,
    onOffline: (String) -> Unit,
    onSettings: () -> Unit,
) {
    val g = app.graph
    val projects by g.projects.projects.collectAsState(initial = emptyList())
    val online by g.connectivity.online.collectAsState()
    var query by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var logoutWarn by remember { mutableStateOf<Int?>(null) }
    var removeTarget by remember { mutableStateOf<Pair<ProjectEntity, Int>?>(null) }
    var exitTarget by remember { mutableStateOf<ProjectEntity?>(null) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SilaLogo(34)
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("SILA Universal", fontWeight = FontWeight.Bold)
                            Text("${projects.size} project(s)", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                },
                actions = {
                    OnlineChip(online)
                    IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "Menu") }
                    DropdownMenu(menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("Settings") }, leadingIcon = { Icon(Icons.Default.Settings, null) },
                            onClick = { menu = false; onSettings() })
                        DropdownMenuItem(text = { Text("Sync all now") }, leadingIcon = { Icon(Icons.Default.Sync, null) },
                            onClick = { menu = false; SyncWorker.enqueue(app); scope.launch { snack.showSnackbar(if (online) "Sync started" else "Will sync when internet returns") } })
                        DropdownMenuItem(text = { Text("Logout") }, leadingIcon = { Icon(Icons.Default.Logout, null) },
                            onClick = {
                                menu = false
                                scope.launch { logoutWarn = projects.sumOf { g.projects.openCount(it.id) } }
                            })
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add Google Script") })
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        val filtered = projects.filter { query.isBlank() || it.name.contains(query, true) || it.execUrl.contains(query, true) }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 96.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (projects.isEmpty()) {
                item { EmptyState(onAdd) }
            } else {
                item {
                    OutlinedTextField(
                        value = query, onValueChange = { query = it }, singleLine = true,
                        leadingIcon = { Icon(Icons.Default.Search, null) },
                        placeholder = { Text("Search saved projects") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                items(filtered, key = { it.id }) { p ->
                    ProjectCard(
                        app, p, online,
                        onRun = {
                            if (online) onRun(p.id)
                            else {
                                onOffline(p.id)
                            }
                        },
                        onEdit = { onEdit(p.id) },
                        onExit = { exitTarget = p },
                        onRemove = { scope.launch { removeTarget = p to g.projects.openCount(p.id) } },
                        onStatus = { onOffline(p.id) },
                    )
                }
            }
        }
    }

    logoutWarn?.let { pending ->
        AlertDialog(
            onDismissRequest = { logoutWarn = null },
            title = { Text("Logout") },
            text = {
                Text(
                    (if (pending > 0) "You have $pending unsynchronised record(s). They will stay safely on this device and sync after you log in again.\n\n" else "") +
                        "Logout ends all project sessions and clears Google web sign-in in this app. Saved projects, pending data and photos are kept."
                )
            },
            confirmButton = { Button(onClick = { scope.launch { Sessions.logoutAll(app); logoutWarn = null; snack.showSnackbar("Logged out") } }) { Text("Logout") } },
            dismissButton = { TextButton(onClick = { logoutWarn = null }) { Text("Cancel") } },
        )
    }

    exitTarget?.let { p ->
        AlertDialog(
            onDismissRequest = { exitTarget = null },
            title = { Text("Exit ${p.name}?") },
            text = { Text("Ends this project's sync session. Pending data and photos are kept on the device.") },
            confirmButton = { Button(onClick = { Sessions.exitProject(app, p.id); exitTarget = null }) { Text("Exit project") } },
            dismissButton = { TextButton(onClick = { exitTarget = null }) { Text("Cancel") } },
        )
    }

    removeTarget?.let { (p, pending) ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${p.name}?") },
            text = {
                Text(
                    "This only removes the project from this app. Your Apps Script, Google Sheets and Drive folders are NOT deleted. You can re-add the URL any time." +
                        if (pending > 0) "\n\n⚠ $pending unsynchronised record(s) and their photos will be lost from this device. Sync first if you need them." else ""
                )
            },
            confirmButton = {
                Button(onClick = { scope.launch { g.projects.remove(p.id); removeTarget = null; snack.showSnackbar("Project removed") } }) {
                    Text(if (pending > 0) "Remove anyway" else "Remove")
                }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun EmptyState(onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        SilaLogo(84)
        Spacer(Modifier.height(20.dp))
        Text("Welcome to SILA Universal", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add the Web App URL of any Google Apps Script project to open its live dashboard here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(20.dp))
        Button(onClick = onAdd) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add Google Script") }
    }
}

@Composable
private fun ProjectCard(
    app: SilaApp,
    p: ProjectEntity,
    online: Boolean,
    onRun: () -> Unit,
    onEdit: () -> Unit,
    onExit: () -> Unit,
    onRemove: () -> Unit,
    onStatus: () -> Unit,
) {
    val pending by app.graph.offline.openOpCount(p.id).collectAsState(initial = 0)
    val photos by app.graph.offline.pendingPhotoCount(p.id).collectAsState(initial = 0)
    var more by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(),
        elevation = CardDefaults.cardElevation(2.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(p.execUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { more = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(more, onDismissRequest = { more = false }) {
                    DropdownMenuItem(text = { Text("Edit") }, leadingIcon = { Icon(Icons.Default.Edit, null) }, onClick = { more = false; onEdit() })
                    DropdownMenuItem(text = { Text("Logout / Exit project") }, leadingIcon = { Icon(Icons.Default.Logout, null) }, onClick = { more = false; onExit() })
                    DropdownMenuItem(text = { Text("Sync now") }, leadingIcon = { Icon(Icons.Default.Sync, null) }, onClick = { more = false; SyncWorker.enqueue(app, p.id) })
                    DropdownMenuItem(text = { Text("Remove project") }, leadingIcon = { Icon(Icons.Default.Delete, null) }, onClick = { more = false; onRemove() })
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.offlineCapable) StatusChip("Offline-ready", MaterialTheme.colorScheme.primary)
                SyncChips(p.lastSyncStatus, pending, photos)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onRun, modifier = Modifier.weight(1f).height(48.dp)) {
                    Icon(Icons.Default.PlayArrow, null); Spacer(Modifier.width(6.dp))
                    Text(if (online) "RUN" else "RUN (offline)")
                }
                OutlinedButton(onClick = onStatus, modifier = Modifier.height(48.dp)) {
                    Icon(Icons.Default.Sync, null); Spacer(Modifier.width(6.dp)); Text("Sync status")
                }
            }
        }
    }
}
