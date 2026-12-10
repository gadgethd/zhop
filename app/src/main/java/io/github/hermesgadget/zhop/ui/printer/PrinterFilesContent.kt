package io.github.hermesgadget.zhop.ui.printer

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot

@Composable
internal fun PrinterFilesContent(
    viewModel: PrinterDetailViewModel,
    profile: PrinterProfile?,
    snapshot: PrinterSnapshot,
    fleetPrint: FleetPrintOperation,
) {
    val folder by viewModel.folder.collectAsStateWithLifecycle()
    val printedFiles by viewModel.printedFiles.collectAsStateWithLifecycle()
    val files = folder.files
    val folders = folder.folders
    val requestId = folder.requestId
    val previews by viewModel.previews.collectAsStateWithLifecycle()
    val loadingPreviews by viewModel.loadingPreviews.collectAsStateWithLifecycle()
    val gcodeViewer by viewModel.gcodeViewer.collectAsStateWithLifecycle()

    var selectionMode by remember(requestId) { mutableStateOf(false) }
    var selectedIds by remember(requestId) { mutableStateOf<Set<String>>(emptySet()) }
    var showBatchMove by remember(requestId) { mutableStateOf(false) }
    var showBatchDelete by remember(requestId) { mutableStateOf(false) }
    var pendingFile by remember(requestId) { mutableStateOf<PrintFile?>(null) }
    var previewFile by remember(requestId) { mutableStateOf<PrintFile?>(null) }
    var pendingDeleteFile by remember(requestId) { mutableStateOf<PrintFile?>(null) }
    var pendingRenameFile by remember(requestId) { mutableStateOf<PrintFile?>(null) }
    var renameName by remember(requestId) { mutableStateOf("") }
    var pendingMoveFile by remember(requestId) { mutableStateOf<PrintFile?>(null) }
    var showNewFolder by remember(requestId) { mutableStateOf(false) }
    var newFolderName by remember(requestId) { mutableStateOf("") }
    val selectedFiles = files.filter { it.id in selectedIds }

    LaunchedEffect(viewModel) {
        val state = viewModel.folder.value
        if (state.requestId == 0L || (!state.loading && state.files.isEmpty() && state.folders.isEmpty())) {
            viewModel.refreshFiles()
        }
    }
    LaunchedEffect(requestId, previewFile) { previewFile?.let(viewModel::loadPreviews) }

    val uploadLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent(), viewModel::upload)
    val downloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"), viewModel::downloadTo,
    )
    val uploadDestination = profile?.let { UploadDestination.forFolder(it.driver, folder.location.folder) }

    FilesBrowser(
        files = files,
        printedFiles = printedFiles,
        folders = folders,
        folderTrail = folder.trail,
        loading = folder.loading,
        uploadEnabled = uploadDestination is UploadDestination.Library,
        uploadNote = (uploadDestination as? UploadDestination.Unsupported)?.reasonRes?.let { stringResource(it) },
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
        onGcode = { viewModel.openGcode(requestId, it) },
        onFleetPrint = { viewModel.prepareFleetPrint(requestId, it, fleetPrint) },
        onUpload = { if (viewModel.beginUpload(requestId)) uploadLauncher.launch("*/*") },
        onDelete = { pendingDeleteFile = it },
        onDownload = {
            if (viewModel.beginDownload(requestId, it)) downloadLauncher.launch(it.name)
        },
        onRename = {
            pendingRenameFile = it
            renameName = it.name
        },
        onMove = { pendingMoveFile = it },
        onOpenFolder = { viewModel.openFolder(requestId, it) },
        onUp = viewModel::goUp,
        onNewFolder = { showNewFolder = true },
    )

    pendingFile?.let { file ->
        StartPrintDialog(
            file = file,
            requestId = requestId,
            viewModel = viewModel,
            isBambu = profile?.driver == DriverType.BAMBUDDY || profile?.driver == DriverType.BAMBU_LAN,
            isBambuLan = profile?.driver == DriverType.BAMBU_LAN,
            hasAms = snapshot.ams.any { it.id >= 0 && it.trays.isNotEmpty() },
            onDismiss = { pendingFile = null },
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
            title = stringResource(R.string.printer_delete_named_title, file.name),
            body = stringResource(R.string.printer_delete_file_body),
            confirmLabel = stringResource(R.string.common_delete),
            destructive = true,
            onDismiss = { pendingDeleteFile = null },
            onConfirm = {
                pendingDeleteFile = null
                viewModel.deleteFile(requestId, file)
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
                viewModel.renameFile(requestId, file, renameName.trim())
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
                viewModel.moveFile(requestId, file, folder)
            },
        )
    }

    if (showNewFolder) {
        TextInputDialog(
            title = stringResource(R.string.printer_new_folder),
            label = stringResource(R.string.printer_folder_name),
            value = newFolderName,
            onValueChange = { newFolderName = it },
            confirmLabel = stringResource(R.string.printer_create),
            onDismiss = {
                showNewFolder = false
                newFolderName = ""
            },
            onConfirm = {
                viewModel.createFolder(requestId, newFolderName.trim())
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
                viewModel.moveFiles(requestId, selectedFiles, folder)
                selectionMode = false
                selectedIds = emptySet()
            },
        )
    }

    if (showBatchDelete) {
        ConfirmFileAction(
            title = pluralStringResource(R.plurals.printer_delete_files_title, selectedFiles.size, selectedFiles.size),
            body = stringResource(R.string.printer_delete_files_body),
            confirmLabel = stringResource(R.string.common_delete),
            destructive = true,
            onDismiss = { showBatchDelete = false },
            onConfirm = {
                showBatchDelete = false
                viewModel.deleteFiles(requestId, selectedFiles)
                selectionMode = false
                selectedIds = emptySet()
            },
        )
    }
}
