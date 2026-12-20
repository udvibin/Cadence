package com.cadence.app.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle
import kotlinx.coroutines.launch

enum class HapticPickerMode {
    HOURS_MINUTES,
    MINUTES_ONLY,
    SECONDS_ONLY,
    COUNT_ONLY
}

/**
 * Pure-Kotlin circular indexing helper for infinite looping scroll wheels.
 */
object HapticWheelMath {
    private const val LOOP_CYCLES = 2000

    fun virtualCount(size: Int): Int =
        if (size >= 3) size * LOOP_CYCLES else size.coerceAtLeast(0)

    /**
     * Returns the `firstVisibleItemIndex` (top row of the 3-row viewport) so that
     * `top + 1` (the center row) displays [initialActualIndex] with zero scroll offset.
     */
    fun initialTopVirtualIndex(size: Int, initialActualIndex: Int): Int {
        if (size <= 0) return 0
        val safeActual = initialActualIndex.coerceIn(0, size - 1)
        if (size < 3) return safeActual
        val total = virtualCount(size)
        val half = total / 2
        val midBase = half - (half % size)
        return midBase + safeActual - 1
    }

    fun actualIndexFromVirtual(virtualIndex: Int, size: Int): Int {
        if (size <= 0) return 0
        return Math.floorMod(virtualIndex, size)
    }

    /**
     * Shortest signed circular distance from [fromActual] to [toActual] in `[-size/2, +size/2]`.
     */
    fun shortestDelta(fromActual: Int, toActual: Int, size: Int): Int {
        if (size <= 1) return 0
        val from = Math.floorMod(fromActual, size)
        val to = Math.floorMod(toActual, size)
        val forward = Math.floorMod(to - from, size)
        val backward = forward - size
        return if (forward <= -backward) forward else backward
    }
}

/**
 * Tactile infinite-looping scroll-wheel column (Google Clock / Digital Wellbeing style)
 * that wraps smoothly (`59` -> `00`, `00` -> `59`), snaps cleanly to each item with
 * crisp linear-motor haptics, AND opens an inline numeric keypad when you tap the
 * centered number to type directly.
 */
