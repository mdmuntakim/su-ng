package com.android.su.ui.filemanager

import android.os.Environment
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.android.su.core.Info
import com.android.su.core.utils.RootUtils
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.nio.ExtendedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class FsEntry(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long,
    val modified: Long,
)

private data class Clip(val path: String, val cut: Boolean)

private data class Place(val label: String, val path: String, val icon: ImageVector)

private val textExtensions = setOf(
    "txt", "md", "json", "xml", "log", "sh", "prop", "conf", "ini", "yml", "yaml", "csv", "rc", "cfg"
)

private fun shQuote(s: String) = "'" + s.replace("'", "'\\''") + "'"

private fun ExtendedFile.entry(): FsEntry = FsEntry(
    name = name,
    path = absolutePath,
    isDir = isDirectory,
    size = runCatching { length() }.getOrDefault(0L),
    modified = runCatching { lastModified() }.getOrDefault(0L),
)

private fun loadDirectory(path: String): List<FsEntry> {
    val dir = RootUtils.fs.getFile(path)
    val list = runCatching { dir.listFiles().orEmpty().map { it.entry() } }.getOrDefault(emptyList())
    return list.sortedWith(
        compareByDescending<FsEntry> { it.isDir }
            .thenBy { it.name.lowercase(Locale.ROOT) }
    )
}

private fun humanSize(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    return String.format(Locale.US, "%.1f %s", value, units[unit])
}

private fun humanDate(ms: Long): String =
    if (ms <= 0) "—" else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ms))

private fun fileName(path: String): String = path.trimEnd('/').substringAfterLast('/').ifEmpty { "/" }

private fun parentOf(path: String): String {
    val trimmed = path.trimEnd('/')
    val parent = trimmed.substringBeforeLast('/', "")
    return if (parent.isEmpty()) "/" else parent
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun FileManagerScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(DrawerValue.Closed)

    val defaultPath = remember {
        runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrDefault("/")
    }
    var current by rememberSaveable { mutableStateOf(defaultPath) }
    var entries by remember { mutableStateOf<List<FsEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableIntStateOf(0) }

    var selected by remember { mutableStateOf<FsEntry?>(null) }
    var clip by remember { mutableStateOf<Clip?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<FsEntry?>(null) }
    var deleteTarget by remember { mutableStateOf<FsEntry?>(null) }
    var detailTarget by remember { mutableStateOf<FsEntry?>(null) }
    var preview by remember { mutableStateOf<Pair<String, String>?>(null) }

    val places = remember {
        listOf(
            Place("Home", defaultPath, Icons.Default.Home),
            Place("Root", "/", Icons.Default.Storage),
            Place("Download", "/storage/emulated/0/Download", Icons.Default.Download),
            Place("Magisk", "/data/adb", Icons.Default.Security),
            Place("System", "/system", Icons.Default.Android),
        )
    }

    LaunchedEffect(current, reload) {
        loading = true
        error = null
        val result = withContext(Dispatchers.IO) {
            runCatching { loadDirectory(current) }
        }
        loading = false
        result.onSuccess { entries = it }
            .onFailure {
                entries = emptyList()
                error = it.message ?: "Unable to read this folder"
            }
    }

    fun navigate(path: String) {
        selected = null
        current = path
    }

    fun runCommand(command: String, successMessage: String) {
        scope.launch {
            val result = withContext(Dispatchers.IO) { Shell.cmd(command).exec() }
            Toast.makeText(
                context,
                if (result.isSuccess) successMessage else result.err.joinToString("\n").ifBlank { "Operation failed" },
                Toast.LENGTH_SHORT,
            ).show()
            if (result.isSuccess) reload++
        }
    }

    fun paste() {
        val item = clip ?: return
        val dest = uniqueDestination(current, fileName(item.path))
        val op = if (item.cut) "mv" else "cp -a"
        runCommand("$op -- ${shQuote(item.path)} ${shQuote(dest)}", "Pasted ${fileName(dest)}")
        if (item.cut) clip = null
    }

    BackHandler(enabled = current != "/") { navigate(parentOf(current)) }
    BackHandler(enabled = current == "/") { onBack() }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    "SuperSU Files",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(24.dp),
                )
                HorizontalDivider()
                places.forEach { place ->
                    NavigationDrawerItem(
                        label = { Text(place.label) },
                        icon = { Icon(place.icon, contentDescription = null) },
                        selected = current == place.path,
                        onClick = {
                            navigate(place.path)
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
                HorizontalDivider()
                Text(
                    text = if (Info.isRooted) "Browsing as root" else "Browsing without root",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(24.dp),
                )
            }
        },
    ) {
        Scaffold(
            modifier = modifier,
            topBar = {
                TopAppBar(
                    title = { Text(fileName(current), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Places")
                        }
                    },
                    actions = {
                        IconButton(onClick = { navigate(parentOf(current)) }, enabled = current != "/") {
                            Icon(Icons.Default.ArrowUpward, contentDescription = "Parent folder")
                        }
                        IconButton(onClick = { showNewFolder = true }) {
                            Icon(Icons.Default.CreateNewFolder, contentDescription = "New folder")
                        }
                        IconButton(onClick = { reload++ }) {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                        }
                    },
                    scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(),
                )
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .background(MaterialTheme.colorScheme.surface)
            ) {
                Breadcrumbs(current) { navigate(it) }

                clip?.let { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.secondaryContainer)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "${if (item.cut) "Move" else "Copy"}: ${fileName(item.path)}",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { paste() }) { Text("Paste") }
                        IconButton(onClick = { clip = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel")
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    when {
                        loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        error != null -> Text(
                            text = "! $error",
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(24.dp),
                        )
                        entries.isEmpty() -> Text(
                            text = "This folder is empty",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.Center),
                        )
                        else -> LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(entries, key = { it.path }) { entry ->
                                FileRow(
                                    entry = entry,
                                    selected = selected?.path == entry.path,
                                    onClick = {
                                        if (entry.isDir) navigate(entry.path)
                                        else detailTarget = entry
                                    },
                                    onLongClick = { selected = entry },
                                )
                            }
                        }
                    }
                }

                selected?.let { entry ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ActionButton("Info", Icons.Default.Info) { detailTarget = entry }
                        ActionButton("Copy", Icons.Default.ContentCopy) {
                            clip = Clip(entry.path, false); selected = null
                        }
                        ActionButton("Cut", Icons.Default.ContentCut) {
                            clip = Clip(entry.path, true); selected = null
                        }
                        ActionButton("Rename", Icons.Default.Edit) { renameTarget = entry }
                        ActionButton("Delete", Icons.Default.Delete) { deleteTarget = entry }
                    }
                }
            }
        }
    }

    if (showNewFolder) {
        NameDialog(
            title = "New folder",
            initial = "",
            confirm = "Create",
            onConfirm = { name ->
                showNewFolder = false
                if (name.isNotBlank()) {
                    runCommand(
                        "mkdir -p -- ${shQuote("$current/$name")}",
                        "Created $name",
                    )
                }
            },
            onDismiss = { showNewFolder = false },
        )
    }

    renameTarget?.let { target ->
        NameDialog(
            title = "Rename",
            initial = target.name,
            confirm = "Rename",
            onConfirm = { name ->
                renameTarget = null
                if (name.isNotBlank() && name != target.name) {
                    runCommand(
                        "mv -- ${shQuote(target.path)} ${shQuote("$current/$name")}",
                        "Renamed to $name",
                    )
                }
            },
            onDismiss = { renameTarget = null },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete") },
            text = { Text("Permanently delete ${target.name}?") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    selected = null
                    runCommand("rm -rf -- ${shQuote(target.path)}", "Deleted ${target.name}")
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            },
        )
    }

    detailTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { detailTarget = null },
            title = { Text(target.name) },
            text = {
                Column {
                    Text("Path: ${target.path}", style = MaterialTheme.typography.bodySmall)
                    Text("Type: ${if (target.isDir) "Folder" else "File"}", style = MaterialTheme.typography.bodySmall)
                    Text("Size: ${if (target.isDir) "—" else humanSize(target.size)}", style = MaterialTheme.typography.bodySmall)
                    Text("Modified: ${humanDate(target.modified)}", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                val ext = target.name.substringAfterLast('.', "").lowercase(Locale.ROOT)
                if (!target.isDir && ext in textExtensions) {
                    TextButton(onClick = {
                        detailTarget = null
                        scope.launch {
                            val text = withContext(Dispatchers.IO) {
                                val result = Shell.cmd("head -c 65536 -- ${shQuote(target.path)}").exec()
                                result.out.joinToString("\n")
                            }
                            preview = target.name to text
                        }
                    }) { Text("Preview") }
                } else {
                    TextButton(onClick = { detailTarget = null }) { Text("Close") }
                }
            },
            dismissButton = {
                TextButton(onClick = { detailTarget = null }) { Text("OK") }
            },
        )
    }

    preview?.let { (name, text) ->
        AlertDialog(
            onDismissRequest = { preview = null },
            title = { Text(name) },
            text = {
                Text(
                    text = text.ifBlank { "(empty file)" },
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                TextButton(onClick = { preview = null }) { Text("Close") }
            },
        )
    }

}

