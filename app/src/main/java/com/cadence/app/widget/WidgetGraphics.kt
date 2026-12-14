package com.cadence.app.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.cadence.app.domain.AppThemeMode

/**
 * Exact Cadence theme tokens (mirroring ui/theme/Theme.kt) and procedural Canvas donut renderer
 * for native RemoteViews home screen widgets.
 */
object WidgetGraphics {

    // Exact CadenceColors.ChartPalette (Warm Sand Light)
    val LIGHT_SLICE_COLORS = intArrayOf(
        0xFF3A36B3.toInt(), // Deep Editorial Indigo
        0xFF1B7F73.toInt(), // Deep Mineral Teal
        0xFFC4732A.toInt()  // Warm Terracotta Ochre
    )
    const val LIGHT_OTHER_COLOR = 0xFFA09A8E.toInt()

    // Exact CadenceColors.ChartPaletteDark (Midnight Obsidian Dark)
    val DARK_SLICE_COLORS = intArrayOf(
        0xFF7B82F4.toInt(), // Soft Periwinkle
        0xFF3EB2A2.toInt(), // Calm Seafoam
        0xFFDC9650.toInt()  // Warm Sand Amber
    )
    const val DARK_OTHER_COLOR = 0xFF565E72.toInt()

    // Luminous Cadence Ultra palette (harmonized with Indigo/Seafoam/Amber on cosmic backdrop)
    val ULTRA_SLICE_COLORS = intArrayOf(
        0xFF818CF8.toInt(), // Luminous Indigo
        0xFF3EB2A2.toInt(), // Luminous Seafoam
        0xFFF5A962.toInt()  // Starlight Amber
    )
    const val ULTRA_OTHER_COLOR = 0xFF475569.toInt()

    const val LIGHT_TITLE = 0xFF16181D.toInt()
    const val LIGHT_SUB = 0xFF61646F.toInt()
    const val DARK_TITLE = 0xFFF5F4F0.toInt()
    const val DARK_SUB = 0xFF9096A8.toInt()
    const val ULTRA_TITLE = 0xFFFFFFFF.toInt()
    const val ULTRA_SUB = 0xFFCBD5E1.toInt()
    const val ULTRA_ACCENT = 0xFF93C5FD.toInt()
    const val ULTRA_BTN_FG = 0xFF25228B.toInt()

    fun isDarkTheme(context: Context, mode: AppThemeMode): Boolean = when (mode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> {
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }

    /**
     * Renders a crisp, thick segmented donut ring (320px anti-aliased) matching Digital Wellbeing's
     * bold proportions using Cadence's editorial palette.
     */
    fun renderDonutBitmap(
        segments: List<Pair<Int, Int>>,
        isFocusActive: Boolean,
        isDark: Boolean,
        sizePx: Int = 320
    ): Bitmap {
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val strokeW = sizePx * 0.215f
        val pad = strokeW / 2f + 4f
        val oval = RectF(pad, pad, sizePx - pad, sizePx - pad)

        val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeW
            strokeCap = Paint.Cap.BUTT
        }

        val total = segments.sumOf { it.second }.coerceAtLeast(0)
        if (total <= 0) {
            ringPaint.color = when {
                isFocusActive -> 0x44A5B4FC
                isDark -> 0xFF232A3C.toInt()
                else -> 0xFFDDD7CB.toInt()
            }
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

        // Subtle luminous inner halo when Codex Ultra Focus mode is active
        if (isFocusActive) {
            val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3.5f
                color = Color.argb(95, 165, 180, 252)
            }
            val innerPad = pad + strokeW / 2f + 5f
            canvas.drawOval(RectF(innerPad, innerPad, sizePx - innerPad, sizePx - innerPad), haloPaint)
        }

        return bmp
    }
}
