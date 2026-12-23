package com.example.mymediaplayer.shared

import android.content.BroadcastReceiver
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.util.Log
import kotlin.concurrent.thread

/**
 * Turns demo mode on or off for the next time the app starts (see the README). Guarded by a
 * permission that adb has and other apps don't.
 */
class DemoModeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!intent.hasExtra(EXTRA_ON)) return
        val on = intent.getBooleanExtra(EXTRA_ON, false)
        val pending = goAsync()
        thread(name = "DemoMode") {
            val outcome = runCatching { set(context, on) }
                .onFailure { Log.e("DemoMode", "Couldn't turn demo mode ${if (on) "on" else "off"}", it) }
                .fold({ "Demo mode is ${if (on) "on" else "off"} from the next start" }, { "Failed: $it" })
            pending.setResultData(outcome)
            pending.finish()
        }
    }

    companion object {
        const val EXTRA_ON: String = "on"

        /** Public for the app's tests. */
        fun set(context: Context, on: Boolean) {
            val marker = StorageProfile.marker(context)
            if (!on) {
                check(!marker.exists() || marker.delete()) { "couldn't delete $marker" }
                return
            }
            // While the app is running in demo mode its files are in use, so they are kept.
            if (!StorageProfile.isDemo) DemoLibrary.install(context)
            // Last, so a failed install leaves the app in its normal mode.
            check(marker.exists() || marker.createNewFile()) { "couldn't create $marker" }
        }
    }
}

/** Holds no data: Android creates providers before anything else, so this picks the files to use. */
class DemoModeProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        StorageProfile.chooseAtProcessStart(requireNotNull(context))
        return true
    }

    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?): Int = 0
}
