package io.github.hermesgadget.zhop.ui.printer

import androidx.annotation.StringRes
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrintFile
import io.github.hermesgadget.zhop.core.model.PrinterFolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal data class FolderLocation(val printerId: String, val folder: PrinterFolder? = null)

internal data class FolderContents(val files: List<PrintFile>, val folders: List<PrinterFolder>)

internal data class FolderUiState(
    val location: FolderLocation,
    val requestId: Long = 0,
    val trail: List<PrinterFolder> = emptyList(),
    val loading: Boolean = true,
    val files: List<PrintFile> = emptyList(),
    val folders: List<PrinterFolder> = emptyList(),
)

/** A breadcrumb and its rows have one lifetime. All methods run on the UI thread. */
internal class FolderBrowser(
    printerId: String,
    private val scope: CoroutineScope,
    private val read: suspend (String, PrinterFolder?) -> FolderContents,
) {
    private val current = MutableStateFlow(FolderUiState(FolderLocation(printerId)))
    val state = current.asStateFlow()
    private var loadJob: Job? = null

    fun refresh() = load(current.value.trail)

    fun open(requestId: Long, folder: PrinterFolder) {
        val shown = current.value
        if (authorize(requestId) != null && folder in shown.folders) load(shown.trail + folder)
    }

    fun up() {
        val trail = current.value.trail
        if (trail.isNotEmpty()) load(trail.dropLast(1))
    }

    fun authorize(requestId: Long, files: List<PrintFile> = emptyList()): FolderLocation? {
        val shown = current.value
        return shown.location.takeIf {
            requestId == shown.requestId && !shown.loading && shown.files.containsAll(files)
        }
    }

    fun refreshIfAffected(vararg locations: FolderLocation) {
        val shown = current.value.location
        if (locations.any {
                it.printerId == shown.printerId && it.folder?.id == shown.folder?.id && it.folder?.path == shown.folder?.path
            }
        ) refresh()
    }

    private fun load(trail: List<PrinterFolder>) {
        val next = FolderUiState(
            location = current.value.location.copy(folder = trail.lastOrNull()),
            requestId = current.value.requestId + 1,
            trail = trail,
        )
        current.value = next
        loadJob?.cancel()
        loadJob = scope.launch {
            val rows = read(next.location.printerId, next.location.folder)
            if (current.value.requestId == next.requestId) {
                current.value = next.copy(loading = false, files = rows.files, folders = rows.folders)
            }
        }
    }
}

internal sealed interface UploadDestination {
    data class Library(val folder: String?, val relativeDirectory: String? = null) : UploadDestination {
        fun uploadName(displayName: String): String? {
            if (!isPathSegment(displayName)) return null
            return if (relativeDirectory == null) displayName else "$relativeDirectory/$displayName"
        }
    }
    data class Unsupported(@StringRes val reasonRes: Int) : UploadDestination

    companion object {
        private fun isPathSegment(name: String): Boolean =
            name.isNotBlank() && name != "." && name != ".." && name.none { it == '/' || it == '\\' || it.isISOControl() }

        fun forFolder(driver: DriverType, folder: PrinterFolder?): UploadDestination {
            if (folder == null) return Library(null)
            return when (driver) {
                DriverType.BAMBUDDY -> Library(folder.id)
                DriverType.BAMBU_LAN -> folder.path?.takeIf { it.isNotBlank() }?.let(::Library)
                    ?: Unsupported(R.string.printer_upload_no_path)
                // Moonraker takes a root separately and accepts a root-relative multipart filename.
                DriverType.MOONRAKER -> folder.path?.takeIf { path ->
                    path == path.trimStart() && path.split('/').all(::isPathSegment)
                }
                    ?.let { Library(folder = null, relativeDirectory = it) }
                    ?: Unsupported(R.string.printer_upload_no_path)
            }
        }
    }
}
