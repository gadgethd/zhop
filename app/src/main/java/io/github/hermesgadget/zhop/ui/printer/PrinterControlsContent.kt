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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
            SectionCard("Speed") {
                SpeedControl(initial = snapshot.speedPercent ?: 100) {
                    viewModel.execute(PrinterCommand.SetSpeedPercent(it))
                }
            }
        }

        if (Capability.FANS in snapshot.capabilities && snapshot.fanPercent != null) {
            SectionCard("Part cooling") {
                FanControl(initial = snapshot.fanPercent) {
                    viewModel.execute(PrinterCommand.SetFanPercent(it))
                }
            }
        }

        if (loadingPins && pins.isEmpty()) {
            SectionCard("Outputs") {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        } else if (pins.isNotEmpty()) {
            SectionCard("Outputs") {
                pins.forEach { pin ->
                    PinControl(pin = pin, onSet = { viewModel.setPin(pin, it) })
                }
            }
        }

        if (loadingPower && powerDevices.isEmpty()) {
            SectionCard("Power") {
                CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
            }
        } else if (powerDevices.isNotEmpty()) {
            SectionCard("Power") {
                powerDevices.forEach { device ->
                    PowerRow(device, snapshot.state, onToggle = { pendingPower = device to it })
                }
            }
        }

        if (Capability.JOG in snapshot.capabilities) {
            SectionCard("Movement") {
                JogControls(
                    canExtrude = Capability.EXTRUDE in snapshot.capabilities,
                    enabled = snapshot.state != PrinterState.PRINTING && snapshot.state != PrinterState.PREPARING,
                    onJog = { axis, amount -> viewModel.execute(PrinterCommand.Jog(axis, amount)) },
                    onExtrude = { amount -> viewModel.execute(PrinterCommand.Extrude(amount)) },
                )
            }
        }

        if (snapshot.objects.isNotEmpty()) {
            SectionCard("Objects") {
                Text(
                    "Exclude an object to skip it for the rest of this print.",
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
                        ) { Text(if (obj.excluded) "Excluded" else "Exclude") }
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
            title = { Text(if (on) "Turn on ${device.label}?" else "Turn off ${device.label}?") },
            text = {
                Text(
                    if (on) "The printer's power device will be switched on."
                    else "The printer's power device will be switched off. A print in progress would stop.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPower = null
                    viewModel.setPower(device, on)
                }) {
                    Text(
                        if (on) "Turn on" else "Turn off",
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = { TextButton(onClick = { pendingPower = null }) { Text("Cancel") } },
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
    SectionCard("Quick actions") {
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
                    Text(if (snapshot.state == PrinterState.PRINTING) "Pause" else "Resume")
                }
            }
            val motionLocked = snapshot.state == PrinterState.PRINTING || snapshot.state == PrinterState.PREPARING
            if (Capability.HOME in snapshot.capabilities) {
                OutlinedButton(enabled = !motionLocked, onClick = { onCommand(PrinterCommand.Home) }) {
                    Icon(Icons.Outlined.Home, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Home")
                }
            }
            snapshot.lightOn?.let { on ->
                OutlinedButton(onClick = { onCommand(PrinterCommand.SetLight(!on)) }) {
                    Icon(Icons.Outlined.Lightbulb, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (on) "Light off" else "Light on")
                }
            }
            if (Capability.MACROS in snapshot.capabilities) {
                OutlinedButton(onClick = onMacros) {
                    Icon(Icons.Outlined.Terminal, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Macros")
                }
            }
            if (Capability.CANCEL in snapshot.capabilities && active) {
                OutlinedButton(onClick = onStop) {
                    Icon(Icons.Outlined.Stop, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Stop")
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
                    Text("E-stop")
                }
            }
        }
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

    SectionCard("Temperatures") {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Presets", style = MaterialTheme.typography.labelLarge)
            TextButton(onClick = { managingPresets = true }) {
                Text(if (shownPresets.isEmpty()) "Add preset" else "Manage")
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
                    label = { Text("${preset.name} ${preset.nozzle}/${preset.bed}") },
                )
            }
        }
        if (shownPresets.isEmpty()) {
            Text(
                "Add a preset for filament or temperatures you use often.",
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
                if (locked) "Locked while printing" else if (device.on) "On" else "Off",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(enabled = !locked, onClick = { onToggle(!device.on) }) {
            Text(if (device.on) "Turn off" else "Turn on")
        }
    }
}
