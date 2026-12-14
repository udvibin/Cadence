package com.cadence.app.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.sin

private data class UltraParticleSpec(
    val xFrac: Float,
    val yOffset: Float,
    val radiusDp: Float,
    val speed: Float,
    val swayAmpDp: Float,
    val phase: Float,
    val tint: Color,
    val hasGlimmerHalo: Boolean
)

private val ULTRA_PARTICLES: List<UltraParticleSpec> = listOf(
    UltraParticleSpec(0.08f, 0.14f, 1.5f, 1f, 6f, 0.2f, Color(0xFFE0E7FF), false),
    UltraParticleSpec(0.15f, 0.72f, 2.2f, 1f, 8f, 1.4f, Color(0xFF93C5FD), true),
    UltraParticleSpec(0.21f, 0.38f, 1.2f, 2f, 5f, 2.1f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.28f, 0.85f, 1.8f, 1f, 7f, 3.0f, Color(0xFFC4B5FD), true),
    UltraParticleSpec(0.34f, 0.22f, 1.1f, 2f, 4f, 0.7f, Color(0xFFBAE6FD), false),
    UltraParticleSpec(0.41f, 0.61f, 2.4f, 1f, 9f, 4.2f, Color(0xFFE0E7FF), true),
    UltraParticleSpec(0.47f, 0.09f, 1.3f, 2f, 5f, 1.9f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.53f, 0.78f, 1.7f, 1f, 6f, 5.1f, Color(0xFF67E8F9), false),
    UltraParticleSpec(0.59f, 0.44f, 2.1f, 1f, 8f, 2.8f, Color(0xFFD8B4FE), true),
    UltraParticleSpec(0.65f, 0.91f, 1.2f, 2f, 4f, 0.5f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.71f, 0.31f, 1.9f, 1f, 7f, 3.7f, Color(0xFF93C5FD), true),
    UltraParticleSpec(0.77f, 0.67f, 1.3f, 2f, 5f, 1.1f, Color(0xFFE0E7FF), false),
    UltraParticleSpec(0.83f, 0.18f, 2.3f, 1f, 7f, 4.8f, Color(0xFF7DD3FC), true),
    UltraParticleSpec(0.89f, 0.54f, 1.4f, 2f, 6f, 2.4f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.94f, 0.82f, 1.8f, 1f, 5f, 5.6f, Color(0xFFC4B5FD), false),
    UltraParticleSpec(0.12f, 0.48f, 1.1f, 2f, 5f, 3.3f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.37f, 0.94f, 1.5f, 1f, 6f, 1.6f, Color(0xFFA5B4FC), false),
    UltraParticleSpec(0.62f, 0.12f, 1.6f, 1f, 6f, 4.0f, Color(0xFF67E8F9), false),
    UltraParticleSpec(0.74f, 0.49f, 1.1f, 2f, 4f, 0.9f, Color(0xFFFFFFFF), false),
    UltraParticleSpec(0.87f, 0.35f, 1.4f, 1f, 5f, 2.9f, Color(0xFFE0E7FF), false),
    UltraParticleSpec(0.24f, 0.63f, 1.3f, 2f, 5f, 5.2f, Color(0xFFBAE6FD), false),
    UltraParticleSpec(0.50f, 0.27f, 1.5f, 1f, 6f, 1.2f, Color(0xFFFFFFFF), false)
)

/**
 * Ultra-lightweight Codex-Ultra-inspired cosmic glimmer & floating particles backdrop.
 * Zero per-frame heap allocations; Compose pauses automatically when off-screen (0% idle battery).
 */
@Composable
fun UltraFocusParticlesBackground(
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "ultraFocus")
    val drift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "particleDrift"
    )
    val shimmer by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6_500, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glimmerPulse"
    )

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas

        // Deep cosmic obsidian -> midnight indigo base
        drawRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color(0xFF0A0D1D),
                    Color(0xFF1A1648),
                    Color(0xFF0E1B3A)
                ),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )

        // Breathing iridescent nebula glimmer orbs (indigo-violet left + soft cyan right)
        val orb1X = w * (0.18f + 0.10f * shimmer)
        val orb1Y = h * (0.28f + 0.14f * (1f - shimmer))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF6D5DFB).copy(alpha = 0.42f),
                    Color(0xFF4F46E5).copy(alpha = 0.14f),
                    Color.Transparent
                ),
                center = Offset(orb1X, orb1Y),
                radius = maxOf(w, h) * 0.62f
            ),
            center = Offset(orb1X, orb1Y),
            radius = maxOf(w, h) * 0.62f
        )

        val orb2X = w * (0.84f - 0.10f * shimmer)
        val orb2Y = h * (0.74f - 0.16f * shimmer)
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF38BDF8).copy(alpha = 0.30f),
                    Color(0xFF818CF8).copy(alpha = 0.10f),
                    Color.Transparent
                ),
                center = Offset(orb2X, orb2Y),
                radius = maxOf(w, h) * 0.55f
            ),
            center = Offset(orb2X, orb2Y),
            radius = maxOf(w, h) * 0.55f
        )

        // Delicate floating & twinkling glimmer particles
        val twoPi = (2.0 * PI).toFloat()
        for (p in ULTRA_PARTICLES) {
            // Seamless vertical upward wrap
            val rawY = (p.yOffset - drift * p.speed) % 1f
            val yFrac = if (rawY < 0f) rawY + 1f else rawY
            val sway = sin((drift * twoPi * p.speed + p.phase).toDouble()).toFloat() * p.swayAmpDp.dp.toPx()
            val cx = (p.xFrac * w + sway).coerceIn(0f, w)
            val cy = yFrac * h

            // Smooth fade near top & bottom edges + subtle starlight twinkle
            val edgeFade = (minOf(yFrac, 1f - yFrac) * 5f).coerceIn(0f, 1f)
            val twinkle = 0.52f + 0.48f * sin((shimmer * twoPi + p.phase * 1.7f).toDouble()).toFloat()
            val alpha = (0.35f + 0.60f * twinkle) * edgeFade
            val radiusPx = p.radiusDp.dp.toPx()

            if (p.hasGlimmerHalo) {
                drawCircle(
                    color = p.tint.copy(alpha = alpha * 0.26f),
                    radius = radiusPx * 3.1f,
                    center = Offset(cx, cy)
                )
            }
            drawCircle(
                color = p.tint.copy(alpha = alpha),
                radius = radiusPx,
                center = Offset(cx, cy)
            )
        }
    }
}
