package com.cadence.app.ui.components

import android.app.TimePickerDialog
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cadence.app.CadenceApp
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle
import java.time.DayOfWeek
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

data class RingSegment(
    val packageName: String?,
    val label: String,
    val seconds: Int
)

@Composable
fun CadenceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    borderColor: Color = CadenceColors.cardBorder(),
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val baseMod = if (onClick != null) {
        modifier.clip(shape).clickable(onClick = onClick)
    } else {
        modifier
    }
    Surface(
        modifier = baseMod,
        shape = shape,
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        shadowElevation = 0.dp
    ) {
        Column(content = content)
    }
}

@Composable
fun SectionEyebrow(
    title: String,
    trailingText: String? = null,
    onTrailingClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall.copy(
                letterSpacing = 1.0.sp,
                fontWeight = FontWeight.SemiBold
            ),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (trailingText != null) {
            Text(
                text = trailingText,
                style = MaterialTheme.typography.labelLarge,
                color = if (onTrailingClick != null) CadenceColors.indigoAccent() else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = if (onTrailingClick != null) {
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onTrailingClick).padding(horizontal = 4.dp, vertical = 2.dp)
                } else Modifier
            )
        }
    }
}

@Composable
fun SettingValueRow(
    title: String,
    subtitle: String? = null,
    valueText: String,
    valueColor: Color = CadenceColors.indigoAccent(),
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = valueText,
            style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
            color = if (enabled) valueColor else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(4.dp))
        Icon(
            imageVector = CadenceIcons.ChevronRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun PacingPillBar(
    progress: Float,
    fillColor: Color,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    height: Dp = 4.dp,
    modifier: Modifier = Modifier
) {
    val clamped = progress.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(50))
            .background(trackColor)
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped.coerceAtLeast(0.03f))
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(fillColor)
            )
        }
    }
}

/**
 * Interactive clickable multi-segment donut ring:
 * - Tap any slice (or legend row) to pop that slice outward and inspect its exact % and duration.
 * - Tap the inner center while a slice is selected to jump straight into that app's timer sheet.
 */
