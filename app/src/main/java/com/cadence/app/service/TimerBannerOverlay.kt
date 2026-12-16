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
 * remaining-time banner.
 *
 * Strict privacy & banking-safety invariants:
 * - ONLY attached while a user-timed app is open (or briefly on Launcher/Recents immediately
 *   after leaving a timed app).
 * - NEVER shown on untimed apps, banking/UPI apps, or lockscreen; removed immediately on switch.
 * - Auto-dismisses after 4.5s (or on tap) so it never obstructs normal usage.
 */
class TimerBannerOverlay(private val context: Context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var rootView: LinearLayout? = null
    private var primaryText: TextView? = null
    private var secondaryText: TextView? = null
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

    fun show(appLabel: String, info: RemainingBannerInfo, liveTick: Boolean, durationMs: Long = 4_500L) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            showInternal(appLabel, info, liveTick, durationMs)
        }
    }

    fun hide() {
        mainHandler.post { hideInternal() }
    }

    private fun showInternal(
        appLabel: String,
        info: RemainingBannerInfo,
        liveTick: Boolean,
        durationMs: Long
    ) {
        val wm = windowManager ?: return
        mainHandler.removeCallbacks(dismissRunnable)
        mainHandler.removeCallbacks(tickRunnable)

        activeInfo = info
        activeLabel = appLabel
        shownAtElapsedMs = android.os.SystemClock.elapsedRealtime()
        liveCountdown = liveTick

        if (rootView == null) {
            val dp = context.resources.displayMetrics.density
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (10 * dp).toInt())
                elevation = 8 * dp
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 24 * dp
                    setColor(0xEB151826.toInt())
                    setStroke((1 * dp).toInt().coerceAtLeast(1), 0x44818CF8)
                }
                setOnClickListener { hideInternal() }
            }

            val dot = View(context).apply {
                val size = (8 * dp).toInt()
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    marginEnd = (10 * dp).toInt()
                }
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF818CF8.toInt())
                }
            }

            val textCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
            }

            val primary = TextView(context).apply {
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                fontFeatureSettings = "tnum"
                maxLines = 1
            }

            val secondary = TextView(context).apply {
                setTextColor(0xC2D7DCFF.toInt())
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
                y = (76 * dp).toInt()
            }

            pill.alpha = 0f
            val added = runCatching {
                wm.addView(pill, params)
                true
            }.getOrDefault(false)
            if (!added) return

            rootView = pill
            primaryText = primary
            secondaryText = secondary
            pill.animate().alpha(1f).setDuration(180L).start()
        }

        bindText(appLabel, info.blockRemainingSec, info.dailyRemainingSec)
        if (liveTick) {
            mainHandler.postDelayed(tickRunnable, 1_000L)
        }
        mainHandler.postDelayed(dismissRunnable, durationMs)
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
        primaryText = null
        secondaryText = null
        runCatching { windowManager?.removeViewImmediate(view) }
    }
}
