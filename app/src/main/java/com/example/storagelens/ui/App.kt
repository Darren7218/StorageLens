package com.example.storagelens.ui

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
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
    var review by rememberSaveable { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(false) }
    var protection by remember { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) vm.refreshPermissions() }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    BackHandler(enabled = review != null) { review = null }

    LaunchedEffect(Unit) { vm.refreshPermissions() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.consumeMessage() }
    }

    Scaffold(
        topBar = { TopAppBar(
            title = { Text(if (review != null) "Review cleanup" else "StorageLens", fontWeight = FontWeight.Bold) },
            navigationIcon = { if (review != null) IconButton(onClick = { review = null }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } },
            actions = {
                IconButton(onClick = { protection = true }) { Icon(Icons.Rounded.Shield, "Protected paths") }
                IconButton(onClick = { history = true }) { Icon(Icons.Rounded.History, "Cleanup history") }
            }
        ) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t,
                        onClick = { tab = t; review = null },
                        icon = { Icon(iconFor(t), null) },
                        label = { Text(t.label) }
                    )
                }
            }
        }
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            if (review != null) CleanupReviewScreen(state, vm, review!!) else when (tab) {
                Tab.CLEAN -> CleanScreen(state, vm) { review = it }
                Tab.PHOTOS -> PhotosScreen(state, vm)
                Tab.FILES -> CleanupReviewScreen(state, vm, "All")
                Tab.FOLDERS -> FoldersScreen(state, vm)
                Tab.APPS -> AppsScreen(state, vm)
            }
            if (state.cleaning) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface.copy(alpha = 0.94f)).clickable { }, contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator()
                    Text("Checking and cleaning selected files…")
                }
            }
        }
    }
    if (history) HistoryDialog(state) { history = false }
    if (protection) ProtectionDialog(state, vm) { protection = false }
}

private fun iconFor(tab: Tab) = when (tab) {
    Tab.CLEAN -> Icons.Rounded.CleaningServices
    Tab.PHOTOS -> Icons.Rounded.PhotoLibrary
    Tab.FILES -> Icons.Rounded.FolderCopy
    Tab.FOLDERS -> Icons.Rounded.DataUsage
    Tab.APPS -> Icons.Rounded.Apps
}

