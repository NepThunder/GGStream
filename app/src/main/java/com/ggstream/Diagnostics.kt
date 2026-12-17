package com.ggstream

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Always-on, background-only diagnostics. No UI, nothing visible.
 *
 * Catches what the system crash box will not give us: Java/Kotlin crashes
 * and ANRs (main thread blocked). Each incident writes a plain-text report
 * into the app's external files dir, which is readable without root:
 *
 *   /sdcard/Android/data/com.ggstream/files/diagnostics/
 *
 * Files:
 *   crash_YYYY-MM-DD_HH-mm-ss.txt   one per uncaught exception
 *   anr_YYYY-MM-DD_HH-mm-ss.txt     one per detected main-thread block
 *   latest.txt                      copy of the most recent incident
 *   events.log                      rolling log of stream/record events
 *
 * The ANR watchdog posts a tick to the main thread every second. If the
 * tick has not run for more than 5 s (Android's input-dispatch ANR
 * threshold), the main thread is blocked: the watchdog captures its stack
 * plus every other thread's stack and writes the report. One report per
 * block episode, not one per second, so a long freeze does not spam files.
 * Cost is one Handler post per second; stack capture only runs on an ANR.
 */
object Diagnostics {
    private const val TAG = "Diagnostics"
    private const val ANR_THRESHOLD_MS = 5000L
    private const val WATCHDOG_INTERVAL_MS = 1000L
    private const val MAX_EVENT_LOG_BYTES = 1024 * 1024L

    @Volatile var currentMode: String = "idle"
    @Volatile var currentDetail: String = ""

    // User toggle in Settings. When off, nothing is written:
    // no event log, no crash or ANR reports.
    @Volatile var enabled: Boolean = true
        private set

    fun setEnabled(context: Context, value: Boolean) {
        enabled = value
        SecurePrefs.prefs(context).edit()
            .putBoolean("diagnostics_enabled", value).apply()
        if (value) logEvent("diagnostics enabled")
    }

    private var appContext: Context? = null
    private var defaultHandler: Thread.UncaughtExceptionHandler? = null
    private val started = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var lastTickMs = System.currentTimeMillis()
    @Volatile private var anrReported = false

