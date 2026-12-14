package com.cadence.app.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader

/**
 * Lightweight procedural Canvas bitmap renderer for Glance widgets:
 * - Digital Wellbeing-style segmented donut ring (240px)
 * - Codex Ultra-inspired cosmic glimmer & starry particles background (cached once, 0% battery)
 */
object WidgetGraphics {

    @Volatile
    private var cachedUltraBg: Bitmap? = null

    fun getUltraFocusBackground(): Bitmap {
        cachedUltraBg?.takeIf { !it.isRecycled }?.let { return it }
        val w = 480
        val h = 240
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // Deep cosmic midnight -> rich editorial indigo gradient
        paint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(0xFF0A0D1D.toInt(), 0xFF1A1648.toInt(), 0xFF0E1B3A.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Iridescent top-left indigo-violet aurora glimmer
        paint.shader = RadialGradient(
            w * 0.22f, h * 0.24f, w * 0.52f,
            intArrayOf(0x706D5DFB, 0x244F46E5, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Cool electric cyan bottom-right nebula glow
        paint.shader = RadialGradient(
            w * 0.80f, h * 0.78f, w * 0.46f,
            intArrayOf(0x5238BDF8, 0x1E818CF8, 0x00000000),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Subtle diagonal glimmer sheen
        paint.shader = LinearGradient(
            w * 0.15f, 0f, w * 0.85f, h.toFloat(),
            intArrayOf(0x00FFFFFF, 0x16FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)

        // Floating glimmer particles & tiny crisp starlight dots
        paint.shader = null
        val stars = arrayOf(
            floatArrayOf(0.07f, 0.18f, 2.2f, 0.85f, 1f),
            floatArrayOf(0.14f, 0.76f, 3.0f, 0.90f, 1f),
            floatArrayOf(0.20f, 0.40f, 1.6f, 0.65f, 0f),
            floatArrayOf(0.26f, 0.86f, 2.4f, 0.75f, 1f),
            floatArrayOf(0.32f, 0.16f, 1.5f, 0.60f, 0f),
            floatArrayOf(0.38f, 0.58f, 3.2f, 0.92f, 1f),
            floatArrayOf(0.45f, 0.25f, 1.8f, 0.70f, 0f),
            floatArrayOf(0.51f, 0.82f, 2.1f, 0.80f, 0f),
            floatArrayOf(0.57f, 0.42f, 2.8f, 0.88f, 1f),
            floatArrayOf(0.64f, 0.15f, 1.7f, 0.72f, 0f),
            floatArrayOf(0.70f, 0.70f, 2.5f, 0.82f, 1f),
            floatArrayOf(0.76f, 0.30f, 1.6f, 0.65f, 0f),
            floatArrayOf(0.84f, 0.19f, 3.0f, 0.92f, 1f),
            floatArrayOf(0.90f, 0.56f, 1.9f, 0.78f, 0f),
            floatArrayOf(0.93f, 0.84f, 2.3f, 0.75f, 1f),
            floatArrayOf(0.11f, 0.50f, 1.4f, 0.55f, 0f),
            floatArrayOf(0.29f, 0.64f, 1.5f, 0.58f, 0f),
            floatArrayOf(0.48f, 0.10f, 1.6f, 0.62f, 0f),
            floatArrayOf(0.61f, 0.90f, 1.8f, 0.68f, 0f),
            floatArrayOf(0.79f, 0.48f, 1.5f, 0.60f, 0f),
            floatArrayOf(0.88f, 0.36f, 1.7f, 0.66f, 0f),
            floatArrayOf(0.42f, 0.75f, 1.4f, 0.52f, 0f)
        )
        val starTints = intArrayOf(0xFFE0E7FF.toInt(), 0xFF93C5FD.toInt(), 0xFFC4B5FD.toInt(), 0xFF67E8F9.toInt())
        stars.forEachIndexed { idx, s ->
            val cx = s[0] * w
            val cy = s[1] * h
            val r = s[2]
            val alpha = (s[3] * 255).toInt().coerceIn(0, 255)
            val tint = starTints[idx % starTints.size]
            val rgb = tint and 0x00FFFFFF
            if (s[4] > 0.5f) {
                paint.color = ((alpha / 4) shl 24) or rgb
                canvas.drawCircle(cx, cy, r * 3.0f, paint)
            }
            paint.color = (alpha shl 24) or rgb
            canvas.drawCircle(cx, cy, r, paint)
        }

        cachedUltraBg = bmp
        return bmp
    }

    /**
     * Renders a crisp thick segmented donut ring modeled after Samsung One UI 7 Digital Wellbeing.
     * Each Pair is (argbColor, seconds).
     */
    fun renderDonutBitmap(
        segments: List<Pair<Int, Int>>,
        isFocusActive: Boolean,
        sizePx: Int = 240
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val strokeW = sizePx * 0.195f
        val pad = strokeW / 2f + 4f
        val oval = RectF(pad, pad, sizePx - pad, sizePx - pad)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.BUTT
        }

        val total = segments.sumOf { it.second }.coerceAtLeast(0)
        if (total <= 0) {
            ringPaint.color = if (isFocusActive) 0x44A5B4FC else 0x3364748B
            canvas.drawArc(oval, 0f, 360f, false, ringPaint)
            return bmp
        }

        var startAngle = -90f
        for ((colorInt, sec) in segments) {
            if (sec <= 0) continue
            val sweep = (sec.toFloat() / total.toFloat()) * 360f
            if (sweep < 1f) continue
            ringPaint.color = colorInt
            canvas.drawArc(oval, startAngle, sweep, false, ringPaint)
            startAngle += sweep
        }

        // Subtle luminous inner halo ring when Focus mode is active
        if (isFocusActive) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3f
                color = Color.argb(90, 165, 180, 252)
            }
            val innerPad = pad + strokeW / 2f + 5f
            canvas.drawOval(RectF(innerPad, innerPad, sizePx - innerPad, sizePx - innerPad), haloPaint)
        }

        return bmp
    }
}
