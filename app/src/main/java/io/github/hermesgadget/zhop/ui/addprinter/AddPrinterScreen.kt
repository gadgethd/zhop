package io.github.hermesgadget.zhop.ui.addprinter

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.core.model.DriverType
import io.github.hermesgadget.zhop.ui.components.SectionCard
import io.github.hermesgadget.zhop.ui.components.uiSpec
import io.github.hermesgadget.zhop.ui.rememberAppViewModel

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddPrinterScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: AddPrinterViewModel = rememberAppViewModel { AddPrinterViewModel(it.repository) },
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val editingEnabled = !state.saving && !state.saved

    LaunchedEffect(state.saved) {
        if (state.saved) onSaved()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                title = { Text("Add printer") },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Choose how Zhop should talk to the printer.", style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.MOONRAKER,
                    onClick = { viewModel.setDriver(DriverType.MOONRAKER) },
                    label = { Text("Klipper / Moonraker") },
                )
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.BAMBUDDY,
                    onClick = { viewModel.setDriver(DriverType.BAMBUDDY) },
                    label = { Text("Bambu via Bambuddy") },
                )
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.BAMBU_LAN,
                    onClick = { viewModel.setDriver(DriverType.BAMBU_LAN) },
                    label = { Text("Bambu Lab (LAN)") },
                )
            }

            if (state.driver.uiSpec().serialField) {
                Text(
                    "Normal LAN-only pairing: enter the printer IP, serial number and the access code shown on the printer. Live status, notifications, controls, AMS, the SD-card library and the A1/P1 camera work directly. Some firmware versions require LAN Only mode plus Developer Mode for controls; X1 cameras and print history need Bambuddy.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!state.driver.uiSpec().discoverySupported) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::setName,
                    enabled = editingEnabled,
                    label = { Text("Printer name (optional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            OutlinedTextField(
                value = state.baseUrl,
                onValueChange = viewModel::setUrl,
                enabled = editingEnabled,
                label = {
                    Text(
                        state.driver.uiSpec().addressLabel,
                    )
                },
                placeholder = {
                    Text(
                        state.driver.uiSpec().addressPlaceholder,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            if (state.driver.uiSpec().serialField) {
                OutlinedTextField(
                    value = state.serial,
                    onValueChange = viewModel::setSerial,
                    enabled = editingEnabled,
                    label = { Text("Printer serial number") },
                    placeholder = { Text("0309...") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
            }

            OutlinedTextField(
                value = state.apiKey,
                onValueChange = viewModel::setApiKey,
                enabled = editingEnabled,
                label = {
                    Text(
                        if (state.driver == DriverType.BAMBU_LAN) "LAN access code"
                        else "API key (optional)",
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )

            Button(
                onClick = viewModel::test,
                enabled = !state.testing && editingEnabled && state.baseUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.testing) {
                    CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                }
                Text(if (state.testing) "Testing…" else "Test connection")
            }

            state.probe?.let { probe ->
                SectionCard(if (probe.ok) "Connected" else "Connection problem") {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (probe.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = if (probe.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        Text(probe.name ?: "Unknown printer", style = MaterialTheme.typography.titleMedium)
                    }
                    probe.model?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    probe.firmware?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text(probe.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (state.driver.uiSpec().discoverySupported && state.discovered.isNotEmpty()) {
                SectionCard("Printers found") {
                    state.discovered.forEach { printer ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(printer.name, style = MaterialTheme.typography.bodyLarge)
                                printer.model?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            androidx.compose.material3.Checkbox(
                                enabled = editingEnabled,
                                checked = printer.externalId in state.selected,
                                onCheckedChange = { viewModel.toggleSelected(printer.externalId) },
                            )
                        }
                    }
                }
            }

            state.error?.let { error ->
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            Button(
                onClick = viewModel::save,
                enabled = state.canSave,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.saving) {
                    CircularProgressIndicator(Modifier.height(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.padding(horizontal = 4.dp))
                }
                Text("Save printer")
            }

            Text(
                "Zhop only talks to devices on your local network. No cloud account or telemetry.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
