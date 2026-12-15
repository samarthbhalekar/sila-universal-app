package com.sila.universal.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sila.universal.SilaApp
import com.sila.universal.data.ProjectEntity
import com.sila.universal.ui.theme.HeaderGradient
import com.sila.universal.ui.theme.SilaAmber
import com.sila.universal.ui.theme.SilaGreen
import com.sila.universal.ui.theme.SilaGrey
import com.sila.universal.ui.theme.SilaRed
import kotlinx.coroutines.launch

/** Main menu. Opens directly – there is no app login. */
@Composable
fun HomeScreen(
    app: SilaApp,
    onAdd: () -> Unit,
    onEdit: (String) -> Unit,
    onRun: (String) -> Unit,
    onOffline: (String) -> Unit,
    onSettings: () -> Unit,
    onDownloads: (String) -> Unit = {},
) {
    val g = app.graph
    val projects by g.projects.projects.collectAsState(initial = emptyList())
    val recent by g.projects.recent.collectAsState(initial = emptyList())
    val online by g.connectivity.online.collectAsState()
    val syncing by g.syncing.collectAsState()
    val pendingAll by g.offline.allOpenCount().collectAsState(initial = 0)
    val problems by g.offline.allProblemCount().collectAsState(initial = 0)
    var query by remember { mutableStateOf("") }
    var removeTarget by remember { mutableStateOf<Pair<ProjectEntity, Int>?>(null) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    Scaffold(
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onAdd,
                icon = { Icon(Icons.Default.Add, null) },
                text = { Text("Add New Project") },
                modifier = Modifier.testTag("add_project"),
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        val filtered = projects.filter {
            query.isBlank() || it.name.contains(query, true) || it.execUrl.contains(query, true) || it.description.contains(query, true)
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("main_menu"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "header") {
                Header(
                    total = projects.size, pending = pendingAll, problems = problems,
                    online = online, syncing = syncing,
                    onSettings = onSettings,
                    onSync = { g.syncNow(); scope.launch { snack.showSnackbar(if (online) "Syncing…" else "Offline – will sync automatically when internet returns") } },
                )
            }
            if (projects.isNotEmpty()) item(key = "search") {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true,
                    leadingIcon = { Icon(Icons.Default.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, "Clear") } },
                    placeholder = { Text("Search projects") },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().testTag("search"),
                )
            }
            if (query.isBlank() && recent.isNotEmpty()) {
                item(key = "recent_title") { SectionTitle("Recently opened") }
                item(key = "recent") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(recent, key = { "r_" + it.id }) { p -> RecentChip(p) { g.syncNow(p.id); onRun(p.id) } }
                    }
                }
            }
            if (projects.isEmpty()) {
                item(key = "empty") { EmptyState(onAdd) }
            } else {
                item(key = "all_title") {
                    SectionTitle(if (query.isBlank()) "All projects (${projects.size})" else "Results (${filtered.size})")
                }
                items(filtered, key = { it.id }) { p ->
                    ProjectCard(
                        app, p, online,
                        modifier = Modifier.animateItem(),
                        onOpen = { if (online) onRun(p.id) else onOffline(p.id) },
                        onEdit = { onEdit(p.id) },
                        onOffline = { onOffline(p.id) },
                        onDownloads = { onDownloads(p.id) },
                        onDelete = { scope.launch { removeTarget = p to g.projects.openCount(p.id) } },
                    )
                }
            }
        }
    }

    removeTarget?.let { (p, pending) ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Delete ${p.name}?") },
            text = {
                Text(
                    "Removes this project from the app only. Your Apps Script, Google Sheets and Drive folders are not touched, and you can add the URL again any time." +
                        if (pending > 0) "\n\n⚠ $pending record(s) not yet synced will be removed from this phone. Sync first if you need them." else ""
                )
            },
            confirmButton = {
                Button(
                    onClick = { scope.launch { g.projects.remove(p.id); removeTarget = null; snack.showSnackbar("Project deleted") } },
                    colors = ButtonDefaults.buttonColors(containerColor = SilaRed),
                    modifier = Modifier.testTag("confirm_delete"),
                ) { Text(if (pending > 0) "Delete anyway" else "Delete") }
            },
            dismissButton = { TextButton(onClick = { removeTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Header(total: Int, pending: Int, problems: Int, online: Boolean, syncing: Boolean, onSettings: () -> Unit, onSync: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(HeaderGradient).padding(18.dp)
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SilaLogo(42)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("SAM", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.testTag("app_title"))
                    Text("Central Script · All your Apps Script dashboards", color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
                }
                IconButton(onClick = onSettings) { Icon(Icons.Default.Settings, "Settings", tint = Color.White) }
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stat("Projects", total.toString(), Modifier.weight(1f).testTag("total_projects"))
                Stat("Pending", pending.toString(), Modifier.weight(1f))
                Stat("Issues", problems.toString(), Modifier.weight(1f))
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                LiveDot(if (online) SilaGreen else SilaGrey, pulse = online)
                Spacer(Modifier.width(8.dp))
                Text(if (online) "Online" else "Offline", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Spacer(Modifier.width(14.dp))
                Text(
                    when {
                        syncing -> "Syncing…"
                        problems > 0 -> "$problems need attention"
                        pending > 0 -> "$pending waiting to sync"
                        else -> "All synced"
                    },
                    color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp, modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onSync) {
                    Icon(Icons.Default.Sync, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White.copy(alpha = 0.10f)).padding(12.dp)) {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Text(label, color = Color.White.copy(alpha = 0.75f), fontSize = 12.sp)
    }
}

@Composable
fun LiveDot(color: Color, pulse: Boolean) {
    if (!UiFlags.animations) {
        Box(Modifier.size(10.dp).clip(RoundedCornerShape(50)).background(color)); return
    }
    val t = rememberInfiniteTransition(label = "dot")
    val a by t.animateFloat(1f, if (pulse) 0.35f else 1f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a")
    Box(Modifier.size(10.dp).alpha(a).clip(RoundedCornerShape(50)).background(color))
}

@Composable
private fun RecentChip(p: ProjectEntity, onClick: () -> Unit) {
    Card(
        Modifier.width(150.dp).clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(12.dp)) {
            ProjectIconTile(p.icon, p.color, 36)
            Spacer(Modifier.height(8.dp))
            Text(p.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
    }
}

@Composable
private fun EmptyState(onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        ProjectIconTile("dashboard", 0, 84)
        Spacer(Modifier.height(18.dp))
        Text("No projects yet", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Add the Web App URL of a Google Apps Script dashboard to open it here.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 24.dp),
        )
        Spacer(Modifier.height(18.dp))
        Button(onClick = onAdd) { Icon(Icons.Default.Add, null); Spacer(Modifier.width(8.dp)); Text("Add New Project") }
    }
}

@Composable
private fun ProjectCard(
    app: SilaApp,
    p: ProjectEntity,
    online: Boolean,
    modifier: Modifier,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onOffline: () -> Unit,
    onDownloads: () -> Unit,
    onDelete: () -> Unit,
) {
    val pending by app.graph.offline.openOpCount(p.id).collectAsState(initial = 0)
    val photos by app.graph.offline.pendingPhotoCount(p.id).collectAsState(initial = 0)
    var more by remember { mutableStateOf(false) }
    Card(
        modifier.fillMaxWidth().clickable(onClick = onOpen).testTag("project_${p.name}"),
        elevation = CardDefaults.cardElevation(1.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProjectIconTile(p.icon, p.color)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(p.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        p.description.ifBlank { p.execUrl.removePrefix("https://") },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                Box {
                    IconButton(onClick = { more = true }, modifier = Modifier.testTag("more_${p.name}")) { Icon(Icons.Default.MoreVert, "More") }
                    DropdownMenu(more, onDismissRequest = { more = false }) {
                        DropdownMenuItem(text = { Text("Edit project") }, leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = { more = false; onEdit() }, modifier = Modifier.testTag("menu_edit"))
                        DropdownMenuItem(text = { Text("Download history") }, leadingIcon = { Icon(Icons.Default.Download, null) },
                            onClick = { more = false; onDownloads() })
                        DropdownMenuItem(text = { Text("Offline data & sync") }, leadingIcon = { Icon(Icons.Default.CloudOff, null) },
                            onClick = { more = false; onOffline() })
                        DropdownMenuItem(text = { Text("Sync now") }, leadingIcon = { Icon(Icons.Default.Sync, null) },
                            onClick = { more = false; app.graph.syncNow(p.id) })
                        DropdownMenuItem(text = { Text("Delete project") }, leadingIcon = { Icon(Icons.Default.Delete, null) },
                            onClick = { more = false; onDelete() }, modifier = Modifier.testTag("menu_delete"))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (p.offlineCapable) StatusChip("Offline-ready", MaterialTheme.colorScheme.primary)
                else StatusChip("Online only", SilaGrey)
                SyncChips(p.lastSyncStatus, pending, photos)
                AnimatedVisibility(!online, enter = fadeIn(), exit = fadeOut()) { StatusChip("Offline", SilaAmber) }
            }
        }
    }
}
