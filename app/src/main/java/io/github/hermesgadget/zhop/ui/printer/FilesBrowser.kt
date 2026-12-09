package io.github.hermesgadget.zhop.ui.printer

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import io.github.hermesgadget.zhop.ui.components.EmptyState
import io.github.hermesgadget.zhop.ui.components.RemoteImage
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.formatBytes
import io.github.hermesgadget.zhop.ui.components.formatDuration

@Composable
internal fun FilesBrowser(
    files: List<PrintFile>,
    printedFiles: Set<String>,
    folders: List<PrinterFolder>,
    folderTrail: List<PrinterFolder>,
    loading: Boolean,
    uploadEnabled: Boolean,
    uploadNote: String?,
    selectionMode: Boolean,
    selectedIds: Set<String>,
    onToggleSelection: (String) -> Unit,
    onSelectionMode: (Boolean) -> Unit,
    onClearSelection: () -> Unit,
    onBatchMove: () -> Unit,
    onBatchDelete: () -> Unit,
    onRefresh: () -> Unit,
    onStart: (PrintFile) -> Unit,
    onPreview: (PrintFile) -> Unit,
    onGcode: (PrintFile) -> Unit,
    onFleetPrint: (PrintFile) -> Unit,
    onUpload: () -> Unit,
    onDelete: (PrintFile) -> Unit,
    onDownload: (PrintFile) -> Unit,
    onRename: (PrintFile) -> Unit,
    onMove: (PrintFile) -> Unit,
    onOpenFolder: (PrinterFolder) -> Unit,
    onUp: () -> Unit,
    onNewFolder: () -> Unit,
) {
    val selectedCount = files.count { it.id in selectedIds }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item {
            FilesToolbar(
                selectionMode = selectionMode,
                selectedCount = selectedCount,
                hasFiles = files.isNotEmpty(),
                canCreate = !loading,
                canUpload = !loading && uploadEnabled,
                onCancelSelection = onClearSelection,
                onBatchMove = onBatchMove,
                onBatchDelete = onBatchDelete,
                onNewFolder = onNewFolder,
                onRefresh = onRefresh,
                onUpload = onUpload,
                onSelect = { onSelectionMode(true) },
            )
        }
        if (!loading && uploadNote != null) item {
            Text(uploadNote, style = MaterialTheme.typography.bodySmall)
        }
        if (folderTrail.isNotEmpty()) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onUp) { Text(stringResource(R.string.printer_up)) }
                    Text(
                        folderTrail.joinToString(" / ") { it.name },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (!loading && folders.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    folders.forEach { folder ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onOpenFolder(folder) }.padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Text(folder.name, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                    HorizontalDivider()
                }
            }
        }
        when {
            loading -> items(4) { FileRowSkeleton() }
            files.isEmpty() -> item {
                EmptyState(stringResource(R.string.printer_no_files_title), stringResource(R.string.printer_no_files_body))
            }
            else -> {
                items(files, key = { it.id }) { file ->
                    FileCard(
                        file = file,
                        printed = file.name in printedFiles,
                        selectionMode = selectionMode,
                        selected = file.id in selectedIds,
                        onToggleSelection = { onToggleSelection(file.id) },
                        onStart = { onStart(file) },
                        onPreview = { onPreview(file) },
                        onGcode = { onGcode(file) },
                        onFleetPrint = { onFleetPrint(file) },
                        onDelete = { onDelete(file) },
                        onDownload = { onDownload(file) },
                        onRename = { onRename(file) },
                        onMove = { onMove(file) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilesToolbar(
    selectionMode: Boolean,
    selectedCount: Int,
    hasFiles: Boolean,
    canCreate: Boolean,
    canUpload: Boolean,
    onCancelSelection: () -> Unit,
    onBatchMove: () -> Unit,
    onBatchDelete: () -> Unit,
    onNewFolder: () -> Unit,
    onRefresh: () -> Unit,
    onUpload: () -> Unit,
    onSelect: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        if (selectionMode) {
            Text(stringResource(R.string.printer_selected_count, selectedCount), style = MaterialTheme.typography.titleMedium)
            Row {
                TextButton(enabled = selectedCount > 0, onClick = onBatchMove) { Text(stringResource(R.string.common_move)) }
                TextButton(enabled = selectedCount > 0, onClick = onBatchDelete) {
                    Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
                }
                TextButton(onClick = onCancelSelection) { Text(stringResource(R.string.common_cancel)) }
            }
        } else {
            Text(stringResource(R.string.printer_files_title), style = MaterialTheme.typography.titleMedium)
            Row {
                IconButton(onClick = onNewFolder, enabled = canCreate) {
                    Icon(Icons.Outlined.CreateNewFolder, contentDescription = stringResource(R.string.printer_new_folder))
                }
                TextButton(onClick = onRefresh) { Text(stringResource(R.string.common_refresh)) }
                TextButton(onClick = onUpload, enabled = canUpload) { Text(stringResource(R.string.common_upload)) }
                if (hasFiles) TextButton(onClick = onSelect) { Text(stringResource(R.string.printer_select)) }
            }
        }
    }
}

@Composable
private fun FileCard(
    file: PrintFile,
    printed: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelection: () -> Unit,
    onStart: () -> Unit,
    onPreview: () -> Unit,
    onGcode: () -> Unit,
    onFleetPrint: () -> Unit,
    onDelete: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
) {
    var menuOpen by remember(file.id) { mutableStateOf(false) }
    SectionCard(file.name) {
        Row(
            Modifier.fillMaxWidth().clickable { if (selectionMode) onToggleSelection() else onPreview() },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onToggleSelection() })
            }
            RemoteImage(
                url = file.thumbnailUrl,
                modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)),
                maxWidth = 256,
                contentDescription = stringResource(R.string.printer_preview_description, file.name),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    listOfNotNull(
                        file.sizeBytes?.let { formatBytes(it) },
                        file.printTimeSeconds?.let { formatDuration(it) },
                        file.filamentGrams?.let { stringResource(R.string.printer_filament_grams_short, it) },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (printed) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            Icons.Outlined.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(stringResource(R.string.printer_printed), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (!selectionMode) {
                Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = stringResource(R.string.printer_file_actions))
                        }
                        if (menuOpen) {
                            FileMenu(
                                canPreviewGcode = file.name.endsWith(".gcode", true) || file.name.endsWith(".3mf", true),
                                onDismiss = { menuOpen = false },
                                onGcode = onGcode,
                                onFleetPrint = onFleetPrint,
                                onMove = onMove,
                                onRename = onRename,
                                onDownload = onDownload,
                                onDelete = onDelete,
                            )
                        }
                    }
                    Button(onClick = onStart) {
                        Icon(Icons.Outlined.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.common_start))
                    }
                }
            }
        }
    }
}

