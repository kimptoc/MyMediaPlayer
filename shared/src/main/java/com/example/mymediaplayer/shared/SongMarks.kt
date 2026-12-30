package com.example.mymediaplayer.shared

import android.content.Context
import android.content.SharedPreferences

/** A mark the user can put on a song, from the phone app or from Android Auto. */
enum class SongMark(internal val key: String) {
    FAVORITE("favorite_uris"),
    FLAG("flagged_uris")
}

/**
 * The songs marked as favorites or flagged. The phone app and [MyMusicService] both read and
 * change them here, always starting from what's saved: each used to keep its own copy, so a
 * song flagged in the car didn't show on the phone, and a phone favorite could be missing from
 * the car (#541).
 */
object SongMarks {
    fun read(context: Context, mark: SongMark): Set<String> = read(prefs(context), mark)

    /** Marks the song, or unmarks it if it's marked. Returns the new set. */
    fun toggle(context: Context, mark: SongMark, uriString: String): Set<String> {
        val saved = read(context, mark)
        val updated = if (uriString in saved) saved - uriString else saved + uriString
        prefs(context).edit().putStringSet(mark.key, updated).apply()
        return updated
    }

    /**
     * Calls [onChange] after either set may have changed, until [removeListener]. Android only
     * keeps a weak reference to the returned listener, so the caller must hold on to it.
     */
    fun addListener(context: Context, onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            // The key is null when all the settings were cleared.
            if (key == null || SongMark.entries.any { it.key == key }) onChange()
        }
        prefs(context).registerOnSharedPreferenceChangeListener(listener)
        return listener
    }

    fun removeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        prefs(context).unregisterOnSharedPreferenceChangeListener(listener)
    }

    /**
     * Moves marks out of the service's encrypted settings, where it used to keep its own copy.
     * Songs marked in either place stay marked. Does nothing once they've been moved.
     */
    internal fun moveFrom(oldPrefs: SharedPreferences, context: Context) {
        val prefs = prefs(context)
        // The same file when encryption isn't available.
        if (oldPrefs === prefs) return
        val old = SongMark.entries.filter { oldPrefs.contains(it.key) }
        if (old.isEmpty()) return
        val editor = prefs.edit()
        old.forEach { editor.putStringSet(it.key, read(prefs, it) + read(oldPrefs, it)) }
        // Only forget the old copy once the new one is on disk.
        if (!editor.commit()) return
        oldPrefs.edit().apply { old.forEach { remove(it.key) } }.apply()
    }

    private fun read(prefs: SharedPreferences, mark: SongMark): Set<String> =
        prefs.getStringSet(mark.key, null)?.toSet().orEmpty()

    /** The phone app's settings file. */
    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(StorageProfile.name("mymediaplayer_prefs"), Context.MODE_PRIVATE)
}
