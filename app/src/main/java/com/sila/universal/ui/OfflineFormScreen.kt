package com.sila.universal.ui

import android.Manifest
import android.app.DatePickerDialog
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sila.universal.SilaApp
import com.sila.universal.data.PHOTO_TOKEN_PREFIX
import com.sila.universal.sync.SyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.UUID

/** Native form generated from the cached schema. Works fully offline. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineFormScreen(app: SilaApp, projectId: String, entity: String, recordId: String?, onDone: () -> Unit) {
    val g = app.graph
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val id = remember { recordId ?: ("R-" + UUID.randomUUID().toString()) }
    var fields by remember { mutableStateOf<List<FieldDef>>(emptyList()) }
    var label by remember { mutableStateOf(entity) }
    val values = remember { mutableStateMapOf<String, String>() }
    val newPhotos = remember { mutableStateMapOf<String, List<File>>() }
    val errors = remember { mutableStateListOf<String>() }
    var cameraFor by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(projectId, entity, recordId) {
        g.offline.schema(projectId, entity)?.let { fields = parseFields(it.fieldsJson); label = it.label }
        recordId?.let { g.offline.record(projectId, entity, it) }?.let { r ->
            val o = JSONObject(r.dataJson)
            o.keys().forEach { k -> values[k] = o.optString(k) }
        }
    }

    var pendingCameraField by remember { mutableStateOf<String?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) cameraFor = pendingCameraField
        pendingCameraField = null
    }
    fun openCamera(field: String) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) cameraFor = field
        else { pendingCameraField = field; permission.launch(Manifest.permission.CAMERA) }
    }

    cameraFor?.let { field ->
        val target = remember(field) { File(g.offline.photoDir(projectId), "${UUID.randomUUID()}.jpg") }
        CameraCapture(
            target = target,
            onCaptured = { f -> newPhotos[field] = (newPhotos[field] ?: emptyList()) + f; cameraFor = null },
            onCancel = { target.delete(); cameraFor = null },
        )
        return
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (recordId == null) "New – $label" else "Edit – $label") },
            navigationIcon = {
                IconButton(onClick = { newPhotos.values.flatten().forEach { it.delete() }; onDone() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                }
            },
        )
    }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (fields.isEmpty()) Text("Form definition not available on this device. Sync once while online.")
            fields.forEach { f ->
                val err = f.name in errors
                when (f.type) {
                    "photo", "image", "file" -> PhotoField(f, values[f.name].orEmpty(), newPhotos[f.name].orEmpty(), err) { openCamera(f.name) }
                    "checkbox", "boolean" -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = values[f.name] == "true", onCheckedChange = { values[f.name] = it.toString() })
                        Text(f.label + if (f.required) " *" else "")
                    }
                    "select", "dropdown" -> SelectField(f, values[f.name].orEmpty(), err) { values[f.name] = it; errors.remove(f.name) }
                    "date" -> {
                        Box {
                            OutlinedTextField(
                                value = values[f.name].orEmpty(), onValueChange = {}, readOnly = true,
                                label = { Text(f.label + if (f.required) " *" else "") }, isError = err,
                                placeholder = { Text("YYYY-MM-DD") }, modifier = Modifier.fillMaxWidth(),
                            )
                            Box(Modifier.matchParentSize().clickable {
                                val c = Calendar.getInstance()
                                DatePickerDialog(ctx, { _, y, m, d ->
                                    values[f.name] = "%04d-%02d-%02d".format(y, m + 1, d); errors.remove(f.name)
                                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
                            })
                        }
                    }
                    else -> OutlinedTextField(
                        value = values[f.name].orEmpty(),
                        onValueChange = { values[f.name] = it; errors.remove(f.name) },
                        label = { Text(f.label + if (f.required) " *" else "") },
                        isError = err,
                        supportingText = { if (err) Text("Required") },
                        singleLine = f.type != "textarea",
                        minLines = if (f.type == "textarea") 3 else 1,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = when (f.type) {
                                "number" -> KeyboardType.Decimal
                                "email" -> KeyboardType.Email
                                "tel", "phone" -> KeyboardType.Phone
                                else -> KeyboardType.Text
                            }
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Button(
                enabled = !saving && fields.isNotEmpty(),
                modifier = Modifier.fillMaxWidth().height(52.dp),
                onClick = {
                    errors.clear()
                    fields.filter { it.required }.forEach { f ->
                        val has = values[f.name].orEmpty().isNotBlank() || newPhotos[f.name].orEmpty().isNotEmpty()
                        if (!has) errors += f.name
                    }
                    if (errors.isEmpty()) scope.launch {
                        saving = true
                        val data = JSONObject()
                        fields.forEach { f ->
                            var v = values[f.name].orEmpty()
                            newPhotos[f.name].orEmpty().forEach { file ->
                                val token = g.offline.attachPhoto(projectId, entity, id, f.name, file)
                                v = if (v.isBlank()) token else "$v,$token"
                            }
                            data.put(f.name, if (f.type == "number") (v.toDoubleOrNull() ?: v) else v)
                        }
                        data.put("_clientUpdatedAt", System.currentTimeMillis())
                        g.offline.save(projectId, entity, id, data)
                        app.graph.syncNow(projectId)
                        saving = false
                        withContext(Dispatchers.Main) { onDone() }
                    }
                },
            ) { Text("Save") }
            Text(
                "Saved records are stored on this device with a unique transaction ID and sync automatically when internet is available.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
private fun PhotoField(f: FieldDef, existing: String, captured: List<File>, err: Boolean, onCapture: () -> Unit) {
    Column {
        Text(f.label + if (f.required) " *" else "", style = MaterialTheme.typography.bodyMedium,
            color = if (err) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        val existingCount = existing.split(",").count { it.isNotBlank() }
        if (existingCount > 0) Text(
            "$existingCount photo(s) already attached" + if (existing.contains(PHOTO_TOKEN_PREFIX)) " (waiting to upload)" else "",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            captured.forEach { file ->
                val bmp = remember(file) {
                    BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })?.asImageBitmap()
                }
                if (bmp != null) Image(bmp, null, Modifier.size(84.dp).clip(RoundedCornerShape(10.dp)), contentScale = ContentScale.Crop)
            }
        }
        OutlinedButton(onClick = onCapture) {
            Icon(Icons.Default.PhotoCamera, null); Spacer(Modifier.size(8.dp)); Text("Capture photo")
        }
    }
}

@Composable
private fun SelectField(f: FieldDef, value: String, err: Boolean, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, isError = err,
            label = { Text(f.label + if (f.required) " *" else "") },
            trailingIcon = { Text("▾") }, modifier = Modifier.fillMaxWidth(),
        )
        Box(Modifier.matchParentSize().clickable { open = true })
        DropdownMenu(open, onDismissRequest = { open = false }) {
            f.options.forEach { o -> DropdownMenuItem(text = { Text(o) }, onClick = { onSelect(o); open = false }) }
        }
    }
}
