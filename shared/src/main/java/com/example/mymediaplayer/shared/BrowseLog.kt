package com.example.mymediaplayer.shared

import android.content.Context
import android.os.Build
import android.util.Log
import androidx.annotation.VisibleForTesting
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Keeps a small file of what Android Auto asked for, which lists were refreshed (#570), and what
 * started or stopped the music. The phone's own log only reaches back a few minutes, so it is
 * gone by the end of a drive.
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
    private val folder by lazy { directory() }
    // Demo mode keeps its own log, apart from the real one (#564).
    private val current by lazy { File(folder, StorageProfile.name("android-auto-log.txt")) }
    private val older by lazy { File(folder, StorageProfile.name("android-auto-log.old.txt")) }

    /** Writes [message] to the phone's log and to the file. */
    fun add(message: String) {
        Log.d("MyMusicService", message)
        val time = now()
        executor.execute {
            try {
                if (current.length() >= maxBytes) {
                    // Throws if it fails, so the file can't grow past its limit.
                    Files.move(current.toPath(), older.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                current.appendText("${TIME_FORMAT.format(time)} ${message.replace('\n', ' ')}\n")
            } catch (e: Exception) {
                // Whatever goes wrong here mustn't stop the music.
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
        val files = listOf(older, current).filter { it.isFile && it.length() > 0 }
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

        /**
         * The app's one log. It goes in the app's folder on shared storage, so that adb can copy
         * it too, except before Android 11, where other apps could read it there.
         */
        fun get(context: Context): BrowseLog = instance ?: synchronized(this) {
            val app = context.applicationContext
            instance ?: BrowseLog { logFolder(app) }.also { instance = it }
        }

        /** Lets each test have a log in its own folder. Public for the app's tests. */
        @VisibleForTesting
        fun resetForTesting() {
            instance = null
        }

        private fun logFolder(context: Context): File {
            val shared = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.getExternalFilesDir(null) else null
            return shared ?: context.filesDir
        }
    }
}
