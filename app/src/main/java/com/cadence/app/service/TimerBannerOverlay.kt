package com.cadence.app.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import com.cadence.app.domain.RemainingBannerInfo
import com.cadence.app.domain.formatDurationShort

/**
 * Lightweight, zero-Compose floating bottom pill modeled after Digital Wellbeing's
 * minimized-card remaining-time banner.
 *
 * Two clean visual states:
 * - Recents / minimized (`prominent = true`): crisp Cadence Indigo pill positioned cleanly
 *   above One UI's "Close all" button showing exact block + daily time remaining every time
 *   you minimize a timed app.
 * - In-app entry (`prominent = false`): subtle dark glass pill above the gesture bar for 4.5s.
 *
 * Strict privacy & banking-safety invariants:
 * - ONLY attached for user-timed apps (or when minimizing a timed app into Recents/Home).
 * - NEVER shown on untimed apps, banking/UPI apps, or lockscreen; removed immediately on switch.
 */
class TimerBannerOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var rootView: LinearLayout? = null
    private var dotView: View? = null
    private var primaryText: TextView? = null
    private var secondaryText: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var activeInfo: RemainingBannerInfo? = null
    private var activeLabel: String = ""
    private var shownAtElapsedMs: Long = 0L
    private var liveCountdown: Boolean = false

    private val dismissRunnable = Runnable { hideInternal() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            val info = activeInfo ?: return
            if (!liveCountdown) return
            val elapsedSec = ((android.os.SystemClock.elapsedRealtime() - shownAtElapsedMs) / 1000L).toInt()
            val remBlock = info.blockRemainingSec?.let { (it - elapsedSec).coerceAtLeast(0) }
            val remDaily = info.dailyRemainingSec?.let { (it - elapsedSec).coerceAtLeast(0) }
            bindText(activeLabel, remBlock, remDaily)
            if (rootView != null) {
                mainHandler.postDelayed(this, 1_000L)
            }
        }
    }

    fun show(
        appLabel: String,
        info: RemainingBannerInfo,
        liveTick: Boolean,
        prominent: Boolean = false,
        durationMs: Long = if (prominent) 8_000L else 4_500L
    ) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            showInternal(appLabel, info, liveTick, prominent, durationMs)
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    private fun showInternal(
        appLabel: String,
        info: RemainingBannerInfo,
        liveTick: Boolean,
        prominent: Boolean,
        durationMs: Long
    ) {
        val wm = windowManager ?: return
        mainHandler.removeCallbacks(dismissRunnable)
        mainHandler.removeCallbacks(tickRunnable)

        activeInfo = info
        activeLabel = appLabel
        shownAtElapsedMs = android.os.SystemClock.elapsedRealtime()
        liveCountdown = liveTick

        val dp = context.resources.displayMetrics.density
        val targetY = if (prominent) (148 * dp).toInt() else (76 * dp).toInt()

        if (rootView == null) {
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((18 * dp).toInt(), (11 * dp).toInt(), (18 * dp).toInt(), (11 * dp).toInt())
                elevation = 10 * dp
                setOnClickListener { hideInternal() }
            }

            val dot = View(context).apply {
                val size = (8 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = (10 * dp).toInt()
                }
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }

            val primary = TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                fontFeatureSettings = "tnum"
                maxLines = 1
            }

            val secondary = TextView(context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
                typeface = Typeface.create("sans-serif", Typeface.NORMAL)
                fontFeatureSettings = "tnum"
                maxLines = 1
            }

            textCol.addView(primary)
            textCol.addView(secondary)
            pill.addView(dot)
            pill.addView(textCol)

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                y = targetY
            }

            applyStyle(pill, dot, secondary, prominent, dp)
            pill.alpha = 0f
            val added = runCatching {
                wm.addView(pill, params)
                true
            }.getOrDefault(false)
            if (!added) return

            rootView = pill
            dotView = dot
            primaryText = primary
            secondaryText = secondary
            layoutParams = params
            pill.animate().alpha(1f).setDuration(160L).start()
        } else {
            val pill = rootView!!
            val dot = dotView!!
            val secondary = secondaryText!!
            applyStyle(pill, dot, secondary, prominent, dp)
            layoutParams?.let { params ->
                if (params.y != targetY) {
                    params.y = targetY
                    runCatching { wm.updateViewLayout(pill, params) }
                }
            }
        }

        bindText(appLabel, info.blockRemainingSec, info.dailyRemainingSec)
        if (liveTick) {
            mainHandler.postDelayed(tickRunnable, 1_000L)
        }
        mainHandler.postDelayed(dismissRunnable, durationMs)
    }

    private fun applyStyle(
        pill: LinearLayout,
        dot: View,
        secondary: TextView,
        prominent: Boolean,
        dp: Float
    ) {
        pill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 26 * dp
            if (prominent) {
                // Crisp Cadence Indigo banner matching One UI Recents pill readability
                setColor(0xF53B38C9.toInt())
                setStroke((1 * dp).toInt().coerceAtLeast(1), 0x55FFFFFF)
            } else {
                setColor(0xEB151826.toInt())
                setStroke((1 * dp).toInt().coerceAtLeast(1), 0x44818CF8)
            }
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (prominent) 0xFFFFFFFF.toInt() else 0xFF818CF8.toInt())
        }
        secondary.setTextColor(if (prominent) 0xE0E8EAFF.toInt() else 0xC2D7DCFF.toInt())
    }

    private fun bindText(appLabel: String, blockRemSec: Int?, dailyRemSec: Int?) {
        val primary = primaryText ?: return
        val secondary = secondaryText ?: return
        when {
            blockRemSec != null && dailyRemSec != null -> {
                primary.text = "${formatDurationShort(blockRemSec)} left in block · ${formatDurationShort(dailyRemSec)} left today"
                secondary.text = appLabel
                secondary.visibility = View.VISIBLE
            }
            blockRemSec != null -> {
                primary.text = "${formatDurationShort(blockRemSec)} left in current block"
                secondary.text = appLabel
                secondary.visibility = View.VISIBLE
            }
            dailyRemSec != null -> {
                primary.text = "${formatDurationShort(dailyRemSec)} left today"
                secondary.text = appLabel
                secondary.visibility = View.VISIBLE
            }
            else -> hideInternal()
        }
    }

    private fun hideInternal() {
        mainHandler.removeCallbacks(dismissRunnable)
        mainHandler.removeCallbacks(tickRunnable)
        activeInfo = null
        val view = rootView ?: return
        rootView = null
        dotView = null
        primaryText = null
        secondaryText = null
        layoutParams = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }
}
