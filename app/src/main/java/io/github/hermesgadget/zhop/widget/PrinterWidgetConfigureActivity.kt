package io.github.hermesgadget.zhop.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.hermesgadget.zhop.MainActivity
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.ZhopApplication
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.core.model.PrinterProfile
import io.github.hermesgadget.zhop.ui.theme.ZhopTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Per-widget configuration. Glance stores the chosen printer in the widget's
 * own Preferences datastore, so two Zhop printer widgets can watch two
 * different machines.
 */
@OptIn(ExperimentalMaterial3Api::class)
class PrinterWidgetConfigureActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_CANCELED, result)
        val glanceId = printerGlanceId(appWidgetId)
        if (glanceId == null) {
            finish()
            return
        }
        val repository = (application as ZhopApplication).container.repository
        val eligibleProfiles = repository.profiles.map { it.widgetEligible() }
        enableEdgeToEdge()
        lifecycleScope.launch {
            // Load before showing the picker, so an initial profile emission can't replace the saved ID.
            val preferences: Preferences = try {
                getAppWidgetState(this@PrinterWidgetConfigureActivity, PreferencesGlanceStateDefinition, glanceId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w("PrinterWidgetConfig", "Could not read widget selection", error)
                finish()
                return@launch
            }
            val initialProfiles = eligibleProfiles.first()
            setContent {
                ZhopTheme {
                    val profiles by eligibleProfiles.collectAsStateWithLifecycle(initialValue = initialProfiles)
                    ConfigureScreen(
                        profiles = profiles,
                        initialId = preferences[PrinterWidget.PRINTER_ID],
                        onCancel = { finish() },
                        onSave = { printerId ->
                            if (eligibleProfiles.first().none { it.id == printerId }) {
                                Result.failure(IllegalArgumentException(getString(R.string.widget_configure_error_printer_unavailable)))
                            } else {
                                saveWidget(appWidgetId, printerId, result)
                            }
                        },
                    )
                }
            }
        }
    }

    private fun printerGlanceId(appWidgetId: Int): GlanceId? {
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return null
        val expected = ComponentName(this, PrinterWidgetReceiver::class.java)
        if (AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)?.provider != expected) return null
        return try {
            GlanceAppWidgetManager(this).getGlanceIdBy(appWidgetId)
        } catch (_: IllegalArgumentException) {
            null // Widget removed while the host was opening or saving configuration.
        }
    }

    private suspend fun saveWidget(appWidgetId: Int, printerId: String, result: Intent): Result<Unit> {
        val glanceId = printerGlanceId(appWidgetId)
            ?: return Result.failure(IllegalStateException(getString(R.string.widget_configure_error_widget_unavailable)))
        try {
            updateAppWidgetState(this, glanceId) { prefs ->
                prefs[PrinterWidget.PRINTER_ID] = printerId
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("PrinterWidgetConfig", "Could not save widget selection", error)
            return Result.failure(IllegalStateException(getString(R.string.widget_configure_error_save_failed)))
        }
        // The selection is already saved. Don't report cancellation to the launcher if scheduling fails.
        try {
            PrinterWidget().update(this, glanceId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("PrinterWidgetConfig", "Selection saved but redraw failed", error)
        }
        setResult(RESULT_OK, result)
        finish()
        return Result.success(Unit)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ConfigureScreen(
    profiles: List<PrinterProfile>,
    initialId: String?,
    onCancel: () -> Unit,
    onSave: suspend (String) -> Result<Unit>,
) {
    val context = LocalContext.current
    val saveFailedMessage = stringResource(R.string.widget_configure_error_save_failed)
    var selectedId by rememberSaveable { mutableStateOf(initialId) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun save() {
        if (saving) return
        val id = selectedId?.takeIf { id -> profiles.any { it.id == id } } ?: return
        saving = true
        error = null
        scope.launch {
            onSave(id).onFailure {
                saving = false
                error = it.message ?: saveFailedMessage
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.widget_choose_a_printer)) },
                navigationIcon = {
                    IconButton(onClick = onCancel) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_cancel))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.width(0.dp))
            Text(
                text = stringResource(R.string.widget_configure_intro),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 12.dp),
            )
            if (selectedId != null && profiles.none { it.id == selectedId }) {
                Text(stringResource(R.string.widget_configure_printer_unavailable),
                    style = MaterialTheme.typography.bodyMedium)
            }
            if (profiles.isEmpty()) {
                Text(
                    text = stringResource(R.string.widget_configure_no_printers),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
                Button(onClick = {
                    context.startActivity(
                        Intent(context, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    )
                    onCancel()
                }) { Text(stringResource(R.string.widget_open_zhop)) }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(profiles, key = { it.id }) { profile ->
                        val selected = selectedId == profile.id
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedId = profile.id },
                            colors = CardDefaults.cardColors(
                                containerColor = if (selected) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                            ),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = selected,
                                    onClick = { selectedId = profile.id },
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(profile.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        when (profile.driver) {
                                            DriverType.MOONRAKER -> stringResource(R.string.widget_driver_moonraker)
                                            DriverType.BAMBUDDY -> stringResource(R.string.widget_driver_bambuddy)
                                            DriverType.BAMBU_LAN -> stringResource(R.string.widget_driver_bambu_lan)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                if (error != null) {
                    Text(
                        text = error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }
                Button(
                    onClick = ::save,
                    enabled = !saving && profiles.any { it.id == selectedId },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier
                                .width(18.dp)
                                .height(18.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Text(stringResource(R.string.widget_configure_use_printer))
                    }
                }
            }
        }
    }
}
