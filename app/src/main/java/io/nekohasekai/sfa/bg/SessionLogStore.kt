package io.nekohasekai.sfa.bg

import android.util.Log
import io.nekohasekai.sfa.Application
import io.nekohasekai.libbox.LogEntry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.Future

/** Private, bounded copy of engine logs for diagnostics after the in-memory journal is gone. */
object SessionLogStore {
    private const val DIRECTORY_NAME = "session_logs"
    private const val FILE_NAME = "engine.log"
    private const val MAX_LINES = 3_000
    private const val MAX_BYTES_BEFORE_TRIM = 1_048_576L

    private val lock = Any()
    private val io = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "a2m-session-log").apply { isDaemon = true }
    }
    private val timestampFormat = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val secretPattern = Regex(
        "(?i)(password|passwd|token|secret|private[_-]?key|authorization)(\\s*[:=]\\s*)(\\\"[^\\\"]*\\\"|'[^']*'|[^\\s,;}]*)",
    )
    private val uriCredentialsPattern = Regex("(?i)(://)[^/@\\s]+@")

    fun append(entries: List<LogEntry>) {
        if (entries.isEmpty()) return
        io.execute {
            synchronized(lock) {
                runCatching {
                    val file = logFile()
                    file.parentFile?.mkdirs()
                    file.appendText(entries.joinToString(separator = "", postfix = "") { entry ->
                        val level = when (entry.level) {
                            LogEntry.LEVEL_DEBUG -> "DEBUG"
                            LogEntry.LEVEL_INFO -> "INFO"
                            LogEntry.LEVEL_WARN -> "WARN"
                            LogEntry.LEVEL_ERROR -> "ERROR"
                            else -> "DEFAULT"
                        }
                        val timestamp = if (entry.timestamp > 0) Date(entry.timestamp) else Date()
                        val detail = buildString {
                            append(redact(entry.message))
                            if (!entry.stackTrace.isNullOrBlank()) append("\n").append(redact(entry.stackTrace))
                        }
                        "${timestampFormat.format(timestamp)} $level [${entry.source}] $detail\n"
                    })
                    if (file.length() > MAX_BYTES_BEFORE_TRIM) trim(file)
                }.onFailure { Log.e("SessionLogStore", "Unable to persist engine log batch", it) }
            }
        }
    }

    fun clear() {
        io.execute {
            synchronized(lock) {
                runCatching { logFile().delete() }
                    .onFailure { Log.e("SessionLogStore", "Unable to clear persistent engine log", it) }
            }
        }
    }

    fun read(): String = io.submit<String> {
        synchronized(lock) { logFile().takeIf(File::isFile)?.readText().orEmpty() }
    }.get()

    internal fun redact(message: String): String = uriCredentialsPattern
        .replace(secretPattern.replace(message) { match -> "${match.groupValues[1]}${match.groupValues[2]}[REDACTED]" }) {
            "${it.groupValues[1]}[REDACTED]@"
        }

    private fun trim(file: File) {
        val lines = file.readLines()
        if (lines.size > MAX_LINES) file.writeText(lines.takeLast(MAX_LINES).joinToString("\n", postfix = "\n"))
    }

    private fun logFile(): File = File(File(Application.application.filesDir, DIRECTORY_NAME), FILE_NAME)
}
