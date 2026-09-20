package com.example.storagelens.ui

import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.storagelens.data.ReviewKind
import com.example.storagelens.util.*

@Composable
internal fun CleanScreen(state: StorageUiState, vm: StorageViewModel, onReview: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val stat = remember(state.lastScan, state.history, state.hasAllFilesAccess) { StatFs(Environment.getDataDirectory().absolutePath) }
    val total = stat.totalBytes
    val free = stat.availableBytes
    val used = total - free
    val fraction = if (total > 0) used.toFloat() / total else 0f
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item {
            Text("Make room for what matters", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("On-device analysis • You choose what goes", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        item {
            Card(shape = RoundedCornerShape(28.dp)) {
                Column(Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(Color(0xFF123D46), Color(0xFF1B6269)))).padding(24.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(progress = { fraction }, modifier = Modifier.size(84.dp), color = Color(0xFF9EF1CE), strokeWidth = 8.dp, trackColor = Color(0xFF44727B))
                            Text("${(fraction * 100).toInt()}%", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f)) {
                            Text("SPACE AVAILABLE", color = Color(0xFFBBDCD9), style = MaterialTheme.typography.labelMedium)
                            Text(formatBytes(free), color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                            Text("of ${formatBytes(total)} device storage", color = Color(0xFFD4E7E6), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    Text(if (fraction >= 0.9f) "Storage is nearly full. Review your largest files first." else "A little housekeeping. More space for your next moment.", color = Color.White, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (!state.hasAllFilesAccess) item {
            PermissionCard("Let StorageLens look around", "Allow shared-storage access to find cleanup opportunities. Photos and files stay on your device.", "Allow file access") {
                launch(context, Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
            }
        }
        item {
            OutlinedCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Radar, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(10.dp))
                        Text(if (state.deepScanning) state.phase else if (state.hasScanned) "Your storage, understood" else "Start with a storage scan", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    }
                    Text(if (state.hasScanned) "${state.files.size} files indexed • ${formatDate(state.lastScan)}" else "Find exact copies, old downloads, installers, chat media and temporary files.", style = MaterialTheme.typography.bodySmall)
                    if (state.deepScanning) {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(if (state.secondaryTotal > 0) "${state.secondaryDone} of ${state.secondaryTotal}" else "${state.scanProgress.filesSeen} files • ${formatBytes(state.scanProgress.bytesSeen)}", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = vm::cancelScan) { Text("Cancel scan") }
                    } else Button(onClick = vm::deepScan, enabled = state.hasAllFilesAccess && !state.cleaning, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(8.dp)); Text(if (state.hasScanned) "Scan again" else "Analyze storage")
                    }
                    if (state.hasScanned) Text("Shared storage only; app-private folders are restricted. ${state.skippedFolders} unreadable folders. ${state.exclusions.size} protected paths. Photo comparison covers up to 4,000 eligible images.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (state.hasScanned) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("SUGGESTED CLEANUP", style = MaterialTheme.typography.labelLarge)
                        Text(formatBytes(state.safeReclaimBytes), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        Text("${state.safeDeletePaths.size} candidates • Check every selection before deleting", style = MaterialTheme.typography.bodySmall)
                        Button(onClick = { onReview("Suggested") }, enabled = !state.busy && state.safeDeletePaths.isNotEmpty()) { Text("Review suggestions"); Spacer(Modifier.width(8.dp)); Icon(Icons.Rounded.ChevronRight, null) }
                    }
                }
            }
            item { Text("Explore cleanup opportunities", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
            item {
                OpportunityCard("Exact duplicates", "Choose copies to remove; one verified copy is always kept.", state.duplicateDeletePaths.size,
                    state.duplicateGroups.sumOf { it.reclaimableBytes }, !state.busy) { onReview("Duplicates") }
            }
            items(ReviewKind.entries) { kind ->
                val candidates = state.reviewCandidates.filter { it.kind == kind }
                OpportunityCard(kind.label, kind.description, candidates.size, candidates.sumOf { it.file.size }, !state.busy) { onReview(kind.label) }
            }
            item {
                OpportunityCard("APK installers", "Review installed versions, updates and unused installers.", state.apkCandidates.size,
                    state.apkCandidates.sumOf { it.file.size }, !state.busy) { onReview("APKs") }
            }
            item {
                Text("Where your files live", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("Indexed shared files; excludes system, private apps and protected paths.", style = MaterialTheme.typography.bodySmall)
                val sum = state.categoryBytes.values.sum().coerceAtLeast(1L)
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 16.dp)) {
                    state.categoryBytes.filterValues { it > 0 }.toList().sortedByDescending { it.second }.forEach { (category, bytes) ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row { Text(category.label, Modifier.weight(1f)); Text(formatBytes(bytes), fontWeight = FontWeight.Medium) }
                            LinearProgressIndicator(progress = { bytes.toFloat() / sum }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
        item {
            Text("App & system storage", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text("Use Android's controls for other apps' caches. Availability varies by phone.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { launch(context, Intent(StorageManager.ACTION_CLEAR_APP_CACHE)) }, enabled = state.hasAllFilesAccess, modifier = Modifier.fillMaxWidth()) { Text("Open Android cache cleanup") }
            TextButton(onClick = { launch(context, Intent(StorageManager.ACTION_MANAGE_STORAGE)) }, modifier = Modifier.fillMaxWidth()) { Text("Open system storage") }
        }
    }
}

@Composable
private fun OpportunityCard(title: String, detail: String, count: Int, bytes: Long, enabled: Boolean, onClick: () -> Unit) {
    OutlinedCard(onClick = onClick, enabled = enabled && count > 0, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("$count files • ${formatBytes(bytes)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            Icon(Icons.Rounded.ChevronRight, "Review $title")
        }
    }
}

@Composable
internal fun HistoryDialog(state: StorageUiState, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Cleanup history") }, text = {
        if (state.history.isEmpty()) Text("Completed cleanups will appear here. History stores totals, not filenames.")
        else LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
            items(state.history) { record ->
                Column {
                    Text(formatDate(record.time), fontWeight = FontWeight.Bold)
                    Text("${record.files} files • ${formatBytes(record.bytes)} deleted")
                    Text("${record.folders} empty folders • ${record.skipped} files skipped", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}

@Composable
internal fun ProtectionDialog(state: StorageUiState, vm: StorageViewModel, onDismiss: () -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Protected paths") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Protected files and folders are excluded from scans and deletion. Add protection from a file's details or the Folders tab.")
            if (state.exclusions.isEmpty()) Text("No protected paths yet.")
            LazyColumn(Modifier.heightIn(max = 350.dp)) {
                items(state.exclusions.sorted()) { path ->
                    Column { Text(path, style = MaterialTheme.typography.bodySmall); TextButton(enabled = !state.busy, onClick = { vm.unprotect(path) }) { Text("Remove protection") } }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } })
}