@Composable
fun ScreenTimeDonutRing(
    totalSec: Int,
    subtitle: String,
    segments: List<RingSegment>,
    onCenterAppClick: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val view = LocalView.current
    val sweepProgress = remember { Animatable(0f) }
    var hasAnimated by remember { mutableStateOf(false) }
    val positiveSegments = remember(segments) { segments.filter { it.seconds > 0 } }
    var selectedIdx by remember(positiveSegments) { mutableStateOf<Int?>(null) }

    LaunchedEffect(positiveSegments.isNotEmpty()) {
        if (positiveSegments.isNotEmpty() && !hasAnimated) {
            hasAnimated = true
            sweepProgress.snapTo(0f)
            sweepProgress.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
        } else if (positiveSegments.isNotEmpty()) {
            sweepProgress.snapTo(1f)
        }
    }

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val innerCompassColor = CadenceColors.cardBorder().copy(alpha = 0.55f)
    val palette = CadenceColors.chartPalette()
    val segmentSum = positiveSegments.sumOf { it.seconds }.coerceAtLeast(1)

    // Precompute clockwise [startDeg, endDeg] relative to 12 o'clock (0..360) for hit testing
    val sliceRanges = remember(positiveSegments, totalSec) {
        if (positiveSegments.isEmpty() || totalSec <= 0) {
            emptyList()
        } else {
            val gapDeg = if (positiveSegments.size > 1) 7f else 0f
            val totalUsableDeg = (360f - gapDeg * positiveSegments.size).coerceAtLeast(60f)
            var cursor = 0f
            positiveSegments.map { seg ->
                val rawSweep = (seg.seconds.toFloat() / segmentSum.toFloat()) * totalUsableDeg
                val range = cursor to (cursor + rawSweep)
                cursor += rawSweep + gapDeg
                range
            }
        }
    }

    val activeSeg = selectedIdx?.let { positiveSegments.getOrNull(it) }
    val activeColor = selectedIdx?.let { palette[it % palette.size] }

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(216.dp)
                .pointerInput(sliceRanges, positiveSegments) {
                    detectTapGestures { tap ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = tap.x - cx
                        val dy = tap.y - cy
                        val dist = hypot(dx, dy)
                        val strokePx = 18.dp.toPx()
                        val ringRadius = (size.width / 2f) - strokePx / 2f - 6.dp.toPx()
                        val innerLimit = ringRadius - strokePx * 0.9f
                        val outerLimit = ringRadius + strokePx * 1.1f

                        if (dist in innerLimit..outerLimit && sliceRanges.isNotEmpty()) {
                            // 0° = 12 o'clock, increasing clockwise
                            val angleFromTop = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0 + 360.0) % 360.0
                            val hitIdx = sliceRanges.indexOfFirst { (s, e) ->
                                angleFromTop >= s && angleFromTop <= e
                            }
                            if (hitIdx >= 0) {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                selectedIdx = if (selectedIdx == hitIdx) null else hitIdx
                            }
                        } else if (dist < innerLimit) {
                            val current = selectedIdx?.let { positiveSegments.getOrNull(it) }
                            if (current != null) {
                                if (current.packageName != null && onCenterAppClick != null) {
                                    onCenterAppClick(current.packageName)
                                } else {
                                    selectedIdx = null
                                }
                            }
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val baseStroke = 16.dp.toPx()
                val activeStroke = 23.dp.toPx()
                val pad = activeStroke / 2f + 4.dp.toPx()
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                val topLeft = Offset(pad, pad)

                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = baseStroke, cap = StrokeCap.Round)
                )

                // Delicate watch-dial inner compass hairline
                val innerRadius = (arcSize.width / 2f) - (baseStroke / 2f) - 9.dp.toPx()
                if (innerRadius > 0f) {
                    drawCircle(
                        color = innerCompassColor,
                        radius = innerRadius,
                        center = Offset(size.width / 2f, size.height / 2f),
                        style = Stroke(width = 0.75.dp.toPx())
                    )
                }

                if (sliceRanges.isNotEmpty()) {
                    sliceRanges.forEachIndexed { idx, (startRel, endRel) ->
                        val rawSweep = (endRel - startRel).coerceAtLeast(2f)
                        val drawSweep = (rawSweep * sweepProgress.value).coerceAtLeast(2f)
                        val isSelected = selectedIdx == idx
                        val baseColor = palette[idx % palette.size]
                        val drawColor = if (selectedIdx == null || isSelected) {
                            baseColor
                        } else {
                            baseColor.copy(alpha = 0.28f)
                        }
                        drawArc(
                            color = drawColor,
                            startAngle = -90f + startRel,
                            sweepAngle = drawSweep,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = Stroke(
                                width = if (isSelected) activeStroke else baseStroke,
                                cap = StrokeCap.Round
                            )
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 28.dp)
            ) {
                if (activeSeg != null && activeColor != null) {
                    val pct = ((activeSeg.seconds.toFloat() / totalSec.coerceAtLeast(1).toFloat()) * 100f)
                        .toInt().coerceIn(1, 100)
                    Text(
                        text = formatDurationShort(activeSeg.seconds),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle),
                        color = activeColor
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${activeSeg.label} · $pct%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    if (activeSeg.packageName != null) {
                        Text(
                            text = "Tap center to pace",
                            style = MaterialTheme.typography.labelSmall,
                            color = activeColor
                        )
                    }
                } else {
                    Text(
                        text = formatDurationShort(totalSec),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = subtitle.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.9.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (positiveSegments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(14.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                positiveSegments.take(4).chunked(2).forEachIndexed { rowIdx, pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        pair.forEachIndexed { colIdx, seg ->
                            val colorIdx = rowIdx * 2 + colIdx
                            val isSelected = selectedIdx == colorIdx
                            val dotColor = palette[colorIdx % palette.size]
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectedIdx = if (isSelected) null else colorIdx
                                    }
                                    .padding(horizontal = 4.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isSelected) 10.dp else 8.dp)
                                        .clip(CircleShape)
                                        .background(dotColor)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = seg.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = formatDurationShort(seg.seconds),
                                    style = MaterialTheme.typography.labelMedium.merge(TabularNumStyle),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isSelected) dotColor else MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                        if (pair.size == 1) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DigitalWellbeingBarChart(
    dailyTotals: List<DayUsageTotal>,
    selectedIndex: Int,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (dailyTotals.isEmpty()) return
    val view = LocalView.current
    val rawMax = dailyTotals.maxOf { it.totalForegroundSec }.coerceAtLeast(60)
    val scaleMaxSec = when {
        rawMax <= 1800 -> ((rawMax + 299) / 300) * 300
        rawMax <= 7200 -> ((rawMax + 899) / 900) * 900
        else -> ((rawMax + 3599) / 3600) * 3600
    }.coerceAtLeast(600)

    val indigo = CadenceColors.indigoAccent()
    val mutedBar = indigo.copy(alpha = 0.25f)
    val gridColor = CadenceColors.cardBorder()
    val chartHeight = 148.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 44.dp)
                    .fillMaxHeight()
            ) {
                val stroke = 1.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                drawLine(gridColor, Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = stroke)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(40.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(
                    text = formatDurationShort(scaleMaxSec),
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = formatDurationShort(scaleMaxSec / 2),
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "0m",
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 48.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                dailyTotals.forEachIndexed { index, item ->
                    val fraction = (item.totalForegroundSec.toFloat() / scaleMaxSec.toFloat()).coerceIn(0.02f, 1f)
                    val isSelected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onSelectDay(index)
                            },
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        Box(
                            modifier = Modifier
                                .width(22.dp)
                                .fillMaxHeight(fraction)
                                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                .background(if (isSelected) indigo else mutedBar)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            dailyTotals.forEachIndexed { index, item ->
                val isSelected = index == selectedIndex
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clickable {
                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            onSelectDay(index)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.dayLabel.take(3),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) indigo else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Unboxed native app icon decoded off the main thread and LRU-cached at 96px:
 * preserves the icon's true adaptive shape without forcing a square frame or janking scroll.
 */
@Composable
fun AppIconView(
    packageName: String,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val repo = remember(context) {
        (context.applicationContext as? CadenceApp)?.container?.installedApps
    }
    val cached = remember(packageName, repo) { repo?.getCachedIconBitmap(packageName) }
    val bitmap by produceState(initialValue = cached, key1 = packageName, key2 = repo) {
        if (value == null && repo != null) {
            value = repo.loadIconBitmap(packageName)
        }
    }

    val currentBitmap = bitmap
    if (currentBitmap != null) {
        Image(
            bitmap = currentBitmap,
            contentDescription = null,
            modifier = modifier.size(size)
        )
    } else {
        Box(
            modifier = modifier.size(size),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = CadenceIcons.Apps,
                contentDescription = null,
                tint = CadenceColors.indigoAccent().copy(alpha = 0.45f),
                modifier = Modifier.size(size * 0.65f)
            )
        }
    }
}

@Composable
fun DayOfWeekSelector(
    daysBitmask: Int,
    onChanged: (Int) -> Unit
) {
    val days = listOf(
        DayOfWeek.MONDAY to "M",
        DayOfWeek.TUESDAY to "T",
        DayOfWeek.WEDNESDAY to "W",
        DayOfWeek.THURSDAY to "T",
        DayOfWeek.FRIDAY to "F",
        DayOfWeek.SATURDAY to "S",
        DayOfWeek.SUNDAY to "S"
    )
    val activeBg = CadenceColors.indigoAccent()
    val borderCol = CadenceColors.cardBorder()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        days.forEach { (dow, letter) ->
            val enabled = ScheduleEvaluator.isDayEnabled(daysBitmask, dow)
            val bit = ScheduleEvaluator.bitForDay(dow)
            Surface(
                shape = CircleShape,
                color = if (enabled) activeBg else MaterialTheme.colorScheme.surfaceContainerHigh,
                border = if (enabled) null else BorderStroke(1.dp, borderCol),
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable {
                        val updated = if (enabled) daysBitmask and bit.inv() else daysBitmask or bit
                        if (updated != 0) onChanged(updated)
                    }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = letter,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun TimeOfDayPickerChip(
    label: String,
    minuteOfDay: Int,
    onMinuteSelected: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        onMinuteSelected(hourOfDay * 60 + minute)
                    },
                    minuteOfDay / 60,
                    minuteOfDay % 60,
                    false
                ).show()
            }
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium
        )
        Text(
            text = ScheduleEvaluator.formatMinuteOfDay(minuteOfDay),
            style = MaterialTheme.typography.labelLarge.merge(TabularNumStyle),
            color = CadenceColors.indigoAccent()
        )
    }
}

@Composable
fun PermissionStatusRow(
    title: String,
    subtitle: String,
    granted: Boolean,
    icon: ImageVector? = null,
    accentColor: Color = CadenceColors.indigoAccent(),
    actionLabel: String = "Grant",
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (granted) CadenceColors.Mint else accentColor,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        if (granted) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Granted",
                tint = CadenceColors.Mint,
                modifier = Modifier.size(20.dp)
            )
        } else {
            TextButton(onClick = onAction) {
                Text(actionLabel, color = CadenceColors.indigoAccent())
            }
        }
    }
}
