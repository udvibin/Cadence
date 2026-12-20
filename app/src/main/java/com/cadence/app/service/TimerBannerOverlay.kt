package com.cadence.app.service

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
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
 * Lightweight, zero-Compose floating pill modeled after Digital Wellbeing's
 * minimized-card remaining-time indicator.
 *
 * Hierarchy:
 * - Emergency override active -> `"Xm left · Emergency pass"`
 * - Daily limit set (primary!) -> `"Xm left today"` (with optional block subline)
 * - Block only -> `"Xm left in block"`
 *
 * Placement:
 * - Recents / minimized (`prominent = true`): docks on the bottom edge of the minimized
 *   task card (~27.5% up from the bottom of the screen), never floating down near "Close all".
 * - In-app entry (`prominent = false`): subtle dark-glass pill above the gesture bar for 3.5s.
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
    private var currentProminent: Boolean = false

    private val dismissRunnable = Runnable { hideInternal() }
    private val tickRunnable = object : Runnable {
        override fun run() {
            val info = activeInfo ?: return
            if (!liveCountdown) return
            val elapsedSec = ((SystemClock.elapsedRealtime() - shownAtElapsedMs) / 1000L).toInt()
            val remBlock = info.blockRemainingSec?.let { (it - elapsedSec).coerceAtLeast(0) }
            val remDaily = info.dailyRemainingSec?.let { (it - elapsedSec).coerceAtLeast(0) }
            val remEmergency = info.emergencyRemainingSec?.let { (it - elapsedSec).coerceAtLeast(0) }
            bindText(activeLabel, remBlock, remDaily, remEmergency)
            updateDotColor(remDaily, remEmergency, currentProminent)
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
        durationMs: Long = if (prominent) 6_500L else 3_500L
    ) {
        if (!Settings.canDrawOverlays(context)) return
        mainHandler.post {
            showInternal(appLabel, info, liveTick, prominent, durationMs)
        }
    }

    fun shortenTimeout(remainingMs: Long) {
        mainHandler.post {
            if (rootView == null) return@post
            mainHandler.removeCallbacks(dismissRunnable)
            mainHandler.postDelayed(dismissRunnable, remainingMs.coerceAtLeast(500L))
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
        shownAtElapsedMs = SystemClock.elapsedRealtime()
        liveCountdown = liveTick
        currentProminent = prominent

        val dm = context.resources.displayMetrics
        val dp = dm.density
        // Dock prominent Recents pill onto the bottom edge of the minimized task card.
        val targetY = if (prominent) {
            (dm.heightPixels * RECENTS_CARD_BOTTOM_FRACTION).toInt()
        } else {
            (72 * dp).toInt()
        }

        if (rootView == null) {
            val padH = ((if (prominent) 18 else 16) * dp).toInt()
            val padV = ((if (prominent) 10 else 9) * dp).toInt()
            val pill = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, padV, padH, padV)
                elevation = 12 * dp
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
                setTextSize(TypedValue.COMPLEX_UNIT_SP, if (prominent) 14f else 13.5f)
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

            applyStyle(pill, dot, secondary, prominent, info.dailyRemainingSec, info.emergencyRemainingSec, dp)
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
            pill.animate().alpha(1f).setDuration(150L).start()
        } else {
            val pill = rootView!!
            val dot = dotView!!
            val secondary = secondaryText!!
            applyStyle(pill, dot, secondary, prominent, info.dailyRemainingSec, info.emergencyRemainingSec, dp)
            layoutParams?.let { params ->
                if (params.y != targetY) {
                    params.y = targetY
                    runCatching { wm.updateViewLayout(pill, params) }
                }
            }
        }

        bindText(appLabel, info.blockRemainingSec, info.dailyRemainingSec, info.emergencyRemainingSec)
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
        dailyRemSec: Int?,
        emergencyRemSec: Int?,
        dp: Float
    ) {
        pill.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 24 * dp
            if (prominent) {
                setColor(0xFA151828.toInt())
                setStroke((1 * dp).toInt().coerceAtLeast(1), 0x77818CF8)
            } else {
                setColor(0xEB151826.toInt())
                setStroke((1 * dp).toInt().coerceAtLeast(1), 0x44818CF8)
            }
        }
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(pickDotColor(dailyRemSec, emergencyRemSec, prominent))
        }
        secondary.setTextColor(if (prominent) 0xD4DCE2FF.toInt() else 0xC2D7DCFF.toInt())
    }

    private fun updateDotColor(dailyRemSec: Int?, emergencyRemSec: Int?, prominent: Boolean) {
        val bg = dotView?.background as? GradientDrawable ?: return
        bg.setColor(pickDotColor(dailyRemSec, emergencyRemSec, prominent))
    }

    private fun pickDotColor(dailyRemSec: Int?, emergencyRemSec: Int?, prominent: Boolean): Int =
        when {
            emergencyRemSec != null -> 0xFF38BDF8.toInt() // Cyan for active emergency pass
            dailyRemSec != null && dailyRemSec <= 5 * 60 -> 0xFFF59E0B.toInt() // Amber warning <5m left today
            prominent -> 0xFF818CF8.toInt() // Cadence Indigo
            else -> 0xFF34D399.toInt() // Calm Mint in-app
        }

    private fun bindText(
        appLabel: String,
        blockRemSec: Int?,
        dailyRemSec: Int?,
        emergencyRemSec: Int?
    ) {
        val primary = primaryText ?: return
        val secondary = secondaryText ?: return
        when {
            emergencyRemSec != null -> {
                primary.text = "${formatDurationShort(emergencyRemSec)} left · Emergency pass"
                secondary.text = appLabel
                secondary.visibility = View.VISIBLE
            }
            dailyRemSec != null -> {
                primary.text = "${formatDurationShort(dailyRemSec)} left today"
                secondary.text = if (blockRemSec != null && blockRemSec < dailyRemSec) {
                    "$appLabel · ${formatDurationShort(blockRemSec)} in block"
                } else {
                    appLabel
                }
                secondary.visibility = View.VISIBLE
            }
            blockRemSec != null -> {
                primary.text = "${formatDurationShort(blockRemSec)} left in block"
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

    companion object {
        // Fraction of screen height from bottom edge where minimized Recents task card sits.
        internal const val RECENTS_CARD_BOTTOM_FRACTION = 0.215f
    }
}
