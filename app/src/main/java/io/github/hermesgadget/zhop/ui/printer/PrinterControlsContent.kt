package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.PowerOff
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.Capability
import io.github.hermesgadget.zhop.core.model.MacroPreferences
import io.github.hermesgadget.zhop.core.model.PowerDevice
import io.github.hermesgadget.zhop.core.model.PrinterCommand
import io.github.hermesgadget.zhop.core.model.PrinterSnapshot
import io.github.hermesgadget.zhop.core.model.PrinterState
import io.github.hermesgadget.zhop.core.model.TemperaturePreset
import io.github.hermesgadget.zhop.core.presets.CustomPresets
import io.github.hermesgadget.zhop.core.presets.toStartCommands
import io.github.hermesgadget.zhop.ui.components.SectionCard

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PrinterControlsContent(
    viewModel: PrinterDetailViewModel,
    snapshot: PrinterSnapshot,
    onStop: () -> Unit,
    onEstop: () -> Unit,
    customTemperaturePresets: List<TemperaturePreset> = emptyList(),
    onCustomTemperaturePresetsChanged: (List<TemperaturePreset>) -> Unit = {},
    macroPreferences: MacroPreferences = MacroPreferences(),
    onMacroPreferencesChanged: (MacroPreferences) -> Unit = {},
) {
    val pins by viewModel.pins.collectAsStateWithLifecycle()
    val loadingPins by viewModel.loadingPins.collectAsStateWithLifecycle()
    val powerDevices by viewModel.powerDevices.collectAsStateWithLifecycle()
    val loadingPower by viewModel.loadingPower.collectAsStateWithLifecycle()
    val bedMesh by viewModel.bedMesh.collectAsStateWithLifecycle()
    val loadingBedMesh by viewModel.loadingBedMesh.collectAsStateWithLifecycle()
    val macros by viewModel.macros.collectAsStateWithLifecycle()
    val loadingMacros by viewModel.loadingMacros.collectAsStateWithLifecycle()
    var showMacros by remember { mutableStateOf(false) }
    var pendingPower by remember { mutableStateOf<Pair<PowerDevice, Boolean>?>(null) }

    LaunchedEffect(snapshot.capabilities) {
        if (pins.isEmpty()) viewModel.loadPins()
        if (powerDevices.isEmpty()) viewModel.loadPowerDevices()
        if (Capability.BED_MESH in snapshot.capabilities && bedMesh == null) viewModel.loadBedMesh()
    }

    Column(
        Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        QuickActions(snapshot, viewModel::execute, onStop, onEstop, onMacros = {
            showMacros = true
            if (macros.isEmpty()) viewModel.loadMacros()
        })

        if (Capability.BED_MESH in snapshot.capabilities) {
            BedMeshCard(
                bedMesh = bedMesh,
                loading = loadingBedMesh,
                onRefresh = viewModel::loadBedMesh,
            )
        }

        if (Capability.TEMPERATURES in snapshot.capabilities) {
            TemperatureSection(
                snapshot = snapshot,
                customPresets = customTemperaturePresets,
                onCustomPresetsChanged = onCustomTemperaturePresetsChanged,
                onCommand = viewModel::execute,
            )
        }

        if (Capability.SPEED in snapshot.capabilities) {
            SectionCard(stringResource(R.string.printer_speed)) {
                SpeedControl(initial = snapshot.speedPercent ?: 100) {
                    viewModel.execute(PrinterCommand.SetSpeedPercent(it))
                }
            }
        }

        if (Capability.FANS in snapshot.capabilities && snapshot.fanPercent != null) {
            SectionCard(stringResource(R.string.printer_part_cooling)) {
                FanControl(initial = snapshot.fanPercent) {
                    viewModel.execute(PrinterCommand.SetFanPercent(it))
                }
            }
        }

        if (loadingPins && pins.isEmpty()) {
            SectionCard(stringResource(R.string.printer_outputs)) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        } else if (pins.isNotEmpty()) {
            SectionCard(stringResource(R.string.printer_outputs)) {
                pins.forEach { pin ->
                    PinControl(pin = pin, onSet = { viewModel.setPin(pin, it) })
                }
            }
        }

        if (loadingPower && powerDevices.isEmpty()) {
            SectionCard(stringResource(R.string.printer_power)) {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        } else if (powerDevices.isNotEmpty()) {
            SectionCard(stringResource(R.string.printer_power)) {
                powerDevices.forEach { device ->
                    PowerRow(device, snapshot.state, onToggle = { pendingPower = device to it })
                }
            }
        }

        if (Capability.JOG in snapshot.capabilities) {
            SectionCard(stringResource(R.string.printer_movement)) {
                JogControls(
                    canExtrude = Capability.EXTRUDE in snapshot.capabilities,
                    enabled = snapshot.state != PrinterState.PRINTING && snapshot.state != PrinterState.PREPARING,
                    onJog = { axis, amount -> viewModel.execute(PrinterCommand.Jog(axis, amount)) },
                    onExtrude = { amount -> viewModel.execute(PrinterCommand.Extrude(amount)) },
                )
            }
        }

        if (snapshot.objects.isNotEmpty()) {
            SectionCard(stringResource(R.string.printer_objects)) {
                Text(
                    stringResource(R.string.printer_objects_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                snapshot.objects.forEach { obj ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            obj.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (obj.excluded) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                        )
                        TextButton(
                            enabled = !obj.excluded,
                            onClick = { viewModel.excludeObject(obj.name) },
                        ) { Text(if (obj.excluded) stringResource(R.string.printer_excluded) else stringResource(R.string.printer_exclude)) }
                    }
                }
            }
        }
    }

    if (showMacros) {
        MacroSheet(
            macros = macros,
            loading = loadingMacros,
            onDismiss = { showMacros = false },
            onRun = viewModel::runMacro,
            preferences = macroPreferences,
            onPreferencesChanged = onMacroPreferencesChanged,
        )
    }

    pendingPower?.let { (device, on) ->
        AlertDialog(
            onDismissRequest = { pendingPower = null },
            title = { Text(if (on) stringResource(R.string.printer_power_on_title, device.label) else stringResource(R.string.printer_power_off_title, device.label)) },
            text = {
                Text(
                    if (on) stringResource(R.string.printer_power_on_body)
                    else stringResource(R.string.printer_power_off_body),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPower = null
                    viewModel.setPower(device, on)
                }) {
                    Text(
                        if (on) stringResource(R.string.printer_turn_on) else stringResource(R.string.printer_turn_off),
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { pendingPower = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickActions(
    snapshot: PrinterSnapshot,
    onCommand: (PrinterCommand) -> Unit,
    onStop: () -> Unit,
    onEstop: () -> Unit,
    onMacros: () -> Unit,
) {
    var confirmMotorsOff by remember { mutableStateOf(false) }
    SectionCard(stringResource(R.string.printer_quick_actions)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val active = snapshot.isBusy
            val canPauseResume = snapshot.state == PrinterState.PRINTING || snapshot.state == PrinterState.PAUSED
            if (Capability.PAUSE_RESUME in snapshot.capabilities && canPauseResume) {
                FilledTonalButton(onClick = {
                    onCommand(
                        if (snapshot.state == PrinterState.PRINTING) PrinterCommand.Pause
                        else PrinterCommand.Resume,
                    )
                }) {
                    Icon(
                        if (snapshot.state == PrinterState.PRINTING) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                        contentDescription = null,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (snapshot.state == PrinterState.PRINTING) stringResource(R.string.common_pause) else stringResource(R.string.common_resume))
                }
            }
            val motionLocked = snapshot.state == PrinterState.PRINTING || snapshot.state == PrinterState.PREPARING
            if (Capability.HOME in snapshot.capabilities) {
                OutlinedButton(enabled = !motionLocked, onClick = { onCommand(PrinterCommand.Home) }) {
                    Icon(Icons.Outlined.Home, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.printer_cmd_home))
                }
            }
            if (Capability.MOTORS_OFF in snapshot.capabilities) {
                OutlinedButton(enabled = !motionLocked, onClick = { confirmMotorsOff = true }) {
                    Icon(Icons.Outlined.PowerOff, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.printer_cmd_motors_off))
                }
            }
            snapshot.lightOn?.let { on ->
                OutlinedButton(onClick = { onCommand(PrinterCommand.SetLight(!on)) }) {
                    Icon(Icons.Outlined.Lightbulb, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (on) stringResource(R.string.printer_light_off) else stringResource(R.string.printer_light_on))
                }
            }
            if (Capability.MACROS in snapshot.capabilities) {
                OutlinedButton(onClick = onMacros) {
                    Icon(Icons.Outlined.Terminal, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.printer_macros))
                }
            }
            if (Capability.CANCEL in snapshot.capabilities && active) {
                OutlinedButton(onClick = onStop) {
                    Icon(Icons.Outlined.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.common_stop))
                }
            }
            if (Capability.EMERGENCY_STOP in snapshot.capabilities) {
                OutlinedButton(
                    onClick = onEstop,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Icon(Icons.Outlined.PowerSettingsNew, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.printer_estop_button))
                }
            }
        }
    }
    if (confirmMotorsOff) {
        AlertDialog(
            onDismissRequest = { confirmMotorsOff = false },
            title = { Text(stringResource(R.string.printer_motors_off_title)) },
            text = { Text(stringResource(R.string.printer_motors_off_body)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmMotorsOff = false
                    onCommand(PrinterCommand.MotorsOff)
                }) {
                    Text(stringResource(R.string.printer_cmd_motors_off))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmMotorsOff = false }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemperatureSection(
    snapshot: PrinterSnapshot,
    customPresets: List<TemperaturePreset>,
    onCustomPresetsChanged: (List<TemperaturePreset>) -> Unit,
    onCommand: (PrinterCommand) -> Unit,
) {
    var managingPresets by remember { mutableStateOf(false) }
    var shownPresets by remember(customPresets) { mutableStateOf(customPresets) }

    SectionCard(stringResource(R.string.printer_temperatures)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.printer_presets), style = MaterialTheme.typography.labelLarge)
                Text(
                    stringResource(R.string.printer_presets_units),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = { managingPresets = true }) {
                Text(if (shownPresets.isEmpty()) stringResource(R.string.printer_add_preset) else stringResource(R.string.printer_manage))
            }
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CustomPresets.all(shownPresets).forEach { preset ->
                FilterChip(
                    selected = false,
                    onClick = { preset.toStartCommands().forEach(onCommand) },
                    label = { Text(stringResource(R.string.printer_preset_summary, preset.name, preset.nozzle, preset.bed)) },
                )
            }
        }
        if (shownPresets.isEmpty()) {
            Text(
                stringResource(R.string.printer_presets_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        snapshot.temperatures.filter { it.label == "Nozzle" || it.label == "Bed" }.forEach { temperature ->
            TemperatureControl(
                label = temperature.label,
                current = temperature.current,
                target = temperature.target,
                max = if (temperature.label == "Bed") 120f else 300f,
                onSet = {
                    onCommand(
                        if (temperature.label == "Bed") PrinterCommand.SetBedTarget(it)
                        else PrinterCommand.SetNozzleTarget(it),
                    )
                },
            )
        }
    }

    if (managingPresets) {
        TemperaturePresetsSheet(
            customPresets = shownPresets,
            onSave = { updated ->
                shownPresets = updated
                onCustomPresetsChanged(updated)
            },
            onDismiss = { managingPresets = false },
        )
    }
}

@Composable
private fun PowerRow(device: PowerDevice, state: PrinterState, onToggle: (Boolean) -> Unit) {
    val locked = device.lockedWhilePrinting && state == PrinterState.PRINTING
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(device.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
            Text(
                if (locked) stringResource(R.string.printer_locked_while_printing) else if (device.on) stringResource(R.string.common_on) else stringResource(R.string.common_off),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(enabled = !locked, onClick = { onToggle(!device.on) }) {
            Text(if (device.on) stringResource(R.string.printer_turn_off) else stringResource(R.string.printer_turn_on))
        }
    }
}
