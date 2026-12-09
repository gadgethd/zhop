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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hermesgadget.zhop.R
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
                        Icon(Icons.Outlined.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
                title = { Text(stringResource(R.string.addprinter_title)) },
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
            Text(stringResource(R.string.addprinter_choose_driver), style = MaterialTheme.typography.bodyMedium)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.MOONRAKER,
                    onClick = { viewModel.setDriver(DriverType.MOONRAKER) },
                    label = { Text(stringResource(R.string.addprinter_driver_klipper_moonraker)) },
                )
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.BAMBUDDY,
                    onClick = { viewModel.setDriver(DriverType.BAMBUDDY) },
                    label = { Text(stringResource(R.string.addprinter_driver_bambuddy)) },
                )
                FilterChip(
                    enabled = editingEnabled,
                    selected = state.driver == DriverType.BAMBU_LAN,
                    onClick = { viewModel.setDriver(DriverType.BAMBU_LAN) },
                    label = { Text(stringResource(R.string.addprinter_driver_bambu_lan)) },
                )
            }

            if (state.driver.uiSpec().serialField) {
                Text(
                    stringResource(R.string.addprinter_bambu_lan_help),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!state.driver.uiSpec().discoverySupported) {
                OutlinedTextField(
                    value = state.name,
                    onValueChange = viewModel::setName,
                    enabled = editingEnabled,
                    label = { Text(stringResource(R.string.addprinter_name_optional)) },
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
                        stringResource(state.driver.uiSpec().addressLabel),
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
                    label = { Text(stringResource(R.string.addprinter_serial_number)) },
                    placeholder = { Text(stringResource(R.string.addprinter_serial_placeholder)) },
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
                        stringResource(
                            if (state.driver == DriverType.BAMBU_LAN) R.string.addprinter_lan_access_code
                            else R.string.addprinter_api_key_optional,
                        ),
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
                Text(stringResource(if (state.testing) R.string.addprinter_testing else R.string.addprinter_test_connection))
            }

            state.probe?.let { probe ->
                SectionCard(stringResource(if (probe.ok) R.string.addprinter_connected else R.string.addprinter_connection_problem)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (probe.ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = if (probe.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                        )
                        Text(probe.name ?: stringResource(R.string.addprinter_unknown_printer), style = MaterialTheme.typography.titleMedium)
                    }
                    probe.model?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    probe.firmware?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                    Text(probe.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (state.driver.uiSpec().discoverySupported && state.discovered.isNotEmpty()) {
                SectionCard(stringResource(R.string.addprinter_printers_found)) {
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
                Text(stringResource(R.string.addprinter_save_printer))
            }

            Text(
                stringResource(R.string.addprinter_footer),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
