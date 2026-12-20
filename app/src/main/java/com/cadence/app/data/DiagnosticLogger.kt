package com.cadence.app.data

import android.content.Context
import android.os.Build
import android.os.SystemClock
import com.cadence.app.domain.GlobalSettings
import com.cadence.app.util.PermissionChecker
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

data class DiagnosticStats(
    val eventCount: Int = 0,
    val fileSizeBytes: Long = 0L,
    val oldestTimestamp: String? = null,
    val newestTimestamp: String? = null,
    val pollStalls: Int = 0,
    val unlockRaces: Int = 0,
    val usageDrifts: Int = 0,
    val serviceRestarts: Int = 0,
    val crashes: Int = 0
)

/**
 * Zero-network, crash-safe, rotating local 7-day diagnostic logger.
 * When disabled, `log(...)` is an inline volatile boolean check with zero allocations
 * and the writer thread is never created.
 */
class DiagnosticLogger(private val context: Context) {

    @Volatile
    @PublishedApi
    internal var enabled: Boolean = false
        private set

    private val writer by lazy {
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "cadence-diag").apply { isDaemon = true }
        }
    }
    private val fileLock = Any()
    private val diagDir: File by lazy { File(context.filesDir, DIR_NAME) }
    private val activeFile: File by lazy { File(diagDir, ACTIVE_FILE_NAME) }
    private val prevFile: File by lazy { File(diagDir, PREV_FILE_NAME) }

    @Volatile
    private var crashHandlerInstalled = false

    fun setEnabled(value: Boolean) {
        val changed = enabled != value
        enabled = value
        if (changed && value) {
            logInternal("DIAG_ENABLED", "sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL}")
        }
    }

    fun log(tag: String) {
        if (!enabled) return
        logInternal(tag, "")
    }

    inline fun log(tag: String, details: () -> String) {
        if (!enabled) return
        logInternal(tag, details())
    }

    @PublishedApi
    internal fun logInternal(tag: String, details: String) {
        val wallMs = System.currentTimeMillis()
        val elapsedMs = SystemClock.elapsedRealtime()
        val sanitized = if (details.isEmpty()) "" else details.replace('\n', ' ').replace('\r', ' ')
        writer.execute {
            appendLineLocked(formatLine(wallMs, elapsedMs, tag, sanitized))
        }
    }

    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        crashHandlerInstalled = true
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (enabled) {
                runCatching {
                    val stack = throwable.stackTrace.take(8).joinToString(" <- ") {
                        "${it.className.substringAfterLast('.')}.${it.methodName}:${it.lineNumber}"
                    }
                    val line = formatLine(
                        System.currentTimeMillis(),
                        SystemClock.elapsedRealtime(),
                        "CRASH",
                        "thread=${thread.name} err=${throwable.javaClass.simpleName}:${throwable.message} trace=$stack"
                    )
                    appendLineLocked(line)
                }
            }
            previous?.uncaughtException(thread, throwable)
        }
    }

    fun getStats(): DiagnosticStats = getStatsFromLines(readRetainedLines())

    fun buildExportReport(
        settings: GlobalSettings,
        rulesSummary: String
    ): String {
        val lines = readRetainedLines()
        val stats = getStatsFromLines(lines)
        val health = PermissionChecker.checkHealth(context)

        return buildString(lines.size * 96 + 1024) {
            appendLine("=== Cadence 7-Day Diagnostic Report ===")
            appendLine("Generated: ${formatWall(System.currentTimeMillis())}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (SDK ${Build.VERSION.SDK_INT}, Android ${Build.VERSION.RELEASE})")
            appendLine("Diagnostic Mode: ${if (settings.diagnosticModeEnabled) "ON" else "OFF"}")
            appendLine("Permissions: usageAccess=${health.usageAccessGranted} overlay=${health.overlayGranted} notifications=${health.notificationsGranted} batteryUnrestricted=${health.batteryUnrestricted}")
            appendLine("Settings: mindfulPause=${settings.mindfulPauseEnabled}(threshold=${settings.mindfulPauseThreshold},dur=${settings.mindfulPauseDurationSec}s) showBanner=${settings.showTimerBanner} strictMode=${settings.strictModeEnabled} defaultBlock=${settings.defaultBlockSec}s defaultCooldown=${settings.defaultCooldownSec}s defaultGrace=${settings.defaultGraceSec}s passes=${settings.defaultDailyPasses}x${settings.defaultEmergencyExtensionSec}s focusActive=${settings.lockNowActive}")
            appendLine("Rules: $rulesSummary")
            appendLine("--- Summary ---")
            appendLine("Retained events (7d): ${stats.eventCount}")
            appendLine("Log size bytes: ${stats.fileSizeBytes}")
            appendLine("Range: ${stats.oldestTimestamp ?: "none"} .. ${stats.newestTimestamp ?: "none"}")
            appendLine("Anomalies: pollStalls=${stats.pollStalls} unlockRaces=${stats.unlockRaces} usageDriftsGt15s=${stats.usageDrifts} svcStarts=${stats.serviceRestarts} crashes=${stats.crashes}")
            appendLine("--- Chronological Log (last 7 days) ---")
            for (line in lines) {
                appendLine(line)
            }
        }
    }

    fun clear() {
        synchronized(fileLock) {
            runCatching { if (activeFile.exists()) activeFile.delete() }
            runCatching { if (prevFile.exists()) prevFile.delete() }
        }
    }

    private fun getStatsFromLines(lines: List<String>): DiagnosticStats {
        if (lines.isEmpty()) return DiagnosticStats(fileSizeBytes = totalFileSizeBytes())
        var pollStalls = 0
        var unlockRaces = 0
        var usageDrifts = 0
        var serviceRestarts = 0
        var crashes = 0
        var oldest: String? = null
        var newest: String? = null
        for (line in lines) {
            val parts = line.split('|', limit = 4)
            if (parts.size < 3) continue
            val ts = parts[0]
            if (oldest == null) oldest = ts
            newest = ts
            when (parts[2]) {
                "POLL_STALL" -> pollStalls++
                "USER_PRESENT" -> if (line.contains("keyguardLocked=true")) unlockRaces++
                "USAGE_RECONCILE" -> {
                    val drift = DRIFT_REGEX.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    if (drift > 15) usageDrifts++
                }
                "SVC_START" -> serviceRestarts++
                "CRASH" -> crashes++
            }
        }
        return DiagnosticStats(
            eventCount = lines.size,
            fileSizeBytes = totalFileSizeBytes(),
            oldestTimestamp = oldest,
            newestTimestamp = newest,
            pollStalls = pollStalls,
            unlockRaces = unlockRaces,
            usageDrifts = usageDrifts,
            serviceRestarts = serviceRestarts,
            crashes = crashes
        )
    }

    private fun readRetainedLines(): List<String> {
        val cutoff = LocalDateTime.now().minusDays(RETENTION_DAYS)
        val out = ArrayList<String>(256)
        synchronized(fileLock) {
            for (file in listOf(prevFile, activeFile)) {
                if (!file.exists()) continue
                runCatching {
                    file.forEachLine(Charsets.UTF_8) { line ->
                        if (line.isBlank()) return@forEachLine
                        val tsPart = line.substringBefore('|', "")
                        val parsed = runCatching { LocalDateTime.parse(tsPart, TS_FORMAT) }.getOrNull()
                        if (parsed == null || !parsed.isBefore(cutoff)) {
                            out.add(line)
                        }
                    }
                }
            }
        }
        return out
    }

    private fun totalFileSizeBytes(): Long = synchronized(fileLock) {
        (if (activeFile.exists()) activeFile.length() else 0L) +
            (if (prevFile.exists()) prevFile.length() else 0L)
    }

    private fun appendLineLocked(line: String) {
        synchronized(fileLock) {
            runCatching {
                if (!diagDir.exists()) diagDir.mkdirs()
                if (activeFile.exists() && activeFile.length() >= MAX_FILE_BYTES) {
                    if (prevFile.exists()) prevFile.delete()
                    activeFile.renameTo(prevFile)
                }
                activeFile.appendText(line + "\n", Charsets.UTF_8)
            }
        }
    }

    private fun formatLine(wallMs: Long, elapsedMs: Long, tag: String, details: String): String =
        if (details.isEmpty()) {
            "${formatWall(wallMs)}|$elapsedMs|$tag|"
        } else {
            "${formatWall(wallMs)}|$elapsedMs|$tag|$details"
        }

    private fun formatWall(wallMs: Long): String =
        Instant.ofEpochMilli(wallMs)
            .atZone(ZoneId.systemDefault())
            .toLocalDateTime()
            .format(TS_FORMAT)

    companion object {
        private const val DIR_NAME = "diagnostics"
        private const val ACTIVE_FILE_NAME = "cadence_diag.log"
        private const val PREV_FILE_NAME = "cadence_diag.prev.log"
        private const val MAX_FILE_BYTES = 1_500_000L
        private const val RETENTION_DAYS = 7L
        private val TS_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSS")
        private val DRIFT_REGEX = Regex("""driftSec=(\d+)""")
    }
}
