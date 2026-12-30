package com.example.mymediaplayer.shared

import android.content.Context
import android.util.Log
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** How far rating the library has got, for the settings screen. */
sealed interface MoodRatingStatus {
    data object Idle : MoodRatingStatus
    data class Rating(val rated: Int, val total: Int) : MoodRatingStatus
    data object Done : MoodRatingStatus
    /** Gemini left some songs out of its answers. */
    data class Partial(val rated: Int, val total: Int) : MoodRatingStatus
    data object NoKey : MoodRatingStatus
    data object KeyRefused : MoodRatingStatus
    data object Busy : MoodRatingStatus
    data object Offline : MoodRatingStatus
    data object Failed : MoodRatingStatus
}

/**
 * Every song's [MoodScore]. The phone app and [MyMusicService] run in one process and share this,
 * so both build the same mood playlists (#578).
 *
 * Songs are only sent to Gemini while the user has turned that on, and each is sent once: its
 * score is saved for good.
 */
object MoodRatings {
    private const val TAG = "MoodRatings"
    private const val KEY_ENABLED = "mood_ai_rating_enabled"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val loadLock = Mutex()
    private var database: MoodDatabase? = null
    private var job: Job? = null
    // The newest library to arrive while a run was going.
    private var waiting: List<MediaFileInfo>? = null

    private val _scores = MutableStateFlow<Map<String, MoodScore>>(emptyMap())
    val scores: StateFlow<Map<String, MoodScore>> = _scores

    private val _status = MutableStateFlow<MoodRatingStatus>(MoodRatingStatus.Idle)
    val status: StateFlow<MoodRatingStatus> = _status

    private val _settled = MutableSharedFlow<Unit>(
        extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** Sent once saved scores are loaded or a rating run ends, not after every batch. */
    val settled: SharedFlow<Unit> = _settled

    @VisibleForTesting
    internal var rater: MoodRater = MoodRater()

    @VisibleForTesting
    internal var apiKeyOf: (Context) -> String? = { context ->
        ApiKeyStore.getPrefs(context)?.getString(ApiKeyStore.KEY_GEMINI, null)?.takeIf { it.isNotBlank() }
    }

    /** Whether the user has agreed to send song names to Gemini. Off until they do. */
    fun isEnabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, false)

    /** Turning it off stops a run at once. Scores already saved are kept. */
    fun setEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply()
        if (!enabled) stop()
    }

    /** Reads the saved scores, if that hasn't been done. */
    fun load(context: Context) {
        val app = context.applicationContext
        // Most installs never rate a song, so don't make a database just to find it empty.
        if (!MoodDatabase.exists(app)) return
        scope.launch { runCatching { ensureLoaded(app) }.onFailure { Log.w(TAG, "Could not load scores", it) } }
    }

    /**
     * Rates the songs in [files] that have no score, if the user has turned that on. While a
     * run is going they wait for it to end.
     */
    @Synchronized
    fun rateLibrary(context: Context, files: List<MediaFileInfo>) {
        // Demo mode makes no network calls, and its songs are made up.
        if (StorageProfile.isDemo || files.isEmpty() || !isEnabled(context)) return
        if (job?.isActive == true) {
            waiting = files
            return
        }
        val app = context.applicationContext
        job = scope.launch {
            var next: List<MediaFileInfo>? = files
            while (next != null) {
                val ended = try {
                    rate(app, next)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Mood rating stopped", e)
                    MoodRatingStatus.Failed
                }
                ensureActive()
                _status.value = ended
                _settled.emit(Unit)
                next = nextLibrary(coroutineContext.job, ended)
            }
        }
    }

    /**
     * Rates the rest of [files] if the last run stopped before the end for a reason that may have
     * passed. Call when the user comes back to the app: Android can cut it off while the phone is
     * locked.
     */
    fun carryOn(context: Context, files: List<MediaFileInfo>) {
        when (_status.value) {
            MoodRatingStatus.Offline, MoodRatingStatus.Busy, MoodRatingStatus.Failed -> rateLibrary(context, files)
            else -> Unit
        }
    }

    /** The library that came in during the run that just [ended], or null to finish [run]. */
    @Synchronized
    private fun nextLibrary(run: Job, ended: MoodRatingStatus): List<MediaFileInfo>? {
        if (job !== run) return null
        val next = waiting
        waiting = null
        // With no connection or quota, going straight on would only fail again. After a missing or
        // refused key it's worth one more try, as the user may have just saved a new one.
        val hopeless = ended == MoodRatingStatus.Offline || ended == MoodRatingStatus.Busy ||
            ended == MoodRatingStatus.Failed
        if (next != null && !hopeless) return next
        job = null
        return null
    }

    @Synchronized
    private fun stop() {
        job?.cancel()
        job = null
        waiting = null
        _status.value = MoodRatingStatus.Idle
    }

    private suspend fun rate(context: Context, files: List<MediaFileInfo>): MoodRatingStatus {
        val dao = ensureLoaded(context)
        val songs = moodCandidatesOf(files)
        val unrated = songs.filter { it.key !in _scores.value }
        if (unrated.isEmpty()) return MoodRatingStatus.Done
        val apiKey = apiKeyOf(context) ?: return MoodRatingStatus.NoKey

        var rated = songs.size - unrated.size
        _status.value = MoodRatingStatus.Rating(rated, songs.size)
        val outcome = rater.rate(unrated, apiKey) { batch ->
            dao.save(batch.map { (key, score) -> MoodScoreEntity(key, score.energy, score.positivity) })
            _scores.update { it + batch }
            rated += batch.size
            _status.value = MoodRatingStatus.Rating(rated, songs.size)
        }
        Log.i(TAG, "Mood rating ended: $outcome, $rated of ${songs.size} songs rated")
        return when (outcome) {
            MoodRater.Outcome.FINISHED ->
                if (rated < songs.size) MoodRatingStatus.Partial(rated, songs.size) else MoodRatingStatus.Done
            MoodRater.Outcome.KEY_REFUSED -> MoodRatingStatus.KeyRefused
            MoodRater.Outcome.BUSY -> MoodRatingStatus.Busy
            MoodRater.Outcome.OFFLINE -> MoodRatingStatus.Offline
        }
    }

    private suspend fun ensureLoaded(context: Context): MoodScoreDao = loadLock.withLock {
        database?.let { return it.scoreDao() }
        val opened = MoodDatabase.open(context)
        val saved = opened.scoreDao().getAll().associate { it.songKey to MoodScore(it.energy, it.positivity) }
        database = opened
        if (saved.isNotEmpty()) {
            _scores.value = saved
            _settled.emit(Unit)
        }
        opened.scoreDao()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(StorageProfile.name("mymediaplayer_prefs"), Context.MODE_PRIVATE)

    @VisibleForTesting
    suspend fun joinForTesting() {
        job?.join()
    }

    /** Forgets everything in memory, as a new process would, and shows [scores] if given. */
    @VisibleForTesting
    fun resetForTesting(scores: Map<String, MoodScore> = emptyMap()) {
        stop()
        database?.close()
        database = null
        _scores.value = scores
    }
}
