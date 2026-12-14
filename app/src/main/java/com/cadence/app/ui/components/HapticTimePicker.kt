package com.cadence.app.ui.components

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle

enum class HapticPickerMode {
    HOURS_MINUTES,
    MINUTES_ONLY,
    SECONDS_ONLY,
    COUNT_ONLY
}

/**
 * Tactile scroll-wheel column (Google Clock / Digital Wellbeing style)
 * that snaps cleanly to each item and fires CLOCK_TICK haptics on every step.
 */
@Composable
fun HapticWheelColumn(
    values: List<Int>,
    initialIndex: Int,
    formatLabel: (Int) -> String = { it.toString().padStart(2, '0') },
    onValueSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeInitial = initialIndex.coerceIn(0, (values.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val view = LocalView.current

    val centeredIndex by remember {
        derivedStateOf {
            val offset = listState.firstVisibleItemScrollOffset
            val base = listState.firstVisibleItemIndex
            val candidate = if (offset > 60) base + 1 else base
            candidate.coerceIn(0, (values.size - 1).coerceAtLeast(0))
        }
    }

    var lastReportedIndex by remember { mutableIntStateOf(safeInitial) }

    LaunchedEffect(centeredIndex) {
        if (centeredIndex != lastReportedIndex && values.isNotEmpty()) {
            lastReportedIndex = centeredIndex
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            onValueSelected(values[centeredIndex])
        }
    }

    val itemHeight = 48.dp

    Box(
        modifier = modifier
            .height(itemHeight * 3)
            .width(84.dp),
        contentAlignment = Alignment.Center
    ) {
        // Center selection hairline band
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .height(itemHeight),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            HorizontalDivider(color = CadenceColors.indigoAccent().copy(alpha = 0.45f), thickness = 1.5.dp)
            HorizontalDivider(color = CadenceColors.indigoAccent().copy(alpha = 0.45f), thickness = 1.5.dp)
        }

        LazyColumn(
            state = listState,
            flingBehavior = flingBehavior,
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxWidth()
        ) {
            item { Spacer(modifier = Modifier.height(itemHeight)) }
            itemsIndexed(values) { index, value ->
                val isSelected = index == centeredIndex
                Box(
                    modifier = Modifier
                        .height(itemHeight)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = formatLabel(value),
                        style = (if (isSelected) {
                            MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp)
                        } else {
                            MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                        }).merge(TabularNumStyle),
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.alpha(if (isSelected) 1f else 0.30f)
                    )
                }
            }
            item { Spacer(modifier = Modifier.height(itemHeight)) }
        }
    }
}

/**
 * Clean Digital Wellbeing / Google Clock style duration wheel dialog.
 */
@Composable
fun HapticDurationPickerDialog(
    title: String,
    mode: HapticPickerMode,
    initialValue: Int, // seconds for HOURS_MINUTES/MINUTES_ONLY/SECONDS_ONLY; count for COUNT_ONLY
    minValue: Int = 0,
    maxValue: Int = when (mode) {
        HapticPickerMode.HOURS_MINUTES -> 12 * 3600
        HapticPickerMode.MINUTES_ONLY -> 180 * 60
        HapticPickerMode.SECONDS_ONLY -> 120
        HapticPickerMode.COUNT_ONLY -> 10
    },
    clearButtonLabel: String? = null,
    onDismiss: () -> Unit,
    onClear: (() -> Unit)? = null,
    onConfirm: (Int) -> Unit
) {
    val clampedSec = initialValue.coerceIn(minValue, maxValue)

    var selectedHours by remember { mutableIntStateOf(clampedSec / 3600) }
    var selectedMinutes by remember {
        mutableIntStateOf(
            if (mode == HapticPickerMode.HOURS_MINUTES) (clampedSec % 3600) / 60 else clampedSec / 60
        )
    }
    var selectedSeconds by remember { mutableIntStateOf(clampedSec) }
    var selectedCount by remember { mutableIntStateOf(clampedSec) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (mode) {
                    HapticPickerMode.HOURS_MINUTES -> {
                        val hoursList = remember(maxValue) { (0..(maxValue / 3600).coerceAtLeast(1)).toList() }
                        val minsList = remember { (0..59).toList() }
                        HapticWheelColumn(
                            values = hoursList,
                            initialIndex = hoursList.indexOf(selectedHours).coerceAtLeast(0),
                            formatLabel = { "$it" },
                            onValueSelected = { selectedHours = it }
                        )
                        Text(
                            text = "hr",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        HapticWheelColumn(
                            values = minsList,
                            initialIndex = minsList.indexOf(selectedMinutes).coerceAtLeast(0),
                            formatLabel = { it.toString().padStart(2, '0') },
                            onValueSelected = { selectedMinutes = it }
                        )
                        Text(
                            text = "min",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                    HapticPickerMode.MINUTES_ONLY -> {
                        val minM = (minValue / 60).coerceAtLeast(0)
                        val maxM = (maxValue / 60).coerceAtLeast(minM + 1)
                        val minsList = remember(minM, maxM) { (minM..maxM).toList() }
                        HapticWheelColumn(
                            values = minsList,
                            initialIndex = minsList.indexOf(selectedMinutes.coerceIn(minM, maxM)).coerceAtLeast(0),
                            formatLabel = { "$it" },
                            onValueSelected = { selectedMinutes = it }
                        )
                        Text(
                            text = "min",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    HapticPickerMode.SECONDS_ONLY -> {
                        val step = 5
                        val secsList = remember(minValue, maxValue) {
                            (minValue..maxValue step step).toList().let { list ->
                                if (initialValue !in list && initialValue in minValue..maxValue) {
                                    (list + initialValue).sorted()
                                } else list
                            }
                        }
                        HapticWheelColumn(
                            values = secsList,
                            initialIndex = secsList.indexOf(selectedSeconds).coerceAtLeast(0),
                            formatLabel = { "$it" },
                            onValueSelected = { selectedSeconds = it }
                        )
                        Text(
                            text = "sec",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                    HapticPickerMode.COUNT_ONLY -> {
                        val counts = remember(minValue, maxValue) { (minValue..maxValue).toList() }
                        HapticWheelColumn(
                            values = counts,
                            initialIndex = counts.indexOf(selectedCount).coerceAtLeast(0),
                            formatLabel = { "$it" },
                            onValueSelected = { selectedCount = it }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = when (mode) {
                        HapticPickerMode.HOURS_MINUTES -> (selectedHours * 3600 + selectedMinutes * 60).coerceIn(minValue, maxValue)
                        HapticPickerMode.MINUTES_ONLY -> (selectedMinutes * 60).coerceIn(minValue, maxValue)
                        HapticPickerMode.SECONDS_ONLY -> selectedSeconds.coerceIn(minValue, maxValue)
                        HapticPickerMode.COUNT_ONLY -> selectedCount.coerceIn(minValue, maxValue)
                    }
                    onConfirm(result)
                },
                colors = ButtonDefaults.buttonColors(containerColor = CadenceColors.indigoAccent()),
                shape = RoundedCornerShape(50)
            ) {
                Text("Set", color = Color.White)
            }
        },
        dismissButton = {
            Row {
                if (clearButtonLabel != null && onClear != null) {
                    TextButton(onClick = onClear) {
                        Text(clearButtonLabel, color = CadenceColors.Coral)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}
