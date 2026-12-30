package com.example.mymediaplayer.shared

import android.content.Context
import android.util.Log
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Keeps a small file of what Android Auto asked for and which lists were refreshed (#570). The
 * phone's own log only reaches back a few minutes, so it is gone by the end of a drive.
 *
 * Once the file reaches [maxBytes] it becomes the older of two files, so at most about twice
 * that is kept. Lines are written in order on a background thread.
 */
class BrowseLog(
    private val maxBytes: Long = MAX_BYTES,
    private val now: () -> LocalDateTime = LocalDateTime::now,
    private val directory: () -> File
) {
    private val executor = Executors.newSingleThreadExecutor { Thread(it, "BrowseLog").apply { isDaemon = true } }
    private val current by lazy { File(directory(), "android-auto-log.txt") }
    private val older by lazy { File(directory(), "android-auto-log.old.txt") }

    /** Writes [message] to the phone's log and to the file. */
    fun add(message: String) {
        Log.d("MyMusicService", message)
        val time = now()
        executor.execute {
            try {
                if (current.length() >= maxBytes) {
                    older.delete()
                    current.renameTo(older)
                }
                current.appendText("${TIME_FORMAT.format(time)} ${message.replace('\n', ' ')}\n")
            } catch (e: IOException) {
                Log.w("MyMusicService", "Could not write the Android Auto log", e)
            }
        }
    }

    /**
     * Copies everything kept, oldest first, to [target]. Returns false if there is nothing yet.
     * Waits for lines still being written, so don't call it on the main thread.
     */
    @Throws(IOException::class)
    fun exportTo(target: File): Boolean = executor.submit(Callable {
        val files = listOf(older, current).filter { it.length() > 0 }
        if (files.isEmpty()) return@Callable false
        target.parentFile?.mkdirs()
        target.outputStream().use { out -> files.forEach { file -> file.inputStream().use { it.copyTo(out) } } }
        true
    }).get()

    companion object {
        private const val MAX_BYTES = 512 * 1024L
        private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

        @Volatile
        private var instance: BrowseLog? = null

        /** The app's one log, in its folder on shared storage so that adb can copy it too. */
        fun get(context: Context): BrowseLog = instance ?: synchronized(this) {
            val app = context.applicationContext
            instance ?: BrowseLog { app.getExternalFilesDir(null) ?: app.filesDir }.also { instance = it }
        }
    }
}
