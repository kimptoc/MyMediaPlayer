package com.example.mymediaplayer.shared

import android.content.Context
import java.io.File

/**
 * Which set of files the app keeps its state in: the real one, or demo mode's (#564).
 *
 * Every settings file, database and queue file is named through [name], so in demo mode the app
 * opens files of its own and never the real ones. The choice is made once, as the process
 * starts, by [DemoModeProvider]; turning demo mode on or off only takes effect in a new process.
 * Any new file that holds the user's state must be named through [name] too.
 *
 * Release builds have their own version of this file, without demo mode.
 */
object StorageProfile {
    private const val DEMO_PREFIX = "demo_"

    @Volatile
    var isDemo: Boolean = false
        private set

    fun name(base: String): String = if (isDemo) demoName(base) else base

    /** The demo library when in demo mode, used in place of a device scan. */
    internal fun demoLibrary(context: Context): PersistedCache? =
        if (isDemo) DemoLibrary.load(context) else null

    internal fun demoName(base: String): String = DEMO_PREFIX + base

    /** Exists while demo mode is turned on. */
    internal fun marker(context: Context): File = File(context.noBackupFilesDir, "demo_mode_on")

    /** Called as the process starts, before anything opens a file. Public for the app's tests. */
    fun chooseAtProcessStart(context: Context) {
        isDemo = marker(context).exists()
    }
}
