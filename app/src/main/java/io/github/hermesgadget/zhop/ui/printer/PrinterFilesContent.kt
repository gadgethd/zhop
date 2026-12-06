package io.github.hermesgadget.zhop.ui.printer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.CommandResult
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot

@Composable
fun PrinterFilesContent(
    viewModel: PrinterDetailViewModel,
    profile: PrinterProfile?,
    snapshot: PrinterSnapshot,
    snackbar: SnackbarHostState,
) {
    val files by viewModel.files.collectAsStateWithLifecycle()
    val printedFiles by viewModel.printedFiles.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val folderTrail by viewModel.folderTrail.collectAsStateWithLifecycle()
    val loading by viewModel.loadingFiles.collectAsStateWithLifecycle()
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    val loadingPreviews by viewModel.loadingPreviews.collectAsStateWithLifecycle()
    val gcodeViewer by viewModel.gcodeViewer.collectAsStateWithLifecycle()
    val fleetPrint by viewModel.fleetPrint.collectAsStateWithLifecycle()

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchMove by remember { mutableStateOf(false) }
    var showBatchDelete by remember { mutableStateOf(false) }
    var pendingFile by remember { mutableStateOf<PrintFile?>(null) }
    var previewFile by remember { mutableStateOf<PrintFile?>(null) }
    var pendingDeleteFile by remember { mutableStateOf<PrintFile?>(null) }
    var pendingRenameFile by remember { mutableStateOf<PrintFile?>(null) }
    var renameName by remember { mutableStateOf("") }
    var pendingMoveFile by remember { mutableStateOf<PrintFile?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    val selectedFiles = files.filter { it.id in selectedIds }

    LaunchedEffect(Unit) { if (files.isEmpty()) viewModel.refreshFiles() }
    LaunchedEffect(folderTrail) {
        selectionMode = false
        selectedIds = emptySet()
    }
    LaunchedEffect(previewFile) { previewFile?.let(viewModel::loadPreviews) }
    LaunchedEffect(fleetPrint.message) {
        fleetPrint.message?.let { snackbar.showSnackbar(it) }
    }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let(viewModel::upload)
    }
    val downloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        uri?.let(viewModel::downloadTo)
    }

    FilesBrowser(
        files = files,
        printedFiles = printedFiles,
        folders = folders,
        folderTrail = folderTrail,
        loading = loading,
        selectionMode = selectionMode,
        selectedIds = selectedIds,
        onToggleSelection = { id ->
            selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        },
        onSelectionMode = { selectionMode = it },
        onClearSelection = {
            selectionMode = false
            selectedIds = emptySet()
        },
        onBatchMove = { showBatchMove = true },
        onBatchDelete = { showBatchDelete = true },
        onRefresh = viewModel::refreshFiles,
        onStart = { pendingFile = it },
        onPreview = { previewFile = it },
        onGcode = viewModel::openGcode,
        onFleetPrint = viewModel::prepareFleetPrint,
        onUpload = { uploadLauncher.launch("*/*") },
        onDelete = { pendingDeleteFile = it },
        onDownload = {
            viewModel.beginDownload(it)
            downloadLauncher.launch(it.name)
        },
        onRename = {
            pendingRenameFile = it
            renameName = it.name
        },
        onMove = { pendingMoveFile = it },
        onOpenFolder = viewModel::openFolder,
        onUp = viewModel::goUp,
        onNewFolder = { showNewFolder = true },
    )

    pendingFile?.let { file ->
        StartPrintDialog(
            file = file,
            isBambu = profile?.driver == DriverType.BAMBUDDY || profile?.driver == DriverType.BAMBU_LAN,
            isBambuLan = profile?.driver == DriverType.BAMBU_LAN,
            hasAms = snapshot.ams.any { it.id >= 0 && it.trays.isNotEmpty() },
            onDismiss = { pendingFile = null },
            onStart = { options ->
                pendingFile = null
                viewModel.startFile(file, options)
            },
        )
    }

    fleetPrint.file?.let { file ->
        FleetPrintDialog(
            fileName = file.name,
            sourceName = profile?.name ?: "this printer",
            targets = fleetPrint.targets,
            busy = fleetPrint.running,
            onDismiss = viewModel::dismissFleetPrint,
            onStart = viewModel::startFleetPrint,
        )
    }

    previewFile?.let { file ->
        FilePreviewDialog(
            file = file,
            previews = previews,
            loading = loadingPreviews,
            onDismiss = { previewFile = null },
        )
    }

    when (val state = gcodeViewer) {
        GcodeViewerState.Idle -> Unit
        is GcodeViewerState.Loading -> GcodeViewerDialog(
            fileName = state.file.name,
            preview = null,
            loading = true,
            error = null,
            onDismiss = viewModel::closeGcode,
        )
        is GcodeViewerState.Ready -> GcodeViewerDialog(
            fileName = state.file.name,
            preview = state.preview,
            loading = false,
            error = null,
            onDismiss = viewModel::closeGcode,
        )
        is GcodeViewerState.Failed -> GcodeViewerDialog(
            fileName = state.file.name,
            preview = null,
            loading = false,
            error = state.message,
            onDismiss = viewModel::closeGcode,
        )
    }

    pendingDeleteFile?.let { file ->
        ConfirmFileAction(
            title = "Delete ${file.name}?",
            body = "This removes the file from the printer. It cannot be undone.",
            confirmLabel = "Delete",
            destructive = true,
            onDismiss = { pendingDeleteFile = null },
            onConfirm = {
                pendingDeleteFile = null
                viewModel.deleteFile(file)
            },
        )
    }

    pendingRenameFile?.let { file ->
        RenameFileDialog(
            file = file,
            name = renameName,
            onNameChange = { renameName = it },
            onDismiss = { pendingRenameFile = null },
            onRename = {
                pendingRenameFile = null
                viewModel.renameFile(file, renameName.trim())
            },
        )
    }

    pendingMoveFile?.let { file ->
        MoveFileDialog(
            file = file,
            folders = folders,
            onDismiss = { pendingMoveFile = null },
            onMove = { folder ->
                pendingMoveFile = null
                viewModel.moveFile(file, folder)
            },
        )
    }

    if (showNewFolder) {
        TextInputDialog(
            title = "New folder",
            label = "Folder name",
            value = newFolderName,
            onValueChange = { newFolderName = it },
            confirmLabel = "Create",
            onDismiss = {
                showNewFolder = false
                newFolderName = ""
            },
            onConfirm = {
                viewModel.createFolder(newFolderName.trim())
                showNewFolder = false
                newFolderName = ""
            },
        )
    }

    if (showBatchMove) {
        MoveFilesDialog(
            count = selectedFiles.size,
            folders = folders,
            onDismiss = { showBatchMove = false },
            onMove = { folder ->
                showBatchMove = false
                viewModel.moveFiles(selectedFiles, folder)
                selectionMode = false
                selectedIds = emptySet()
            },
        )
    }

    if (showBatchDelete) {
        ConfirmFileAction(
            title = "Delete ${selectedFiles.size} files?",
            body = "This cannot be undone.",
            confirmLabel = "Delete",
            destructive = true,
            onDismiss = { showBatchDelete = false },
            onConfirm = {
                showBatchDelete = false
                viewModel.deleteFiles(selectedFiles)
                selectionMode = false
                selectedIds = emptySet()
            },
        )
    }
}
