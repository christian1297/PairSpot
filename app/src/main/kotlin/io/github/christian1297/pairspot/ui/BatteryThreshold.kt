package io.github.christian1297.pairspot.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.christian1297.pairspot.R
import io.github.christian1297.pairspot.data.AppSettings
import kotlin.math.roundToInt
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val BATTERY_MAX = AppSettings.BATTERY_MAX
private const val BATTERY_STEP = 10

/** The slider track starts and ends this far inside its width (half the thumb width). */
private val SLIDER_INSET = 10.dp

/**
 * Battery threshold slider: follows the finger continuously (visible response), snaps to the
 * nearest step of 10 on release. Intermediate values are never saved.
 */
@Composable
internal fun BatteryThresholdItem(threshold: Int, onChange: (Int) -> Unit) {
    val scope = rememberCoroutineScope()
    val slider = remember { SliderState(threshold.toFloat(), 0, 0f..BATTERY_MAX.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    var snapping by remember { mutableStateOf<Job?>(null) }
    LaunchedEffect(threshold) { if (!dragging) slider.value = threshold.toFloat() }

    ListItem(
        supportingContent = {
            Column {
                // Fixed text: a value-dependent text would change its line count and move the slider.
                Text(stringResource(R.string.battery_threshold_hint))
                Slider(
                    state = slider,
                    onValueChange = {
                        snapping?.cancel()
                        dragging = true
                        slider.value = it
                    },
                    onValueChangeFinished = {
                        dragging = false
                        val target = snap(slider.value)
                        snapping = scope.launch {
                            animate(slider.value, target.toFloat(), animationSpec = spring(stiffness = Spring.StiffnessMedium)) { v, _ ->
                                slider.value = v
                            }
                        }
                        if (target != threshold) onChange(target)
                    },
                )
                StepLabels(
                    (0..BATTERY_MAX step BATTERY_STEP).map {
                        if (it == 0) stringResource(R.string.battery_choice_off) else stringResource(R.string.battery_choice, it)
                    },
                    selected = snap(slider.value) / BATTERY_STEP,
                )
            }
        },
        leadingContent = { Icon(painterResource(R.drawable.ic_battery), contentDescription = null) },
        colors = transparentListItemColors(),
    ) { Text(stringResource(R.string.battery_threshold)) }
}

private fun snap(value: Float): Int = (value / BATTERY_STEP).roundToInt() * BATTERY_STEP

/** Labels below the slider, each centered under its snap position; the current one highlighted. */
@Composable
private fun StepLabels(labels: List<String>, selected: Int) {
    Layout(
        content = {
            labels.forEachIndexed { i, label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (i == selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = if (i == selected) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    ) { measurables, constraints ->
        val inset = SLIDER_INSET.roundToPx()
        val width = constraints.maxWidth
        val placeables = measurables.map { it.measure(Constraints()) }
        val height = placeables.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            placeables.forEachIndexed { i, p ->
                val center = inset + (width - 2 * inset) * i / (placeables.size - 1).coerceAtLeast(1)
                p.place((center - p.width / 2).coerceIn(0, (width - p.width).coerceAtLeast(0)), 0)
            }
        }
    }
}
