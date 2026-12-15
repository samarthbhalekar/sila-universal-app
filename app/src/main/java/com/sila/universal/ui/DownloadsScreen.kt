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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sila.universal.SilaApp
import com.sila.universal.data.DownloadEntity
import com.sila.universal.ui.theme.SilaRed
import com.sila.universal.web.openDownload
import com.sila.universal.web.shareDownload
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val dateFmt = SimpleDateFormat("dd MMM yyyy", Locale.getDefault())
private val timeFmt12 = SimpleDateFormat("hh:mm a", Locale.getDefault())

/** Human file type label from MIME type / extension. */
fun fileTypeLabel(d: DownloadEntity): String {
    val ext = d.fileName.substringAfterLast('.', "").lowercase()
    return when {
        d.mimeType == "application/pdf" || ext == "pdf" -> "PDF"
        ext in setOf("xlsx", "xls") || d.mimeType.contains("spreadsheet") || d.mimeType.contains("excel") -> "Excel"
        ext == "csv" || d.mimeType == "text/csv" -> "CSV"
        ext in setOf("docx", "doc") || d.mimeType.contains("word") -> "Word"
        d.mimeType.startsWith("image/") -> "Image"
        ext.isNotEmpty() -> ext.uppercase()
        else -> "File"
    }
}

/** Project-wise Download History: S.No, name, date, time, type and actions. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadsScreen(app: SilaApp, projectId: String, onBack: () -> Unit) {
    val g = app.graph
    val ctx = LocalContext.current
    val project by g.projects.observe(projectId).collectAsState(initial = null)
    val items by g.downloads.observe(projectId).collectAsState(initial = emptyList())
    var renameTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<DownloadEntity?>(null) }
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Download History", fontWeight = FontWeight.SemiBold)
                        Text(project?.name ?: "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            )
        },
        snackbarHost = { SnackbarHost(snack) },
    ) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).testTag("download_list"),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Text(
                    "${items.size} file(s) downloaded from this project. Files are kept on this phone for this project only.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (items.isEmpty()) item {
                Text("No downloads yet. Reports you download from this dashboard will appear here automatically.",
                    modifier = Modifier.padding(vertical = 24.dp))
            }
            itemsIndexed(items, key = { _, d -> d.id }) { i, d ->
                Card(Modifier.fillMaxWidth().testTag("download_${d.fileName}")) {
                    Column(Modifier.padding(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${i + 1}.", fontWeight = FontWeight.Bold, modifier = Modifier.width(32.dp))
                            Text(d.fileName, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f),
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                            StatusChip(fileTypeLabel(d), MaterialTheme.colorScheme.primary)
                        }
                        Spacer(Modifier.height(4.dp))
                        Row(Modifier.padding(start = 32.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text("Date: ${dateFmt.format(Date(d.createdAt))}", fontSize = 12.sp)
                            Text("Time: ${timeFmt12.format(Date(d.createdAt))}", fontSize = 12.sp)
                            Text(sizeLabel(d.sizeBytes), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (renameTarget?.id == d.id) {
                            InlineRename(d, onCancel = { renameTarget = null }) { newName, setError ->
                                scope.launch {
                                    runCatching { g.downloads.rename(d.id, newName) }
                                        .onSuccess { renameTarget = null; snack.showSnackbar("Renamed to ${it.fileName}") }
                                        .onFailure { setError(it.message ?: "Could not rename") }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth().padding(start = 20.dp), horizontalArrangement = Arrangement.End) {
                            IconButton(onClick = { openDownload(ctx, d) }) { Icon(Icons.Default.OpenInNew, "Open") }
                            IconButton(onClick = { renameTarget = d }, modifier = Modifier.testTag("rename_${d.fileName}")) {
                                Icon(Icons.Default.DriveFileRenameOutline, "Rename")
                            }
                            IconButton(onClick = {
                                scope.launch {
                                    val msg = runCatching { g.downloads.exportAgain(d.id); "Saved again to Downloads: ${d.fileName}" }
                                        .getOrElse { "Could not download: ${it.message}" }
                                    snack.showSnackbar(msg)
                                }
                            }, modifier = Modifier.testTag("redownload_${d.fileName}")) { Icon(Icons.Default.Download, "Download again") }
                            IconButton(onClick = { shareDownload(ctx, d) }) { Icon(Icons.Default.Share, "Share") }
                            IconButton(onClick = { deleteTarget = d }, modifier = Modifier.testTag("delete_${d.fileName}")) {
                                Icon(Icons.Default.Delete, "Delete", tint = SilaRed)
                            }
                        }
                    }
                }
            }
        }
    }

    deleteTarget?.let { d ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${d.fileName}?") },
            text = { Text("The file is removed from this project's Download History and from the phone storage managed by the app. Your Google Sheets and Drive are not touched.") },
            confirmButton = {
                Button(
                    onClick = { scope.launch { g.downloads.delete(d.id); deleteTarget = null; snack.showSnackbar("Deleted") } },
                    colors = ButtonDefaults.buttonColors(containerColor = SilaRed),
                    modifier = Modifier.testTag("delete_confirm"),
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
        )
    }
}

/** Inline rename editor (inside the file's card). The extension is kept automatically. */
@Composable
private fun InlineRename(d: DownloadEntity, onCancel: () -> Unit, onSave: (String, (String) -> Unit) -> Unit) {
    var name by remember(d.id) { mutableStateOf(d.fileName.substringBeforeLast('.', d.fileName)) }
    var err by remember(d.id) { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(start = 32.dp, top = 8.dp)) {
        OutlinedTextField(
            value = name, onValueChange = { name = it; err = null }, singleLine = true,
            label = { Text("New file name") }, isError = err != null,
            supportingText = { Text(err ?: "Extension .${d.fileName.substringAfterLast('.', "")} is kept") },
            modifier = Modifier.fillMaxWidth().testTag("rename_field"),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onSave(name) { err = it } }, modifier = Modifier.testTag("rename_confirm")) { Text("Save name") }
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    }
}

private fun sizeLabel(b: Long): String = when {
    b >= 1_048_576 -> String.format(Locale.US, "%.1f MB", b / 1_048_576.0)
    b >= 1024 -> "${b / 1024} KB"
    else -> "$b B"
}