@Composable
private fun Breadcrumbs(path: String, onNavigate: (String) -> Unit) {
    val parts = path.split('/').filter { it.isNotEmpty() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TextButton(onClick = { onNavigate("/") }) { Text("/") }
        parts.forEachIndexed { index, part ->
            TextButton(onClick = {
                onNavigate("/" + parts.take(index + 1).joinToString("/"))
            }) {
                Text(part, maxLines = 1)
            }
            if (index < parts.lastIndex) {
                Text("/", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    HorizontalDivider()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileRow(
    entry: FsEntry,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val icon = when {
        entry.isDir -> Icons.Default.Folder
        entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("apk", "xapk", "apks") -> Icons.Default.Android
        entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("png", "jpg", "jpeg", "webp", "gif", "svg") -> Icons.Default.Image
        entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("zip", "tar", "gz", "xz", "7z", "jar") -> Icons.Default.FolderZip
        entry.name.substringAfterLast('.', "").lowercase(Locale.ROOT) in textExtensions -> Icons.Default.Description
        else -> Icons.Default.InsertDriveFile
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surface
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (entry.isDir) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(entry.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = if (entry.isDir) humanDate(entry.modified)
                else "${humanSize(entry.size)}  •  ${humanDate(entry.modified)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        if (selected) {
            Icon(
                Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, onClick: () -> Unit) {
    TextButton(onClick = onClick, shape = RoundedCornerShape(8.dp)) {
        Icon(icon, contentDescription = label, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun NameDialog(
    title: String,
    initial: String,
    confirm: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                label = { Text("Name") },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(value.trim()) }) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun uniqueDestination(dir: String, name: String): String {
    val direct = "$dir/$name"
    if (!RootUtils.fs.getFile(direct).exists()) return direct
    val dot = name.lastIndexOf('.')
    val base = if (dot > 0) name.substring(0, dot) else name
    val ext = if (dot > 0) name.substring(dot) else ""
    var index = 1
    while (true) {
        val candidate = "$dir/$base ($index)$ext"
        if (!RootUtils.fs.getFile(candidate).exists()) return candidate
        index++
    }
}
