package com.example.storagelens.ui

import android.content.ClipData
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.storagelens.data.*
import com.example.storagelens.util.*

@Composable
internal fun CleanupReviewScreen(state: StorageUiState, vm: StorageViewModel, initialMode: String) {
    var mode by rememberSaveable(initialMode) { mutableStateOf(initialMode) }
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf("Largest") }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var confirmation by remember { mutableStateOf<List<ScannedFile>?>(null) }
    var details by remember { mutableStateOf<ScannedFile?>(null) }
    val suggested = remember(state.files, state.safeCandidates, state.apkCandidates, state.duplicateGroups) { state.safeDeletePaths }
    val duplicatePaths = remember(state.duplicateGroups) { state.duplicateGroups.flatMap { it.files }.map { it.path }.toSet() }
    val duplicateKeepers = remember(state.duplicateGroups) { duplicatePaths - state.duplicateDeletePaths }
    val reasonByPath = remember(state.safeCandidates, state.apkCandidates) {
        state.safeCandidates.associate { it.file.path to it.reason } + state.apkCandidates.associate { it.file.path to it.status.label }
    }
    val shown = remember(state.files, state.reviewCandidates, mode, query, sort, suggested, duplicatePaths) {
        val reviewPaths = state.reviewCandidates.filter { it.kind.label == mode }.map { it.file.path }.toSet()
        state.files.asSequence().filter { file ->
            when (mode) {
                "Suggested" -> file.path in suggested
                "Duplicates" -> file.path in duplicatePaths
                "APKs" -> file.category == FileCategory.APK
                "All" -> true
                else -> file.path in reviewPaths
            }
        }.filter { query.isBlank() || it.name.contains(query, true) || it.path.contains(query, true) }
            .toList().let { list -> when (sort) {
                "Oldest" -> list.sortedBy { it.lastModified }
                "Name" -> list.sortedBy { it.name.lowercase() }
                else -> list.sortedByDescending { it.size }
            } }
    }
    val selectable = remember(shown, duplicateKeepers) { shown.filterNot { it.path in duplicateKeepers }.map { it.path }.toSet() }
    // Changing filter/search never leaves invisible files selected.
    LaunchedEffect(selectable) { selected = selected.intersect(selectable) }
    val selectedFiles = shown.filter { it.path in selected && it.path in selectable }
    val selectedBytes = selectedFiles.sumOf { it.size }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                (listOf("All", "Suggested", "Duplicates", "APKs") + ReviewKind.entries.map { it.label }).forEach { label ->
                    FilterChip(selected = mode == label, onClick = { mode = label; selected = emptySet() }, label = { Text(label) })
                }
            }
            OutlinedTextField(query, { query = it; selected = emptySet() }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                label = { Text("Search name or folder") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = ""; selected = emptySet() }) { Icon(Icons.Rounded.Close, "Clear search") } })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Largest", "Oldest", "Name").forEach { value -> FilterChip(selected = sort == value, onClick = { sort = value }, label = { Text(value) }) }
            }
            Text(when (mode) {
                "Suggested" -> "Duplicates, stale cache artifacts and replaced installers. Nothing is selected automatically."
                "Duplicates" -> "The newest copy is marked KEEP. Each deletion rechecks that another identical copy still exists."
                "APKs" -> "Installers are separate from installed apps. You may want to keep offline installation copies."
                "All" -> "Browse all indexed shared files. Tap a row to inspect, open or protect it."
                else -> ReviewKind.entries.firstOrNull { it.label == mode }?.description ?: "Review before deleting."
            }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${shown.size} files • ${formatBytes(shown.sumOf { it.size })}", Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                TextButton(enabled = !state.busy && selectable.isNotEmpty(), onClick = { selected = if (selectedFiles.size == selectable.size) emptySet() else selectable }) {
                    Text(if (selectedFiles.size == selectable.size && selectable.isNotEmpty()) "Clear selection" else "Select results")
                }
            }
        }
        if (shown.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.FindInPage, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                Text(if (!state.hasScanned) "Run a storage scan from Clean first." else "No files match this view.")
            }
        } else LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.path }) { file ->
                val keep = file.path in duplicateKeepers
                Row(Modifier.fillMaxWidth().clickable { details = file }.padding(end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = file.path in selected && !keep, enabled = !state.busy && !keep, onCheckedChange = { checked -> selected = if (checked) selected + file.path else selected - file.path })
                    if (file.category == FileCategory.IMAGE) { PhotoThumb(file, Modifier.size(48.dp)); Spacer(Modifier.width(10.dp)) }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("${formatBytes(file.size)} • ${formatDate(file.lastModified)}", style = MaterialTheme.typography.bodySmall)
                        Text(if (keep) "KEEP • newest exact copy" else reasonByPath[file.path] ?: file.path, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall, color = if (keep) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Icon(Icons.Rounded.ChevronRight, "File details")
                }
                HorizontalDivider(Modifier.padding(start = 48.dp))
            }
        }
        if (selectedFiles.isNotEmpty()) Surface(tonalElevation = 4.dp) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row { Text("${selectedFiles.size} selected", Modifier.weight(1f)); Text(formatBytes(selectedBytes), fontWeight = FontWeight.Bold) }
                Button(onClick = { confirmation = selectedFiles.toList() }, enabled = !state.busy, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.DeleteOutline, null); Spacer(Modifier.width(8.dp)); Text("Review deletion")
                }
            }
        }
    }
    confirmation?.let { files ->
        AlertDialog(onDismissRequest = { confirmation = null }, title = { Text("Permanently delete ${files.size} files?") }, text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${formatBytes(files.sumOf { it.size })} selected. These files will not go to a recycle bin. StorageLens cannot undo this.")
                LazyColumn(Modifier.heightIn(max = 220.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(files, key = { it.path }) { f -> Column { Text(f.name, fontWeight = FontWeight.Medium); Text(f.path, style = MaterialTheme.typography.labelSmall) } }
                }
                Text("Changed, inaccessible, protected files and the last verified duplicate copy will be skipped.", style = MaterialTheme.typography.bodySmall)
            }
        }, confirmButton = { TextButton(enabled = !state.busy, onClick = { vm.deleteFiles(files); confirmation = null; selected = emptySet() }) { Text("Delete permanently", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Keep files") } })
    }
    details?.let { file -> FileDetailsDialog(file, state.busy, vm) { details = null } }
}

@Composable
private fun FileDetailsDialog(file: ScannedFile, busy: Boolean, vm: StorageViewModel, onDismiss: () -> Unit) {
    val context = LocalContext.current
    AlertDialog(onDismissRequest = onDismiss, title = { Text(file.name, maxLines = 3, overflow = TextOverflow.Ellipsis) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (file.category == FileCategory.IMAGE) PhotoThumb(file, Modifier.fillMaxWidth().height(180.dp))
            Text("${formatBytes(file.size)} • ${file.category.label}\nModified ${formatDate(file.lastModified)}")
            Text(file.path, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                runCatching {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file.file)
                    val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.file.extension.lowercase()) ?: "application/octet-stream"
                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).apply { clipData = ClipData.newRawUri(file.name, uri) })
                }.onFailure { Toast.makeText(context, "No app can open this file, or it is no longer accessible.", Toast.LENGTH_LONG).show() }
            }) { Text("Open in another app") }
            TextButton(enabled = !busy, onClick = { vm.protect(file.path); onDismiss() }) { Text("Protect this file") }
            TextButton(enabled = !busy, onClick = { file.file.parent?.let(vm::protect); onDismiss() }) { Text("Protect containing folder") }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}
