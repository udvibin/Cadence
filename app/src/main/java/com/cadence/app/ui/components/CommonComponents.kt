package com.cadence.app.ui.components

import android.app.TimePickerDialog
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.graphics.graphicsLayer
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
import com.cadence.app.domain.DayBarSegment
import com.cadence.app.domain.DayUsageTotal
import com.cadence.app.domain.ScheduleEvaluator
import com.cadence.app.domain.formatDurationShort
import com.cadence.app.ui.theme.CadenceColors
import com.cadence.app.ui.theme.TabularNumStyle
import java.time.DayOfWeek
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot

@Immutable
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
 * Architectural interactive multi-segment donut ring:
 * - Clean radial flat cuts (StrokeCap.Butt) with exact uniform angular gaps — zero overlapping blobs.
 * - Proportional minimum visible arc guarantees even 1% slices stay crisp and tappable without colliding.
 * - Tap any slice or legend item to inspect exact share; tap the center action to pace that app.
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
            sweepProgress.animateTo(1f, animationSpec = tween(durationMillis = 480, easing = FastOutSlowInEasing))
        } else if (positiveSegments.isNotEmpty()) {
            sweepProgress.snapTo(1f)
        }
    }

    val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val innerCompassColor = CadenceColors.cardBorder().copy(alpha = 0.55f)
    val palette = CadenceColors.chartPalette()
    val otherColor = CadenceColors.chartOtherColor()

    fun segmentColor(index: Int, seg: RingSegment): Color =
        if (seg.packageName == null) otherColor else palette[index % palette.size]

    // Exact non-overlapping angular ranges [startDeg, endDeg] relative to 12 o'clock (0..360)
    val sliceRanges = remember(positiveSegments, totalSec) {
        if (positiveSegments.isEmpty() || totalSec <= 0) {
            emptyList()
        } else {
            val n = positiveSegments.size
            val gapDeg = if (n > 1) 2.6f else 0f
            val totalUsableDeg = (360f - gapDeg * n).coerceAtLeast(60f)
            val sum = positiveSegments.sumOf { it.seconds }.coerceAtLeast(1).toFloat()

            // Proportional allocation with guaranteed clean minimum arc (4.5°) that never overflows 360°
            val rawSweeps = FloatArray(n) { i -> (positiveSegments[i].seconds / sum) * totalUsableDeg }
            val minSweep = if (n > 1) minOf(4.5f, totalUsableDeg / (n * 2f)) else totalUsableDeg
            var deficit = 0f
            var donorPool = 0f
            for (i in 0 until n) {
                if (rawSweeps[i] < minSweep) {
                    deficit += (minSweep - rawSweeps[i])
                    rawSweeps[i] = minSweep
                } else {
                    donorPool += (rawSweeps[i] - minSweep)
                }
            }
            if (deficit > 0f && donorPool > 0f) {
                for (i in 0 until n) {
                    val surplus = rawSweeps[i] - minSweep
                    if (surplus > 0f) {
                        rawSweeps[i] -= deficit * (surplus / donorPool)
                    }
                }
            }

            var cursor = gapDeg / 2f
            List(n) { i ->
                val start = cursor
                val end = cursor + rawSweeps[i]
                cursor = end + gapDeg
                start to end
            }
        }
    }

    val activeIdx = selectedIdx
    val activeSeg = activeIdx?.let { positiveSegments.getOrNull(it) }
    val activeColor = if (activeIdx != null && activeSeg != null) {
        segmentColor(activeIdx, activeSeg)
    } else null

    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(218.dp)
                .pointerInput(sliceRanges, positiveSegments) {
                    detectTapGestures { tap ->
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val dx = tap.x - cx
                        val dy = tap.y - cy
                        val dist = hypot(dx, dy)
                        val strokePx = 18.dp.toPx()
                        val ringRadius = (size.width / 2f) - strokePx / 2f - 8.dp.toPx()
                        val innerLimit = ringRadius - strokePx * 1.15f
                        val outerLimit = ringRadius + strokePx * 1.15f

                        if (dist in innerLimit..outerLimit && sliceRanges.isNotEmpty()) {
                            // 0° = 12 o'clock, increasing clockwise; generous angular snap to nearest slice
                            val angleFromTop = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 90.0 + 360.0) % 360.0
                            val hitIdx = sliceRanges.indexOfFirst { (s, e) ->
                                angleFromTop >= (s - 1.5) && angleFromTop <= (e + 1.5)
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
                val baseStroke = 14.dp.toPx()
                val activeStroke = 19.dp.toPx()
                val pad = activeStroke / 2f + 4.dp.toPx()
                val arcSize = Size(size.width - pad * 2, size.height - pad * 2)
                val topLeft = Offset(pad, pad)

                // Subtle architectural background ring track
                drawArc(
                    color = trackColor,
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = baseStroke, cap = StrokeCap.Butt)
                )

                // Delicate watch-dial inner hairline circle
                val innerRadius = (arcSize.width / 2f) - (baseStroke / 2f) - 10.dp.toPx()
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
                        val seg = positiveSegments[idx]
                        val rawSweep = (endRel - startRel).coerceAtLeast(1f)
                        val drawSweep = rawSweep * sweepProgress.value
                        if (drawSweep <= 0.1f) return@forEachIndexed
                        val isSelected = selectedIdx == idx
                        val baseColor = segmentColor(idx, seg)
                        val drawColor = if (selectedIdx == null || isSelected) {
                            baseColor
                        } else {
                            baseColor.copy(alpha = 0.22f)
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
                                cap = StrokeCap.Butt
                            )
                        )
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 32.dp)
            ) {
                if (activeSeg != null && activeColor != null) {
                    val pct = ((activeSeg.seconds.toFloat() / totalSec.coerceAtLeast(1).toFloat()) * 100f)
                        .toInt().coerceIn(1, 100)
                    Text(
                        text = formatDurationShort(activeSeg.seconds),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(activeColor)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "${activeSeg.label} · $pct%",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (activeSeg.packageName != null && onCenterAppClick != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Set timer →",
                            style = MaterialTheme.typography.labelSmall,
                            color = CadenceColors.indigoAccent()
                        )
                    }
                } else {
                    Text(
                        text = formatDurationShort(totalSec),
                        style = MaterialTheme.typography.displaySmall.merge(TabularNumStyle),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = subtitle.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.0.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (positiveSegments.isNotEmpty()) {
            Spacer(modifier = Modifier.height(16.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                positiveSegments.take(4).chunked(2).forEachIndexed { rowIdx, pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(18.dp)
                    ) {
                        pair.forEachIndexed { colIdx, seg ->
                            val colorIdx = rowIdx * 2 + colIdx
                            val isSelected = selectedIdx == colorIdx
                            val swatchColor = segmentColor(colorIdx, seg)
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectedIdx = if (isSelected) null else colorIdx
                                    }
                                    .padding(horizontal = 4.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(if (isSelected) 9.dp else 8.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(swatchColor)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = seg.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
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
                                    color = if (isSelected) swatchColor else MaterialTheme.colorScheme.onSurface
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
fun SpinningRefreshButton(
    onRefresh: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    contentDescription: String = "Refresh"
) {
    val view = LocalView.current
    var triggerCount by remember { mutableIntStateOf(0) }
    val rotation = remember { Animatable(0f) }

    LaunchedEffect(triggerCount) {
        if (triggerCount > 0) {
            rotation.snapTo(0f)
            rotation.animateTo(
                targetValue = 360f,
                animationSpec = tween(durationMillis = 620, easing = FastOutSlowInEasing)
            )
            rotation.snapTo(0f)
        }
    }

    IconButton(
        onClick = {
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            triggerCount++
            onRefresh()
        }
    ) {
        Icon(
            imageVector = Icons.Rounded.Refresh,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.graphicsLayer { rotationZ = rotation.value }
        )
    }
}

@Composable
fun DigitalWellbeingBarChart(
    dailyTotals: List<DayUsageTotal>,
    selectedIndex: Int,
    dailyAverageSec: Int = 0,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    StackedWeeklyBarChart(
        dailyTotals = dailyTotals,
        top3Packages = emptyList(),
        top3Labels = emptyList(),
        selectedIndex = selectedIndex,
        highlightAllDays = false,
        dailyAverageSec = dailyAverageSec,
        onSelectDay = onSelectDay,
        modifier = modifier
    )
}

/**
 * Multi-color stacked 7-day vertical bar chart:
 * Each day splits into colored bands for the week's top 3 apps + neutral Other, matching Cadence's palette.
 */
@Composable
fun StackedWeeklyBarChart(
    dailyTotals: List<DayUsageTotal>,
    top3Packages: List<String>,
    top3Labels: List<String>,
    selectedIndex: Int,
    highlightAllDays: Boolean = false,
    dailyAverageSec: Int = 0,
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
    val palette = CadenceColors.chartPalette()
    val otherColor = CadenceColors.chartOtherColor()
    val mutedBar = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val gridColor = CadenceColors.cardBorder()
    val avgLineColor = CadenceColors.Mint.copy(alpha = 0.72f)
    val chartHeight = 156.dp

    fun colorForSegment(seg: DayBarSegment): Color {
        val pkg = seg.packageName ?: return otherColor
        val idx = top3Packages.indexOf(pkg)
        return if (idx >= 0) palette[idx % palette.size] else otherColor
    }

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
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                drawLine(gridColor.copy(alpha = 0.7f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor.copy(alpha = 0.7f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = stroke)

                if (dailyAverageSec > 0) {
                    val avgFrac = (dailyAverageSec.toFloat() / scaleMaxSec.toFloat()).coerceIn(0.04f, 0.96f)
                    val avgY = size.height * (1f - avgFrac)
                    drawLine(
                        color = avgLineColor,
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.25.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                    )
                }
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
                    val targetFraction = if (item.totalForegroundSec <= 0) {
                        0.02f
                    } else {
                        (item.totalForegroundSec.toFloat() / scaleMaxSec.toFloat()).coerceIn(0.03f, 1f)
                    }
                    val animFraction by animateFloatAsState(
                        targetValue = targetFraction,
                        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
                        label = "bar_$index"
                    )
                    val isSelected = highlightAllDays || index == selectedIndex
                    val barAlpha = if (isSelected) 1f else 0.42f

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
                        val segments = item.topSegments
                        if (item.totalForegroundSec > 0 && segments.isNotEmpty() && top3Packages.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .width(20.dp)
                                    .fillMaxHeight(animFraction)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                    .graphicsLayer { alpha = barAlpha }
                            ) {
                                val segTotal = segments.sumOf { it.seconds }.coerceAtLeast(1).toFloat()
                                segments.asReversed().forEach { seg ->
                                    val w = (seg.seconds / segTotal).coerceAtLeast(0.01f)
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .weight(w)
                                            .background(colorForSegment(seg))
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .width(20.dp)
                                    .fillMaxHeight(animFraction)
                                    .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                                    .background(if (isSelected) indigo else mutedBar)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            dailyTotals.forEachIndexed { index, item ->
                val isSelected = !highlightAllDays && index == selectedIndex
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

        if (top3Labels.isNotEmpty()) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                top3Labels.forEachIndexed { idx, label ->
                    Row(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(palette[idx % palette.size])
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(otherColor)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = "Other",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
fun AppOpensBarChart(
    dailyTotals: List<DayUsageTotal>,
    selectedIndex: Int,
    dailyAverageOpens: Int = 0,
    highlightAllDays: Boolean = false,
    onSelectDay: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    if (dailyTotals.isEmpty()) return
    val view = LocalView.current
    val rawMax = dailyTotals.maxOf { it.totalOpens }.coerceAtLeast(4)
    val scaleMax = ((rawMax + 3) / 4) * 4

    val barCol = CadenceColors.chartPalette()[1]
    val mutedCol = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val gridColor = CadenceColors.cardBorder()
    val chartHeight = 112.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 36.dp)
                    .fillMaxHeight()
            ) {
                val stroke = 1.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
                drawLine(gridColor.copy(alpha = 0.65f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor.copy(alpha = 0.65f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = stroke)

                if (dailyAverageOpens > 0) {
                    val avgFrac = (dailyAverageOpens.toFloat() / scaleMax.toFloat()).coerceIn(0.04f, 0.96f)
                    val avgY = size.height * (1f - avgFrac)
                    drawLine(
                        color = barCol.copy(alpha = 0.6f),
                        start = Offset(0f, avgY),
                        end = Offset(size.width, avgY),
                        strokeWidth = 1.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(32.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text("$scaleMax", style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("${scaleMax / 2}", style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("0", style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 40.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                dailyTotals.forEachIndexed { index, item ->
                    val targetFraction = if (item.totalOpens <= 0) 0.02f else (item.totalOpens.toFloat() / scaleMax.toFloat()).coerceIn(0.04f, 1f)
                    val animFraction by animateFloatAsState(
                        targetValue = targetFraction,
                        animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing),
                        label = "opens_$index"
                    )
                    val isSelected = highlightAllDays || index == selectedIndex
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
                                .width(16.dp)
                                .fillMaxHeight(animFraction)
                                .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                .background(if (isSelected) barCol else mutedCol)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 40.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            dailyTotals.forEachIndexed { index, item ->
                val isSelected = !highlightAllDays && index == selectedIndex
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
                        color = if (isSelected) barCol else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * 24-hour vertical bar histogram with subtle alternating 6-hour shaded bands (0..6, 6..12, 12..18, 18..24h),
 * modeled cleanly after Samsung Digital Wellbeing's app detail view in Cadence colors.
 */
@Composable
fun HourlyHistogramChart(
    values: List<Int>,
    barColor: Color,
    formatAxisLabel: (Int) -> String,
    scaleStep: Int,
    minScaleMax: Int,
    modifier: Modifier = Modifier
) {
    val safeValues = if (values.size == 24) values else List(24) { values.getOrElse(it) { 0 } }
    val rawMax = safeValues.maxOrNull()?.coerceAtLeast(minScaleMax) ?: minScaleMax
    val scaleMax = (((rawMax + scaleStep - 1) / scaleStep) * scaleStep).coerceAtLeast(minScaleMax)
    val gridColor = CadenceColors.cardBorder()
    val bandColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.42f)
    val chartHeight = 128.dp

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(chartHeight)
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 42.dp)
                    .fillMaxHeight()
            ) {
                val quarterW = size.width / 4f
                // Subtle alternating 6-hour bands: [0..6h] and [12..18h]
                drawRect(bandColor, topLeft = Offset(0f, 0f), size = Size(quarterW, size.height))
                drawRect(bandColor, topLeft = Offset(quarterW * 2f, 0f), size = Size(quarterW, size.height))

                val stroke = 1.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
                drawLine(gridColor.copy(alpha = 0.65f), Offset(0f, 0f), Offset(size.width, 0f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor.copy(alpha = 0.65f), Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), strokeWidth = stroke, pathEffect = dash)
                drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = stroke)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .width(38.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End
            ) {
                Text(formatAxisLabel(scaleMax), style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatAxisLabel(scaleMax / 2), style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(formatAxisLabel(0), style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(end = 44.dp, start = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                safeValues.forEachIndexed { hour, v ->
                    val frac = if (v <= 0) 0f else (v.toFloat() / scaleMax.toFloat()).coerceIn(0.04f, 1f)
                    val animFrac by animateFloatAsState(
                        targetValue = frac,
                        animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                        label = "hr_$hour"
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.BottomCenter
                    ) {
                        if (animFrac > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(0.76f)
                                    .fillMaxHeight(animFrac)
                                    .clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                                    .background(barColor)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(end = 42.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("0", "6", "12", "18", "24(h)").forEach { label ->
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.merge(TabularNumStyle),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/**
 * Unboxed native app icon decoded off the main thread and LRU-cached at 96px.
 * State is strictly keyed on [packageName] so reordering or removing apps can NEVER
 * reuse a previous row's bitmap.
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
    var bitmap by remember(packageName, repo) {
        mutableStateOf(repo?.getCachedIconBitmap(packageName))
    }
    LaunchedEffect(packageName, repo) {
        if (bitmap == null && repo != null) {
            bitmap = repo.loadIconBitmap(packageName)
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

private val DAYS_OF_WEEK = listOf(
    DayOfWeek.MONDAY to "M",
    DayOfWeek.TUESDAY to "T",
    DayOfWeek.WEDNESDAY to "W",
    DayOfWeek.THURSDAY to "T",
    DayOfWeek.FRIDAY to "F",
    DayOfWeek.SATURDAY to "S",
    DayOfWeek.SUNDAY to "S"
)

@Composable
fun DayOfWeekSelector(
    daysBitmask: Int,
    onChanged: (Int) -> Unit
) {
    val activeBg = CadenceColors.indigoAccent()
    val borderCol = CadenceColors.cardBorder()

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        DAYS_OF_WEEK.forEach { (dow, letter) ->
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
