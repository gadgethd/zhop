package io.github.hermesgadget.zhop.ui.settings

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.lifecycle.viewModelScope
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.data.AutomaticBackups
import io.github.hermesgadget.zhop.core.data.BackupScheduler
import io.github.hermesgadget.zhop.core.data.BackupSettingsError
import io.github.hermesgadget.zhop.core.model.AutomaticBackupSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** Place in Settings' existing Backup section, next to manual export and import. */
@Composable
internal fun AutomaticBackupControls(settings: AutomaticBackupSettings) {
    val context = LocalContext.current.applicationContext
    val factory = remember(context) { viewModelFactory {
        initializer { AutomaticBackupViewModel(AutomaticBackups.get(context)) }
    } }
    val controls: AutomaticBackupViewModel = viewModel(factory = factory)
    val busy by controls.busy.collectAsStateWithLifecycle()
    val error by controls.error.collectAsStateWithLifecycle()
    var confirmKeys by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.data?.let { controls.selectFolder(it.toString()) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BackupToggle(stringResource(R.string.settings_automatic_backups), settings.enabled, !busy && settings.destinationTreeUri != null, controls::setEnabled)
        Text(stringResource(R.string.settings_automatic_backups_summary))
        if (settings.destinationTreeUri != null && !settings.enabled) {
            Text(
                stringResource(R.string.settings_backup_folder_ready),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(enabled = !busy, onClick = {
            picker.launch(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                putExtra(Intent.EXTRA_LOCAL_ONLY, true)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
            })
        }) { Text(stringResource(if (settings.destinationTreeUri == null) R.string.settings_choose_local_folder else R.string.settings_change_backup_folder)) }
        if (settings.destinationTreeUri != null) {
            BackupChoices(stringResource(R.string.settings_repeat_every), settings.intervalDays, listOf(1, 3, 7), "d", !busy, controls::setInterval)
            BackupChoices(stringResource(R.string.settings_backups_to_keep), settings.retentionCount, listOf(3, 7, 14), "", !busy, controls::setRetention)
            BackupToggle(stringResource(R.string.settings_include_saved_keys), settings.includeSecrets, !busy) {
                if (it) confirmKeys = true else controls.setIncludeSecrets(false)
            }
            Text(stringResource(if (settings.includeSecrets) R.string.settings_saved_keys_included else R.string.settings_saved_keys_not_included))
        }
        settings.nextRunAtEpochMillis?.let { Text(backupTime(stringResource(R.string.settings_next_backup_approx), it)) }
        settings.lastSuccessAtEpochMillis?.let { Text(backupTime(stringResource(R.string.settings_last_backup_saved), it)) }
        settings.lastFailureAtEpochMillis?.let { Text(backupTime(stringResource(R.string.settings_last_failure), it)) }
        (error ?: settings.lastFailureReason)?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    if (confirmKeys) {
        AlertDialog(
            onDismissRequest = { confirmKeys = false },
            title = { Text(stringResource(R.string.settings_include_saved_keys_title)) },
            text = { Text(stringResource(R.string.settings_include_saved_keys_body)) },
            confirmButton = { TextButton(onClick = {
                confirmKeys = false
                controls.setIncludeSecrets(true)
            }) { Text(stringResource(R.string.settings_include_keys)) } },
            dismissButton = { TextButton(onClick = { confirmKeys = false }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@Composable
private fun BackupToggle(label: String, checked: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = change, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
private fun BackupChoices(label: String, value: Int, choices: List<Int>, suffix: String, enabled: Boolean, change: (Int) -> Unit) {
    Text(label)
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (choices + value).distinct().sorted().forEach { option ->
            FilterChip(selected = option == value, onClick = { change(option) }, enabled = enabled,
                label = { Text(if (suffix.isEmpty()) "$option" else stringResource(R.string.settings_backup_interval_option, option, suffix)) })
        }
    }
}

@Composable
private fun backupTime(label: String, time: Long): String =
    stringResource(
        R.string.settings_backup_time,
        label,
        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(time)),
    )

internal class AutomaticBackupViewModel(private val scheduler: BackupScheduler) : ViewModel() {
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun selectFolder(tree: String) = update { scheduler.selectFolder(tree) }
    fun setEnabled(enabled: Boolean) = update { scheduler.setEnabled(enabled) }
    fun setInterval(days: Int) = update { scheduler.setInterval(days) }
    fun setRetention(count: Int) = update { scheduler.setRetention(count) }
    fun setIncludeSecrets(include: Boolean) = update { scheduler.setIncludeSecrets(include) }

    private fun update(change: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        _error.value = null
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { change() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: BackupSettingsError) {
                _error.value = e.message
            } catch (_: Exception) {
                _error.value = "Could not save automatic backup settings. Try again."
            } finally {
                _busy.value = false
            }
        }
    }
}
