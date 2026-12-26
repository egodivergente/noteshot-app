@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package dev.noteshot.app.ui

import androidx.compose.ui.res.booleanResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalUriHandler
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.text.format.DateUtils
import android.util.LruCache
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.noteshot.app.NoteShotApp
import dev.noteshot.app.R
import dev.noteshot.app.capture.CaptureSessionState
import dev.noteshot.app.export.ExportFormat
import dev.noteshot.app.export.ExportNaming
import dev.noteshot.app.export.ImageShare
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private object ThumbCache {
    val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
}

@Composable
private fun Thumb(projectId: String, captureId: String, version: Any?, modifier: Modifier = Modifier) {
    val repo = (LocalContext.current.applicationContext as NoteShotApp).repo
    var size by remember { mutableStateOf(IntSize.Zero) }
    // [version] changes when the capture is edited, so the grid never keeps the previous picture.
    val bitmap by produceState<Bitmap?>(null, projectId, captureId, version, size) {
        if (size == IntSize.Zero) return@produceState
        value = withContext(Dispatchers.IO) {
            val file = repo.imageFile(projectId, captureId)
            val key = "${file.path}:${file.lastModified()}:${size.width}x${size.height}"
            ThumbCache.cache.get(key)
                ?: repo.loadThumbnail(projectId, captureId, size.width, size.height)?.also { ThumbCache.cache.put(key, it) }
        }
    }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceVariant).onSizeChanged { size = it }) {
        bitmap?.let {
            Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

/** Today, the time; any other day, the date. Both fit in half a phone's width. */
private fun formatDate(context: Context, ms: Long): String =
    DateUtils.formatDateTime(
        context,
        ms,
        if (DateUtils.isToday(ms)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH,
    )

@Composable
private fun SessionBanner(onStop: () -> Unit) {
    val active by CaptureSessionState.sessionActive.collectAsState()
    if (!active) return
    val projectName by CaptureSessionState.sessionProjectName.collectAsState()
    val count by CaptureSessionState.sessionCaptureCount.collectAsState()
    val view = LocalView.current
    val haptics = (LocalContext.current.applicationContext as NoteShotApp).prefs.settings.collectAsState().value.hapticsEnabled

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painterResource(R.drawable.ic_bolt),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    stringResource(R.string.session_banner_title, projectName),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    pluralStringResource(R.plurals.capture_count, count, count),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
            TextButton(onClick = {
                Haptics.tick(view, haptics)
                onStop()
            }) { Text(stringResource(R.string.session_action_stop)) }
        }
    }
}

// ---------------------------------------------------------------- projects list

@Composable
fun ProjectsScreen(
    vm: MainViewModel,
    onOpenCaptureSettings: () -> Unit,
    onStopSession: () -> Unit,
) {
    var creating by rememberSaveable { mutableStateOf(false) }
    var renameId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    val edgeRunning by CaptureSessionState.edgeRunning.collectAsState()
    val sessionActive by CaptureSessionState.sessionActive.collectAsState()

    val context = LocalContext.current
    val helpPrefs = remember { context.getSharedPreferences("noteshot_help", android.content.Context.MODE_PRIVATE) }
    var showHelp by rememberSaveable { mutableStateOf(!helpPrefs.getBoolean("how_to_seen", false)) }
    val closeHelp = {
        helpPrefs.edit().putBoolean("how_to_seen", true).apply()
        showHelp = false
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.projects_title)) },
                actions = {
                    val helpLabel = stringResource(R.string.how_to_open)
                    IconButton(onClick = { showHelp = true }, modifier = Modifier.semantics { contentDescription = helpLabel }) {
                        Text("?", style = MaterialTheme.typography.titleLarge)
                    }
                    IconButton(onClick = onOpenCaptureSettings) {
                        Box {
                            Icon(
                                painterResource(R.drawable.ic_tune),
                                stringResource(R.string.capture_settings_open),
                            )
                            if (edgeRunning || sessionActive) {
                                Box(
                                    Modifier
                                        .size(8.dp)
                                        .align(Alignment.TopEnd)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { creating = true }) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.project_new))
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SessionBanner(onStopSession)
            if (vm.rows.isEmpty()) {
                EmptyHome(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    onEnableHandle = onOpenCaptureSettings,
                    onHelp = { showHelp = true },
                )
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(vm.rows, key = { it.project.id }) { row ->
                        ProjectCard(
                            row,
                            onOpen = { vm.open(row.project.id) },
                            onRename = { renameId = row.project.id },
                            onActivate = { vm.setActive(row.project.id) },
                            onDelete = { deleteId = row.project.id },
                        )
                    }
                }
            }
        }
    }

    if (showHelp) {
        HowToDialog(
            onDismiss = closeHelp,
            onEnableHandle = { closeHelp(); onOpenCaptureSettings() },
        )
    }
    if (creating) {
        NameDialog(
            title = R.string.project_new_title, confirm = R.string.project_create, initial = "",
            onDismiss = { creating = false },
            onConfirm = { vm.createProject(it); creating = false },
        )
    }
    renameId?.let { id ->
        val current = vm.rows.firstOrNull { it.project.id == id }?.project?.name.orEmpty()
        NameDialog(
            title = R.string.project_rename_title, confirm = R.string.project_save_name, initial = current,
            onDismiss = { renameId = null },
            onConfirm = { vm.renameProject(id, it); renameId = null },
        )
    }
    deleteId?.let { id ->
        val name = vm.rows.firstOrNull { it.project.id == id }?.project?.name.orEmpty()
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(stringResource(R.string.project_delete_title)) },
            text = { Text(stringResource(R.string.project_delete_message, name)) },
            confirmButton = {
                TextButton(onClick = { vm.deleteProject(id); deleteId = null }) {
                    Text(stringResource(R.string.project_delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun EmptyHome(modifier: Modifier, onEnableHandle: () -> Unit, onHelp: () -> Unit) {
    Column(
        modifier.verticalScroll(rememberScrollState()).padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(176.dp).clip(RoundedCornerShape(44.dp)).background(Color(0xFF1D2128)),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painterResource(R.drawable.ic_launcher_foreground),
                contentDescription = null,
                modifier = Modifier.requiredSize(264.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
        Text(
            stringResource(R.string.home_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onEnableHandle) { Text(stringResource(R.string.how_to_enable)) }
        TextButton(onClick = onHelp) { Text(stringResource(R.string.how_to_open)) }
        Spacer(Modifier.height(16.dp))
        Text(
            "by egodivergente",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.outline,
        )
    }
}

@Composable
private fun HowToDialog(onDismiss: () -> Unit, onEnableHandle: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    val steps = listOf(
        R.string.how_to_handle_title to R.string.how_to_handle_body,
        R.string.how_to_session_title to R.string.how_to_session_body,
        R.string.how_to_other_title to R.string.how_to_other_body,
        R.string.how_to_export_title to R.string.how_to_export_body,
        R.string.how_to_data_title to R.string.how_to_data_body,
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.how_to_title)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                steps.forEach { (title, body) ->
                    Column {
                        Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(body), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (booleanResource(R.bool.show_promo)) {
                    Text(
                        stringResource(R.string.how_to_promo),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { runCatching { uriHandler.openUri("https://github.com/egodivergente/apk-explorer") } }
                            .padding(vertical = 16.dp),
                    )
                }
                val privacyUrl = stringResource(R.string.privacy_url)
                Text(
                    stringResource(R.string.privacy_link),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { runCatching { uriHandler.openUri(privacyUrl) } }
                        .padding(vertical = 16.dp),
                )
                Text(
                    "by egodivergente",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                )
            }
        },
        confirmButton = { TextButton(onClick = onEnableHandle) { Text(stringResource(R.string.how_to_enable)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.how_to_ok)) } },
    )
}

@Composable
private fun ProjectCard(
    row: ProjectRow,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onActivate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Box {
            if (row.coverCaptureId != null) {
                Thumb(row.project.id, row.coverCaptureId, row.lastUpdated, Modifier.fillMaxWidth().aspectRatio(1f))
            } else {
                Box(
                    Modifier.fillMaxWidth().aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(R.drawable.ic_screenshot),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.size(40.dp),
                    )
                }
            }
            if (row.active) {
                Text(
                    stringResource(R.string.project_active),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(top = 8.dp)) {
                Text(row.project.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    pluralStringResource(R.plurals.capture_count, row.captureCount, row.captureCount),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.project_more))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.project_rename)) }, onClick = { menu = false; onRename() })
                    if (!row.active) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.project_set_active)) }, onClick = { menu = false; onActivate() })
                    }
                    DropdownMenuItem(text = { Text(stringResource(R.string.project_delete)) }, onClick = { menu = false; onDelete() })
                }
            }
        }
        // Full width, below the menu: on a 360 dp phone the time does not fit beside it.
        Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 10.dp)) {
            Text(
                stringResource(R.string.project_updated, formatDate(context, row.lastUpdated)),
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            row.project.exportedAt?.let { exported ->
                Text(
                    stringResource(R.string.project_exported, formatDate(context, exported)),
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun NameDialog(title: Int, confirm: Int, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(60) },
                label = { Text(stringResource(R.string.project_name_label)) },
                singleLine = true,
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(stringResource(confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

// ---------------------------------------------------------------- project (capture grid)

@Composable
fun ProjectScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onCapture: (projectId: String) -> Unit,
    onEdit: (projectId: String, captureId: String) -> Unit,
    onStopSession: () -> Unit,
) {
    val project = vm.openProject ?: return
    val context = LocalContext.current
    val view = LocalView.current
    val haptics = (context.applicationContext as NoteShotApp).prefs.settings.collectAsState().value.hapticsEnabled
    val scope = rememberCoroutineScope()
    var showExport by rememberSaveable { mutableStateOf(false) }
    val deleteAfter = vm.deleteAfterExport
    var confirmDeleteAll by rememberSaveable { mutableStateOf(false) }
    var deleteCaptureId by rememberSaveable { mutableStateOf<String?>(null) }
    var menuCaptureId by remember { mutableStateOf<String?>(null) }
    var captionCaptureId by rememberSaveable { mutableStateOf<String?>(null) }

    // The result arrives when the share sheet closes (the chosen app may still be opening).
    val shareLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (deleteAfter) confirmDeleteAll = true
    }

    // Saving to a document the user picks: the write is verified, so deletion needs no second question.
    val onDocument: (Uri?) -> Unit = { uri ->
        if (uri != null) scope.launch {
            val delete = vm.deleteAfterExport
            val count = vm.saveExportTo(project.id, uri, delete)
            val message = when {
                count == null -> context.getString(R.string.export_failed)
                count > 0 -> context.resources.getQuantityString(R.plurals.export_saved_deleted, count, count)
                else -> context.getString(R.string.export_saved)
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
    // The MIME type is fixed when the launcher is created, hence one per format.
    val saveZipLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.Zip.mime), onDocument,
    )
    val savePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(ExportFormat.Pdf.mime), onDocument,
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(project.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                    }
                },
                actions = {
                    IconButton(onClick = { showExport = true }) {
                        Icon(painterResource(R.drawable.ic_ios_share), stringResource(R.string.project_export))
                    }
                },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Button(
                    onClick = {
                        Haptics.confirm(view, haptics)
                        onCapture(project.id)
                    },
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
                ) { Text(stringResource(R.string.project_capture_button)) }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            SessionBanner(onStopSession)
            if (vm.captures.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.project_empty_captures),
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(vm.captures, key = { _, c -> c.id }) { index, capture ->
                        val description = stringResource(R.string.capture_item_description, index + 1)
                        Box(
                            Modifier
                                .aspectRatio(9f / 16f)
                                .clip(RoundedCornerShape(8.dp))
                                .semantics { contentDescription = description }
                                .combinedClickable(
                                    onClick = { onEdit(project.id, capture.id) },
                                    onLongClick = {
                                        Haptics.longPress(view, haptics)
                                        menuCaptureId = capture.id
                                    },
                                ),
                        ) {
                            Thumb(project.id, capture.id, capture, Modifier.fillMaxSize())
                            if (capture.caption.isNotEmpty()) {
                                Text(
                                    capture.caption,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                        .background(Color.Black.copy(alpha = 0.6f))
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                            DropdownMenu(expanded = menuCaptureId == capture.id, onDismissRequest = { menuCaptureId = null }) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.capture_caption)) },
                                    onClick = { menuCaptureId = null; captionCaptureId = capture.id },
                                )
                                if (index > 0) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.capture_move_earlier)) },
                                        onClick = {
                                            Haptics.tick(view, haptics)
                                            menuCaptureId = null
                                            vm.moveCapture(project.id, capture.id, -1)
                                        },
                                    )
                                }
                                if (index < vm.captures.lastIndex) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.capture_move_later)) },
                                        onClick = {
                                            Haptics.tick(view, haptics)
                                            menuCaptureId = null
                                            vm.moveCapture(project.id, capture.id, 1)
                                        },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.capture_share)) },
                                    onClick = {
                                        menuCaptureId = null
                                        shareCapture(context, vm.imageFile(project.id, capture.id))
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.capture_delete)) },
                                    onClick = { menuCaptureId = null; deleteCaptureId = capture.id },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showExport) {
        ModalBottomSheet(onDismissRequest = { showExport = false }) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding()) {
                Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = vm.exportFormat == ExportFormat.Zip,
                        onClick = {
                            Haptics.tick(view, haptics)
                            vm.chooseExportFormat(ExportFormat.Zip)
                        },
                        label = { Text(stringResource(R.string.export_format_zip)) },
                    )
                    FilterChip(
                        selected = vm.exportFormat == ExportFormat.Pdf,
                        onClick = {
                            Haptics.tick(view, haptics)
                            vm.chooseExportFormat(ExportFormat.Pdf)
                        },
                        label = { Text(stringResource(R.string.export_format_pdf)) },
                    )
                }
                Button(
                    enabled = vm.captures.isNotEmpty(),
                    onClick = {
                        Haptics.confirm(view, haptics)
                        showExport = false
                        val launcher = if (vm.exportFormat == ExportFormat.Pdf) savePdfLauncher else saveZipLauncher
                        launcher.launch(vm.exportName(project))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.export_save)) }
                OutlinedButton(
                    enabled = vm.captures.isNotEmpty(),
                    onClick = {
                        Haptics.confirm(view, haptics)
                        scope.launch {
                            val zip = vm.buildExport(project.id)
                            if (zip == null) {
                                Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
                            } else {
                                showExport = false
                                shareLauncher.launch(shareChooser(context, zip))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.export_share)) }
                OutlinedButton(
                    enabled = vm.captures.isNotEmpty(),
                    onClick = {
                        Haptics.confirm(view, haptics)
                        scope.launch {
                            val share = vm.buildImageShare(project.id) { count ->
                                context.resources.getQuantityString(R.plurals.export_share_images_text, count, count)
                            }
                            if (share == null) {
                                Toast.makeText(context, R.string.export_failed, Toast.LENGTH_SHORT).show()
                            } else {
                                showExport = false
                                shareLauncher.launch(shareImagesChooser(context, share))
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.export_share_images)) }
                if (vm.captures.size > ExportNaming.CHAT_FILE_LIMIT) {
                    Text(
                        stringResource(R.string.export_share_images_many, ExportNaming.CHAT_FILE_LIMIT),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                    )
                }
                Row(
                    Modifier.fillMaxWidth().clickable {
                        Haptics.tick(view, haptics)
                        vm.chooseDeleteAfterExport(!deleteAfter)
                    }.padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = deleteAfter,
                        onCheckedChange = {
                            Haptics.tick(view, haptics)
                            vm.chooseDeleteAfterExport(it)
                        },
                    )
                    Text(stringResource(R.string.export_delete_after), style = MaterialTheme.typography.bodyLarge)
                }
                Text(
                    stringResource(R.string.export_helper),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(start = 12.dp, top = 4.dp),
                )
            }
        }
    }

    val sharedCount = vm.sharedCaptureIds.size
    if (confirmDeleteAll && sharedCount > 0) {
        AlertDialog(
            onDismissRequest = { confirmDeleteAll = false },
            text = { Text(pluralStringResource(R.plurals.export_confirm_delete, sharedCount, sharedCount)) },
            confirmButton = {
                TextButton(onClick = {
                    Haptics.reject(view, haptics)
                    vm.deleteSharedCaptures(project.id)
                    confirmDeleteAll = false
                }) {
                    Text(stringResource(R.string.project_delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteAll = false }) { Text(stringResource(R.string.export_keep)) }
            },
        )
    }

    captionCaptureId?.let { id ->
        val capture = vm.captures.firstOrNull { it.id == id }
        if (capture == null) {
            captionCaptureId = null
        } else {
            var text by rememberSaveable(id) { mutableStateOf(capture.caption) }
            AlertDialog(
                onDismissRequest = { captionCaptureId = null },
                title = { Text(stringResource(R.string.capture_caption)) },
                text = {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it.take(300) },
                        label = { Text(stringResource(R.string.capture_caption_label)) },
                        minLines = 2,
                        maxLines = 5,
                    )
                },
                confirmButton = {
                    TextButton(onClick = { vm.setCaption(project.id, id, text); captionCaptureId = null }) {
                        Text(stringResource(R.string.project_save_name))
                    }
                },
                dismissButton = {
                    TextButton(onClick = { captionCaptureId = null }) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
    }

    deleteCaptureId?.let { id ->
        val number = vm.captures.indexOfFirst { it.id == id } + 1
        AlertDialog(
            onDismissRequest = { deleteCaptureId = null },
            title = { Text(stringResource(R.string.capture_delete_title)) },
            text = { Text(stringResource(R.string.capture_delete_message, number)) },
            confirmButton = {
                TextButton(onClick = {
                    Haptics.reject(view, haptics)
                    vm.deleteCapture(project.id, id)
                    deleteCaptureId = null
                }) {
                    Text(stringResource(R.string.project_delete))
                }
            },
            dismissButton = { TextButton(onClick = { deleteCaptureId = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private fun shareChooser(context: Context, zip: File): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", zip)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = ExportFormat.of(zip.extension).mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, context.getString(R.string.export_share_chooser))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

/** All captures in order (001.png…) as images, with the notes as text for chat apps. */
private fun shareImagesChooser(context: Context, share: ImageShare): Intent {
    val uris = ArrayList(
        share.files.map { FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", it) },
    )
    val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
        type = "image/png"
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        putExtra(Intent.EXTRA_TEXT, share.text)
        clipData = ClipData.newRawUri(null, uris.first()).also { data ->
            uris.drop(1).forEach { data.addItem(context.contentResolver, ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(send, context.getString(R.string.export_share_chooser))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

private fun shareCapture(context: Context, file: File) {
    if (!file.exists()) return
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(
        Intent.createChooser(send, context.getString(R.string.capture_share_chooser))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
    )
}
