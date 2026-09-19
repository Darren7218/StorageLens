package com.example.storagelens.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.storagelens.data.*
import com.example.storagelens.util.*
import java.io.File

private enum class Tab(val label: String) { CLEAN("Clean"), PHOTOS("Photos"), FILES("Files"), FOLDERS("Folders"), APPS("Apps") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageLensApp(vm: StorageViewModel) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by rememberSaveable { mutableStateOf(Tab.CLEAN) }

    LaunchedEffect(Unit) { vm.refreshPermissions() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("StorageLens • ${tab.label}") }) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t },
                        icon = { Icon(iconFor(t), null) },
                        label = { Text(t.label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (tab) {
                Tab.CLEAN -> CleanScreen(state, vm)
                Tab.PHOTOS -> PhotosScreen(state, vm)
                Tab.FILES -> FilesScreen(state, vm)
                Tab.FOLDERS -> FoldersScreen(state, vm)
                Tab.APPS -> AppsScreen(state, vm)
            }
        }
    }
}

private fun iconFor(tab: Tab) = when (tab) {
    Tab.CLEAN -> Icons.Rounded.CleaningServices
    Tab.PHOTOS -> Icons.Rounded.PhotoLibrary
    Tab.FILES -> Icons.Rounded.FolderCopy
    Tab.FOLDERS -> Icons.Rounded.DataUsage
    Tab.APPS -> Icons.Rounded.Apps
}

@Composable
private fun CleanScreen(state: StorageUiState, vm: StorageViewModel) {
    val context = LocalContext.current
    val stat = StatFs(Environment.getDataDirectory().absolutePath)
    val total = stat.totalBytes
    val free = stat.availableBytes
    val used = total - free
    var confirmClean by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Device storage", fontWeight = FontWeight.Bold)
                Text("${formatBytes(used)} / ${formatBytes(total)} used", style = MaterialTheme.typography.headlineSmall)
                LinearProgressIndicator(progress = { if (total > 0) used.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
                Text("${formatBytes(free)} free")
            }
        }

        if (!state.hasAllFilesAccess) PermissionCard(
            "All files access required",
            "Required for whole-device shared-storage analysis and approved file deletion. Android still protects other apps' private Android/data and Android/obb folders.",
            "Grant access"
        ) {
            launch(context, Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}")))
        }

        Card {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Deep clean analysis", fontWeight = FontWeight.Bold)
                Text(
                    if (state.files.isEmpty()) "Scan for junk, exact duplicates, similar photos, APK installers, screenshots and folder sizes."
                    else "${state.files.size} files indexed • ${state.phase}",
                    style = MaterialTheme.typography.bodySmall
                )
                Button(onClick = vm::deepScan, enabled = state.hasAllFilesAccess && !state.deepScanning) {
                    Icon(Icons.Rounded.Search, null); Spacer(Modifier.width(8.dp)); Text(if (state.files.isEmpty()) "Deep scan" else "Scan again")
                }
                if (state.deepScanning) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(state.phase)
                    val progress = if (state.phase.startsWith("Index"))
                        "${state.scanProgress.filesSeen} files • ${formatBytes(state.scanProgress.bytesSeen)}"
                    else if (state.secondaryTotal > 0) "${state.secondaryDone}/${state.secondaryTotal}" else "Working…"
                    Text(progress, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        if (state.files.isNotEmpty()) {
            Card {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Safe clean", fontWeight = FontWeight.Bold)
                    Text(formatBytes(state.safeReclaimBytes), style = MaterialTheme.typography.headlineMedium)
                    Text("High-confidence files only. Similar photos, screenshots, normal old files and apps are excluded.", style = MaterialTheme.typography.bodySmall)
                    CleanupLine("Exact duplicate copies", state.duplicateDeletePaths.size, state.duplicateGroups.sumOf { it.reclaimableBytes })
                    CleanupLine("Temp / partial / thumbnails", state.safeCandidates.size, state.safeCandidates.sumOf { it.file.size })
                    CleanupLine("Replaced / invalid APKs", state.safeApkPaths.size, state.apkCandidates.filter { it.status.safeToDelete }.sumOf { it.file.size })
                    CleanupLine("Empty folders", state.emptyFolders.size, 0L)
                    Button(onClick = { confirmClean = true }, enabled = state.safeDeletePaths.isNotEmpty() || state.emptyFolders.isNotEmpty()) {
                        Icon(Icons.Rounded.DeleteSweep, null); Spacer(Modifier.width(8.dp)); Text("Clean safe items")
                    }
                }
            }
        }

        if (state.categoryBytes.isNotEmpty()) {
            Text("Storage breakdown", fontWeight = FontWeight.Bold)
            val max = state.categoryBytes.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
            state.categoryBytes.filterValues { it > 0 }.toList().sortedByDescending { it.second }.forEach { (cat, bytes) ->
                Column {
                    Row { Text(cat.label, Modifier.weight(1f)); Text(formatBytes(bytes)) }
                    LinearProgressIndicator(progress = { bytes.toFloat() / max }, modifier = Modifier.fillMaxWidth())
                }
            }
        }

        Text("Android system cleanup", fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { launch(context, Intent(StorageManager.ACTION_CLEAR_APP_CACHE)) },
                enabled = state.hasAllFilesAccess
            ) { Text("Clear app cache") }
            OutlinedButton(onClick = { launch(context, Intent(StorageManager.ACTION_MANAGE_STORAGE)) }) { Text("System storage") }
        }
        Text("Android shows its own confirmation UI for cache clearing; StorageLens does not bypass app isolation.", style = MaterialTheme.typography.bodySmall)
    }

    if (confirmClean) AlertDialog(
        onDismissRequest = { confirmClean = false },
        title = { Text("Clean ${formatBytes(state.safeReclaimBytes)}?") },
        text = { Text("Delete exact duplicate copies, safe temp/cache artifacts, replaced APK installers, and removable empty folders. This does not delete reviewed photos, screenshots, documents or apps.") },
        confirmButton = { TextButton(onClick = { confirmClean = false; vm.cleanSafe() }) { Text("Clean") } },
        dismissButton = { TextButton(onClick = { confirmClean = false }) { Text("Cancel") } }
    )
}