@Composable
private fun PhotosScreen(state: StorageUiState, vm: StorageViewModel) {
    var mode by rememberSaveable { mutableStateOf("Similar") }
    var pending by remember { mutableStateOf<ScannedFile?>(null) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = mode == "Similar", onClick = { mode = "Similar" }, label = { Text("Similar (${state.similarPhotoGroups.size})") })
                FilterChip(selected = mode == "Screens", onClick = { mode = "Screens" }, label = { Text("Screenshots / memes (${state.reviewImages.size})") })
            }
            if (mode == "Similar") Text("Similar-photo detection uses an on-device perceptual dHash. These are review suggestions, not guaranteed duplicates.", style = MaterialTheme.typography.bodySmall)
            else Text("Detected from Screenshot/screen-capture/meme names and folders. Review before deletion.", style = MaterialTheme.typography.bodySmall)
        }

        if (!state.hasScanned) EmptyState("Run a storage scan from Clean first.")
        else if ((mode == "Similar" && state.similarPhotoGroups.isEmpty()) || (mode != "Similar" && state.reviewImages.isEmpty())) EmptyState("No matching photos found.")
        else if (mode == "Similar") LazyColumn {
            state.similarPhotoGroups.forEach { group ->
                item(key = "header-${group.files.first().path}") {
                    Text("${group.files.size} visually similar • ${group.similarityHint}",
                        modifier = Modifier.padding(16.dp), fontWeight = FontWeight.Bold)
                }
                items(group.files, key = { it.path }) { file ->
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        PhotoThumb(file, Modifier.size(72.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${formatBytes(file.size)} • ${formatDate(file.lastModified)}", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !state.busy, onClick = { pending = file }) { Text("Delete") }
                    }
                    HorizontalDivider()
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
                    TextButton(enabled = !state.busy, onClick = { pending = item.file }) { Text("Delete") }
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
            confirmButton = { TextButton(onClick = { vm.deleteFiles(listOf(file)); pending = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun FoldersScreen(state: StorageUiState, vm: StorageViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    var byFiles by rememberSaveable { mutableStateOf(false) }
    var confirmEmpty by remember { mutableStateOf(false) }
    val root = Environment.getExternalStorageDirectory().canonicalPath.replace('\\', '/')
    val topLevel = remember(state.folders) {
        state.folders.filter { f ->
            val rel = f.path.replace('\\', '/').removePrefix(root).trim('/')
            rel.isNotBlank() && !rel.contains('/')
        }.sortedByDescending { it.size }
    }
    val shown = remember(state.folders, query, byFiles) {
        state.folders.filter { query.isBlank() || it.path.contains(query, true) }
            .let { if (byFiles) it.sortedByDescending { f -> f.fileCount } else it.sortedByDescending { f -> f.size } }
    }

    LazyColumn(Modifier.fillMaxSize()) {
        item { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Folder treemap", fontWeight = FontWeight.Bold)
            FolderTreemap(topLevel, Modifier.fillMaxWidth().height(240.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${state.emptyFolders.size} removable empty folders", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { confirmEmpty = true }, enabled = !state.busy && state.emptyFolders.isNotEmpty()) { Text("Remove") }
            }
            OutlinedTextField(query, { query = it }, modifier = Modifier.fillMaxWidth(), label = { Text("Search folder") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !byFiles, onClick = { byFiles = false }, label = { Text("By size") })
                FilterChip(selected = byFiles, onClick = { byFiles = true }, label = { Text("By file count") })
            }
        } }
        if (!state.hasScanned) item { Text("Run a storage scan from Clean first.", Modifier.padding(16.dp)) }
        else {
            items(shown, key = { it.path }) { f ->
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Folder, null); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(f.name, fontWeight = FontWeight.Medium)
                        Text("${f.fileCount} files • ${formatBytes(f.size)}", style = MaterialTheme.typography.bodySmall)
                        Text(f.path, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                    }
                    TextButton(enabled = !state.busy, onClick = { vm.protect(f.path) }) { Text("Protect") }
                }
                HorizontalDivider()
            }
        }
    }

    if (confirmEmpty) AlertDialog(
        onDismissRequest = { confirmEmpty = false },
        title = { Text("Remove empty folders?") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Remove ${state.emptyFolders.size} currently empty folders. Standard top-level folders are excluded; every folder is rechecked before deletion.")
            LazyColumn(Modifier.heightIn(max = 260.dp)) {
                items(state.emptyFolders, key = { it.path }) { Text(it.path, Modifier.padding(vertical = 4.dp), style = MaterialTheme.typography.bodySmall) }
            }
        } },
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
                Text("System", style = MaterialTheme.typography.labelSmall); Spacer(Modifier.width(6.dp)); Switch(system, { system = it; vm.loadApps(it) }, enabled = !state.appsLoading)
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
                    if (totalBytes != null) Text(
                        if (a.dataBytes == null) "${formatBytes(totalBytes)} APK estimate • data/cache unavailable"
                        else "${formatBytes(totalBytes)} total${a.cacheBytes?.let { " • ${formatBytes(it)} cache included" } ?: ""}",
                        style = MaterialTheme.typography.bodySmall)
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

internal fun launch(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { android.widget.Toast.makeText(context, "This system action is not available on your phone.", android.widget.Toast.LENGTH_LONG).show() }
}

private fun openManageSpace(context: Context, packageName: String) {
    val sm = context.getSystemService(StorageManager::class.java)
    val pending: PendingIntent? = runCatching { sm.getManageSpaceActivityIntent(packageName, packageName.hashCode()) }.getOrNull()
    if (pending != null) runCatching { pending.send() }
    else launch(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
}