@Composable
private fun FileMenu(
    canPreviewGcode: Boolean,
    onDismiss: () -> Unit,
    onGcode: () -> Unit,
    onFleetPrint: () -> Unit,
    onMove: () -> Unit,
    onRename: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = true, onDismissRequest = onDismiss) {
        if (canPreviewGcode) {
            DropdownMenuItem(text = { Text(stringResource(R.string.printer_gcode_view)) }, onClick = { onDismiss(); onGcode() })
        }
        DropdownMenuItem(text = { Text(stringResource(R.string.printer_fleet_title)) }, onClick = { onDismiss(); onFleetPrint() })
        DropdownMenuItem(text = { Text(stringResource(R.string.common_move)) }, onClick = { onDismiss(); onMove() })
        DropdownMenuItem(text = { Text(stringResource(R.string.common_rename)) }, onClick = { onDismiss(); onRename() })
        DropdownMenuItem(text = { Text(stringResource(R.string.common_download)) }, onClick = { onDismiss(); onDownload() })
        DropdownMenuItem(
            text = { Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error) },
            onClick = { onDismiss(); onDelete() },
        )
    }
}

@Composable
private fun FileRowSkeleton() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth(0.72f)
                        .height(14.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
                Box(
                    Modifier
                        .fillMaxWidth(0.42f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)),
                )
            }
        }
    }
}
