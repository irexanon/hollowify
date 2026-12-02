package rex.insta.enhancer

import android.util.Log
import com.google.gson.GsonBuilder
import rex.insta.enhancer.common.BuildConfig
import rex.insta.enhancer.common.data.FileType
import rex.insta.enhancer.common.logger.AbstractLogger
import rex.insta.enhancer.common.logger.LogChannel
import rex.insta.enhancer.common.logger.LogLevel
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.time.Duration.Companion.hours

class LogLine(
    val logLevel: LogLevel,
    val dateTime: String,
    val tag: String,
    val message: String
) {
    companion object {
        fun fromString(line: String) = runCatching {
            val parts = line.trimEnd().split("/", limit = 4)
            if (parts.size != 4) return@runCatching null
            LogLine(
                LogLevel.fromLetter(parts[0]) ?: return@runCatching null,
                parts[1],
                parts[2],
                parts[3]
            )
        }.getOrNull()
    }

    override fun toString(): String = "${logLevel.letter}/$dateTime/$tag/$message"
}

class LogReader(logFile: File) {
    private val randomAccessFile = RandomAccessFile(logFile, "r")
    private val startLineIndexes = mutableListOf<Long>()
    var lineCount = queryLineCount()

    private fun readLogLine(): LogLine? {
        val lines = StringBuilder()
        val lastPointer = randomAccessFile.filePointer
        var lastChar = -1
        var bufferLength = 0
        while (true) {
            val char = randomAccessFile.read()
            if (char == -1) {
                randomAccessFile.seek(lastPointer)
                return null
            }
            if ((char == '|'.code && lastChar == '\n'.code) || bufferLength > 4096) {
                break
            }
            lines.append(char.toChar())
            bufferLength++
            lastChar = char
        }
        return LogLine.fromString(lines.trimEnd().toString())
            ?: LogLine(LogLevel.ERROR, "1970-01-01 00:00:00", "LogReader", "Failed to parse log line: $lines")
    }

    fun incrementLineCount() {
        synchronized(randomAccessFile) {
            randomAccessFile.seek(randomAccessFile.length())
            startLineIndexes.add(randomAccessFile.filePointer + 1)
            lineCount++
        }
    }

    private fun queryLineCount(): Int {
        val buffer = ByteArray(256 * 1024)
        synchronized(randomAccessFile) {
            randomAccessFile.seek(0)
            var count = 0
            var read: Int
            var lastPointer = 0L
            var line: StringBuilder? = null

            while (randomAccessFile.read(buffer).also { read = it } != -1) {
                for (i in 0 until read) {
                    val char = buffer[i].toInt().toChar()
                    if (line == null) {
                        line = StringBuilder()
                        lastPointer = randomAccessFile.filePointer - read + i
                    }
                    line.append(char)
                    if (char == '\n') {
                        if (line.startsWith('|')) {
                            count++
                            startLineIndexes.add(lastPointer + 1)
                        }
                        line = null
                    }
                }
            }
            return count
        }
    }

    fun getLogLine(index: Int): LogLine? {
        if (index < 0 || index >= lineCount) return null
        synchronized(randomAccessFile) {
            randomAccessFile.seek(startLineIndexes.getOrNull(index) ?: return null)
            return readLogLine()
        }
    }

    fun close() {
        runCatching { randomAccessFile.close() }
    }
}