    fun init(context: Context) {
        if (!started.compareAndSet(false, true)) return
        appContext = context.applicationContext
        enabled = SecurePrefs.prefs(context)
            .getBoolean("diagnostics_enabled", true)
        defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            if (enabled) {
                try {
                    writeReport("crash", thread, throwable)
                } catch (_: Exception) {
                }
            }
            defaultHandler?.uncaughtException(thread, throwable)
        }
        Thread(::watchdogLoop, "diagnostics-watchdog").apply {
            isDaemon = true
            start()
        }
        pruneOldReports()
        logEvent("diagnostics started")
    }

    // Only the latest logs are ever shared, and the folder is not
    // reachable by users, so old incident reports are deleted.
    // latest.txt always holds the newest one.
    private fun pruneOldReports() {
        try {
            val dir = reportDir() ?: return
            val reports = dir.listFiles { f ->
                (f.name.startsWith("crash_") || f.name.startsWith("anr_")) &&
                    f.name.endsWith(".txt")
            } ?: return
            val newest = reports.maxByOrNull { it.lastModified() }
            for (f in reports) {
                if (f != newest) f.delete()
            }
        } catch (_: Exception) {
        }
    }

    fun logEvent(event: String) {
        if (!enabled) return
        try {
            val dir = reportDir() ?: return
            val log = File(dir, "events.log")
            if (log.exists() && log.length() > MAX_EVENT_LOG_BYTES) {
                // Rotate instead of deleting, so the previous
                // stretch of log survives for diagnosis.
                val old = File(dir, "events-old.log")
                old.delete()
                log.renameTo(old)
            }
            log.appendText("${timestamp()} [$currentMode] $event\n")
        } catch (_: Exception) {
        }
    }

    fun reportDir(): File? {
        val ctx = appContext ?: return null
        return try {
            val dir = File(ctx.getExternalFilesDir(null), "diagnostics")
            if (!dir.exists()) dir.mkdirs()
            if (dir.isDirectory) dir else null
        } catch (_: Exception) {
            null
        }
    }

    private fun watchdogLoop() {
        while (true) {
            try {
                Thread.sleep(WATCHDOG_INTERVAL_MS)
            } catch (_: InterruptedException) {
                return
            }
            val now = System.currentTimeMillis()
            mainHandler.post { lastTickMs = System.currentTimeMillis() }
            if (!enabled) {
                anrReported = false
                continue
            }
            if (now - lastTickMs > ANR_THRESHOLD_MS) {
                if (!anrReported) {
                    anrReported = true
                    try {
                        writeAnrReport(now - lastTickMs)
                    } catch (_: Exception) {
                    }
                }
            } else {
                anrReported = false
            }
        }
    }

    private fun writeAnrReport(blockedMs: Long) {
        val dir = reportDir() ?: return
        val name = "anr_${timestampForFile()}.txt"
        val sb = StringBuilder()
        header(sb, "anr")
        sb.append("blocked_ms: ").append(blockedMs).append('\n')
        sb.append("note: main thread did not run for over 5 s (Android ANR threshold).\n\n")
        appendThreads(sb)
        val text = sb.toString()
        File(dir, name).writeText(text)
        File(dir, "latest.txt").writeText(text)
        Log.w(TAG, "ANR report written: $name")
        pruneOldReports()
    }

    private fun writeReport(kind: String, thread: Thread, throwable: Throwable) {
        val dir = reportDir() ?: return
        val name = "${kind}_${timestampForFile()}.txt"
        val sb = StringBuilder()
        header(sb, kind)
        sb.append("thread: ").append(thread.name).append(" (id ").append(thread.id).append(")\n\n")
        sb.append("--- exception ---\n")
        sb.append(Log.getStackTraceString(throwable)).append('\n')
        appendThreads(sb)
        val text = sb.toString()
        File(dir, name).writeText(text)
        File(dir, "latest.txt").writeText(text)
        Log.w(TAG, "Crash report written: $name")
        pruneOldReports()
    }

    private fun header(sb: StringBuilder, kind: String) {
        val ctx = appContext
        sb.append("GGStream diagnostic report\n")
        sb.append("type: ").append(kind).append('\n')
        sb.append("time: ").append(timestamp()).append('\n')
        if (ctx != null) {
            try {
                val pm = ctx.packageManager
                val info = pm.getPackageInfo(ctx.packageName, 0)
                @Suppress("DEPRECATION")
                val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
                sb.append("app: ").append(ctx.packageName)
                    .append(" version ").append(info.versionName)
                    .append(" (").append(code).append(")\n")
            } catch (_: Exception) {
            }
        }
        sb.append("device: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(", Android ").append(Build.VERSION.RELEASE)
            .append(" (SDK ").append(Build.VERSION.SDK_INT).append(")")
            .append(", ").append(Build.SUPPORTED_ABIS.firstOrNull() ?: "?").append('\n')
        sb.append("mode: ").append(currentMode)
        if (currentDetail.isNotEmpty()) sb.append(" (").append(currentDetail).append(')')
        sb.append('\n')
        sb.append("uptime_ms: ").append(android.os.SystemClock.uptimeMillis()).append('\n')
        sb.append('\n')
    }

    private fun appendThreads(sb: StringBuilder) {
        sb.append("--- main thread stack ---\n")
        try {
            val main = Looper.getMainLooper().thread
            sb.append('"').append(main.name).append("\" state=").append(main.state).append('\n')
            for (el in main.stackTrace) sb.append("    at ").append(el).append('\n')
        } catch (_: Exception) {
            sb.append("(unavailable)\n")
        }
        sb.append("\n--- all threads ---\n")
        try {
            for ((t, stack) in Thread.getAllStackTraces()) {
                sb.append('"').append(t.name).append("\" state=").append(t.state).append('\n')
                for (el in stack) sb.append("    at ").append(el).append('\n')
                sb.append('\n')
            }
        } catch (_: Exception) {
            sb.append("(unavailable)\n")
        }
    }

    private fun timestamp(): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())

    private fun timestampForFile(): String =
        SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
}