@Composable
private fun CleanupLine(label: String, count: Int, bytes: Long) {
    Row(Modifier.fillMaxWidth()) {
        Text("$label ($count)", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        if (bytes > 0) Text(formatBytes(bytes), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun PhotosScreen(state: StorageUiState, vm: StorageViewModel) {
    var mode by rememberSaveable { mutableStateOf("Similar") }
    var pending by remember { mutableStateOf<ScannedFile?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == "Similar", onClick = { mode = "Similar" }, label = { Text("Similar (${state.similarPhotoGroups.size})") })
                FilterChip(selected = mode == "Screens", onClick = { mode = "Screens" }, label = { Text("Screenshots / memes (${state.reviewImages.size})") })
            }
            if (mode == "Similar") Text("Similar-photo detection uses an on-device perceptual dHash. These are review suggestions, not guaranteed duplicates.", style = MaterialTheme.typography.bodySmall)
            else Text("Detected from Screenshot/screen-capture/meme names and folders. Review before deletion.", style = MaterialTheme.typography.bodySmall)
        }

        if (state.files.isEmpty()) EmptyState("Run Deep scan from Clean first.")
        else if (mode == "Similar") LazyColumn {
            items(state.similarPhotoGroups, key = { g -> g.files.joinToString("|") { it.path } }) { g ->
                Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${g.files.size} visually similar • ${g.similarityHint}", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            g.files.take(3).forEach { f -> PhotoThumb(f, Modifier.weight(1f).height(96.dp)) }
                        }
                        g.files.take(8).forEach { f ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(f.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatBytes(f.size), style = MaterialTheme.typography.bodySmall)
                                TextButton(onClick = { pending = f }) { Text("Delete") }
                            }
                        }
                    }
                }
            }
        } else LazyColumn {
            items(state.reviewImages, key = { it.file.path }) { item ->
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PhotoThumb(item.file, Modifier.size(72.dp))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(item.file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                        Text("${item.reason} • ${formatBytes(item.file.size)} • ${formatDate(item.file.lastModified)}", style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { pending = item.file }) { Text("Delete") }
                }
                HorizontalDivider()
            }
        }
    }

    pending?.let { file ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete image?") },
            text = { Text("${file.name}\n${formatBytes(file.size)}\n\n${file.path}\n\nThis cannot be undone by StorageLens.") },
            confirmButton = { TextButton(onClick = { vm.deleteFiles(listOf(file.path)); pending = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FilesScreen(state: StorageUiState, vm: StorageViewModel) {
    var mode by rememberSaveable { mutableStateOf("Large") }
    var days by rememberSaveable { mutableIntStateOf(180) }
    var pending by remember { mutableStateOf<ScannedFile?>(null) }
    val apkMap = remember(state.apkCandidates) { state.apkCandidates.associateBy { it.file.path } }

    val shown = remember(state.files, mode, days) {
        when (mode) {
            "Old" -> state.files.filter { daysAgo(it.lastModified) >= days }.sortedBy { it.lastModified }
            "APKs" -> state.files.filter { it.category == FileCategory.APK }.sortedByDescending { it.size }
            "Junk" -> state.safeCandidates.map { it.file }.distinctBy { it.path }.sortedByDescending { it.size }
            else -> state.files.filter { it.size >= 10L * 1024 * 1024 }.sortedByDescending { it.size }
        }.take(500)
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Large", "Old", "APKs", "Junk").forEach { x -> FilterChip(selected = mode == x, onClick = { mode = x }, label = { Text(x) }) }
            }
            if (mode == "Old") {
                Text("Old/rarely-used files are estimated from last-modified time because Android does not expose a trustworthy global last-opened timestamp.", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(90, 180, 365).forEach { d -> AssistChip(onClick = { days = d }, label = { Text("${d}d${if (days == d) " ✓" else ""}") }) }
                }
            }
        }

        if (state.files.isEmpty()) EmptyState("Run Deep scan from Clean first.")
        else LazyColumn {
            items(shown, key = { it.path }) { f ->
                val apk = apkMap[f.path]
                val subtitle = if (apk != null) {
                    "${apk.status.label}${apk.apkVersionName?.let { " • APK $it" } ?: ""}${apk.installedVersionName?.let { " • installed $it" } ?: ""}"
                } else formatDate(f.lastModified)
                FileRow(f, subtitle) { pending = f }
                HorizontalDivider()
            }
        }
    }

    pending?.let { f ->
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text("Delete file?") },
            text = { Text("${f.name}\n${formatBytes(f.size)}\n\n${f.path}\n\nThis cannot be undone by StorageLens.") },
            confirmButton = { TextButton(onClick = { vm.deleteFiles(listOf(f.path)); pending = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FoldersScreen(state: StorageUiState, vm: StorageViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var byFiles by rememberSaveable { mutableStateOf(false) }
    var confirmEmpty by remember { mutableStateOf(false) }
    val root = Environment.getExternalStorageDirectory().absolutePath.replace('\\', '/')
    val topLevel = remember(state.folders) {
        state.folders.filter { f ->
            val rel = f.path.replace('\\', '/').removePrefix(root).trim('/')
            rel.isNotBlank() && !rel.contains('/')
        }.sortedByDescending { it.size }
    }
    val shown = remember(state.folders, query, byFiles) {
        state.folders.filter { query.isBlank() || it.path.contains(query, true) }
            .let { if (byFiles) it.sortedByDescending { f -> f.fileCount } else it.sortedByDescending { f -> f.size } }
            .take(500)
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Folder treemap", fontWeight = FontWeight.Bold)
            FolderTreemap(topLevel, Modifier.fillMaxWidth().height(240.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${state.emptyFolders.size} removable empty folders", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { confirmEmpty = true }, enabled = state.emptyFolders.isNotEmpty()) { Text("Remove") }
            }
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search folder") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byFiles, onClick = { byFiles = false }, label = { Text("By size") })
                FilterChip(selected = byFiles, onClick = { byFiles = true }, label = { Text("By file count") })
            }
        }
        if (state.files.isEmpty()) EmptyState("Run Deep scan from Clean first.") else LazyColumn {
            items(shown, key = { it.path }) { f ->
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = FontWeight.Medium)
                        Text("${f.fileCount} files • ${formatBytes(f.size)}", style = MaterialTheme.typography.bodySmall)
                        Text(f.path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    }
                }
                HorizontalDivider()
            }
        }
    }

    if (confirmEmpty) AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("Remove empty folders?") },
        text = { Text("Remove ${state.emptyFolders.size} currently empty folders. Standard top-level folders such as DCIM, Download, Documents and Android are excluded.") },
        confirmButton = { TextButton(onClick = { confirmEmpty = false; vm.removeEmptyFolders() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirmEmpty = false }) { Text("Cancel") } }
    )
}

@Composable
private fun AppsScreen(state: StorageUiState, vm: StorageViewModel) {
    val context = LocalContext.current
    var system by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf("Score") }
    var query by rememberSaveable { mutableStateOf("") }

    val shown = remember(state.apps, sort, query) {
        state.apps.filter { query.isBlank() || it.label.contains(query, true) || it.packageName.contains(query, true) }
            .let {
                when (sort) {
                    "Size" -> it.sortedByDescending { a -> a.totalBytes ?: 0L }
                    "Name" -> it.sortedBy { a -> a.label.lowercase() }
                    "Unused" -> it.sortedWith(compareBy<AppUsageInfo> { a -> if (a.lastTimeUsed == 0L) 0 else 1 }.thenBy { a -> a.lastTimeUsed })
                    else -> it.sortedByDescending { a -> a.cleanupScore }
                }
            }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Unused app cleanup", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text("System", style = MaterialTheme.typography.labelSmall); Spacer(Modifier.width(6.dp)); Switch(system, { system = it; vm.loadApps(it) })
            }
            if (!state.hasUsageAccess) PermissionCard(
                "Usage Access recommended",
                "Needed for app last-used dates and detailed app/data/cache sizes. Without it, StorageLens won't guess an uninstall score.",
                "Enable"
            ) { launch(context, Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Score", "Unused", "Size", "Name").forEach { x -> FilterChip(selected = sort == x, onClick = { sort = x }, label = { Text(x) }) }
            }
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search apps") }, singleLine = true)
            Button(onClick = { vm.loadApps(system) }, enabled = !state.appsLoading) { Text(if (state.apps.isEmpty()) "Analyze apps" else "Refresh") }
            if (state.appsLoading) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        LazyColumn {
            items(shown, key = { it.packageName }) { a ->
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(a.label, fontWeight = FontWeight.Medium)
                            Text(a.packageName, style = MaterialTheme.typography.labelSmall)
                        }
                        if (!a.isSystem && state.hasUsageAccess) AssistChip(onClick = {}, label = { Text("${a.cleanupScore}/100") })
                    }
                    Text(a.cleanupReason, style = MaterialTheme.typography.bodySmall)
                    val totalBytes = a.totalBytes
                    if (totalBytes != null) Text("${formatBytes(totalBytes)} total${a.cacheBytes?.let { " • ${formatBytes(it)} cache" } ?: ""}", style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(onClick = { openManageSpace(context, a.packageName) }) { Text("Clean / manage") }
                        if (!a.isSystem) TextButton(onClick = { launch(context, Intent(Intent.ACTION_DELETE, Uri.parse("package:${a.packageName}"))) }) { Text("Uninstall") }
                    }
                }
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text) }
}

private fun launch(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

private fun openManageSpace(context: Context, packageName: String) {
    val sm = context.getSystemService(StorageManager::class.java)
    val pending: PendingIntent? = runCatching { sm.getManageSpaceActivityIntent(packageName, packageName.hashCode()) }.getOrNull()
    if (pending != null) runCatching { pending.send() }
    else launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
}