@Composable
fun HapticWheelColumn(
    values: List<Int>,
    initialIndex: Int,
    formatLabel: (Int) -> String = { it.toString().padStart(2, '0') },
    onValueSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val size = values.size
    val loopEnabled = size >= 3
    val safeInitial = initialIndex.coerceIn(0, (size - 1).coerceAtLeast(0))
    val virtualTotal = remember(size) { HapticWheelMath.virtualCount(size) }
    val startTopIndex = remember(size, safeInitial) {
        if (loopEnabled) HapticWheelMath.initialTopVirtualIndex(size, safeInitial) else safeInitial
    }

    val listState = rememberLazyListState(initialFirstVisibleItemIndex = startTopIndex)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val view = LocalView.current
    val context = LocalContext.current
    val wheelTick = remember(context) { buildWheelTickPlayer(context) }
    val scope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    val itemHeight = 48.dp
    val halfItemPx = with(LocalDensity.current) { (itemHeight / 2).roundToPx() }

    val centeredVirtualIndex by remember(halfItemPx, size, loopEnabled) {
        derivedStateOf {
            val offset = listState.firstVisibleItemScrollOffset
            val base = listState.firstVisibleItemIndex
            val top = if (offset > halfItemPx) base + 1 else base
            if (loopEnabled) {
                (top + 1).coerceIn(0, (virtualTotal - 1).coerceAtLeast(0))
            } else {
                top.coerceIn(0, (size - 1).coerceAtLeast(0))
            }
        }
    }
    val centeredActualIndex by remember(size, loopEnabled) {
        derivedStateOf {
            if (loopEnabled) {
                HapticWheelMath.actualIndexFromVirtual(centeredVirtualIndex, size)
            } else {
                centeredVirtualIndex.coerceIn(0, (size - 1).coerceAtLeast(0))
            }
        }
    }

    var lastReportedIndex by remember { mutableIntStateOf(safeInitial) }
    var isEditing by remember { mutableStateOf(false) }
    var textValue by remember { mutableStateOf(TextFieldValue("")) }

    LaunchedEffect(centeredActualIndex, isEditing) {
        if (!isEditing && centeredActualIndex != lastReportedIndex && values.isNotEmpty()) {
            lastReportedIndex = centeredActualIndex
            wheelTick(view)
            onValueSelected(values[centeredActualIndex])
        }
    }

    fun resolveNearestIndex(typed: Int): Int {
        if (values.isEmpty()) return 0
        val minVal = values.first()
        val maxVal = values.last()
        val clamped = typed.coerceIn(minVal, maxVal)
        var bestIdx = 0
        var bestDist = Int.MAX_VALUE
        for (i in values.indices) {
            val d = kotlin.math.abs(values[i] - clamped)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
                if (d == 0) break
            }
        }
        return bestIdx
    }

    fun commitTypingAndExit(hideKeyboard: Boolean) {
        val parsed = textValue.text.toIntOrNull()
        if (parsed != null && values.isNotEmpty()) {
            val targetActual = resolveNearestIndex(parsed)
            lastReportedIndex = targetActual
            onValueSelected(values[targetActual])
            scope.launch {
                if (loopEnabled) {
                    val delta = HapticWheelMath.shortestDelta(centeredActualIndex, targetActual, size)
                    val targetVirtual = (centeredVirtualIndex + delta).coerceIn(1, virtualTotal - 2)
                    listState.scrollToItem(targetVirtual - 1)
                } else {
                    listState.scrollToItem(targetActual)
                }
            }
        }
        isEditing = false
        if (hideKeyboard) {
            keyboardController?.hide()
        }
    }

    val accent = CadenceColors.indigoAccent()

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
            HorizontalDivider(
                color = accent.copy(alpha = if (isEditing) 0.9f else 0.45f),
                thickness = if (isEditing) 2.dp else 1.5.dp
            )
            HorizontalDivider(
                color = accent.copy(alpha = if (isEditing) 0.9f else 0.45f),
                thickness = if (isEditing) 2.dp else 1.5.dp
            )
        }

        if (isEditing) {
            val focusRequester = remember { FocusRequester() }
            var hadFocus by remember { mutableStateOf(false) }
            val maxDigits = remember(values) {
                (values.lastOrNull()?.toString()?.length ?: 2).coerceAtLeast(2)
            }

            LaunchedEffect(Unit) {
                focusRequester.requestFocus()
                keyboardController?.show()
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accent.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = textValue,
                    onValueChange = { updated ->
                        val digits = updated.text.filter { it.isDigit() }.take(maxDigits)
                        val selStart = updated.selection.start.coerceIn(0, digits.length)
                        val selEnd = updated.selection.end.coerceIn(0, digits.length)
                        textValue = TextFieldValue(digits, TextRange(selStart, selEnd))
                        digits.toIntOrNull()?.let { parsed ->
                            if (values.isNotEmpty()) {
                                val idx = resolveNearestIndex(parsed)
                                onValueSelected(values[idx])
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    ).merge(TabularNumStyle),
                    cursorBrush = SolidColor(accent),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Number,
                        imeAction = ImeAction.Done
                    ),
                    keyboardActions = KeyboardActions(
                        onDone = { commitTypingAndExit(hideKeyboard = true) }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { state ->
                            if (state.isFocused) {
                                hadFocus = true
                            } else if (hadFocus) {
                                commitTypingAndExit(hideKeyboard = false)
                            }
                        }
                )
            }
        } else {
            LazyColumn(
                state = listState,
                flingBehavior = flingBehavior,
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                if (loopEnabled) {
                    items(count = virtualTotal) { virtualIndex ->
                        val actualIdx = HapticWheelMath.actualIndexFromVirtual(virtualIndex, size)
                        val value = values[actualIdx]
                        val isSelected = virtualIndex == centeredVirtualIndex
                        WheelItemRow(
                            label = formatLabel(value),
                            isSelected = isSelected,
                            itemHeight = itemHeight,
                            onClick = {
                                if (isSelected) {
                                    val raw = value.toString()
                                    textValue = TextFieldValue(raw, TextRange(0, raw.length))
                                    isEditing = true
                                } else {
                                    val targetTop = (virtualIndex - 1).coerceIn(0, virtualTotal - 1)
                                    scope.launch { listState.animateScrollToItem(targetTop) }
                                }
                            }
                        )
                    }
                } else {
                    item { Spacer(modifier = Modifier.height(itemHeight)) }
                    itemsIndexed(values) { index, value ->
                        val isSelected = index == centeredActualIndex
                        WheelItemRow(
                            label = formatLabel(value),
                            isSelected = isSelected,
                            itemHeight = itemHeight,
                            onClick = {
                                if (isSelected) {
                                    val raw = value.toString()
                                    textValue = TextFieldValue(raw, TextRange(0, raw.length))
                                    isEditing = true
                                } else {
                                    scope.launch { listState.animateScrollToItem(index) }
                                }
                            }
                        )
                    }
                    item { Spacer(modifier = Modifier.height(itemHeight)) }
                }
            }
        }
    }
}

@Composable
private fun WheelItemRow(
    label: String,
    isSelected: Boolean,
    itemHeight: Dp,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(itemHeight)
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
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

/**
 * Clean Digital Wellbeing / Google Clock style duration wheel dialog.
 * Scroll any wheel with haptic ticks, or tap the center number to open the numpad.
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
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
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
                            val secsList = remember(minValue, maxValue) { (minValue..maxValue).toList() }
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
                Text(
                    text = "Scroll or tap number to type",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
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

/**
 * Pre-builds a zero-allocation, punchy mechanical tick for time-wheel scrolling
 * (stronger and crisper on flagship linear haptic motors than subtle CLOCK_TICK).
 */
private fun buildWheelTickPlayer(context: Context): (View) -> Unit {
    val vibrator = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()?.takeIf { it.hasVibrator() }

    val effect: VibrationEffect? = vibrator?.let { vib ->
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vib.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK) -> {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.85f)
                    .compose()
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
            }
            else -> {
                VibrationEffect.createOneShot(14L, 210)
            }
        }
    }

    return { view ->
        if (vibrator != null && effect != null) {
            runCatching { vibrator.vibrate(effect) }
                .onFailure { view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP) }
        } else {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
}
