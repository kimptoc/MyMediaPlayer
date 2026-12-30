package com.example.mymediaplayer.shared

import android.content.Context
import android.content.SharedPreferences

/**
 * How often each song has been played, and when it last was, by the song's URI.
 *
 * [MyMusicService] records every play, wherever it was started from, and the phone app only
 * reads them. The app used to do the counting, so songs played in the car while it was closed
 * weren't counted, and the service read an old copy (#585).
 */
data class PlayHistory(
    val counts: Map<String, Int> = emptyMap(),
    val lastPlayedAt: Map<String, Long> = emptyMap()
) {
    companion object {
        private const val KEY_COUNTS = "play_counts"
        private const val KEY_LAST_PLAYED_AT = "last_played_at"

        /** Reads every played song, which can take a while: keep it off the main thread. */
        fun read(context: Context): PlayHistory = read(prefs(context))

        /**
         * Records that a song started. A song picked up partway through, such as after a restart,
         * was counted when it first started, so only its time changes.
         */
        @Synchronized
        internal fun record(
            context: Context,
            uriString: String,
            startedPartway: Boolean,
            now: Long = System.currentTimeMillis()
        ) {
            val prefs = prefs(context)
            val saved = read(prefs)
            val count = (saved.counts[uriString] ?: 0) + if (startedPartway) 0 else 1
            prefs.edit()
                .putString(KEY_COUNTS, encode(saved.counts + (uriString to count)))
                .putString(KEY_LAST_PLAYED_AT, encode(saved.lastPlayedAt + (uriString to now)))
                .apply()
        }

        /**
         * Calls [onChange] on the main thread after the history may have changed, until
         * [removeListener]. Android only keeps a weak reference to the returned listener, so the
         * caller must hold on to it.
         */
        fun addListener(context: Context, onChange: () -> Unit): SharedPreferences.OnSharedPreferenceChangeListener {
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                // The key is null when all the settings were cleared.
                if (key == null || key == KEY_COUNTS || key == KEY_LAST_PLAYED_AT) onChange()
            }
            prefs(context).registerOnSharedPreferenceChangeListener(listener)
            return listener
        }

        fun removeListener(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
            prefs(context).unregisterOnSharedPreferenceChangeListener(listener)
        }

        /**
         * Moves the history out of the service's encrypted settings. That was a copy of the phone's,
         * so the two are not added up: each song keeps its higher count and its later time. Does
         * nothing once it has been moved.
         */
        @Synchronized
        internal fun moveFrom(oldPrefs: SharedPreferences, context: Context) {
            val prefs = prefs(context)
            // The same file when encryption isn't available.
            if (oldPrefs === prefs) return
            if (!oldPrefs.contains(KEY_COUNTS) && !oldPrefs.contains(KEY_LAST_PLAYED_AT)) return
            val old = read(oldPrefs)
            val current = read(prefs)
            val saved = prefs.edit()
                .putString(KEY_COUNTS, encode(highest(old.counts, current.counts)))
                .putString(KEY_LAST_PLAYED_AT, encode(highest(old.lastPlayedAt, current.lastPlayedAt)))
                .commit()
            // Only forget the old copy once the new one is on disk.
            if (saved) oldPrefs.edit().remove(KEY_COUNTS).remove(KEY_LAST_PLAYED_AT).apply()
        }

        private fun <T : Comparable<T>> highest(a: Map<String, T>, b: Map<String, T>): Map<String, T> =
            a + b.mapValues { (uri, value) -> a[uri]?.let { maxOf(it, value) } ?: value }

        private fun read(prefs: SharedPreferences) = PlayHistory(
            counts = decode(prefs.getString(KEY_COUNTS, null)) { text -> text.toIntOrNull()?.takeIf { it > 0 } },
            lastPlayedAt = decode(prefs.getString(KEY_LAST_PLAYED_AT, null)) { text ->
                text.toLongOrNull()?.takeIf { it > 0L }
            }
        )

        // One song per line: its URI, a tab and the number.
        private fun encode(values: Map<String, Number>): String =
            values.entries
                .filter { it.key.isNotBlank() && it.value.toLong() > 0L }
                .joinToString("\n") { "${it.key}\t${it.value}" }

        private fun <T> decode(raw: String?, parse: (String) -> T?): Map<String, T> {
            if (raw.isNullOrBlank()) return emptyMap()
            val out = mutableMapOf<String, T>()
            raw.lineSequence().forEach { line ->
                val split = line.split('\t', limit = 2)
                if (split.size != 2) return@forEach
                val uri = split[0].trim()
                val value = parse(split[1].trim()) ?: return@forEach
                if (uri.isNotEmpty()) out[uri] = value
            }
            return out
        }

        /** The phone app's settings file. */
        private fun prefs(context: Context): SharedPreferences =
            context.getSharedPreferences(StorageProfile.name("mymediaplayer_prefs"), Context.MODE_PRIVATE)
    }
}