class LogManager(
    private val remoteSideContext: RemoteSideContext
) : AbstractLogger(LogChannel.MANAGER) {
    companion object {
        private val LOG_LIFETIME = 24.hours
        private const val INSTA_LOG_OFFSET_PREF = "instagram_xposed_log_offset"
    }

    private val printLogLock = Any()
    var lineAddListener: (LogLine) -> Unit = {}

    private val logFolder = File(remoteSideContext.androidContext.cacheDir, "logs")
    private var logFile: File? = null

    private val filePathRegex by lazy {
        Regex("([a-zA-Z0-9_\\-./]+)\\.(${FileType.entries.joinToString("|") { it.fileExtension.toString() }})")
    }

    fun init() {
        if (!logFolder.exists()) logFolder.mkdirs()
        logFile = remoteSideContext.sharedPreferences.getString("log_file", null)
            ?.let { File(it) }
            ?.takeIf { it.exists() }
            ?: run {
                newLogFile()
                logFile
            }
        if (System.currentTimeMillis() - remoteSideContext.sharedPreferences.getLong("last_created", 0L) > LOG_LIFETIME.inWholeMilliseconds) {
            newLogFile()
        }
        syncExternalInstagramLogs()
    }

    fun internalLog(tag: String, logLevel: LogLevel, message: Any?) {
        synchronized(printLogLock) {
            runCatching {
                val clean = message.toString().replace('\n', ' ').replace('\r', ' ')
                val line = LogLine(
                    logLevel = logLevel,
                    dateTime = getCurrentDateTime(),
                    tag = tag,
                    message = clean
                )
                logFile?.appendText("|$line\n", Charsets.UTF_8)
                lineAddListener(line)
                Log.println(logLevel.priority, tag, clean)
            }.onFailure {
                Log.println(Log.ERROR, tag, "Failed to log message: $message")
            }
        }
    }

    private fun getCurrentDateTime(pathSafe: Boolean = false): String {
        val pattern = if (pathSafe) "yyyy-MM-dd_HH-mm-ss" else "yyyy-MM-dd HH:mm:ss"
        return DateTimeFormatter.ofPattern(pattern).format(LocalDateTime.now())
    }

    private fun newLogFile() {
        val now = System.currentTimeMillis()
        logFile = File(logFolder, "instaenhancer_${getCurrentDateTime(pathSafe = true)}.log").also {
            it.createNewFile()
            remoteSideContext.sharedPreferences.edit()
                .putString("log_file", it.absolutePath)
                .putLong("last_created", now)
                .apply()
        }
    }

    fun clearLogs() {
        synchronized(printLogLock) {
            logFolder.listFiles()?.forEach { it.delete() }
            runCatching {
                File("/storage/emulated/0/Android/media/${BuildConfig.APPLICATION_ID}/logs/instagram_xposed.log").delete()
            }
            remoteSideContext.sharedPreferences.edit()
                .remove(INSTA_LOG_OFFSET_PREF)
                .apply()
            newLogFile()
        }
    }

    fun syncExternalInstagramLogs() {
        val externalFile = File("/storage/emulated/0/Android/media/${BuildConfig.APPLICATION_ID}/logs/instagram_xposed.log")
        if (!externalFile.exists() || !externalFile.canRead()) return
        synchronized(printLogLock) {
            runCatching {
                val prefs = remoteSideContext.sharedPreferences
                var offset = prefs.getLong(INSTA_LOG_OFFSET_PREF, 0L)
                val length = externalFile.length()
                if (length < offset) offset = 0L
                if (length == offset) return@runCatching
                RandomAccessFile(externalFile, "r").use { raf ->
                    raf.seek(offset)
                    val remaining = ByteArray((length - offset).coerceAtMost(512 * 1024).toInt())
                    val read = raf.read(remaining)
                    if (read > 0) {
                        val chunk = String(remaining, 0, read, Charsets.UTF_8)
                        logFile?.appendText(chunk, Charsets.UTF_8)
                        prefs.edit().putLong(INSTA_LOG_OFFSET_PREF, offset + read).apply()
                    }
                }
            }
        }
    }

    fun newReader(onLineAdded: (LogLine) -> Unit = {}): LogReader {
        syncExternalInstagramLogs()
        val file = logFile?.takeIf { it.exists() } ?: run {
            newLogFile()
            logFile!!
        }
        val reader = LogReader(file)
        lineAddListener = { line ->
            reader.incrementLineCount()
            onLineAdded(line)
        }
        return reader
    }

    fun readRecentLines(limit: Int = 500): List<LogLine> {
        syncExternalInstagramLogs()
        val file = logFile?.takeIf { it.exists() } ?: return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .asSequence()
                .filter { it.startsWith("|") }
                .mapNotNull { LogLine.fromString(it.removePrefix("|")) }
                .toList()
                .takeLast(limit)
        }.getOrDefault(emptyList())
    }

    fun exportLogsToZip(outputStream: OutputStream) {
        syncExternalInstagramLogs()
        ZipOutputStream(outputStream).use { zip ->
            fun putEntry(name: String, bytes: ByteArray) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            val gson = GsonBuilder().setPrettyPrinting().create()
            putEntry("device_info.json", gson.toJson(remoteSideContext.buildDeviceSummaryMap()).toByteArray())
            putEntry("config.json", remoteSideContext.config.exportToString(exportSensitiveData = false).toByteArray())
            logFolder.listFiles()?.filter { it.isFile }?.forEach { file ->
                putEntry(file.name, file.readBytes())
            }
        }
    }

    override fun debug(message: Any?, tag: String) = internalLog(tag, LogLevel.DEBUG, message)
    override fun error(message: Any?, tag: String) = internalLog(tag, LogLevel.ERROR, message)
    override fun error(message: Any?, throwable: Throwable, tag: String) {
        internalLog(tag, LogLevel.ERROR, "$message: ${throwable.stackTraceToString()}")
    }
    override fun info(message: Any?, tag: String) = internalLog(tag, LogLevel.INFO, message)
    override fun verbose(message: Any?, tag: String) = internalLog(tag, LogLevel.VERBOSE, message)
    override fun warn(message: Any?, tag: String) = internalLog(tag, LogLevel.WARN, message)
    override fun assert(message: Any?, tag: String) = internalLog(tag, LogLevel.ASSERT, message)
}
