package io.github.hermesgadget.zhop.ui.printer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.hermesgadget.zhop.R
import io.github.hermesgadget.zhop.core.model.OutputPin

@Composable
internal fun TemperatureControl(
    label: String,
    current: Float,
    target: Float,
    max: Float,
    onSet: (Int) -> Unit,
) {
    var value by remember(target) { mutableFloatStateOf(target.coerceIn(0f, max)) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(
                if (value <= 0f) stringResource(R.string.printer_temp_off, current.toInt()) else stringResource(R.string.printer_temp_target, current.toInt(), value.toInt()),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(value = value, onValueChange = { value = it }, valueRange = 0f..max)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { value = 0f }) { Text(stringResource(R.string.common_off)) }
            TextButton(onClick = { value = (value - 5f).coerceAtLeast(0f) }) { Text(stringResource(R.string.printer_temp_minus_five)) }
            TextButton(onClick = { value = (value + 5f).coerceAtMost(max) }) { Text(stringResource(R.string.printer_temp_plus_five)) }
            Button(onClick = { onSet(value.toInt()) }) { Text(stringResource(R.string.common_set)) }
        }
    }
}

@Composable
internal fun SpeedControl(initial: Int, onSet: (Int) -> Unit) {
    var value by remember(initial) { mutableFloatStateOf(initial.toFloat().coerceIn(50f, 200f)) }
    val current = initial.coerceIn(50, 200)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.printer_speed_factor), style = MaterialTheme.typography.bodyMedium)
            Text(
                if (value.toInt() == current) stringResource(R.string.printer_percent, current)
                else stringResource(R.string.printer_pending_percent, current, value.toInt()),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(value = value, onValueChange = { value = it }, valueRange = 50f..200f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Button(onClick = { onSet(value.toInt()) }, enabled = value.toInt() != current) { Text(stringResource(R.string.printer_set_speed)) }
        }
    }
}

@Composable
internal fun FanControl(initial: Int, onSet: (Int) -> Unit) {
    var value by remember(initial) { mutableFloatStateOf(initial.toFloat().coerceIn(0f, 100f)) }
    val current = initial.coerceIn(0, 100)
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.printer_part_cooling_fan), style = MaterialTheme.typography.bodyMedium)
            Text(
                if (value.toInt() == current) stringResource(R.string.printer_percent, current)
                else stringResource(R.string.printer_pending_percent, current, value.toInt()),
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Slider(value = value, onValueChange = { value = it }, valueRange = 0f..100f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { value = 0f }) { Text(stringResource(R.string.common_off)) }
            Button(onClick = { onSet(value.toInt()) }, enabled = value.toInt() != current) { Text(stringResource(R.string.printer_set_fan)) }
        }
    }
}

@Composable
internal fun PinControl(pin: OutputPin, onSet: (Float) -> Unit) {
    var value by remember(pin.id, pin.value) { mutableFloatStateOf(pin.value) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(pin.label.replaceFirstChar { it.uppercase() }, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(R.string.printer_percent, (value * 100).toInt()), style = MaterialTheme.typography.labelMedium)
        }
        if (pin.pwm) {
            Slider(value = value, onValueChange = { value = it }, valueRange = pin.minValue..pin.maxValue)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { value = 0f; onSet(0f) }) { Text(stringResource(R.string.common_off)) }
            TextButton(onClick = { value = 1f; onSet(1f) }) { Text(stringResource(R.string.common_on)) }
            if (pin.pwm) {
                Button(onClick = { onSet(value) }) { Text(stringResource(R.string.common_set)) }
            }
        }
    }
}

@Composable
internal fun JogControls(
    canExtrude: Boolean,
    enabled: Boolean = true,
    onJog: (String, Float) -> Unit,
    onExtrude: (Float) -> Unit,
) {
    var step by remember { mutableFloatStateOf(10f) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(1f, 10f, 50f).forEach {
                FilterChip(selected = step == it, onClick = { step = it }, label = { Text(stringResource(R.string.printer_step_mm, it.toInt())) })
            }
        }
        if (!enabled) {
            Text(
                stringResource(R.string.printer_jog_paused_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = enabled, onClick = { onJog("X", -step) }) { Text(stringResource(R.string.printer_jog_x_minus)) }
            OutlinedButton(enabled = enabled, onClick = { onJog("X", step) }) { Text(stringResource(R.string.printer_jog_x_plus)) }
            OutlinedButton(enabled = enabled, onClick = { onJog("Y", -step) }) { Text(stringResource(R.string.printer_jog_y_minus)) }
            OutlinedButton(enabled = enabled, onClick = { onJog("Y", step) }) { Text(stringResource(R.string.printer_jog_y_plus)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(enabled = enabled, onClick = { onJog("Z", -step) }) { Text(stringResource(R.string.printer_jog_z_minus)) }
            OutlinedButton(enabled = enabled, onClick = { onJog("Z", step) }) { Text(stringResource(R.string.printer_jog_z_plus)) }
            if (canExtrude) {
                OutlinedButton(enabled = enabled, onClick = { onExtrude(-step) }) { Text(stringResource(R.string.printer_retract)) }
                OutlinedButton(enabled = enabled, onClick = { onExtrude(step) }) { Text(stringResource(R.string.printer_extrude)) }
            }
        }
    }
}
