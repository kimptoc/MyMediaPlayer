package com.example.mymediaplayer.shared

import com.example.mymediaplayer.shared.UriListTransfer.ACTION_PLAY_SEARCH_LIST
import com.example.mymediaplayer.shared.UriListTransfer.ACTION_PLAY_UI_LIST
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_SEARCH_URIS
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_SEARCH_SHUFFLE
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_URIS
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_SHUFFLE
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_TITLE
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.util.LruCache
import android.app.SearchManager
import android.widget.Toast
import androidx.annotation.VisibleForTesting
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.media.session.MediaButtonReceiver
import androidx.media.MediaBrowserServiceCompat
import android.graphics.BitmapFactory
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media.utils.MediaConstants
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.flac.PictureFrame
import androidx.media3.extractor.metadata.id3.ApicFrame
import androidx.media3.exoplayer.MetadataRetriever
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.guava.await
import timber.log.Timber
import java.io.File
import java.io.InputStream
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class MyMusicService : MediaBrowserServiceCompat() {

    companion object {
        // Top-level browse IDs and category prefixes are `internal` so test code can
        // reference them; leaf sub-prefixes (letters, smart-playlist categories,
        // short-id forms) stay `private` as implementation details.
        internal const val ROOT_ID = "root"
        // Answer to Android's "what were you last playing" root (BrowserRoot.EXTRA_RECENT), and
        // the prefix of its one item, which resumes rather than starting the song afresh (#541).
        internal const val RECENT_ROOT_ID = "recent_root"
        internal const val RECENT_ITEM_PREFIX = "recent:"
        internal const val HOME_ID = "home"
        internal const val SONGS_ID = "songs"
        internal const val SONGS_ALL_ID = "songs_all"
        internal const val PLAYLISTS_ID = "playlists"
        internal const val ALBUMS_ID = "albums"
        internal const val GENRES_ID = "genres"
        internal const val ARTISTS_ID = "artists"
        internal const val DECADES_ID = "decades"
        internal const val SEARCH_ID = "search"
        private const val SEARCH_QUERY_PREFIX = "search_query:"
        internal const val PLAYLIST_PREFIX = "playlist:"
        const val SMART_PLAYLIST_PREFIX = "smart_playlist:"
        private const val PLAYLIST_SHORT_PREFIX = "pl:"
        internal const val ALBUM_PREFIX = "album:"
        internal const val GENRE_PREFIX = "genre:"
        private const val GENRE_SONG_LETTER_PREFIX = "genre_song_letter:"
        internal const val ARTIST_PREFIX = "artist:"
        private const val DECADE_PREFIX = "decade:"
        private const val DECADE_SONG_LETTER_PREFIX = "decade_song_letter:"
        private const val ARTIST_LETTER_PREFIX = "artist_letter:"
        private const val ALBUM_LETTER_PREFIX = "album_letter:"
        private const val GENRE_LETTER_PREFIX = "genre_letter:"
        private const val SONG_LETTER_PREFIX = "song_letter:"
        private const val SONG_BUCKET_THRESHOLD = 500
        private const val ALBUM_BUCKET_THRESHOLD = 500
        private val SEARCH_INTENT_SANITIZE_REGEX = Regex("[<>]")
        private const val ACTION_PLAY_ALL_PREFIX = "action:play_all:"
        private const val ACTION_SHUFFLE_PREFIX = "action:shuffle:"
        private val PREFS_NAME get() = StorageProfile.name("mymediaplayer_prefs")
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_SCAN_LIMIT = "scan_limit"
        private const val KEY_SCAN_WHOLE_DRIVE = "scan_whole_drive"
        private const val KEY_RESUME_MEDIA_URI = "resume_media_uri"
        // Legacy: the queue's URIs now live in QUEUE_FILE_NAME; read once to migrate.
        private const val KEY_RESUME_QUEUE_URIS = "resume_queue_uris"
        internal val QUEUE_FILE_NAME get() = StorageProfile.name("playback_queue.txt")
        private const val KEY_RESUME_QUEUE_INDEX = "resume_queue_index"
        private const val KEY_RESUME_QUEUE_TITLE = "resume_queue_title"
        private const val KEY_RESUME_POSITION_MS = "resume_position_ms"
        private const val KEY_RESUME_REPEAT_MODE = "resume_repeat_mode"
        private const val KEY_RESUME_QUEUE_SHUFFLED = "resume_queue_shuffled"
        private const val KEY_RESUME_QUEUE_FINISHED = "resume_queue_finished"
        private const val KEY_RESUME_PAUSED_IN_OUTRO = "resume_paused_in_outro"
        private const val KEY_TRACK_VOICE_INTRO_ENABLED = "track_voice_intro_enabled"
        /** How long before a track ends its outro and the next intro are generated. */
        @VisibleForTesting
        internal const val PRE_GENERATE_BEFORE_END_MS = 30_000L

        // Where a song's tags are read before it plays. Tests swap in Dispatchers.Unconfined so
        // a song starts as soon as the main looper is idled.
        @VisibleForTesting
        internal var metadataDispatcher: CoroutineDispatcher = Dispatchers.IO

        // Whether a song's file has gone (#535). MediaPlayer swallows the FileNotFoundException
        // for a removed MediaStore item and throws a bare "setDataSource failed" IOException, so
        // a read error is followed by asking the provider. A MediaStore song counts as gone only
        // when its row no longer exists (a failed query means not gone), so a provider hiccup
        // isn't mistaken for a deleted file. Runs on the main thread, as setDataSource's own
        // provider call already does, and only after a read error. Tests swap this out.
        @VisibleForTesting
        internal var isFileMissing: (Context, Uri) -> Boolean = { context, uri ->
            if (uri.authority == MediaStore.AUTHORITY) {
                PlaylistService().findMissingMediaStoreUris(context, listOf(uri.toString())).isNotEmpty()
            } else {
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")?.close()
                    false
                } catch (_: java.io.FileNotFoundException) {
                    true
                } catch (_: Exception) {
                    false
                }
            }
        }
        private const val KEY_TRACK_VOICE_OUTRO_ENABLED = "track_voice_outro_enabled"
        private const val KEY_DEBUG_CLOUD_ANNOUNCEMENTS = "debug_cloud_announcements"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val MAX_SEARCH_HISTORY = 10
        // The auto playlists' IDs, for the phone app too: it adds its own prefix to them.
        const val SMART_PLAYLIST_FAVORITES = "favorites"
        const val SMART_PLAYLIST_RECENTLY_ADDED = "recently_added"
        const val SMART_PLAYLIST_MOST_PLAYED = "most_played"
        const val SMART_PLAYLIST_NOT_HEARD_RECENTLY = "not_heard_recently"
        const val SMART_PLAYLIST_FLAGGED = "flagged"
        const val SMART_PLAYLIST_CHRISTMAS = "christmas"
        private const val KEY_CHRISTMAS_VISIBILITY = "christmas_visibility"
        const val SMART_PLAYLIST_WORSHIP = "worship"
        private const val KEY_WORSHIP_VISIBILITY = "worship_visibility"
        // The smart playlists that leave out hidden songs: all but Christmas and Worship, which
        // each hold every song of their kind.
        private val SMART_PLAYLISTS_LEAVING_OUT_HIDDEN = listOf(
            SMART_PLAYLIST_FAVORITES,
            SMART_PLAYLIST_FLAGGED,
            SMART_PLAYLIST_RECENTLY_ADDED,
            SMART_PLAYLIST_MOST_PLAYED,
            SMART_PLAYLIST_NOT_HEARD_RECENTLY
        )
        private const val CUSTOM_ACTION_FLAG = "FLAG_TRACK"
        private const val CUSTOM_ACTION_FAVORITE = "FAVORITE_TRACK"

        private val FOLDER_ART_CANDIDATES = listOf(
            "cover.jpg", "folder.jpg", "front.jpg",
            "Cover.jpg", "Folder.jpg", "Front.jpg",
            "cover.png", "folder.png", "front.png"
        )

        private const val ACTION_SET_MEDIA_FILES = "SET_MEDIA_FILES"
        private const val ACTION_REFRESH_LIBRARY = "REFRESH_LIBRARY"
        internal const val ACTION_KEEP_ALIVE = "KEEP_ALIVE"
        private const val ACTION_SET_PLAYLISTS = "SET_PLAYLISTS"
        private const val ACTION_SET_TRACK_VOICE_INTRO = "SET_TRACK_VOICE_INTRO"
        private const val ACTION_SET_TRACK_VOICE_OUTRO = "SET_TRACK_VOICE_OUTRO"
        private const val ACTION_SET_DEBUG_CLOUD = "SET_DEBUG_CLOUD"
        private const val ACTION_SET_CHRISTMAS_VISIBILITY = "SET_CHRISTMAS_VISIBILITY"
        private const val EXTRA_CHRISTMAS_VISIBILITY = "christmas_visibility"
        private const val ACTION_SET_WORSHIP_VISIBILITY = "SET_WORSHIP_VISIBILITY"
        private const val EXTRA_WORSHIP_VISIBILITY = "worship_visibility"
        const val ACTION_BT_AUTOPLAY = "BT_AUTOPLAY"
        /** Set while another app is the one last listened to, so Bluetooth auto-play holds back. */
        const val KEY_OTHER_APP_TOOK_OVER = "other_app_took_over"

        private var prefsInstance: android.content.SharedPreferences? = null

        @VisibleForTesting
        @Synchronized
        internal fun clearPrefsCacheForTesting() {
            prefsInstance = null
        }

        @Synchronized
        fun getPrefs(context: Context): android.content.SharedPreferences {
            val existingPrefs = prefsInstance
            if (existingPrefs != null) { return existingPrefs }
            val encryptedPrefs = EncryptedPrefsManager.createOrGet(context, "${PREFS_NAME}_encrypted")
            val standardPrefsFile = File(context.applicationInfo.dataDir, "shared_prefs/${PREFS_NAME}.xml")
            val standardPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

            if (encryptedPrefs != null) {
                if (standardPrefsFile.exists() && !encryptedPrefs.getBoolean("migration_completed", false)) {
                    val allPrefs = standardPrefs.all
                    if (allPrefs.isNotEmpty()) {
                        val editor = encryptedPrefs.edit()
                        for ((key, value) in allPrefs) {
                            when (value) {
                                is String -> editor.putString(key, value)
                                is Int -> editor.putInt(key, value)
                                is Boolean -> editor.putBoolean(key, value)
                                is Long -> editor.putLong(key, value)
                                is Float -> editor.putFloat(key, value)
                                is Set<*> -> {
                                    // Joined, not replaced: songs may have been marked in the car
                                    // before this copy ran (#541).
                                    @Suppress("UNCHECKED_CAST")
                                    editor.putStringSet(
                                        key,
                                        encryptedPrefs.getStringSet(key, null).orEmpty() + (value as Set<String>)
                                    )
                                }
                            }
                        }
                        try {
                            @Suppress("ApplySharedPref")
                            editor.putBoolean("migration_completed", true).commit()
                            @Suppress("ApplySharedPref")
                            standardPrefs.edit().clear().commit()
                            standardPrefsFile.delete()
                        } catch (e: Exception) {
                            Log.e("MyMusicService", "Failed to commit prefs migration for $PREFS_NAME — will retry on next launch", e)
                        }
                    } else {
                        try {
                            @Suppress("ApplySharedPref")
                            encryptedPrefs.edit().putBoolean("migration_completed", true).commit()
                            standardPrefsFile.delete()
                        } catch (e: Exception) {
                            Log.e("MyMusicService", "Failed to commit empty prefs migration for $PREFS_NAME — will retry on next launch", e)
                        }
                    }
                }
                prefsInstance = encryptedPrefs
                return encryptedPrefs
            }

            // Keystore unavailable — fall back to standard (unencrypted) preferences.
            // If a migration was previously completed, the standard prefs will be empty;
            // the user will just need to reconfigure settings.
            prefsInstance = standardPrefs
            return standardPrefs
        }
        private const val ACTION_MEDIA_PLAY_FROM_SEARCH = "android.media.action.MEDIA_PLAY_FROM_SEARCH"

        private const val EXTRA_URIS = "uris"
        private const val EXTRA_NAMES = "names"
        private const val EXTRA_SIZES = "sizes"
        private const val EXTRA_TITLES = "titles"
        private const val EXTRA_ARTISTS = "artists"
        private const val EXTRA_ALBUMS = "albums"
        private const val EXTRA_GENRES = "genres"
        private const val EXTRA_DURATIONS = "durations"
        private const val EXTRA_YEARS = "years"
        private const val EXTRA_ADDED_AT = "added_at"
        private const val EXTRA_IS_PODCAST = "is_podcast"
        private const val EXTRA_IS_RECORDING = "is_recording"
        private const val EXTRA_PLAYLIST_URIS = "playlist_uris"
        private const val EXTRA_PLAYLIST_NAMES = "playlist_names"
        private const val EXTRA_TRACK_VOICE_INTRO_ENABLED = "track_voice_intro_enabled"
        private const val EXTRA_TRACK_VOICE_OUTRO_ENABLED = "track_voice_outro_enabled"
        private const val EXTRA_DEBUG_CLOUD_ENABLED = "debug_cloud_enabled"

        private const val MAX_CONSECUTIVE_PLAYBACK_ERRORS = 3
        // A refused audio-focus request (e.g. during a call) is retried for ~30s before
        // the track is left paused for the user to resume.
        private const val MAX_AUDIO_FOCUS_RETRIES = 10
        private const val AUDIO_FOCUS_RETRY_DELAY_MS = 3_000L
        // How long to look for another app's music after losing the audio, as a stream can take
        // a while to start.
        private const val MAX_TAKEOVER_CHECKS = 15
        private const val TAKEOVER_CHECK_DELAY_MS = 1_000L
        // Upper bound on an intro/outro (cloud audio wait + speech) so a TTS engine that
        // never reports completion can't stall playback.
        private const val ANNOUNCEMENT_TIMEOUT_MS = 20_000L
        // Safety net for the between-songs wake lock. The longest real gap is ~30s of audio-focus
        // retries plus an intro, and each new track renews it.
        private const val GAP_WAKE_LOCK_TIMEOUT_MS = 120_000L
        private const val TTS_SPEECH_RATE = 0.93f
        private const val TTS_PITCH = 1.04f
        internal const val ALBUM_ART_TARGET_SIZE_PX = 512
        private const val FOLDER_ART_CACHE_MAX_KB = 8 * 1024

        private const val NOW_PLAYING_CHANNEL_ID = "now_playing"
        private const val NOW_PLAYING_NOTIFICATION_ID = 1001

        private const val ANDROID_AUTO_PACKAGE_NAME = "com.google.android.projection.gearhead"

        private const val EXTRA_MEDIA_FOCUS_KEY = "android.intent.extra.focus"
        private const val EXTRA_MEDIA_ARTIST_KEY = "android.intent.extra.artist"
        private const val EXTRA_MEDIA_ALBUM_KEY = "android.intent.extra.album"
        private const val EXTRA_MEDIA_GENRE_KEY = "android.intent.extra.genre"
        private const val EXTRA_MEDIA_TITLE_KEY = "android.intent.extra.title"
        private const val EXTRA_MEDIA_PLAYLIST_KEY = "android.intent.extra.playlist"
        private const val FOCUS_PLAYLIST = "vnd.android.cursor.dir/playlist"
        private const val FOCUS_ARTIST = "vnd.android.cursor.dir/artist"
        private const val FOCUS_ALBUM = "vnd.android.cursor.dir/album"
        private const val FOCUS_GENRE = "vnd.android.cursor.dir/genre"
        private const val FOCUS_TITLE = "vnd.android.cursor.item/audio"

        /** [listId] without what the user searched for, as the log is kept and can be shared. */
        @VisibleForTesting
        internal fun listIdForLog(listId: String): String =
            if (listId.startsWith(SEARCH_QUERY_PREFIX)) SEARCH_QUERY_PREFIX + "(hidden)" else listId

        private val SEARCH_PREFIX_REGEX = Regex("^(?:\\s*(?:play|shuffle)\\b\\s*)+")
        private val SHUFFLE_REGEX = Regex("\\bshuffle\\b")
        // A request for Christmas music in general, not a song with Christmas in its name
        // ("play Last Christmas" stays a song search).
        private val CHRISTMAS_QUERY_REGEX = Regex(
            "^(?:(?:all|my|some|the|of)\\s+)*(?:favou?rite\\s+)?(?:christmas|xmas|x-mas)" +
                "(?:\\s+(?:music|songs?|playlist|tunes|carols|hits|favou?rites))*" +
                "(?:\\s+(?:on\\s+)?shuffled?)?$"
        )
        // A request for hymns or worship music in general (#548): "play hymns", "play some
        // worship songs", "church music". "play Amazing Grace" stays a song search.
        private val WORSHIP_QUERY_REGEX = Regex(
            "^(?:(?:all|my|some|the|of)\\s+)*(?:favou?rite\\s+)?" +
                "(?:hymns?|worship|praise(?:\\s+(?:and|&)\\s+worship)?|church|gospel|christian)" +
                // More words may follow, so "christian hymns" and "hymns and worship songs" count.
                "(?:\\s+(?:(?:and|&)\\s+)?(?:music|songs?|hymns?|worship|playlist|tunes|hits|favou?rites))*" +
                "(?:\\s+(?:on\\s+)?shuffled?)?$"
        )
        // A request for a mood (#578): "calm music", "something energetic", "the energy playlist".
        // A bare "calm" or "energy" stays a song search, as there are songs called that.
        private val MOOD_WORDS = mapOf(
            Mood.ENERGY to "(?:energy|energetic|high[ -]energy|upbeat|lively)",
            Mood.CALM to "(?:calm|calming|relaxing|chilled|chill[ -]?out|chill)",
            Mood.HAPPY to "(?:happy|happier|cheerful|cheery|joyful|feel[ -]?good|uplifting)",
            Mood.MELLOW to "(?:mellow|sad|wistful|melancholy|melancholic)"
        )
        private val MOOD_QUERY_REGEXES = MOOD_WORDS.mapValues { (_, words) ->
            Regex(
                "^(?:something\\s+(?:more\\s+)?$words|(?:(?:all|my|some|the|of)\\s+)*$words" +
                    "(?:\\s+(?:music|songs?|playlist|tunes|mix))+)(?:\\s+(?:on\\s+)?shuffled?)?$"
            )
        }
        private val secureRandom = SecureRandom()
    }

    private data class PendingSpeechAction(
        val utteranceId: String,
        val onComplete: () -> Unit
    )

    private lateinit var session: MediaSessionCompat
    private var mediaPlayer: MediaPlayer? = null

    /**
     * Keeps the CPU awake between songs, from one ending to the next starting, covering the
     * outro, intro, audio-focus waits and prepare. While a song plays, [MediaPlayer.setWakeMode]
     * does the job, so this is released then.
     */
    private val gapWakeLock: PowerManager.WakeLock by lazy {
        (getSystemService(POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MyMediaPlayer:betweenSongs")
            .apply { setReferenceCounted(false) }
    }
    internal val mediaCacheService = MediaCacheService()
    private val playlistService = PlaylistService()
    private val playlistShortIds = mutableMapOf<String, String>() // shortId -> uriString
    private val uriToShortId = mutableMapOf<String, String>() // uriString -> shortId
    private var currentFileInfo: MediaFileInfo? = null
    private var currentMediaId: String? = null
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private val playbackStateBuilder = PlaybackStateCompat.Builder()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val playMutex = Mutex()
    private var playJob: Job? = null
    private lateinit var notificationManager: NotificationManagerCompat
    private var lastMetadata: MediaMetadataCompat? = null

    private var playlistQueue: List<MediaFileInfo> = emptyList()
    private val queueStore by lazy { QueueStore(File(filesDir, QUEUE_FILE_NAME)) }
    // True while the restored queue came from the old prefs key, so it still needs writing to
    // the queue file, after which the key is removed.
    private var queueRestoredFromLegacyPrefs = false
    // The queue and title last sent to the session, so an unchanged queue isn't resent per track.
    // Also touched from refreshQueueMetadata on the IO dispatcher; guarded by sessionQueueLock.
    private val sessionQueueLock = Any()
    private var lastSessionQueue: List<MediaFileInfo>? = null
    private var lastSessionQueueTitle: String? = null
    private var sessionQueueUpdates = 0
    private var currentQueueIndex: Int = -1
    private var currentPlaylistName: String? = null
    private var pendingQueueRestoreUris: List<String>? = null
    private var isStartedService = false
    private var repeatMode: Int = PlaybackStateCompat.REPEAT_MODE_NONE
    private var pendingResumePositionMs: Long? = null
    private var resumeOnAudioFocusGain: Boolean = false
    // A song is set up but not started yet: it's preparing, its tags are being read, or its
    // intro is playing. A pause in that time holds the start rather than being lost.
    private var startPending = false
    private var pausedBeforeStart = false
    // A song has ended and its outro is playing. A pause in that time stops the outro, and Play then
    // moves on to the next song (#541).
    private var outroPending = false
    private var pausedInOutro = false
    // Track that couldn't start because audio focus was refused or delayed (#518).
    private var trackAwaitingAudioFocus: MediaFileInfo? = null
    private var audioFocusRetryCount: Int = 0
    // Repeat All only wraps past a failed last track if some track has played through since
    // the previous error wrap; otherwise a queue that fails everywhere would loop forever,
    // as a successful prepare resets consecutivePlaybackErrors.
    private var trackCompletedSinceErrorWrap: Boolean = true
    // Whether the current queue was built shuffled, and whether it has played to its end,
    // so Play after the end starts a new pass instead of replaying the last song (#517).
    private var queueIsShuffled: Boolean = false
    private var queueFinished: Boolean = false
    private val audioFocusRetryRunnable = Runnable {
        trackAwaitingAudioFocus?.let { startTrack(it) }
    }
    private var takeoverChecksLeft: Int = 0
    // The audio is also lost when the car disconnects, so only music from elsewhere shows that
    // another app took over.
    private val takeoverCheckRunnable = object : Runnable {
        override fun run() {
            if (audioManager.isMusicActive) {
                browseLog.add("another app took over the music")
                getPrefs(this@MyMusicService).edit().putBoolean(KEY_OTHER_APP_TOOK_OVER, true).apply()
            } else if (--takeoverChecksLeft > 0) {
                mainHandler.postDelayed(this, TAKEOVER_CHECK_DELAY_MS)
            }
        }
    }
    private var isDuckedForFocusLoss: Boolean = false
    private var lastBrowseParentId: String? = null
    private val browseLog by lazy { BrowseLog.get(this) }
    private var lastLoggedPlaybackState: Int? = null
    private var lastSearchQuery: String? = null
    private var lastSearchResults: List<MediaFileInfo> = emptyList()
    private val searchListAssembler = UriListAssembler { Log.w("MyMusicService", "Search list: $it") }
    private val uiListAssembler = UriListAssembler { Log.w("MyMusicService", "Song list: $it") }
    private var consecutivePlaybackErrors: Int = 0
    // A run of songs whose files have gone (#535): the URIs already tried, so a re-linked copy
    // is never tried twice, and whether the run's spoken notice has been given. Cleared once a
    // song prepares, and on stop.
    private val missingRunUris = mutableSetOf<String>()
    private var missingNoticeGiven = false
    // Set while moving on from a missing song; the generation drops a move that was cancelled.
    private var missingSkipPending = false
    private var missingSkipGeneration = 0
    // Claimed atomically by tryBeginScan() so two concurrent callers of
    // loadCachedTreeIfAvailable() can never both pass the guard and each build
    // their own full-size cache (see issue #382).
    private val scanGuard = AtomicBoolean(false)
    private val isScanning: Boolean
        get() = scanGuard.get()
    // scannedAt of the library now in memory, so a refresh reloads only a newer saved scan.
    @Volatile
    private var loadedLibraryScannedAt: Long = 0L
    // Set when a refresh arrives while another load holds the scan guard.
    @Volatile
    @VisibleForTesting
    internal var refreshPending: Boolean = false
    private var isForegroundPromoted: Boolean = false
    private val pendingResults =
        mutableMapOf<String, MutableList<MediaBrowserServiceCompat.Result<MutableList<MediaItem>>>>()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val openedLists = OpenedLists()
    private val fullListToken = Any()
    private var textToSpeech: TextToSpeech? = null
    private var ttsReady: Boolean = false
    private var ttsInitializing: Boolean = false
    private val pendingSpeechAction = AtomicReference<PendingSpeechAction?>(null)
    // Never on in demo mode, which makes no announcements (#564).
    private var trackVoiceIntroEnabled: Boolean = false
        set(value) { field = value && !StorageProfile.isDemo }
    private var trackVoiceOutroEnabled: Boolean = false
        set(value) { field = value && !StorageProfile.isDemo }
    private var debugCloudAnnouncementsEnabled: Boolean = false
    @VisibleForTesting
    internal var christmasVisibility: ChristmasVisibility = ChristmasVisibility.DEFAULT
    @VisibleForTesting
    internal var worshipVisibility: WorshipVisibility = WorshipVisibility.DEFAULT
    // Today's date, swapped out by tests so the season can be checked on any day.
    @VisibleForTesting
    internal var today: () -> java.time.LocalDate = { java.time.LocalDate.now() }
    private var lastIntroTemplateIndex: Int = -1
    private var lastOutroTemplateIndex: Int = -1
    private var announcementPreGenerator: AnnouncementPreGenerator? = null
    /** The playing track, with its tag metadata, for generating its outro near the end. */
    private var announcementTrack: MediaFileInfo? = null
    private val endOfTrackPreGeneration = Runnable { preGenerateForTrackEnd() }
    private var announcementPlayer: MediaPlayer? = null
    private val announcementJobRef = java.util.concurrent.atomic.AtomicReference<kotlinx.coroutines.Job?>(null)
    private val pendingAnnouncementFinish = AtomicReference<(() -> Unit)?>(null)
    // Handler token for the current announcement's timeout, so each one only cancels its own.
    private val announcementTimeoutToken = AtomicReference<Any?>(null)

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        browseLog.add("audio focus changed: ${focusName(focusChange)}")
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                cancelAudioFocusWait()
                resumeOnAudioFocusGain = false
                unduckIfNeeded()
                handlePause()
                abandonAudioFocus()
                watchForTakeover()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                resumeOnAudioFocusGain = mediaPlayer?.isPlaying == true ||
                    (startPending && !pausedBeforeStart) || outroPending
                unduckIfNeeded()
                handlePause()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                val player = mediaPlayer ?: return@OnAudioFocusChangeListener
                if (player.isPlaying) {
                    player.setVolume(0.25f, 0.25f)
                    isDuckedForFocusLoss = true
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                unduckIfNeeded()
                val awaiting = trackAwaitingAudioFocus
                if (awaiting != null) {
                    resumeOnAudioFocusGain = false
                    startTrack(awaiting)
                    return@OnAudioFocusChangeListener
                }
                if (resumeOnAudioFocusGain) resumePlayer()
                resumeOnAudioFocusGain = false
            }
        }
    }

    private val callback = object : MediaSessionCompat.Callback() {
        override fun onPlay() {
            logRequest("play")
            resumeOnAudioFocusGain = false
            if (mediaPlayer == null && pausedInOutro) {
                // The service was restarted since: still move on, rather than replay the song's end.
                resolvePendingQueueIfNeeded()
                if (playlistQueue.isNotEmpty()) {
                    pausedInOutro = false
                    pendingResumePositionMs = null
                    onTrackCompleted()
                    return
                }
            }
            if (mediaPlayer == null && queueFinished) {
                // On a cold start the finished queue may still be waiting for the library
                // cache. Resolve it now so Play restarts it rather than replaying the last
                // song; refreshQueueMetadata() fills in titles once the cache loads.
                resolvePendingQueueIfNeeded()
                if (playlistQueue.isNotEmpty()) {
                    restartFinishedQueue()
                    return
                }
            }
            if (mediaPlayer == null) {
                val resumeFromQueue =
                    if (playlistQueue.isNotEmpty() && currentQueueIndex in playlistQueue.indices) {
                        playlistQueue[currentQueueIndex]
                    } else {
                        null
                    }
                val resumeTrack = resumeFromQueue ?: currentFileInfo
                if (resumeTrack != null) {
                    updateSessionQueue()
                    playTrack(resumeTrack)
                }
                return
            }
            when (requestAudioFocusResult()) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> Unit
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                    // Focus will arrive later via AUDIOFOCUS_GAIN, which resumes playback.
                    resumeOnAudioFocusGain = true
                    return
                }
                else -> return
            }
            resumePlayer()
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            Log.d("MyMusicService", "callback.onPlayFromMediaId(mediaId=$mediaId)")
            // Without the ID, which can hold what the user searched for.
            logRequest("play a chosen item")
            val resolvedMediaId = mediaId ?: return
            if (resolvedMediaId.startsWith(RECENT_ITEM_PREFIX)) {
                // The "last played" item: carry on where it stopped, like Play.
                playJob?.cancel()
                onPlay()
                return
            }
            playJob?.cancel()
            playJob = serviceScope.launch {
                playMutex.withLock {
                    Log.d("MyMusicService", "callback.onPlayFromMediaId: invoking handler for $resolvedMediaId")
                    handlePlayFromMediaId(resolvedMediaId)
                    Log.d("MyMusicService", "callback.onPlayFromMediaId: handler returned for $resolvedMediaId")
                }
            }
        }

        override fun onPrepare() {
            // Get the last song ready to show, without playing it (#541).
            // If the library hasn't loaded yet, onLibraryLoaded publishes it once it has.
            logRequest("prepare")
            publishRestoredState()
        }

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            logRequest("play from search")
            playJob?.cancel()
            playJob = serviceScope.launch {
                playMutex.withLock {
                    handlePlayFromSearch(query, extras)
                }
            }
        }

        override fun onPause() {
            logRequest("pause")
            // Drop a pending (delayed) focus request so it can't grant focus while paused:
            // either a track waiting to start, or a resume waiting on AUDIOFOCUS_GAIN.
            if (isAwaitingAudioFocus() || resumeOnAudioFocusGain) abandonAudioFocus()
            cancelAudioFocusWait()
            resumeOnAudioFocusGain = false
            unduckIfNeeded()
            handlePause()
        }

        override fun onStop() {
            logRequest("stop")
            resumeOnAudioFocusGain = false
            unduckIfNeeded()
            handleStop()
        }

        override fun onSkipToNext() {
            if (playlistQueue.isEmpty()) return
            val nextIndex = currentQueueIndex + 1
            if (nextIndex >= playlistQueue.size) {
                if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL && playlistQueue.isNotEmpty()) {
                    beginNewPass()
                    updateSessionQueue()
                    playTrack(playlistQueue[currentQueueIndex])
                } else {
                    queueFinished = true
                    handleStop()
                }
                return
            }
            currentQueueIndex = nextIndex
            updateSessionQueue()
            playTrack(playlistQueue[currentQueueIndex])
        }

        override fun onSkipToPrevious() {
            if (playlistQueue.isEmpty()) return
            val previousIndex = currentQueueIndex - 1
            if (previousIndex < 0) {
                if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL && playlistQueue.isNotEmpty()) {
                    currentQueueIndex = playlistQueue.size - 1
                    updateSessionQueue()
                    playTrack(playlistQueue[currentQueueIndex])
                }
                return
            }
            currentQueueIndex = previousIndex
            updateSessionQueue()
            playTrack(playlistQueue[currentQueueIndex])
        }

        override fun onSkipToQueueItem(id: Long) {
            if (playlistQueue.isEmpty()) return
            val targetIndex = id.toInt()
            if (targetIndex !in playlistQueue.indices) return
            currentQueueIndex = targetIndex
            updateSessionQueue()
            playTrack(playlistQueue[currentQueueIndex])
        }

        override fun onSetRepeatMode(repeatMode: Int) {
            applyRepeatMode(repeatMode)
        }

        override fun onSeekTo(pos: Long) {
            val player = mediaPlayer ?: return
            val duration = runCatching { player.duration.toLong() }.getOrDefault(0L)
            val clamped = if (duration > 0L) pos.coerceIn(0L, duration) else pos.coerceAtLeast(0L)
            runCatching { player.seekTo(clamped.toInt()) }
            // Going back into a song that had ended: carry on from there, now or on Play.
            pausedInOutro = false
            if (outroPending) {
                outroPending = false
                clearPendingIntro()
                runCatching { player.start() }
                releaseWakeLockBetweenSongs()
            }
            val state = lastPlaybackState()?.state ?: if (player.isPlaying) {
                PlaybackStateCompat.STATE_PLAYING
            } else {
                PlaybackStateCompat.STATE_PAUSED
            }
            // seekTo is asynchronous, so currentPosition may still be the old position.
            updatePlaybackState(state, positionMsOverride = clamped)
            savePlaybackSnapshot(positionMsOverride = clamped)
        }

        override fun onCustomAction(action: String?, extras: Bundle?) {
            Log.d("MyMusicService", "callback.onCustomAction(action=$action)")

            // Validate that custom actions are coming from an allowed client.
            // In MediaSessionCompat.Callback, we can get the remote client info directly
            val remoteUserInfo = session.currentControllerInfo
            val callerUid = remoteUserInfo.uid
            val callerPackageName = remoteUserInfo.packageName
            val validator = PackageValidator(this@MyMusicService)
            if (!validator.isCallerValid(callerPackageName, callerUid)) {
                Log.w("MyMusicService", "Rejecting custom action $action from unauthorized package $callerPackageName")
                return
            }

            when (action) {
                ACTION_SET_MEDIA_FILES -> handleSetMediaFiles(extras)
                ACTION_REFRESH_LIBRARY -> refreshLibraryFromCache()
                ACTION_PLAY_SEARCH_LIST -> handlePlaySearchList(extras)
                ACTION_PLAY_UI_LIST -> handlePlayUiList(extras)
                ACTION_SET_PLAYLISTS -> handleSetPlaylists(extras)
                ACTION_SET_TRACK_VOICE_INTRO -> handleSetTrackVoiceIntro(extras)
                ACTION_SET_TRACK_VOICE_OUTRO -> handleSetTrackVoiceOutro(extras)
                ACTION_SET_DEBUG_CLOUD -> handleSetDebugCloud(extras)
                ACTION_SET_CHRISTMAS_VISIBILITY -> handleSetChristmasVisibility(extras)
                ACTION_SET_WORSHIP_VISIBILITY -> handleSetWorshipVisibility(extras)
                CUSTOM_ACTION_FLAG -> handleCustomActionFlag()
                CUSTOM_ACTION_FAVORITE -> handleCustomActionFavorite()
            }
        }

        private fun handleSetMediaFiles(extras: Bundle?) {
            if (extras == null) return
            val uris = extras.getStringArrayList(EXTRA_URIS) ?: return
            val names = extras.getStringArrayList(EXTRA_NAMES) ?: return
            val sizes = extras.getLongArray(EXTRA_SIZES) ?: return
            val titles = extras.getStringArrayList(EXTRA_TITLES)
            val artists = extras.getStringArrayList(EXTRA_ARTISTS)
            val albums = extras.getStringArrayList(EXTRA_ALBUMS)
            val genres = extras.getStringArrayList(EXTRA_GENRES)
            val durations = extras.getLongArray(EXTRA_DURATIONS)
            val years = extras.getIntArray(EXTRA_YEARS)
            val addedAt = extras.getLongArray(EXTRA_ADDED_AT)
            // The phone's scan knows each file's folder; these URIs alone may not.
            val isPodcast = extras.getBooleanArray(EXTRA_IS_PODCAST)
            val isRecording = extras.getBooleanArray(EXTRA_IS_RECORDING)

            mediaCacheService.clearFiles()
            val count = minOf(uris.size, names.size, sizes.size)
            val mappedFiles = ArrayList<MediaFileInfo>(count)

            val titlesSize = titles?.size ?: 0
            val artistsSize = artists?.size ?: 0
            val albumsSize = albums?.size ?: 0
            val genresSize = genres?.size ?: 0
            val durationsSize = durations?.size ?: 0
            val yearsSize = years?.size ?: 0
            val addedAtSize = addedAt?.size ?: 0
            val isPodcastSize = isPodcast?.size ?: 0
            val isRecordingSize = isRecording?.size ?: 0

            for (i in 0 until count) {
                val titleStr = if (titles != null && i < titlesSize) titles[i] else null
                val title = if (titleStr.isNullOrBlank()) {
                    names[i].substringBeforeLast('.')
                } else {
                    titleStr
                }

                val artistStr = if (artists != null && i < artistsSize) artists[i] else null
                val artist = if (artistStr.isNullOrBlank()) null else artistStr

                val albumStr = if (albums != null && i < albumsSize) albums[i] else null
                val album = if (albumStr.isNullOrBlank()) null else albumStr

                val genreStr = if (genres != null && i < genresSize) genres[i] else null
                val genre = if (genreStr.isNullOrBlank()) null else genreStr

                val durationMs = if (durations != null && i < durationsSize) {
                    val d = durations[i]
                    if (d >= 0L) d else null
                } else null

                val year = if (years != null && i < yearsSize) {
                    val y = years[i]
                    if (y > 0) y else null
                } else null

                val addedAtMs = if (addedAt != null && i < addedAtSize) {
                    val a = addedAt[i]
                    if (a >= 0L) a else null
                } else null

                mappedFiles.add(
                    MediaFileInfo(
                        uriString = uris[i],
                        displayName = names[i],
                        sizeBytes = sizes[i],
                        title = title,
                        artist = artist,
                        album = album,
                        genre = genre,
                        durationMs = durationMs,
                        year = year,
                        addedAtMs = addedAtMs,
                        isPodcast = isPodcast != null && i < isPodcastSize && isPodcast[i],
                        isRecording = isRecording != null && i < isRecordingSize && isRecording[i]
                    )
                )
            }
            mediaCacheService.addAllFiles(mappedFiles)
            serviceScope.launch {
                val standardPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val treeUriStr = standardPrefs.getString(KEY_TREE_URI, null)
                if (treeUriStr != null) {
                    val limit = standardPrefs.getInt(KEY_SCAN_LIMIT, MediaCacheService.MAX_CACHE_SIZE)
                    loadedLibraryScannedAt =
                        mediaCacheService.persistCache(this@MyMusicService, Uri.parse(treeUriStr), limit)
                }
            }
            notifyListChanged(ROOT_ID, "phone sent library")
            notifyListChanged(HOME_ID, "phone sent library")
            notifyListChanged(SONGS_ID, "phone sent library")
            notifyListChanged(PLAYLISTS_ID, "phone sent library")
            notifyListChanged(ALBUMS_ID, "phone sent library")
            notifyListChanged(GENRES_ID, "phone sent library")
            notifyListChanged(ARTISTS_ID, "phone sent library")
            notifyListChanged(DECADES_ID, "phone sent library")
        }

        fun handlePlaySearchList(extras: Bundle?) {
            if (extras == null) return
            val uris = assembleUriList(searchListAssembler, extras, EXTRA_SEARCH_URIS) ?: return
            val shuffle = extras.getBoolean(EXTRA_SEARCH_SHUFFLE, false)
            playProvidedUriList(
                uris = uris,
                shuffle = shuffle,
                queueTitle = "Search Results",
                setSearchResults = true
            )
        }

        fun handlePlayUiList(extras: Bundle?) {
            if (extras == null) return
            val uris = assembleUriList(uiListAssembler, extras, EXTRA_LIST_URIS) ?: return
            val shuffle = extras.getBoolean(EXTRA_LIST_SHUFFLE, false)
            val queueTitle = extras.getString(EXTRA_LIST_TITLE).orEmpty()
            playProvidedUriList(
                uris = uris,
                shuffle = shuffle,
                queueTitle = if (queueTitle.isNotBlank()) queueTitle else "All Songs",
                setSearchResults = false
            )
        }

        // The full list once its last part arrives; a send without a transfer id is the whole list.
        private fun assembleUriList(assembler: UriListAssembler, extras: Bundle, urisKey: String): List<String>? {
            val part = extras.getStringArrayList(urisKey) ?: return null
            val transferId = extras.getString(UriListTransfer.EXTRA_TRANSFER_ID) ?: return part
            val partIndex = extras.getInt(UriListTransfer.EXTRA_PART_INDEX, 0)
            val partCount = extras.getInt(UriListTransfer.EXTRA_PART_COUNT, 1)
            val complete = assembler.accept(transferId, partIndex, partCount, part)
            if (complete != null && partCount > 1) {
                Log.d("MyMusicService", "Received list of ${complete.size} songs in $partCount parts")
            }
            return complete
        }

        private fun handleSetPlaylists(extras: Bundle?) {
            if (extras == null) return
            val playlistUris = extras.getStringArrayList(EXTRA_PLAYLIST_URIS) ?: return
            val playlistNames = extras.getStringArrayList(EXTRA_PLAYLIST_NAMES) ?: return

            mediaCacheService.clearPlaylists()
            val count = minOf(playlistUris.size, playlistNames.size)
            for (i in 0 until count) {
                mediaCacheService.addPlaylist(
                    PlaylistInfo(
                        uriString = playlistUris[i],
                        displayName = playlistNames[i]
                    )
                )
            }
            serviceScope.launch {
                mediaCacheService.persistPlaylists(this@MyMusicService)
            }
            rebuildPlaylistShortIds()
            notifyListChanged(ROOT_ID, "phone sent playlists")
            notifyListChanged(PLAYLISTS_ID, "phone sent playlists")
        }

        private fun handleSetTrackVoiceIntro(extras: Bundle?) {
            val enabled = extras?.getBoolean(EXTRA_TRACK_VOICE_INTRO_ENABLED) ?: false
            trackVoiceIntroEnabled = enabled
            getPrefs(this@MyMusicService)
                .edit()
                .putBoolean(KEY_TRACK_VOICE_INTRO_ENABLED, enabled)
                .apply()
            if (enabled) {
                ensureTextToSpeechInitialized()
            } else if (!trackVoiceOutroEnabled) {
                skipPendingAnnouncement()
            }
        }

        private fun handleSetTrackVoiceOutro(extras: Bundle?) {
            val enabled = extras?.getBoolean(EXTRA_TRACK_VOICE_OUTRO_ENABLED) ?: false
            trackVoiceOutroEnabled = enabled
            getPrefs(this@MyMusicService)
                .edit()
                .putBoolean(KEY_TRACK_VOICE_OUTRO_ENABLED, enabled)
                .apply()
            if (enabled) {
                ensureTextToSpeechInitialized()
            } else if (!trackVoiceIntroEnabled) {
                skipPendingAnnouncement()
            }
        }

        private fun handleSetDebugCloud(extras: Bundle?) {
            val enabled = extras?.getBoolean(EXTRA_DEBUG_CLOUD_ENABLED) ?: false
            debugCloudAnnouncementsEnabled = enabled
            getPrefs(this@MyMusicService)
                .edit()
                .putBoolean(KEY_DEBUG_CLOUD_ANNOUNCEMENTS, enabled)
                .apply()
        }

        private fun handleSetChristmasVisibility(extras: Bundle?) {
            val visibility = ChristmasVisibility.fromStorage(
                extras?.getString(EXTRA_CHRISTMAS_VISIBILITY)
            )
            getPrefs(this@MyMusicService)
                .edit()
                .putString(KEY_CHRISTMAS_VISIBILITY, visibility.storageValue)
                .apply()
            applyChristmasVisibility(visibility)
        }

        private fun handleSetWorshipVisibility(extras: Bundle?) {
            val visibility = WorshipVisibility.fromStorage(
                extras?.getString(EXTRA_WORSHIP_VISIBILITY)
            )
            getPrefs(this@MyMusicService)
                .edit()
                .putString(KEY_WORSHIP_VISIBILITY, visibility.storageValue)
                .apply()
            applyWorshipVisibility(visibility)
        }

        private fun handleCustomActionFlag() = toggleMark(SongMark.FLAG)

        private fun handleCustomActionFavorite() = toggleMark(SongMark.FAVORITE)

        // The buttons are redrawn by songMarksListener.
        private fun toggleMark(mark: SongMark) {
            val uri = currentFileInfo?.uriString ?: currentMediaId ?: return
            SongMarks.toggle(this@MyMusicService, mark, uri)
        }
    }

    /** Held here because Android only keeps a weak reference to it. */
    private var songMarksListener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    override fun onCreate() {
        val t0 = SystemClock.elapsedRealtime()
        fun mark(step: String) {
            Log.d("MyMusicService", "onCreate[+${SystemClock.elapsedRealtime() - t0}ms] $step")
        }
        mark("enter")
        super.onCreate()
        mark("super.onCreate done")
        browseLog.add("service created")

        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        notificationManager = NotificationManagerCompat.from(this)
        ensureNotificationChannel()
        mark("notification setup done")

        session = MediaSessionCompat(this, "MyMusicService")
        session.setSessionActivity(buildLaunchIntent())
        sessionToken = session.sessionToken
        session.setCallback(callback)
        @Suppress("DEPRECATION")
        session.setFlags(
            MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
        )
        mark("session setup done")

        playbackStateBuilder
            .setActions(
                PlaybackStateCompat.ACTION_PLAY or
                    PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
                    PlaybackStateCompat.ACTION_PAUSE or
                    PlaybackStateCompat.ACTION_STOP or
                    // Lets Android Auto ask for the last song to be shown before Play (#541).
                    PlaybackStateCompat.ACTION_PREPARE
            )
            .setState(PlaybackStateCompat.STATE_NONE, 0L, 0f, SystemClock.elapsedRealtime())
        session.setPlaybackState(playbackStateBuilder.build())
        session.setRepeatMode(repeatMode)
        session.isActive = true
        mark("playback state set")

        trackVoiceIntroEnabled = getPrefs(this@MyMusicService)
            .getBoolean(KEY_TRACK_VOICE_INTRO_ENABLED, false)
        trackVoiceOutroEnabled = getPrefs(this@MyMusicService)
            .getBoolean(KEY_TRACK_VOICE_OUTRO_ENABLED, false)
        debugCloudAnnouncementsEnabled = getPrefs(this@MyMusicService)
            .getBoolean(KEY_DEBUG_CLOUD_ANNOUNCEMENTS, false)
        christmasVisibility = ChristmasVisibility.fromStorage(
            getPrefs(this@MyMusicService).getString(KEY_CHRISTMAS_VISIBILITY, null)
        )
        worshipVisibility = WorshipVisibility.fromStorage(
            getPrefs(this@MyMusicService).getString(KEY_WORSHIP_VISIBILITY, null)
        )
        mediaCacheService.hiding = libraryHidingForToday()
        mark("prefs read (intro=$trackVoiceIntroEnabled outro=$trackVoiceOutroEnabled debug=$debugCloudAnnouncementsEnabled)")
        if (trackVoiceIntroEnabled || trackVoiceOutroEnabled) {
            ensureTextToSpeechInitialized()
            mark("TTS init done")
        }
        announcementPreGenerator = AnnouncementPreGenerator(this, serviceScope)
        mark("announcementPreGenerator built")

        SongMarks.moveFrom(getPrefs(this), this)
        PlayHistory.moveFrom(getPrefs(this), this)
        songMarksListener = SongMarks.addListener(this, ::refreshMarkButtons)
        mark("song marks and play history ready")

        MoodRatings.load(this)
        serviceScope.launch { MoodRatings.settled.collect { notifyMoodPlaylistsChanged() } }
        mark("mood scores loading")

        restorePlaybackSnapshot()
        mark("restorePlaybackSnapshot done")
        loadCachedTreeIfAvailable()
        mark("loadCachedTreeIfAvailable returned (isScanning=$isScanning, cachedFiles=${mediaCacheService.cachedFilesCount})")
        mark("exit")
    }

    // Promote the service to a foreground service so Android (and Samsung's
    // "Freecess" aggressive freezer in particular) cannot freeze the process
    // before the user's first play command arrives. Without this, gearhead's
    // binder transactions to our MediaSession fail with error -32 ("sent binder
    // to frozen apps"), and AA's spinner ("getting your selection") hangs
    // forever. Only called for AA connections (see onGetRoot) so phone-only
    // sessions don't show a persistent "now playing" notification.
    private fun startForegroundReady() {
        runCatching {
            val notification = buildNowPlayingNotification(PlaybackStateCompat.STATE_NONE)
            startForeground(NOW_PLAYING_NOTIFICATION_ID, notification)
        }.onFailure {
            Log.w("MyMusicService", "Failed to start foreground service", it)
        }
    }

    private fun playProvidedUriList(
        uris: List<String>,
        shuffle: Boolean,
        queueTitle: String,
        setSearchResults: Boolean
    ) {
        if (uris.isEmpty()) return
        // Fresh play/shuffle — discard any resume position carried over from a
        // previous snapshot so the first track starts at the beginning (#384).
        pendingResumePositionMs = null
        val snapshot = mediaCacheService.cachedFiles
        val lookup = snapshot.associateBy { it.uriString }
        val list = uris.map { uri ->
            lookup[uri] ?: MediaFileInfo(
                uriString = uri,
                displayName = uri,
                sizeBytes = 0L,
                title = uri
            )
        }
        lastSearchQuery = null
        lastSearchResults = if (setSearchResults) list else emptyList()
        playlistQueue = if (shuffle) shuffledWithoutDuplicates(list) else list
        queueIsShuffled = shuffle
        currentQueueIndex = 0
        currentPlaylistName = queueTitle
        resetRepeatOneForNewQueue()
        updateSessionQueue()
        playTrack(playlistQueue[currentQueueIndex])
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            mediaCacheService.trimMemory()
        }
    }

    // A service that is only bound is destroyed as soon as its last client unbinds, which the
    // phone app does whenever rotation recreates its activity (#516). Starting ourselves while
    // playing keeps the player alive across that; stopping releases it again. Called after
    // startForeground(), so starting from the background is allowed.
    private fun ensureStartedService() {
        if (isStartedService) return
        runCatching { startService(Intent(this, MyMusicService::class.java).setAction(ACTION_KEEP_ALIVE)) }
            .onSuccess { isStartedService = true }
            .onFailure { Log.w("MyMusicService", "Failed to start service", it) }
    }

    private fun releaseStartedService() {
        if (!isStartedService) return
        isStartedService = false
        stopSelf()
    }

    override fun onDestroy() {
        songMarksListener?.let { SongMarks.removeListener(this, it) }
        songMarksListener = null
        browseLog.add("service destroyed")
        mainHandler.removeCallbacksAndMessages(fullListToken)
        cancelMissingSkip()
        savePlaybackSnapshot(positionMsOverride = positionToSaveMs())
        // Gets a pending queue write onto disk before the process might be killed; returns at
        // once when nothing is pending.
        queueStore.flush()
        stopForeground(STOP_FOREGROUND_REMOVE)
        notificationManager.cancel(NOW_PLAYING_NOTIFICATION_ID)
        serviceScope.cancel()
        cancelAudioFocusWait()
        cancelAnnouncementTimeout()
        releaseMediaPlayer()
        releaseWakeLockBetweenSongs()
        abandonAudioFocus()
        synchronized(pendingResults) {
            pendingResults.clear()
        }
        playlistQueue = emptyList()
        lastSearchResults = emptyList()
        session.setCallback(null)
        session.isActive = false
        session.release()
        mainHandler.removeCallbacks(endOfTrackPreGeneration)
        mainHandler.removeCallbacks(takeoverCheckRunnable)
        announcementPreGenerator?.cancelAll()
        announcementPreGenerator = null
        clearPendingIntro()
        textToSpeech?.shutdown()
        textToSpeech = null
        ttsReady = false
        ttsInitializing = false
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Not sticky: if the process is killed there's no playback to come back to.
        if (intent?.action == ACTION_KEEP_ALIVE) return START_NOT_STICKY
        if (intent?.action == ACTION_BT_AUTOPLAY) {
            browseLog.add("Bluetooth auto-play asked to play")
            session.controller.transportControls.play()
            // The receiver may have had to start us as a foreground service, which must show its
            // notification within seconds, however long the song takes to start.
            if (mediaPlayer?.isPlaying != true) startForegroundReady()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_MEDIA_PLAY_FROM_SEARCH) {
            val rawQuery = try {
                intent.getStringExtra(SearchManager.QUERY) ?: ""
            } catch (e: Exception) {
                Log.w("MyMusicService", "Failed to read search query extra", e)
                ""
            }
            val truncatedQuery = if (rawQuery.length > 500) {
                rawQuery.substring(0, 500)
            } else {
                rawQuery
            }
            val query = truncatedQuery.replace(SEARCH_INTENT_SANITIZE_REGEX, "")

            val extras = Bundle().apply {
                val allowedKeys = setOf(
                    "android.intent.extra.focus",
                    "android.intent.extra.artist",
                    "android.intent.extra.album",
                    "android.intent.extra.genre",
                    "android.intent.extra.title",
                    "android.intent.extra.playlist"
                )
                for (key in allowedKeys) {
                    try {
                        val value = intent.getStringExtra(key)
                        if (value != null) {
                            val truncatedValue = if (value.length > 500) value.substring(0, 500) else value
                            val sanitizedValue = truncatedValue.replace(SEARCH_INTENT_SANITIZE_REGEX, "")
                            putString(key, sanitizedValue)
                        }
                    } catch (e: Exception) {
                        Log.w("MyMusicService", "Failed to read search intent extra '$key'", e)
                    }
                }
            }
            playJob?.cancel()
            playJob = serviceScope.launch {
                playMutex.withLock {
                    handlePlayFromSearch(query, extras)
                }
            }
            return START_NOT_STICKY
        }
        MediaButtonReceiver.handleIntent(session, intent)
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): MediaBrowserServiceCompat.BrowserRoot? {
        val artSizeHint = rootHints?.getInt(MediaConstants.BROWSER_ROOT_HINTS_KEY_MEDIA_ART_SIZE_PIXELS) ?: 0

        if (clientPackageName == ANDROID_AUTO_PACKAGE_NAME && !isForegroundPromoted) {
            startForegroundReady()
            isForegroundPromoted = true
        }

        val validator = PackageValidator(this)
        if (!validator.isCallerValid(clientPackageName, clientUid)) {
            Log.w("MyMusicService", "Rejecting connection from unauthorized package $clientPackageName")
            return null
        }
        browseLog.add("onGetRoot from $clientPackageName uid=$clientUid artSizeHint=$artSizeHint")

        if (rootHints?.getBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_RECENT) == true) {
            // Only when there's something to resume; null tells the system there isn't.
            if (resumableTrack() == null) return null
            return MediaBrowserServiceCompat.BrowserRoot(
                RECENT_ROOT_ID,
                Bundle().apply { putBoolean(MediaBrowserServiceCompat.BrowserRoot.EXTRA_RECENT, true) }
            )
        }

        val rootExtras = Bundle().apply {
            putInt(
                MediaConstants.BROWSER_ROOT_HINTS_KEY_ROOT_CHILDREN_SUPPORTED_FLAGS,
                MediaItem.FLAG_BROWSABLE
            )
            putInt(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
        return MediaBrowserServiceCompat.BrowserRoot(ROOT_ID, rootExtras)
    }

    override fun onLoadChildren(parentId: String, result: Result<MutableList<MediaItem>>) {
        browseLog.add("onLoadChildren(${listIdForLog(parentId)}) isScanning=$isScanning cachedFiles=${mediaCacheService.cachedFilesCount}")
        if (parentId == RECENT_ROOT_ID) {
            // Answered at once from the saved snapshot: the system asks this at boot, often
            // before the library cache has loaded.
            result.sendResult(buildRecentItems().toMutableList())
            return
        }
        // No direct integration test for this gate: MediaBrowserServiceCompat.Result
        // has a package-private constructor and cannot be subclassed from our test
        // sources without a fake in androidx.media. The two operands are tested
        // independently — parentRequiresLoadedCache via parentRequiresLoadedCache_…
        // in MyMusicServiceTest; the isScanning lifecycle via loadCachedTreeIfAvailable.
        if (isScanning && parentRequiresLoadedCache(parentId)) {
            synchronized(pendingResults) {
                val list = pendingResults.getOrPut(parentId) { mutableListOf() }
                list.add(result)
            }
            result.detach()
            return
        }

        lastBrowseParentId = parentId
        refreshLibraryHiding()

        val isAndroidAuto = currentBrowserInfo.packageName == ANDROID_AUTO_PACKAGE_NAME
        if (shouldLoadChildrenAsync(parentId, mediaCacheService.hasAlbumArtistIndexes())) {
            result.detach()
            serviceScope.launch {
                try {
                    if (needsMetadataIndexes(parentId)) ensureMetadataIndexes()
                    sendOpenedList(parentId, buildMarkedItems(parentId), isAndroidAuto, result::sendResult)
                } catch (e: Exception) {
                    Log.e("MyMusicService", "Failed to build media items for $parentId", e)
                    result.sendResult(mutableListOf())
                }
            }
            return
        }

        sendOpenedList(parentId, buildMarkedItems(parentId), isAndroidAuto, result::sendResult)
    }

    /** A list, showing which of its songs are favorites or flagged. */
    @VisibleForTesting
    internal fun buildMarkedItems(parentId: String): List<MediaItem> = addMarkSymbols(buildMediaItems(parentId), parentId)

    private fun addMarkSymbols(items: List<MediaItem>, listId: String): List<MediaItem> {
        // Every song in Favorites is a favorite, so a heart on each says nothing; the same for Flagged.
        fun marked(mark: SongMark, ownList: String) =
            if (listId == SMART_PLAYLIST_PREFIX + ownList) emptySet() else SongMarks.read(this, mark)
        return withMarkSymbols(
            items,
            favorites = marked(SongMark.FAVORITE, SMART_PLAYLIST_FAVORITES),
            flagged = marked(SongMark.FLAG, SMART_PLAYLIST_FLAGGED)
        )
    }

    /** Sends a list, in two steps if Android Auto would otherwise open it part-way down (#570). */
    @VisibleForTesting
    internal fun sendOpenedList(
        listId: String,
        items: List<MediaItem>,
        isAndroidAuto: Boolean,
        send: (MutableList<MediaItem>) -> Unit
    ) {
        if (isAndroidAuto && openedLists.shouldStartWithFirstRow(listId, items)) {
            sendList(listId, items.take(1), send)
            // Always sent, even if another list has been loaded since: Android Auto may only have been
            // preparing that one, and must not be left showing a single row.
            mainHandler.postAtTime(
                {
                    openedLists.askingForFullList(listId)
                    notifyListChanged(listId, "first row sent")
                    mainHandler.postAtTime(
                        openedLists::stopWaitingForFullList,
                        fullListToken,
                        SystemClock.uptimeMillis() + OpenedLists.RELOAD_WAIT_MS
                    )
                },
                fullListToken,
                SystemClock.uptimeMillis() + OpenedLists.FULL_LIST_DELAY_MS
            )
        } else {
            sendList(listId, items, send)
        }
    }

    /** Sends as much of a list as Android can carry. Playing it still uses every song (#587). */
    private fun sendList(listId: String, items: List<MediaItem>, send: (MutableList<MediaItem>) -> Unit) {
        val (sent, bytes) = fitToSend(items)
        val shortened = if (sent.size < items.size) " shortened from ${items.size}" else ""
        browseLog.add("sending ${listIdForLog(listId)}: ${sent.size} items, $bytes bytes$shortened")
        val shown = if (sent.size < items.size) sent + shortenedListNote(sent, items) else sent
        send(shown.toMutableList())
    }

    override fun onSearch(query: String, extras: Bundle?, result: Result<MutableList<MediaItem>>) {
        sendList(SEARCH_ID, addMarkSymbols(searchForItems(query), SEARCH_ID), result::sendResult)
    }

    /** Runs a search from Android Auto's search box. Apart from [onSearch] because a test can't make its Result. */
    @VisibleForTesting
    internal fun searchForItems(query: String): List<MediaItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            lastSearchQuery = null
            lastSearchResults = emptyList()
            return emptyList()
        }
        val start = SystemClock.elapsedRealtime()
        val matches = mediaCacheService.searchFiles(trimmed)
        lastSearchQuery = trimmed
        lastSearchResults = matches
        recordSearchQuery(trimmed)
        val items = buildSongItems(matches, CarIcon.TRACK.uri(this))
        val elapsed = SystemClock.elapsedRealtime() - start
        Log.d("MyMusicService", "onSearch($trimmed) -> ${items.size} in ${elapsed}ms")
        return items
    }

    private fun recordSearchQuery(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return
        val history = (listOf(normalized) + readSearchHistory())
            .distinctBy { it.lowercase() }
            .take(MAX_SEARCH_HISTORY)
        persistSearchHistory(history)
        notifyListChanged(SEARCH_ID, "search recorded")
    }

    private fun readSearchHistory(): List<String> {
        val raw = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_SEARCH_HISTORY, null)
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
            .take(MAX_SEARCH_HISTORY)
            .toList()
    }

    private fun persistSearchHistory(history: List<String>) {
        val encoded = history
            .map { it.replace('\n', ' ').replace('\t', ' ').trim() }
            .filter { it.isNotBlank() }
            .take(MAX_SEARCH_HISTORY)
            .joinToString("\n")
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SEARCH_HISTORY, encoded)
            .apply()
    }

    private fun buildMediaItemsForPrefix(parentId: String): List<MediaItem>? {
        return when {
            parentId.startsWith(SEARCH_QUERY_PREFIX) -> buildMediaItemsForSearchQuery(parentId)
            parentId.startsWith(SMART_PLAYLIST_PREFIX) -> buildMediaItemsForSmartPlaylist(parentId)
            parentId.startsWith(PLAYLIST_PREFIX) -> buildMediaItemsForPlaylist(parentId)
            parentId.startsWith(ALBUM_PREFIX) -> buildMediaItemsForAlbum(parentId)
            parentId.startsWith(ALBUM_LETTER_PREFIX) -> buildMediaItemsForAlbumLetter(parentId)
            parentId.startsWith(GENRE_PREFIX) -> buildMediaItemsForGenre(parentId)
            parentId.startsWith(GENRE_SONG_LETTER_PREFIX) -> buildMediaItemsForGenreSongLetter(parentId)
            parentId.startsWith(ARTIST_PREFIX) -> buildMediaItemsForArtist(parentId)
            parentId.startsWith(ARTIST_LETTER_PREFIX) -> buildMediaItemsForArtistLetter(parentId)
            parentId.startsWith(DECADE_PREFIX) -> buildMediaItemsForDecade(parentId)
            parentId.startsWith(DECADE_SONG_LETTER_PREFIX) -> buildMediaItemsForDecadeSongLetter(parentId)
            parentId.startsWith(GENRE_LETTER_PREFIX) -> buildMediaItemsForGenreLetter(parentId)
            parentId.startsWith(SONG_LETTER_PREFIX) -> buildMediaItemsForSongLetter(parentId)
            else -> null
        }
    }

    private fun buildMediaItemsForSmartPlaylist(parentId: String): List<MediaItem> {
            val smartId = Uri.decode(parentId.removePrefix(SMART_PLAYLIST_PREFIX))
            val tracks = resolveSmartPlaylistTracksById(smartId) ?: emptyList()
            return buildSongListItems(
                tracks,
                SMART_PLAYLIST_PREFIX + Uri.encode(smartId),
                CarIcon.TRACK.uri(this)
            )
    }

    private fun buildMediaItemsForPlaylist(parentId: String): List<MediaItem> {
            val shortId = parentId.removePrefix(PLAYLIST_PREFIX)
            val playlistUri = playlistShortIds[shortId] ?: return emptyList()
            // Always loaded off the main thread (see shouldLoadChildrenAsync), so it can
            // re-link stale entries; songs tapped here then carry the corrected URIs.
            // Browse stays read-only: playing the playlist saves the fix.
            val songs = readPlaylistTracks(playlistUri, persist = false)
            val songIconUri = CarIcon.TRACK.uri(this)
            return buildSongListItems(songs, PLAYLIST_SHORT_PREFIX + shortId, songIconUri)
    }

    private fun buildMediaItemsForAlbum(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val album = Uri.decode(parentId.removePrefix(ALBUM_PREFIX))
            return buildSongListItems(mediaCacheService.songsForAlbum(album), ALBUM_PREFIX + Uri.encode(album), CarIcon.TRACK.uri(this))
    }

    private fun buildMediaItemsForAlbumLetter(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            return buildAlbumItems(
                filterByLetter(mediaCacheService.albums(), Uri.decode(parentId.removePrefix(ALBUM_LETTER_PREFIX)))
            )
    }

    private fun buildMediaItemsForGenre(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val genre = Uri.decode(parentId.removePrefix(GENRE_PREFIX))
            val songs = mediaCacheService.songsForGenre(genre)
            if (shouldBucketSongs(songs.size)) {
                return buildSongBucketItems(
                    songs,
                    GENRE_PREFIX + Uri.encode(genre),
                    GENRE_SONG_LETTER_PREFIX + Uri.encode(genre) + ":"
                )
            }
            return buildSongListItems(songs, GENRE_PREFIX + Uri.encode(genre), CarIcon.TRACK.uri(this))
    }

    private fun buildMediaItemsForGenreSongLetter(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val parts = parseBucketParts(parentId, GENRE_SONG_LETTER_PREFIX) ?: return emptyList()
            val genre = parts.first
            val letter = parts.second
            return buildSongLetterItems(
                GENRE_SONG_LETTER_PREFIX + Uri.encode(genre) + ":",
                letter,
                mediaCacheService.songsForGenre(genre)
            )
    }

    private fun buildMediaItemsForArtist(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val artist = Uri.decode(parentId.removePrefix(ARTIST_PREFIX))
            return buildSongListItems(mediaCacheService.songsForArtist(artist), ARTIST_PREFIX + Uri.encode(artist), CarIcon.TRACK.uri(this))
    }

    private fun buildMediaItemsForArtistLetter(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val letter = Uri.decode(parentId.removePrefix(ARTIST_LETTER_PREFIX))
            return buildCategoryListItems(
                filterByLetter(mediaCacheService.artists(), letter),
                ARTIST_PREFIX,
                buildArtistCounts(mediaCacheService.cachedMusicFiles),
                CarIcon.ARTISTS.uri(this)
            )
    }

    private fun buildMediaItemsForDecade(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val decade = Uri.decode(parentId.removePrefix(DECADE_PREFIX))
            val songs = mediaCacheService.songsForDecade(decade)
            if (shouldBucketSongs(songs.size)) {
                return buildSongBucketItems(
                    songs,
                    DECADE_PREFIX + Uri.encode(decade),
                    DECADE_SONG_LETTER_PREFIX + Uri.encode(decade) + ":"
                )
            }
            return buildSongListItems(songs, DECADE_PREFIX + Uri.encode(decade), CarIcon.TRACK.uri(this))
    }

    private fun buildMediaItemsForDecadeSongLetter(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val parts = parseBucketParts(parentId, DECADE_SONG_LETTER_PREFIX) ?: return emptyList()
            val decade = parts.first
            val letter = parts.second
            return buildSongLetterItems(
                DECADE_SONG_LETTER_PREFIX + Uri.encode(decade) + ":",
                letter,
                mediaCacheService.songsForDecade(decade)
            )
    }

    private fun buildMediaItemsForGenreLetter(parentId: String): List<MediaItem> {
            ensureMetadataIndexes()
            val letter = Uri.decode(parentId.removePrefix(GENRE_LETTER_PREFIX))
            return buildCategoryListItems(
                filterByLetter(mediaCacheService.genres(), letter),
                GENRE_PREFIX,
                iconUri = CarIcon.GENRES.uri(this)
            )
    }

    private fun buildMediaItemsForSongLetter(parentId: String): List<MediaItem> {
            val letter = Uri.decode(parentId.removePrefix(SONG_LETTER_PREFIX))
            return buildSongLetterItems(SONG_LETTER_PREFIX, letter, mediaCacheService.cachedMusicFiles)
    }

    private fun buildMediaItemsForId(parentId: String): List<MediaItem> {
        return when (parentId) {
            ROOT_ID -> buildRootItems()
            HOME_ID -> buildHomeItems()
            SONGS_ID -> buildSongsItems()
            SONGS_ALL_ID -> buildSongsAllItems()
            PLAYLISTS_ID -> buildPlaylistsItems()
            ALBUMS_ID -> buildAlbumsItems()
            GENRES_ID -> buildGenresItems()
            ARTISTS_ID -> buildArtistsItems()
            DECADES_ID -> buildDecadesItems()
            SEARCH_ID -> buildSearchItems()
            else -> mutableListOf()
        }
    }

    private fun buildRootItems(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(HOME_ID)
                    .setTitle("Home")
                    .setExtras(
                        bundleOfContentStyle(
                            MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                            MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                        )
                    )
                    .build(),
                MediaItem.FLAG_BROWSABLE
            )
        )
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(SEARCH_ID)
                    .setTitle("Search")
                    .build(),
                MediaItem.FLAG_BROWSABLE
            )
        )
        return items
    }

    private fun buildSongsItems(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        if (mediaCacheService.cachedMusicFiles.isNotEmpty()) {
            items.add(
                MediaItem(
                    MediaDescriptionCompat.Builder()
                        .setMediaId(ACTION_PLAY_ALL_PREFIX + SONGS_ID)
                        .setTitle("[Play All]")
                        .build(),
                    MediaItem.FLAG_PLAYABLE
                )
            )
            items.add(
                MediaItem(
                    MediaDescriptionCompat.Builder()
                        .setMediaId(ACTION_SHUFFLE_PREFIX + SONGS_ID)
                        .setTitle("[Shuffle]")
                        .build(),
                    MediaItem.FLAG_PLAYABLE
                )
            )
            items.add(
                MediaItem(
                    MediaDescriptionCompat.Builder()
                        .setMediaId(SONGS_ALL_ID)
                        .setTitle("Browse All Songs")
                        .setIconUri(CarIcon.SONGS.uri(this))
                        .build(),
                    MediaItem.FLAG_BROWSABLE
                )
            )
        }
        return items
    }

    private fun buildSongsAllItems(): List<MediaItem> {
        val titles = mediaCacheService.cachedMusicFiles.map { it.cleanTitle }
        return buildCategoryListItems(
            LetterBuckets.count(titles).keys.toList(),
            SONG_LETTER_PREFIX,
            iconUri = CarIcon.SONGS.uri(this)
        )
    }

    private fun buildPlaylistsItems(): List<MediaItem> {
        return playlistEntriesForBrowse(mediaCacheService.discoveredPlaylists).map { entry ->
            val description = MediaDescriptionCompat.Builder()
                .setMediaId(entry.mediaId)
                .setTitle(entry.title)
                .setIconUri(entry.icon.uri(this))
                .build()
            MediaItem(description, MediaItem.FLAG_BROWSABLE)
        }
    }

    private fun buildAlbumsItems(): List<MediaItem> {
        ensureMetadataIndexes()
        val albums = mediaCacheService.albums()
        if (albums.size <= ALBUM_BUCKET_THRESHOLD) return buildAlbumItems(albums)
        return buildCategoryListItems(
            LetterBuckets.count(albums).keys.toList(),
            ALBUM_LETTER_PREFIX,
            iconUri = CarIcon.ALBUMS.uri(this)
        )
    }

    private fun buildAlbumItems(albums: List<String>): List<MediaItem> =
        buildCategoryListItems(
            albums,
            ALBUM_PREFIX,
            buildAlbumCounts(mediaCacheService.cachedMusicFiles),
            CarIcon.ALBUMS.uri(this)
        )

    private fun buildGenresItems(): List<MediaItem> {
        ensureMetadataIndexes()
        return buildCategoryListItems(
            mediaCacheService.genres(),
            GENRE_PREFIX,
            buildGenreCounts(mediaCacheService.cachedFiles.filterNot(mediaCacheService::isHiddenFromLibrary)),
            CarIcon.GENRES.uri(this)
        )
    }

    private fun buildArtistsItems(): List<MediaItem> {
        ensureMetadataIndexes()
        return buildCategoryListItems(
            LetterBuckets.count(mediaCacheService.artists()).keys.toList(),
            ARTIST_LETTER_PREFIX,
            iconUri = CarIcon.ARTISTS.uri(this)
        )
    }

    private fun buildDecadesItems(): List<MediaItem> {
        ensureMetadataIndexes()
        return buildCategoryListItems(
            mediaCacheService.decades(),
            DECADE_PREFIX,
            buildDecadeCounts(mediaCacheService.cachedMusicFiles),
            CarIcon.DECADES.uri(this)
        )
    }

    private fun buildSearchItems(): List<MediaItem> {
        val history = readSearchHistory()
        if (history.isEmpty()) {
            return mutableListOf(
                MediaItem(
                    MediaDescriptionCompat.Builder()
                        .setMediaId("search_hint")
                        .setTitle("Use the search icon to search")
                        .build(),
                    MediaItem.FLAG_BROWSABLE
                )
            )
        }
        return history.map { query ->
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(SEARCH_QUERY_PREFIX + Uri.encode(query))
                    .setTitle(query)
                    .setSubtitle("Recent search")
                    .setIconUri(CarIcon.SONGS.uri(this))
                    .build(),
                MediaItem.FLAG_BROWSABLE
            )
        }
    }

    private fun buildMediaItemsForSearchQuery(parentId: String): List<MediaItem> {
        val query = Uri.decode(parentId.removePrefix(SEARCH_QUERY_PREFIX)).trim()
        if (query.isBlank()) return emptyList()
        val matches = mediaCacheService.searchFiles(query)
        if (matches.isEmpty()) {
            return listOf(
                MediaItem(
                    MediaDescriptionCompat.Builder()
                        .setMediaId("search_empty")
                        .setTitle("No results for \"$query\"")
                        .build(),
                    MediaItem.FLAG_BROWSABLE
                )
            )
        }
        return buildPlayAllShuffleItems(SEARCH_QUERY_PREFIX + Uri.encode(query)) +
            buildSongItems(matches, CarIcon.TRACK.uri(this))
    }
    internal fun buildMediaItems(parentId: String): List<MediaItem> {
        val start = SystemClock.elapsedRealtime()

        val prefixItems = buildMediaItemsForPrefix(parentId)
        if (prefixItems != null) {
            val elapsed = SystemClock.elapsedRealtime() - start
            Log.d("MyMusicService", "buildMediaItems($parentId) -> ${prefixItems.size} in ${elapsed}ms")
            return prefixItems
        }

        val items = buildMediaItemsForId(parentId)

        val elapsed = SystemClock.elapsedRealtime() - start
        Log.d("MyMusicService", "buildMediaItems($parentId) -> ${items.size} in ${elapsed}ms")
        return items
    }

    internal data class PlaylistBrowseEntry(
        val mediaId: String,
        val title: String,
        val icon: CarIcon
    )

    private fun rebuildPlaylistShortIds() {
        playlistShortIds.clear()
        uriToShortId.clear()
        for (playlist in mediaCacheService.discoveredPlaylists) {
            var shortId = playlistShortId(playlist.uriString)
            var attempt = 0
            while (playlistShortIds.containsKey(shortId) &&
                   playlistShortIds[shortId] != playlist.uriString) {
                attempt++
                shortId = playlistShortId(playlist.uriString + attempt)
            }
            playlistShortIds[shortId] = playlist.uriString
            uriToShortId[playlist.uriString] = shortId
        }
    }

    @VisibleForTesting
    internal fun playlistEntriesForBrowse(discoveredPlaylists: List<PlaylistInfo>): List<PlaylistBrowseEntry> {
        val discoveredEntries = discoveredPlaylists.map { playlist ->
            val shortId = uriToShortId[playlist.uriString]
                ?: playlistShortId(playlist.uriString)
            PlaylistBrowseEntry(
                mediaId = PLAYLIST_PREFIX + shortId,
                title = playlist.displayName.removeSuffix(".m3u"),
                icon = CarIcon.PLAYLISTS
            )
        }
        val moods = Mood.entries.filter {
            moodSongCount(mediaCacheService.moodCandidates, MoodRatings.scores.value, it) >= MIN_MOOD_SONGS
        }
        val smartEntries = (listOf(
            SMART_PLAYLIST_FAVORITES to "Favorites",
            SMART_PLAYLIST_FLAGGED to "Flagged",
            SMART_PLAYLIST_RECENTLY_ADDED to "Recently Added",
            SMART_PLAYLIST_MOST_PLAYED to "Most Played",
            SMART_PLAYLIST_NOT_HEARD_RECENTLY to "Haven't Heard In A While",
            SMART_PLAYLIST_CHRISTMAS to CHRISTMAS_PLAYLIST_TITLE,
            SMART_PLAYLIST_WORSHIP to WORSHIP_PLAYLIST_TITLE
        ) + moods.map { it.smartId to it.title }).map { smart ->
            PlaylistBrowseEntry(
                mediaId = SMART_PLAYLIST_PREFIX + Uri.encode(smart.first),
                title = smart.second,
                icon = smartPlaylistIcon(smart.first)
            )
        }
        return discoveredEntries + smartEntries
    }

    private fun filterByLetter(values: List<String>, letter: String): List<String> =
        values.filter { LetterBuckets.contains(letter, it) }.sorted()

    private fun filterSongsByLetter(songs: List<MediaFileInfo>, letter: String): List<MediaFileInfo> =
        songs.filter { LetterBuckets.contains(letter, it.cleanTitle) }

    private fun buildAlbumCounts(files: List<MediaFileInfo>): Map<String, Int> =
        files.groupingBy { file ->
            file.album?.ifBlank { null } ?: "Unknown Album"
        }.eachCount()

    private fun buildArtistCounts(files: List<MediaFileInfo>): Map<String, Int> =
        files.groupingBy { file ->
            file.artist?.ifBlank { null } ?: "Unknown Artist"
        }.eachCount()

    private fun buildGenreCounts(files: List<MediaFileInfo>): Map<String, Int> =
        files.groupingBy(::libraryGenreOf).eachCount()

    private fun buildPlayAllShuffleItems(listKey: String): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(ACTION_PLAY_ALL_PREFIX + listKey)
                    .setTitle("[Play All]")
                    .build(),
                MediaItem.FLAG_PLAYABLE
            )
        )
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(ACTION_SHUFFLE_PREFIX + listKey)
                    .setTitle("[Shuffle]")
                    .build(),
                MediaItem.FLAG_PLAYABLE
            )
        )
        return items
    }

    private fun buildSongBucketItems(
        songs: List<MediaFileInfo>,
        listKey: String,
        bucketPrefix: String
    ): List<MediaItem> {
        return buildPlayAllShuffleItems(listKey) +
            buildSongLetters(LetterBuckets.count(songs.map { it.cleanTitle }), bucketPrefix)
    }

    private fun buildSongLetters(counts: Map<String, Int>, bucketPrefix: String): List<MediaItem> =
        buildCategoryListItems(counts.keys.toList(), bucketPrefix, counts, CarIcon.SONGS.uri(this), LetterBuckets::title)

    /** The songs under one letter, or that letter split further if there are too many to send (#587). */
    private fun buildSongLetterItems(
        bucketPrefix: String,
        letter: String,
        allSongs: List<MediaFileInfo>
    ): List<MediaItem> {
        val songs = filterSongsByLetter(allSongs, letter)
        val smaller = LetterBuckets.split(songs.map { it.cleanTitle }, letter)
        return buildPlayAllShuffleItems(bucketPrefix + Uri.encode(letter)) +
            if (smaller != null) buildSongLetters(smaller, bucketPrefix)
            else buildSongItems(songs, CarIcon.TRACK.uri(this))
    }

    @VisibleForTesting
    internal fun parseBucketParts(value: String, prefix: String): Pair<String, String>? {
        if (!value.startsWith(prefix)) return null
        val payload = value.removePrefix(prefix)
        val parts = payload.split(":", limit = 2)
        if (parts.size < 2) return null
        return Uri.decode(parts[0]) to Uri.decode(parts[1])
    }

    @VisibleForTesting
    internal fun formatBucketTitle(value: String, prefix: String): String? {
        val parts = parseBucketParts(value, prefix) ?: return null
        return "${parts.first} • ${LetterBuckets.title(parts.second)}"
    }

    @VisibleForTesting
    internal fun shouldBucketSongs(count: Int): Boolean =
        count > SONG_BUCKET_THRESHOLD

    private fun buildDecadeCounts(files: List<MediaFileInfo>): Map<String, Int> =
        files.asSequence().filter(::inDecadeLists).groupingBy { file ->
            decadeLabelForYear(file.year)
        }.eachCount()

    private fun decadeLabelForYear(year: Int?): String {
        if (year == null || year <= 0) return "Unknown Decade"
        val decade = (year / 10) * 10
        return "${decade}s"
    }

    @VisibleForTesting
    internal fun tryBeginScan(): Boolean = scanGuard.compareAndSet(false, true)

    @VisibleForTesting
    internal fun endScan() {
        scanGuard.set(false)
    }

    private fun loadCachedTreeIfAvailable() {
        if (mediaCacheService.hasCachedFiles()) return
        // Claim the guard before any other work so two near-simultaneous callers
        // can never both pass and each build their own full-size cache (#382).
        if (!tryBeginScan()) return
        // Released in the finally below unless handedOffToCoroutine becomes true —
        // covers every early return *and* any unexpected exception in the
        // synchronous setup below, so the guard can never get stuck claimed.
        var handedOffToCoroutine = false
        try {
            val (uri, limit) = librarySource() ?: return
            val wholeDriveMode = uri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI

            folderArtCache.evictAll()
            folderArtNotFound.clear()

            handedOffToCoroutine = true
            serviceScope.launch {
                try {
                    val persisted = mediaCacheService.loadPersistedCache(this@MyMusicService, uri, limit)
                    val cacheLoadedFromDisk = persisted != null && persisted.files.isNotEmpty()
                    if (persisted != null) loadedLibraryScannedAt = persisted.scannedAt
                    // Index build is deferred until first browse (see ensureMetadataIndexes()).
                    if (!cacheLoadedFromDisk) {
                        var lastNotify = 0
                        val progress: (Int, Int) -> Unit = { songsFound, _ ->
                            if (songsFound - lastNotify >= 200) {
                                lastNotify = songsFound
                                notifyListChanged(SONGS_ALL_ID, "scan progress")
                            }
                        }
                        val scanStartedAt = System.currentTimeMillis()
                        if (wholeDriveMode) {
                            mediaCacheService.scanWholeDevice(this@MyMusicService, limit, progress)
                        } else {
                            mediaCacheService.scanDirectory(
                                ScanContext(
                                    context = this@MyMusicService,
                                    treeUri = uri,
                                    maxFiles = limit,
                                    onProgress = progress
                                )
                            )
                            mediaCacheService.enrichGenresFromMediaStore(this@MyMusicService)
                        }
                        loadedLibraryScannedAt =
                            mediaCacheService.persistCache(this@MyMusicService, uri, limit, scanStartedAt)
                    }
                } finally {
                    endScan()
                    onLibraryLoaded()
                }
            }
        } finally {
            if (!handedOffToCoroutine) endScan()
        }
    }

    /** Applies a new Christmas setting from the phone, and refreshes every list it changes. */
    @VisibleForTesting
    internal fun applyChristmasVisibility(visibility: ChristmasVisibility) {
        christmasVisibility = visibility
        refreshLibraryHiding()
    }

    /** Applies a new worship setting from the phone, and refreshes every list it changes. */
    @VisibleForTesting
    internal fun applyWorshipVisibility(visibility: WorshipVisibility) {
        worshipVisibility = visibility
        refreshLibraryHiding()
    }

    private fun libraryHidingForToday(): LibraryHiding {
        val date = today()
        return LibraryHiding(
            christmas = shouldHideChristmas(christmasVisibility, date),
            worship = shouldHideWorship(worshipVisibility, date)
        )
    }

    /**
     * Hides or shows Christmas and worship songs for today's date (#546, #548), so the season
     * or Sunday starting or ending takes effect without a restart. Returns whether that
     * changed anything.
     */
    @VisibleForTesting
    internal fun refreshLibraryHiding(): Boolean {
        val hiding = libraryHidingForToday()
        if (mediaCacheService.hiding == hiding) return false
        mediaCacheService.hiding = hiding
        notifyLibraryListsChanged()
        return true
    }

    /**
     * Tells Android Auto to fetch a list again, logging why. Compare with the onLoadChildren log
     * line to see whether a list was refreshed while it was open (#570).
     */
    private fun notifyListChanged(parentId: String, reason: String) {
        browseLog.add(
            "notifyChildrenChanged(${listIdForLog(parentId)}) reason=$reason " +
                "lastBrowsed=${lastBrowseParentId?.let(::listIdForLog)}"
        )
        notifyChildrenChanged(parentId)
    }

    private fun notifyLibraryListsChanged() {
        notifyListChanged(ROOT_ID, "hidden songs changed")
        notifyListChanged(HOME_ID, "hidden songs changed")
        notifyListChanged(SONGS_ID, "hidden songs changed")
        notifyListChanged(SONGS_ALL_ID, "hidden songs changed")
        notifyListChanged(PLAYLISTS_ID, "hidden songs changed")
        notifyListChanged(ALBUMS_ID, "hidden songs changed")
        notifyListChanged(GENRES_ID, "hidden songs changed")
        notifyListChanged(ARTISTS_ID, "hidden songs changed")
        notifyListChanged(DECADES_ID, "hidden songs changed")
        // Lists inside those, which the car may be showing: the smart playlists and the
        // list it last opened (an album, genre, letter and so on).
        for (smartId in SMART_PLAYLISTS_LEAVING_OUT_HIDDEN) {
            notifyListChanged(SMART_PLAYLIST_PREFIX + Uri.encode(smartId), "hidden songs changed")
        }
        lastBrowseParentId?.let { notifyListChanged(it, "hidden songs changed") }
    }

    @VisibleForTesting
    internal suspend fun onLibraryLoaded() {
        resolvePendingQueueIfNeeded()
        refreshQueueMetadata()
        mainHandler.post { publishRestoredState() }
        rebuildPlaylistShortIds()
        deliverPendingResults()
        // Worked out here, off the main thread, so opening Playlists in the car doesn't wait for it.
        mediaCacheService.moodCandidates
        notifyListChanged(ROOT_ID, "library loaded")
        notifyListChanged(HOME_ID, "library loaded")
        notifyListChanged(SONGS_ID, "library loaded")
        notifyListChanged(PLAYLISTS_ID, "library loaded")
        notifyListChanged(ALBUMS_ID, "library loaded")
        notifyListChanged(GENRES_ID, "library loaded")
        notifyListChanged(ARTISTS_ID, "library loaded")
        notifyListChanged(DECADES_ID, "library loaded")
        MoodRatings.rateLibrary(this, mediaCacheService.cachedFiles)
        if (refreshPending) {
            refreshPending = false
            refreshLibraryFromCache()
        }
    }

    /** Scores came in, so a mood playlist may have appeared or have different songs (#578). */
    private fun notifyMoodPlaylistsChanged() {
        notifyListChanged(PLAYLISTS_ID, "moods rated")
        for (mood in Mood.entries) {
            notifyListChanged(SMART_PLAYLIST_PREFIX + Uri.encode(mood.smartId), "moods rated")
        }
    }

    /**
     * The phone asks for this after it scans a library too big to send. With nothing loaded,
     * load as usual. Otherwise reload from the saved cache only if the phone has saved a newer
     * scan than the one in memory; never rescan here, the phone just did.
     */
    @VisibleForTesting
    internal fun refreshLibraryFromCache() {
        if (!mediaCacheService.hasCachedFiles()) {
            // A load already running may have read the cache before the phone saved this scan.
            if (isScanning) refreshPending = true
            loadCachedTreeIfAvailable()
            return
        }
        val (uri, limit) = librarySource() ?: return
        serviceScope.launch {
            // Checked before claiming the scan guard: while it's held, browse requests wait for
            // a load, so a refresh with nothing newer must not hold it.
            val savedAt = mediaCacheService.persistedScannedAt(this@MyMusicService) ?: return@launch
            if (savedAt <= loadedLibraryScannedAt) return@launch
            // A load already running may have read the cache before the phone saved this scan,
            // so check again once it finishes.
            if (!tryBeginScan()) {
                refreshPending = true
                return@launch
            }
            try {
                // The old library stays in place until the new one is swapped in: search doesn't
                // wait for the guard, and voice search would start its own load on an empty
                // cache (#382).
                val persisted = mediaCacheService.loadPersistedCache(this@MyMusicService, uri, limit)
                if (persisted != null && persisted.files.isNotEmpty()) {
                    loadedLibraryScannedAt = persisted.scannedAt
                    Log.i("MyMusicService", "Reloaded library from saved scan at $savedAt (${persisted.files.size} files)")
                }
            } finally {
                endScan()
                onLibraryLoaded()
            }
        }
    }

    /**
     * The library's source and limit from the phone's settings, or null if unreadable. Read from
     * standard prefs: the activity always writes there, but getPrefs() may return encrypted prefs
     * (which can be stale after settings changes).
     */
    private fun librarySource(): Pair<Uri, Int>? {
        val standardPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val limit = standardPrefs.getInt(KEY_SCAN_LIMIT, MediaCacheService.MAX_CACHE_SIZE)
        if (standardPrefs.getBoolean(KEY_SCAN_WHOLE_DRIVE, false)) {
            return MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to limit
        }
        val parsed = Uri.parse(standardPrefs.getString(KEY_TREE_URI, null) ?: return null)
        val hasPermission = contentResolver.persistedUriPermissions.any {
            it.uri == parsed && it.isReadPermission
        }
        return if (hasPermission) parsed to limit else null
    }

    private fun deliverPendingResults() {
        val pending: Map<String, List<MediaBrowserServiceCompat.Result<MutableList<MediaItem>>>> =
            synchronized(pendingResults) {
                val copy = pendingResults.mapValues { it.value.toList() }
                pendingResults.clear()
                copy
            }

        for ((parentId, results) in pending) {
            sendList(parentId, buildMarkedItems(parentId)) { items ->
                results.forEach { it.sendResult(items.toMutableList()) }
            }
        }
    }

    private fun needsMetadataIndexes(parentId: String): Boolean =
        parentId == ALBUMS_ID || parentId == GENRES_ID ||
            parentId == ARTISTS_ID || parentId == DECADES_ID ||
            parentId.startsWith(ALBUM_PREFIX) || parentId.startsWith(GENRE_PREFIX) ||
            parentId.startsWith(ARTIST_PREFIX) || parentId.startsWith(DECADE_PREFIX) ||
            parentId.startsWith(ARTIST_LETTER_PREFIX) || parentId.startsWith(GENRE_LETTER_PREFIX) ||
            parentId.startsWith(ALBUM_LETTER_PREFIX) ||
            parentId.startsWith(GENRE_SONG_LETTER_PREFIX) || parentId.startsWith(DECADE_SONG_LETTER_PREFIX)

    internal fun parentRequiresLoadedCache(parentId: String): Boolean {
        // Cache-independent: these screens render purely from static data,
        // so they MUST respond even while the service is loading its cache.
        // Returning a Result.detach() for the root tree past Android Auto's
        // onLoadChildren timeout causes "MyMediaPlayer doesn't seem to be
        // working at the moment."
        return when (parentId) {
            ROOT_ID, SEARCH_ID, HOME_ID -> false
            else -> true
        }
    }

    internal fun shouldLoadChildrenAsync(parentId: String, hasIndexes: Boolean): Boolean =
        parentId.startsWith(PLAYLIST_PREFIX) || (needsMetadataIndexes(parentId) && !hasIndexes)

    private fun ensureMetadataIndexes() {
        if (mediaCacheService.hasAlbumArtistIndexes()) return
        val start = SystemClock.elapsedRealtime()
        mediaCacheService.buildAlbumArtistIndexesFromCache()
        val elapsed = SystemClock.elapsedRealtime() - start
        Log.d("MyMusicService", "buildAlbumArtistIndexesFromCache() in ${elapsed}ms")
    }

    /**
     * Reads a saved playlist, re-linking entries whose MediaStore IDs changed (#536).
     * [persist] saves the fix back to the file; browse passes false so it stays read-only.
     */
    private fun readPlaylistTracks(playlistUri: String, persist: Boolean = true): List<MediaFileInfo> =
        enrichFromCache(
            playlistService.readPlaylistRelinked(
                this,
                Uri.parse(playlistUri),
                mediaCacheService.cachedFiles,
                persist = persist
            )
        )

    /** Swaps each playlist entry for its cached copy (full metadata), one lookup per entry. */
    private fun enrichFromCache(files: List<MediaFileInfo>): List<MediaFileInfo> =
        files.map { file -> mediaCacheService.getFileByUri(file.uriString) ?: file }

    private fun enrichWithMetadata(fileInfo: MediaFileInfo): MediaFileInfo {
        val runtimeMetadata = MediaMetadataHelper.extractMetadata(this, fileInfo.uriString)
        return if (runtimeMetadata != null) {
            fileInfo.copy(
                title = runtimeMetadata.title?.takeIf { it.isNotBlank() } ?: fileInfo.title,
                artist = runtimeMetadata.artist?.takeIf { it.isNotBlank() } ?: fileInfo.artist,
                album = runtimeMetadata.album?.takeIf { it.isNotBlank() } ?: fileInfo.album
            )
        } else fileInfo
    }

    private fun prepareAnnouncementsForTrackStart(enrichedFileInfo: MediaFileInfo) {
        mainHandler.removeCallbacks(endOfTrackPreGeneration)
        announcementTrack = enrichedFileInfo
        announcementPreGenerator?.prepareTrackStart(enrichedFileInfo, trackVoiceIntroEnabled)
    }

    /**
     * While playing, arranges for the outro and the next intro to be generated
     * [PRE_GENERATE_BEFORE_END_MS] before the track ends, rather than when it starts, so tracks
     * that are skipped don't use up the cloud voice's quota.
     */
    private fun scheduleEndOfTrackPreGeneration(state: Int, positionMs: Long) {
        mainHandler.removeCallbacks(endOfTrackPreGeneration)
        if (state != PlaybackStateCompat.STATE_PLAYING) return
        if (!trackVoiceIntroEnabled && !trackVoiceOutroEnabled) return
        val player = mediaPlayer ?: return
        val durationMs = runCatching { player.duration.toLong() }.getOrDefault(0L)
        // Without a length there is no "near the end"; generating now would spend quota on a
        // song that may be skipped. The announcement then falls back to on-device TTS.
        if (durationMs <= 0L) return
        val delayMs = (durationMs - positionMs - PRE_GENERATE_BEFORE_END_MS).coerceAtLeast(0L)
        mainHandler.postDelayed(endOfTrackPreGeneration, delayMs)
    }

    private fun preGenerateForTrackEnd() {
        val current = announcementTrack ?: return
        val next = peekNextQueueTrack()
        serviceScope.launch(metadataDispatcher) {
            val enrichedNext = next?.let { enrichWithMetadata(it) }
            mainHandler.post {
                if (announcementTrack !== current) return@post
                announcementPreGenerator?.prepareTrackEnd(
                    current, enrichedNext, trackVoiceIntroEnabled, trackVoiceOutroEnabled
                )
            }
        }
    }

    @VisibleForTesting
    internal fun scheduledAnnouncementsForTesting(): Set<Pair<String, Boolean>> =
        announcementPreGenerator?.scheduledForTesting().orEmpty()

    private fun prepareAndStartMediaPlayer(fileInfo: MediaFileInfo) {
        val player = MediaPlayer()
        // Reading the song's tags can be slow, so it happens off the main thread while the player
        // prepares (#518 point 8). The song starts once both are done. Both run on the main thread.
        var enrichedFileInfo: MediaFileInfo? = null
        var prepared = false
        var startsPartway = false
        fun startWhenReady() {
            val enriched = enrichedFileInfo ?: return
            if (!prepared || mediaPlayer !== player) return
            serviceScope.launch {
                updateMetadata(enriched)
            }
            maybeSpeakTrackIntroThenStart(enriched, player, startsPartway)
        }
        try {
            val uri = Uri.parse(fileInfo.uriString)
            player.apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setWakeMode(this@MyMusicService, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@MyMusicService, uri)
                setOnPreparedListener {
                    consecutivePlaybackErrors = 0
                    clearMissingRun()
                    val pending = pendingResumePositionMs
                    if (pending != null && pending > 0L) {
                        startsPartway = runCatching { seekTo(pending.toInt()) }.isSuccess
                    }
                    pendingResumePositionMs = null
                    unduckIfNeeded()
                    prepared = true
                    startWhenReady()
                }
                setOnCompletionListener {
                    holdWakeLockBetweenSongs()
                    val finished = enrichedFileInfo ?: fileInfo
                    Log.d("MyMusicService", "Track completed: ${finished.cleanTitle}, calling maybeSpeakTrackFinished")
                    maybeSpeakTrackFinishedThenAdvance(finished)
                }
                setOnErrorListener { _, what, extra ->
                    Log.e(
                        "MyMusicService",
                        "MediaPlayer error what=$what extra=$extra for ${fileInfo.displayName}"
                    )
                    releaseMediaPlayer()
                    abandonAudioFocus()
                    handlePlaybackError("Playback error for ${fileInfo.displayName}")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
            startPending = true
            pausedBeforeStart = false
            serviceScope.launch(metadataDispatcher) {
                val enriched = enrichWithMetadata(fileInfo)
                mainHandler.post {
                    if (mediaPlayer !== player) return@post
                    enrichedFileInfo = enriched
                    prepareAnnouncementsForTrackStart(enriched)
                    startWhenReady()
                }
            }
        } catch (e: Exception) {
            handleMediaPlayerSetupError(e, player, fileInfo)
        }
    }

    private fun handleMediaPlayerSetupError(e: Exception, player: MediaPlayer, fileInfo: MediaFileInfo) {
        val missing = e is java.io.FileNotFoundException ||
            (e is java.io.IOException && isFileMissing(this, Uri.parse(fileInfo.uriString)))
        if (missing) {
            try { player.release() } catch (_: Exception) {}
            mediaPlayer = null
            handleMissingTrack(fileInfo)
            return
        }
        val (errorMsg, logMsg) = when (e) {
            is SecurityException -> "Permission denied: ${fileInfo.displayName}" to "Permission denied for ${fileInfo.displayName}"
            is java.io.IOException -> "Cannot read: ${fileInfo.displayName}" to "IO error for ${fileInfo.displayName}"
            is IllegalArgumentException -> "Invalid file: ${fileInfo.displayName}" to "Invalid URI for ${fileInfo.displayName}"
            else -> "Cannot play: ${fileInfo.displayName}" to "Unexpected error for ${fileInfo.displayName}"
        }
        Log.e("MyMusicService", logMsg, e)
        try { player.release() } catch (_: Exception) {}
        mediaPlayer = null
        abandonAudioFocus()
        handlePlaybackError(errorMsg)
    }

    /**
     * The song's file has gone (#535). Plays its re-synced copy if the library has exactly one,
     * otherwise drops it from the queue and moves on, without counting it as a playback error.
     * The first song of a run of missing songs is announced when voice intros are on. Stops with
     * an error only once nothing is left to play.
     */
    private fun handleMissingTrack(fileInfo: MediaFileInfo) {
        missingRunUris += fileInfo.uriString
        val queueIndex = currentQueueIndex.takeIf {
            playlistQueue.getOrNull(it)?.uriString == fileInfo.uriString
        }
        val replacement = findMissingTrackReplacement(fileInfo)
        if (replacement != null) {
            Log.w(
                "MyMusicService",
                "Missing file, playing re-linked copy: ${fileInfo.displayName} " +
                    "(${fileInfo.uriString} -> ${replacement.uriString})"
            )
            if (queueIndex != null) {
                playlistQueue = playlistQueue.toMutableList().also { it[queueIndex] = replacement }
                updateSessionQueue()
            }
            scheduleMissingSkip(notice = null) { playTrack(replacement) }
            return
        }
        Log.w("MyMusicService", "Missing file, skipping: ${fileInfo.displayName} (${fileInfo.uriString})")
        if (queueIndex == null) {
            // Not the queue's current song, so there's no entry to drop: move on as for any
            // failed song.
            handlePlaybackError("File missing: ${fileInfo.displayName}")
            return
        }
        val next = dropMissingFromQueue(queueIndex)
        if (next == null) {
            Log.w("MyMusicService", "Nothing left to play after missing file ${fileInfo.displayName}")
            clearMissingRun()
            updatePlaybackState(
                PlaybackStateCompat.STATE_ERROR,
                errorMessage = "File missing: ${fileInfo.displayName}"
            )
            teardownPlayer()
            releaseStartedService()
            consecutivePlaybackErrors = 0
            return
        }
        val notice = if (trackVoiceIntroEnabled && !missingNoticeGiven) {
            missingNoticeGiven = true
            buildMissingAnnouncement(fileInfo.cleanTitle)
        } else {
            null
        }
        scheduleMissingSkip(notice) { playTrack(next) }
    }

    /**
     * The library's only other copy of [missing] with the same file name (and size, when both
     * are known), as left by a re-sync that gave the file a new ID. Null when there is none,
     * more than one, or it has already failed in this run.
     */
    private fun findMissingTrackReplacement(missing: MediaFileInfo): MediaFileInfo? =
        mediaCacheService.filesNamed(missing.displayName)
            .filter { candidate ->
                candidate.uriString != missing.uriString &&
                    (candidate.sizeBytes <= 0L || missing.sizeBytes <= 0L ||
                        candidate.sizeBytes == missing.sizeBytes)
            }
            .singleOrNull()
            ?.takeIf { it.uriString !in missingRunUris }

    /**
     * Removes the missing song at [index] from the queue and returns the song to play instead,
     * wrapping like an error skip under Repeat All, or null when the queue has nothing left.
     */
    private fun dropMissingFromQueue(index: Int): MediaFileInfo? {
        val remaining = playlistQueue.toMutableList().apply { removeAt(index) }
        playlistQueue = remaining
        val next = when {
            remaining.isEmpty() -> {
                currentQueueIndex = -1
                null
            }
            index < remaining.size -> {
                currentQueueIndex = index
                remaining[index]
            }
            repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL && trackCompletedSinceErrorWrap -> {
                trackCompletedSinceErrorWrap = false
                currentQueueIndex = remaining.lastIndex
                beginNewPass()
                playlistQueue[currentQueueIndex]
            }
            else -> {
                currentQueueIndex = remaining.lastIndex
                null
            }
        }
        updateSessionQueue()
        return next
    }

    /**
     * Runs [action] after speaking [notice], or straight away when there is none. Posted, so a
     * long run of missing songs doesn't nest calls. Pause, stop or a new song cancels it.
     */
    private fun scheduleMissingSkip(notice: String?, action: () -> Unit) {
        missingSkipPending = true
        val generation = ++missingSkipGeneration
        val proceed: () -> Unit = {
            mainHandler.post {
                if (missingSkipPending && missingSkipGeneration == generation) {
                    missingSkipPending = false
                    action()
                }
            }
        }
        if (notice == null) {
            proceed()
        } else {
            speakWithTts(notice, guardAnnouncementCompletion(proceed))
        }
    }

    /**
     * Cancels a pending move on from a missing song, and its notice; true if there was one.
     * Separate from [clearPendingIntro], which the notice's own timeout calls before carrying on.
     */
    private fun cancelMissingSkip(): Boolean {
        missingSkipGeneration++
        if (!missingSkipPending) return false
        missingSkipPending = false
        clearPendingIntro()
        return true
    }

    private fun clearMissingRun() {
        missingRunUris.clear()
        missingNoticeGiven = false
    }

    private fun buildMissingAnnouncement(title: String): String =
        """<speak><emphasis level="moderate">${title.toSsmlSafe()}</emphasis> is missing.<break time="150ms"/> Skipping.</speak>"""

    private fun playTrack(fileInfo: MediaFileInfo) {
        audioFocusRetryCount = 0
        queueFinished = false
        startTrack(fileInfo)
    }

    /** Like [playTrack] but keeps the audio-focus retry count, for retries of the same track. */
    private fun startTrack(fileInfo: MediaFileInfo) {
        holdWakeLockBetweenSongs()
        cancelMissingSkip()
        clearPendingIntro()
        cancelAudioFocusWait()
        releaseMediaPlayer()
        val focusResult = requestAudioFocusResult()
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            waitForAudioFocus(
                fileInfo,
                delayed = focusResult == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
            )
            return
        }

        currentFileInfo = fileInfo
        currentMediaId = fileInfo.uriString
        savePlaybackSnapshot()

        // The previous song's end-of-track generation is no longer wanted; this song's
        // announcements are prepared once its tags are read.
        mainHandler.removeCallbacks(endOfTrackPreGeneration)
        announcementTrack = null
        prepareAndStartMediaPlayer(fileInfo)
    }

    private class UnrecordedPlay(val player: MediaPlayer, val uriString: String, val startsPartway: Boolean)

    /** The song that's ready to play but hasn't started yet, until its play is recorded (#585). */
    private var unrecordedPlay: UnrecordedPlay? = null

    /** Records the play when [player] first starts, and not when it's resumed after a pause. */
    private fun recordPlayOnce(player: MediaPlayer) {
        val play = unrecordedPlay?.takeIf { it.player === player } ?: return
        unrecordedPlay = null
        serviceScope.launch {
            PlayHistory.record(this@MyMusicService, play.uriString, play.startsPartway)
        }
    }

    private fun maybeSpeakTrackIntroThenStart(
        fileInfo: MediaFileInfo,
        preparedPlayer: MediaPlayer,
        startsPartway: Boolean
    ) {
        unrecordedPlay = UnrecordedPlay(preparedPlayer, fileInfo.uriString, startsPartway)
        val onComplete: () -> Unit = {
            mainHandler.post {
                if (mediaPlayer !== preparedPlayer) return@post
                startPending = false
                // Paused while it was getting ready: it stays prepared, and Play starts it.
                if (pausedBeforeStart) {
                    pausedBeforeStart = false
                    releaseWakeLockBetweenSongs()
                    return@post
                }
                runCatching {
                    preparedPlayer.start()
                    updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
                    recordPlayOnce(preparedPlayer)
                    savePlaybackSnapshot()
                }.onFailure { error ->
                    Log.w("MyMusicService", "Failed to start playback after intro", error)
                }
                // Started or not, the gap is over: a playing player holds its own wake lock.
                releaseWakeLockBetweenSongs()
            }
        }
        if (!trackVoiceIntroEnabled || pausedBeforeStart) {
            onComplete()
            return
        }
        val finish = guardAnnouncementCompletion(onComplete)
        val title = fileInfo.cleanTitle
        val artist = fileInfo.artist?.takeIf { it.isNotBlank() }
        val job = serviceScope.launch {
            val ready = announcementPreGenerator?.getReadyAudio(fileInfo, isIntro = true)
            mainHandler.post {
                if (!isCurrentAnnouncement(finish)) return@post
                showAnnouncementSourceIfDebugging("intro", ready)
                if (ready is AnnouncementPreGenerator.ReadyResult.Ready) {
                    playAnnouncementFile(ready.announcement.file, finish)
                } else {
                    speakWithTts(buildIntroAnnouncement(artist, title), finish)
                }
            }
        }
        announcementJobRef.set(job)
    }

    private fun showAnnouncementSourceIfDebugging(kind: String, ready: AnnouncementPreGenerator.ReadyResult?) {
        val message = announcementSourceMessage(kind, ready)
        Log.d("MyMusicService", message)
        if (debugCloudAnnouncementsEnabled) {
            Toast.makeText(this@MyMusicService, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun maybeSpeakTrackFinishedThenAdvance(fileInfo: MediaFileInfo) {
        val onComplete: () -> Unit = {
            mainHandler.post {
                // Paused, or another song was started, since the outro ended.
                if (!outroPending) return@post
                outroPending = false
                onTrackCompleted()
            }
        }
        outroPending = true
        if (!trackVoiceOutroEnabled) {
            Log.d("MyMusicService", "Track outro disabled, skipping")
            onComplete()
            return
        }
        val finish = guardAnnouncementCompletion(onComplete)
        Log.d("MyMusicService", "Track outro enabled, getting pre-generated audio for: ${fileInfo.cleanTitle}")
        val title = fileInfo.cleanTitle
        val artist = fileInfo.artist?.takeIf { it.isNotBlank() }
        val job = serviceScope.launch {
            val ready = announcementPreGenerator?.getReadyAudio(fileInfo, isIntro = false)
            mainHandler.post {
                if (!isCurrentAnnouncement(finish)) return@post
                showAnnouncementSourceIfDebugging("outro", ready)
                if (ready is AnnouncementPreGenerator.ReadyResult.Ready) {
                    playAnnouncementFile(ready.announcement.file, finish)
                } else {
                    speakWithTts(buildOutroAnnouncement(artist, title), finish)
                }
            }
        }
        announcementJobRef.set(job)
    }

    /** Plays a pre-generated audio file for an announcement, then calls [onComplete]. */
    private fun playAnnouncementFile(file: File, onComplete: () -> Unit) {
        releaseAnnouncementPlayer()
        val player = MediaPlayer()
        runCatching {
            player.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            player.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            player.setDataSource(file.absolutePath)
            player.setOnCompletionListener {
                releaseAnnouncementPlayer()
                onComplete()
            }
            player.setOnErrorListener { _, _, _ ->
                releaseAnnouncementPlayer()
                onComplete()
                true
            }
            player.prepare()
            player.start()
            announcementPlayer = player
        }.onFailure {
            runCatching { player.release() }
            onComplete()
        }
    }

    private fun releaseAnnouncementPlayer() {
        runCatching { announcementPlayer?.release() }
        announcementPlayer = null
    }

    /** Speaks [ssml] via Android TTS, calling [onComplete] when done or on error. */
    private fun speakWithTts(ssml: String, onComplete: () -> Unit) {
        ensureTextToSpeechInitialized()
        val tts = textToSpeech
        if (!ttsReady || tts == null) {
            onComplete()
            return
        }
        val utteranceId = "announcement_${SystemClock.elapsedRealtime()}"
        val action = PendingSpeechAction(utteranceId, onComplete)
        pendingSpeechAction.set(action)
        val result = tts.speak(ssml, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
        if (result == TextToSpeech.ERROR) {
            if (pendingSpeechAction.compareAndSet(action, null)) {
                onComplete()
            }
        }
    }

    private fun buildIntroAnnouncement(artist: String?, title: String): String {
        val t = title.toSsmlSafe()
        val templates = if (artist != null) {
            val a = artist.toSsmlSafe()
            listOf(
                """<speak>Now playing <emphasis level="moderate">$t</emphasis><break time="150ms"/> by $a.</speak>""",
                """<speak>Up next,<break time="100ms"/> <emphasis level="moderate">$t</emphasis> from $a.</speak>""",
                """<speak>Here comes <emphasis level="moderate">$t</emphasis><break time="100ms"/> by $a.</speak>""",
                """<speak>Let's hear <emphasis level="moderate">$t</emphasis><break time="100ms"/> by $a.</speak>""",
                """<speak>Coming up,<break time="100ms"/> <emphasis level="moderate">$t</emphasis> from $a.</speak>""",
                """<speak>This is <emphasis level="moderate">$t</emphasis><break time="100ms"/> by $a.</speak>"""
            )
        } else {
            listOf(
                """<speak>Now playing <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>Up next,<break time="100ms"/> <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>Here comes <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>Let's hear <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>Coming up,<break time="100ms"/> <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>This is <emphasis level="moderate">$t</emphasis>.</speak>"""
            )
        }
        val (pickedIndex, pickedTemplate) = pickTemplate(templates, lastIntroTemplateIndex)
        lastIntroTemplateIndex = pickedIndex
        return pickedTemplate
    }

    private fun buildOutroAnnouncement(artist: String?, title: String): String {
        val t = title.toSsmlSafe()
        val templates = if (artist != null) {
            val a = artist.toSsmlSafe()
            listOf(
                """<speak>That was <emphasis level="moderate">$t</emphasis><break time="100ms"/> by $a.</speak>""",
                """<speak>You just heard <emphasis level="moderate">$t</emphasis><break time="100ms"/> from $a.</speak>""",
                """<speak>That was <emphasis level="moderate">$t</emphasis> by $a<break time="100ms"/> just now.</speak>""",
                """<speak>We just finished <emphasis level="moderate">$t</emphasis><break time="100ms"/> by $a.</speak>""",
                """<speak>That wraps up <emphasis level="moderate">$t</emphasis><break time="100ms"/> from $a.</speak>""",
                """<speak>Recently played:<break time="150ms"/> <emphasis level="moderate">$t</emphasis> by $a.</speak>"""
            )
        } else {
            listOf(
                """<speak>That was <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>You just heard <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>That was <emphasis level="moderate">$t</emphasis><break time="100ms"/> just now.</speak>""",
                """<speak>We just finished <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>That wraps up <emphasis level="moderate">$t</emphasis>.</speak>""",
                """<speak>Recently played:<break time="150ms"/> <emphasis level="moderate">$t</emphasis>.</speak>"""
            )
        }
        val (pickedIndex, pickedTemplate) = pickTemplate(templates, lastOutroTemplateIndex)
        lastOutroTemplateIndex = pickedIndex
        return pickedTemplate
    }

    private fun pickTemplate(templates: List<String>, previousIndex: Int): Pair<Int, String> {
        if (templates.isEmpty()) return -1 to ""
        if (templates.size == 1) return 0 to templates[0]
        var index = secureRandom.nextInt(templates.size)
        if (index == previousIndex) {
            index = (index + 1 + secureRandom.nextInt(templates.size - 1)) % templates.size
        }
        return index to templates[index]
    }

    private fun ensureTextToSpeechInitialized() {
        if (StorageProfile.isDemo || ttsReady || ttsInitializing) return
        if (textToSpeech != null && !ttsReady) {
            runCatching { textToSpeech?.shutdown() }
            textToSpeech = null
        }
        ttsInitializing = true
        textToSpeech = TextToSpeech(this) { status ->
            ttsInitializing = false
            if (status != TextToSpeech.SUCCESS) {
                ttsReady = false
                return@TextToSpeech
            }
            val tts = textToSpeech ?: return@TextToSpeech
            val locale = java.util.Locale.getDefault()
            val result = tts.setLanguage(locale)
            ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                result != TextToSpeech.LANG_NOT_SUPPORTED
            if (ttsReady) {
                tts.setSpeechRate(TTS_SPEECH_RATE)
                tts.setPitch(TTS_PITCH)
                selectNaturalVoiceIfAvailable(tts, locale)
            }
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit

                override fun onDone(utteranceId: String?) {
                    runPendingSpeechCompletion(utteranceId)
                }

                override fun onError(utteranceId: String?) {
                    runPendingSpeechCompletion(utteranceId)
                }

                // Called when an utterance is flushed or stopped; a deliberate stop from
                // clearPendingIntro() clears pendingSpeechAction first, so it won't advance.
                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    runPendingSpeechCompletion(utteranceId)
                }
            })
        }
    }

    private fun runPendingSpeechCompletion(utteranceId: String?) {
        if (utteranceId.isNullOrBlank()) return
        val action = pendingSpeechAction.get() ?: return
        if (action.utteranceId != utteranceId) return
        if (pendingSpeechAction.compareAndSet(action, null)) {
            action.onComplete.invoke()
        }
    }

    private fun selectNaturalVoiceIfAvailable(tts: TextToSpeech, locale: java.util.Locale) {
        val current = tts.voice
        val candidates = tts.voices?.filter { voice ->
            val vLocale = voice.locale ?: return@filter false
            if (!vLocale.language.equals(locale.language, ignoreCase = true)) return@filter false
            if (voice.features?.contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED) == true) {
                return@filter false
            }
            true
        }.orEmpty()
        if (candidates.isEmpty()) return
        val best = candidates.maxWithOrNull(
            compareBy<android.speech.tts.Voice>({ it.quality }, { -it.latency })
        ) ?: return
        if (current?.name == best.name) return
        runCatching { tts.voice = best }
    }

    private fun String.toSsmlSafe(): String = this
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")

    /**
     * Wraps an announcement's [onComplete] so it runs at most once, and runs anyway after
     * [ANNOUNCEMENT_TIMEOUT_MS] if the cloud audio or TTS engine never reports finishing
     * (#518). [clearPendingIntro] cancels the timeout when the announcement is abandoned.
     */
    @VisibleForTesting
    internal fun guardAnnouncementCompletion(onComplete: () -> Unit): () -> Unit {
        val token = Any()
        val done = AtomicBoolean(false)
        val finish: () -> Unit = {
            if (done.compareAndSet(false, true)) {
                mainHandler.removeCallbacksAndMessages(token)
                onComplete()
            }
        }
        announcementTimeoutToken.getAndSet(token)?.let { mainHandler.removeCallbacksAndMessages(it) }
        pendingAnnouncementFinish.set(finish)
        mainHandler.postAtTime(
            {
                if (isCurrentAnnouncement(finish)) {
                    Log.w("MyMusicService", "Announcement did not finish within ${ANNOUNCEMENT_TIMEOUT_MS}ms, continuing")
                    skipPendingAnnouncement()
                }
            },
            token,
            SystemClock.uptimeMillis() + ANNOUNCEMENT_TIMEOUT_MS
        )
        return finish
    }

    /** False once [finish]'s announcement has been abandoned or replaced, so it mustn't start speaking. */
    private fun isCurrentAnnouncement(finish: () -> Unit): Boolean =
        pendingAnnouncementFinish.get() === finish

    /** Stops any announcement in progress and carries on as if it had finished. */
    @VisibleForTesting
    internal fun skipPendingAnnouncement() {
        val finish = pendingAnnouncementFinish.getAndSet(null)
        clearPendingIntro()
        finish?.invoke()
    }

    private fun cancelAnnouncementTimeout() {
        announcementTimeoutToken.getAndSet(null)?.let { mainHandler.removeCallbacksAndMessages(it) }
    }

    private fun clearPendingIntro() {
        cancelAnnouncementTimeout()
        pendingAnnouncementFinish.set(null)
        announcementJobRef.getAndSet(null)?.cancel()
        releaseAnnouncementPlayer()
        pendingSpeechAction.set(null)
        runCatching { textToSpeech?.stop() }
    }

    internal fun advanceQueueOnError(): Boolean {
        val nextIndex = nextQueueIndexForError(
            currentQueueIndex,
            playlistQueue.size,
            repeatAll = repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL && trackCompletedSinceErrorWrap
        )
        return if (nextIndex != null) {
            if (nextIndex < currentQueueIndex) {
                trackCompletedSinceErrorWrap = false
                beginNewPass()
            } else {
                currentQueueIndex = nextIndex
            }
            true
        } else {
            false
        }
    }

    internal fun handlePlaybackError(message: String) {
        consecutivePlaybackErrors += 1
        if (!shouldRetryPlaybackError(consecutivePlaybackErrors, MAX_CONSECUTIVE_PLAYBACK_ERRORS)) {
            Log.w("MyMusicService", "Too many consecutive playback errors, stopping recovery")
            updatePlaybackState(PlaybackStateCompat.STATE_ERROR, errorMessage = message)
            teardownPlayer()
            releaseStartedService()
            consecutivePlaybackErrors = 0
            clearMissingRun()
            return
        }
        if (advanceQueueOnError()) {
            Log.d("MyMusicService", "Skipping failed track, advancing to index $currentQueueIndex")
            updateSessionQueue()
            playTrack(playlistQueue[currentQueueIndex])
            return
        }
        Log.w("MyMusicService", "Unable to recover playback error: $message")
        updatePlaybackState(PlaybackStateCompat.STATE_ERROR, errorMessage = message)
        teardownPlayer()
        releaseStartedService()
        consecutivePlaybackErrors = 0
        clearMissingRun()
    }

    private fun peekNextQueueTrack(): MediaFileInfo? {
        val nextIndex = currentQueueIndex + 1
        return when {
            nextIndex < playlistQueue.size -> playlistQueue[nextIndex]
            // A shuffled queue reshuffles when it wraps (beginNewPass), so its next song isn't
            // known yet; that song's intro is generated when it starts instead.
            queueIsShuffled -> null
            repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL && playlistQueue.isNotEmpty() -> playlistQueue[0]
            else -> null
        }
    }

    @VisibleForTesting
    internal fun peekNextQueueTrackForTesting(): MediaFileInfo? = peekNextQueueTrack()

    private fun onTrackCompleted() {
        trackCompletedSinceErrorWrap = true
        if (playlistQueue.isNotEmpty()) {
            if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ONE &&
                currentQueueIndex in playlistQueue.indices
            ) {
                updateSessionQueue()
                playTrack(playlistQueue[currentQueueIndex])
                return
            }
            val nextIndex = currentQueueIndex + 1
            if (nextIndex < playlistQueue.size) {
                currentQueueIndex = nextIndex
                updateSessionQueue()
                playTrack(playlistQueue[currentQueueIndex])
            } else if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL) {
                beginNewPass()
                updateSessionQueue()
                playTrack(playlistQueue[currentQueueIndex])
            } else {
                queueFinished = true
                handleStop()
            }
        } else {
            handleStop()
        }
        savePlaybackSnapshot(positionMsOverride = 0L)
    }

    private suspend fun refreshQueueMetadata() {
        if (playlistQueue.isEmpty()) return
        val byUri = mediaCacheService.getFileIndexByUri()
        playMutex.withLock {
            var changed = false
            playlistQueue = playlistQueue.map { fileInfo ->
                val cached = byUri[fileInfo.uriString]
                if (cached != null && cached.title != fileInfo.title) {
                    changed = true
                    cached
                } else {
                    fileInfo
                }
            }
            if (changed) {
                currentFileInfo = playlistQueue.getOrNull(currentQueueIndex) ?: currentFileInfo
                updateSessionQueue()
                currentFileInfo?.let { updateMetadata(it) }
            }
        }
    }

    private fun updateSessionQueue() {
        // Moving along the queue only changes the active item, which the playback state carries.
        val queueChanged = synchronized(sessionQueueLock) {
            val changed = playlistQueue !== lastSessionQueue || currentPlaylistName != lastSessionQueueTitle
            if (changed) {
                lastSessionQueue = playlistQueue
                lastSessionQueueTitle = currentPlaylistName
                sessionQueueUpdates++
            }
            changed
        }
        if (!queueChanged) {
            savePlaybackSnapshot()
            return
        }
        if (playlistQueue.isEmpty()) {
            session.setQueue(null)
            session.setQueueTitle(null)
            savePlaybackSnapshot()
            return
        }

        val queueItems = playlistQueue.mapIndexed { index, fileInfo ->
            val description = MediaDescriptionCompat.Builder()
                .setMediaId(fileInfo.uriString)
                .setTitle(fileInfo.cleanTitle)
                .setSubtitle(fileInfo.artist)
                .build()
            MediaSessionCompat.QueueItem(description, index.toLong())
        }
        session.setQueue(queueItems)
        session.setQueueTitle(currentPlaylistName)
        savePlaybackSnapshot()
    }


    /**
     * Requests audio focus, returning the AudioManager result. Delayed gain is accepted so a
     * request made while focus is temporarily held elsewhere (e.g. a navigation prompt)
     * returns AUDIOFOCUS_REQUEST_DELAYED and is followed by AUDIOFOCUS_GAIN later.
     */
    private fun requestAudioFocusResult(): Int {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener(audioFocusChangeListener)
            .build()

        audioFocusRequest = request
        return audioManager.requestAudioFocus(request).also {
            val answer = when (it) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> "granted"
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> "delayed"
                else -> "refused"
            }
            browseLog.add("audio focus requested: $answer")
            if (it != AudioManager.AUDIOFOCUS_REQUEST_FAILED) forgetTakeover()
        }
    }

    private fun watchForTakeover() {
        mainHandler.removeCallbacks(takeoverCheckRunnable)
        takeoverChecksLeft = MAX_TAKEOVER_CHECKS
        mainHandler.postDelayed(takeoverCheckRunnable, TAKEOVER_CHECK_DELAY_MS)
    }

    /** This app is the one being listened to again. */
    private fun forgetTakeover() {
        mainHandler.removeCallbacks(takeoverCheckRunnable)
        val prefs = getPrefs(this)
        if (prefs.getBoolean(KEY_OTHER_APP_TOOK_OVER, false)) {
            prefs.edit().remove(KEY_OTHER_APP_TOOK_OVER).apply()
        }
    }

    private fun focusName(focusChange: Int): String = when (focusChange) {
        AudioManager.AUDIOFOCUS_GAIN -> "gained"
        AudioManager.AUDIOFOCUS_LOSS -> "lost"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> "lost for a moment"
        AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> "lowered for a moment"
        else -> focusChange.toString()
    }

    /** Logs a playback request and the app that sent it, for when music doesn't resume in the car. */
    private fun logRequest(request: String) {
        // Only known during a request from a controller; it throws or is null otherwise.
        val sender = runCatching { session.currentControllerInfo?.packageName }.getOrNull()
        browseLog.add("request: $request, from ${sender ?: "unknown"}")
    }

    /** Logs [state] when it changes. Leaves out error messages, which name the song. */
    private fun logPlaybackState(state: Int) {
        val name = when (state) {
            PlaybackStateCompat.STATE_PLAYING -> "playing"
            PlaybackStateCompat.STATE_PAUSED -> "paused"
            PlaybackStateCompat.STATE_STOPPED -> "stopped"
            PlaybackStateCompat.STATE_ERROR -> "error"
            PlaybackStateCompat.STATE_NONE -> "none"
            else -> state.toString()
        }
        // Called from the main thread and from background work.
        synchronized(browseLog) {
            if (state == lastLoggedPlaybackState) return
            lastLoggedPlaybackState = state
            browseLog.add("playback state: $name")
        }
    }

    /**
     * Keeps [fileInfo] as the current track, shown as paused rather than as an error, until
     * audio focus arrives: via AUDIOFOCUS_GAIN for a delayed request, or a timed retry for a
     * refused one. Once retries run out the user can still resume it with play (#518).
     */
    private fun waitForAudioFocus(fileInfo: MediaFileInfo, delayed: Boolean) {
        Log.w("MyMusicService", "Audio focus not granted (delayed=$delayed) for ${fileInfo.displayName}")
        currentFileInfo = fileInfo
        currentMediaId = fileInfo.uriString
        trackAwaitingAudioFocus = fileInfo
        // Keep any pending resume position so a later retry or play still seeks to it.
        savePlaybackSnapshot(positionMsOverride = pendingResumePositionMs ?: 0L)
        updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
        if (!delayed) {
            if (audioFocusRetryCount < MAX_AUDIO_FOCUS_RETRIES) {
                audioFocusRetryCount += 1
                mainHandler.postDelayed(audioFocusRetryRunnable, AUDIO_FOCUS_RETRY_DELAY_MS)
            } else {
                // Out of retries: stop waiting, so only an explicit play restarts the track.
                trackAwaitingAudioFocus = null
            }
        }
    }

    private fun cancelAudioFocusWait() {
        trackAwaitingAudioFocus = null
        mainHandler.removeCallbacks(audioFocusRetryRunnable)
    }

    @VisibleForTesting
    internal fun isAwaitingAudioFocus(): Boolean = trackAwaitingAudioFocus != null

    private suspend fun handlePlayFromMediaId(resolvedMediaId: String) {
        // Fresh play/shuffle/play_all action — discard any resume position carried
        // over from a previous snapshot so the first track starts at the
        // beginning (#384). Subsequent onSkipToNext/Previous/QueueItem calls are
        // routed past this method and keep using pendingResumePositionMs normally.
        pendingResumePositionMs = null
        when {
            resolvedMediaId.startsWith(ACTION_PLAY_ALL_PREFIX) ||
            resolvedMediaId.startsWith(ACTION_SHUFFLE_PREFIX) -> {
                handlePlayAllOrShuffle(resolvedMediaId)
            }
            resolvedMediaId.startsWith(PLAYLIST_PREFIX) -> {
                handlePlayPlaylist(resolvedMediaId)
            }
            resolvedMediaId.startsWith(SMART_PLAYLIST_PREFIX) -> {
                handlePlaySmartPlaylist(resolvedMediaId)
            }
            else -> {
                handlePlaySingleItem(resolvedMediaId)
            }
        }
    }

    private suspend fun resolveTracksForListKey(listKey: String): List<MediaFileInfo> {
        return when {
            listKey == SONGS_ID -> mediaCacheService.cachedMusicFiles
            listKey.startsWith(SEARCH_QUERY_PREFIX) -> {
                val query = Uri.decode(listKey.removePrefix(SEARCH_QUERY_PREFIX)).trim()
                if (query.isBlank()) emptyList() else mediaCacheService.searchFiles(query)
            }
            listKey.startsWith(PLAYLIST_SHORT_PREFIX) -> {
                val shortId = listKey.removePrefix(PLAYLIST_SHORT_PREFIX)
                val playlistUri = playlistShortIds[shortId] ?: ""
                if (playlistUri.isEmpty()) emptyList()
                else readPlaylistTracks(playlistUri)
            }
            listKey.startsWith(SMART_PLAYLIST_PREFIX) -> {
                val smartId = Uri.decode(listKey.removePrefix(SMART_PLAYLIST_PREFIX))
                resolveSmartPlaylistTracksById(smartId) ?: emptyList()
            }
            listKey.startsWith(ALBUM_PREFIX) -> {
                ensureMetadataIndexes()
                val album = Uri.decode(listKey.removePrefix(ALBUM_PREFIX))
                mediaCacheService.songsForAlbum(album)
            }
            listKey.startsWith(GENRE_PREFIX) -> {
                ensureMetadataIndexes()
                val genre = Uri.decode(listKey.removePrefix(GENRE_PREFIX))
                mediaCacheService.songsForGenre(genre)
            }
            listKey.startsWith(ARTIST_PREFIX) -> {
                ensureMetadataIndexes()
                val artist = Uri.decode(listKey.removePrefix(ARTIST_PREFIX))
                mediaCacheService.songsForArtist(artist)
            }
            listKey.startsWith(DECADE_PREFIX) -> {
                ensureMetadataIndexes()
                val decade = Uri.decode(listKey.removePrefix(DECADE_PREFIX))
                mediaCacheService.songsForDecade(decade)
            }
            listKey.startsWith(SONG_LETTER_PREFIX) -> {
                val letter = Uri.decode(listKey.removePrefix(SONG_LETTER_PREFIX))
                filterSongsByLetter(mediaCacheService.cachedMusicFiles, letter)
            }
            listKey.startsWith(GENRE_SONG_LETTER_PREFIX) -> {
                ensureMetadataIndexes()
                val parts = parseBucketParts(listKey, GENRE_SONG_LETTER_PREFIX)
                if (parts == null) emptyList() else {
                    filterSongsByLetter(mediaCacheService.songsForGenre(parts.first), parts.second)
                }
            }
            listKey.startsWith(DECADE_SONG_LETTER_PREFIX) -> {
                ensureMetadataIndexes()
                val parts = parseBucketParts(listKey, DECADE_SONG_LETTER_PREFIX)
                if (parts == null) emptyList() else {
                    filterSongsByLetter(mediaCacheService.songsForDecade(parts.first), parts.second)
                }
            }
            else -> emptyList()
        }
    }

    private fun resolvePlaylistNameForListKey(listKey: String): String {
        return when {
            listKey == SONGS_ID -> "All Songs"
            listKey.startsWith(SEARCH_QUERY_PREFIX) -> {
                val query = Uri.decode(listKey.removePrefix(SEARCH_QUERY_PREFIX)).trim()
                if (query.isBlank()) "Search Results" else "Search: $query"
            }
            listKey.startsWith(PLAYLIST_SHORT_PREFIX) -> {
                val shortId = listKey.removePrefix(PLAYLIST_SHORT_PREFIX)
                val uri = playlistShortIds[shortId]
                mediaCacheService.discoveredPlaylists
                    .firstOrNull { it.uriString == uri }
                    ?.displayName ?: "Playlist"
            }
            listKey.startsWith(SMART_PLAYLIST_PREFIX) -> {
                val smartId = Uri.decode(listKey.removePrefix(SMART_PLAYLIST_PREFIX))
                smartPlaylistTitleFromId(smartId)
            }
            listKey.startsWith(ALBUM_PREFIX) ->
                Uri.decode(listKey.removePrefix(ALBUM_PREFIX))
            listKey.startsWith(GENRE_PREFIX) ->
                Uri.decode(listKey.removePrefix(GENRE_PREFIX))
            listKey.startsWith(ARTIST_PREFIX) ->
                Uri.decode(listKey.removePrefix(ARTIST_PREFIX))
            listKey.startsWith(DECADE_PREFIX) ->
                Uri.decode(listKey.removePrefix(DECADE_PREFIX))
            listKey.startsWith(SONG_LETTER_PREFIX) -> {
                val letter = Uri.decode(listKey.removePrefix(SONG_LETTER_PREFIX))
                "Songs ${LetterBuckets.title(letter)}"
            }
            listKey.startsWith(GENRE_SONG_LETTER_PREFIX) -> {
                formatBucketTitle(listKey, GENRE_SONG_LETTER_PREFIX) ?: "Playlist"
            }
            listKey.startsWith(DECADE_SONG_LETTER_PREFIX) -> {
                formatBucketTitle(listKey, DECADE_SONG_LETTER_PREFIX) ?: "Playlist"
            }
            else -> "Playlist"
        }
    }

    private suspend fun handlePlayAllOrShuffle(resolvedMediaId: String) {
        val isShuffle = resolvedMediaId.startsWith(ACTION_SHUFFLE_PREFIX)
        val listKey = resolvedMediaId.removePrefix(
            if (isShuffle) ACTION_SHUFFLE_PREFIX else ACTION_PLAY_ALL_PREFIX
        )
        val tracks = resolveTracksForListKey(listKey)

        if (tracks.isEmpty()) {
            showEmptyListError(resolvePlaylistNameForListKey(listKey))
            return
        }

        playQueueAndSaveSnapshot(tracks, isShuffle, resolvePlaylistNameForListKey(listKey))
    }

    /** Tells the user there's nothing to play in a list, rather than failing without a reason (#541). */
    private fun showEmptyListError(listName: String) {
        updatePlaybackState(PlaybackStateCompat.STATE_ERROR, emptyListMessage(listName))
    }

    private fun emptyListMessage(listName: String): String =
        "There are no songs to play in \"${listName.removeSuffix(".m3u")}\""

    private suspend fun handlePlayPlaylist(resolvedMediaId: String) {
        val shortId = resolvedMediaId.removePrefix(PLAYLIST_PREFIX)
        val playlistUri = playlistShortIds[shortId] ?: return
        val playlistInfo = mediaCacheService.discoveredPlaylists.firstOrNull {
            it.uriString == playlistUri
        }
        val playlistUriToRead = playlistInfo?.uriString ?: playlistUri
        val playlistName = playlistInfo?.displayName?.removeSuffix(".m3u")
            ?: Uri.parse(playlistUriToRead).lastPathSegment?.removeSuffix(".m3u")
            ?: "Playlist"
        val playlistTracks = readPlaylistTracks(playlistUriToRead)
        if (playlistTracks.isEmpty()) {
            showEmptyListError(playlistName)
            return
        }
        playlistQueue = playlistTracks
        queueIsShuffled = false
        currentQueueIndex = 0
        currentPlaylistName = playlistName
        resetRepeatOneForNewQueue()
        updateSessionQueue()
        playTrack(playlistQueue[currentQueueIndex])
        savePlaybackSnapshot()
    }

    private suspend fun handlePlaySmartPlaylist(resolvedMediaId: String) {
        val smartId = Uri.decode(resolvedMediaId.removePrefix(SMART_PLAYLIST_PREFIX))
        val playlistTracks = resolveSmartPlaylistTracksById(smartId) ?: emptyList()
        if (playlistTracks.isEmpty()) {
            showEmptyListError(smartPlaylistTitleFromId(smartId))
            return
        }
        playlistQueue = playlistTracks
        queueIsShuffled = false
        currentQueueIndex = 0
        currentPlaylistName = smartPlaylistTitleFromId(smartId)
        resetRepeatOneForNewQueue()
        updateSessionQueue()
        playTrack(playlistQueue[currentQueueIndex])
        savePlaybackSnapshot()
    }

    private suspend fun handlePlaySingleItem(resolvedMediaId: String) {
        val fileInfo = mediaCacheService.cachedFiles.firstOrNull {
            it.uriString == resolvedMediaId
        } ?: MediaFileInfo(
            uriString = resolvedMediaId,
            displayName = Uri.parse(resolvedMediaId).lastPathSegment ?: resolvedMediaId,
            sizeBytes = 0L,
            title = Uri.parse(resolvedMediaId).lastPathSegment
        )

        // If the requested track is already the current item in an existing queue
        // (e.g. Bluetooth reconnect sends onPlayFromMediaId instead of onPlay),
        // preserve the queue rather than rebuilding it sequentially from the browse context.
        if (playlistQueue.isNotEmpty() &&
            currentQueueIndex in playlistQueue.indices &&
            playlistQueue[currentQueueIndex].uriString == resolvedMediaId
        ) {
            updateSessionQueue()
            playTrack(fileInfo)
            savePlaybackSnapshot()
            return
        }

        val parentId = lastBrowseParentId
        val listFromParent = getListFromParent(parentId)

        val searchList = if (lastSearchResults.any { it.uriString == resolvedMediaId }) {
            lastSearchResults
        } else {
            emptyList()
        }
        // The list the song was tapped in, if it's in it: a song found by search while a
        // playlist was open isn't, and is queued with the search results instead.
        val inParent = listFromParent.any { it.uriString == resolvedMediaId }
        // A hidden Christmas or worship song isn't in the visible songs, so it's queued with
        // the other songs of its kind rather than played alone (#546, #548).
        val hiddenPlaylistId = if (!inParent && searchList.isEmpty()) {
            hiddenSongPlaylistId(fileInfo)
        } else {
            null
        }
        val parentList = when {
            inParent -> listFromParent
            searchList.isNotEmpty() -> searchList
            hiddenPlaylistId != null -> resolveSmartPlaylistTracksById(hiddenPlaylistId).orEmpty()
            mediaCacheService.cachedMusicFiles.isNotEmpty() -> mediaCacheService.cachedMusicFiles
            else -> emptyList()
        }

        if (parentList.isNotEmpty()) {
            playlistQueue = parentList
            queueIsShuffled = false
            currentQueueIndex = parentList.indexOfFirst { it.uriString == resolvedMediaId }
            if (currentQueueIndex < 0) {
                playlistQueue = emptyList()
                currentQueueIndex = -1
                currentPlaylistName = null
            } else {
                currentPlaylistName = if (hiddenPlaylistId != null) {
                    smartPlaylistTitleFromId(hiddenPlaylistId)
                } else {
                    getPlaylistNameForSingleItem(parentId, searchList.isNotEmpty() && !inParent, !inParent)
                }
                // Tapping a song in an album or list starts a whole new queue from it.
                if (playlistQueue.size > 1) resetRepeatOneForNewQueue()
            }
        } else {
            playlistQueue = emptyList()
            currentQueueIndex = -1
            currentPlaylistName = null
        }

        updateSessionQueue()
        playTrack(fileInfo)
        savePlaybackSnapshot()
    }

    private fun getListFromParent(parentId: String?): List<MediaFileInfo> {
        return when {
            parentId == SONGS_ID -> mediaCacheService.cachedMusicFiles
            parentId == SONGS_ALL_ID -> mediaCacheService.cachedMusicFiles
            parentId != null && parentId.startsWith(SMART_PLAYLIST_PREFIX) ->
                resolveSmartPlaylistTracksById(Uri.decode(parentId.removePrefix(SMART_PLAYLIST_PREFIX)))
                    ?: emptyList()
            parentId != null && parentId.startsWith(ALBUM_PREFIX) -> {
                ensureMetadataIndexes()
                val album = Uri.decode(parentId.removePrefix(ALBUM_PREFIX))
                mediaCacheService.songsForAlbum(album)
            }
            parentId != null && parentId.startsWith(GENRE_PREFIX) -> {
                ensureMetadataIndexes()
                val genre = Uri.decode(parentId.removePrefix(GENRE_PREFIX))
                mediaCacheService.songsForGenre(genre)
            }
            parentId != null && parentId.startsWith(ARTIST_PREFIX) -> {
                ensureMetadataIndexes()
                val artist = Uri.decode(parentId.removePrefix(ARTIST_PREFIX))
                mediaCacheService.songsForArtist(artist)
            }
            parentId != null && parentId.startsWith(DECADE_PREFIX) -> {
                ensureMetadataIndexes()
                val decade = Uri.decode(parentId.removePrefix(DECADE_PREFIX))
                mediaCacheService.songsForDecade(decade)
            }
            parentId != null && parentId.startsWith(SONG_LETTER_PREFIX) -> {
                val letter = Uri.decode(parentId.removePrefix(SONG_LETTER_PREFIX))
                filterSongsByLetter(mediaCacheService.cachedMusicFiles, letter)
            }
            parentId != null && parentId.startsWith(GENRE_SONG_LETTER_PREFIX) -> {
                ensureMetadataIndexes()
                val parts = parseBucketParts(parentId, GENRE_SONG_LETTER_PREFIX)
                if (parts == null) emptyList() else {
                    filterSongsByLetter(mediaCacheService.songsForGenre(parts.first), parts.second)
                }
            }
            parentId != null && parentId.startsWith(DECADE_SONG_LETTER_PREFIX) -> {
                ensureMetadataIndexes()
                val parts = parseBucketParts(parentId, DECADE_SONG_LETTER_PREFIX)
                if (parts == null) emptyList() else {
                    filterSongsByLetter(mediaCacheService.songsForDecade(parts.first), parts.second)
                }
            }
            else -> emptyList()
        }
    }

    private fun getPlaylistNameForSingleItem(parentId: String?, isFromSearch: Boolean, listFromParentIsEmpty: Boolean): String? {
        return when {
            isFromSearch -> {
                val query = lastSearchQuery?.trim().orEmpty()
                if (query.isNotEmpty()) "Search: $query" else "Search Results"
            }
            parentId == SONGS_ID || parentId == SONGS_ALL_ID || listFromParentIsEmpty -> "All Songs"
            parentId?.startsWith(SMART_PLAYLIST_PREFIX) == true ->
                smartPlaylistTitleFromId(Uri.decode(parentId.removePrefix(SMART_PLAYLIST_PREFIX)))
            parentId?.startsWith(ALBUM_PREFIX) == true ->
                Uri.decode(parentId.removePrefix(ALBUM_PREFIX))
            parentId?.startsWith(GENRE_PREFIX) == true ->
                Uri.decode(parentId.removePrefix(GENRE_PREFIX))
            parentId?.startsWith(ARTIST_PREFIX) == true ->
                Uri.decode(parentId.removePrefix(ARTIST_PREFIX))
            parentId?.startsWith(DECADE_PREFIX) == true ->
                Uri.decode(parentId.removePrefix(DECADE_PREFIX))
            parentId?.startsWith(SONG_LETTER_PREFIX) == true -> {
                val letter = Uri.decode(parentId.removePrefix(SONG_LETTER_PREFIX))
                "Songs ${LetterBuckets.title(letter)}"
            }
            parentId?.startsWith(GENRE_SONG_LETTER_PREFIX) == true -> {
                formatBucketTitle(parentId, GENRE_SONG_LETTER_PREFIX)
            }
            parentId?.startsWith(DECADE_SONG_LETTER_PREFIX) == true -> {
                formatBucketTitle(parentId, DECADE_SONG_LETTER_PREFIX)
            }
            else -> null
        }
    }

    private suspend fun handlePlayFromSearch(query: String?, extras: Bundle?) {
        // Fresh play from voice/search — discard any resume position carried over
        // from a previous snapshot so the first track starts at the beginning (#384).
        pendingResumePositionMs = null
        ensureCacheReadyForSearch()
        val raw = query?.trim().orEmpty()
        val lowered = raw.lowercase()
        val wantsShuffle = SHUFFLE_REGEX.containsMatchIn(lowered)
        val cleanedQuery = lowered.trim().replaceFirst(SEARCH_PREFIX_REGEX, "").trim()

        val mediaFocus = extras?.getString(EXTRA_MEDIA_FOCUS_KEY)?.trim().orEmpty()
        val requestedPlaylist = extras?.getString(EXTRA_MEDIA_PLAYLIST_KEY)?.trim().orEmpty()
        val focusPlaylist = mediaFocus.equals(FOCUS_PLAYLIST, ignoreCase = true)

        val playlistNameQuery = when {
            requestedPlaylist.isNotBlank() -> requestedPlaylist
            focusPlaylist && cleanedQuery.isNotBlank() -> cleanedQuery
            else -> ""
        }
        val smartPlaylistQuery = when {
            playlistNameQuery.isNotBlank() -> playlistNameQuery
            else -> cleanedQuery
        }

        val smartPlaylistId = smartPlaylistIdFromQuery(smartPlaylistQuery)
        if (smartPlaylistId != null && tryPlaySmartPlaylist(smartPlaylistId, wantsShuffle)) {
            return
        }

        if (tryPlayRegularPlaylist(playlistNameQuery, wantsShuffle)) {
            return
        }

        val (focusedMatches, focusLabel) = findFocusedMatches(raw, cleanedQuery, extras)

        val queryForSongs = cleanedQuery.ifBlank { raw }.trim()
        if (queryForSongs.isNotBlank()) {
            recordSearchQuery(queryForSongs)
        }
        val matches = when {
            focusedMatches != null && focusedMatches.isNotEmpty() -> focusedMatches
            queryForSongs.isBlank() -> mediaCacheService.cachedMusicFiles
            else -> mediaCacheService.searchFiles(queryForSongs)
        }
        if (matches.isEmpty()) {
            // "Play my favorites" with none yet: say so, rather than that a search found nothing.
            val message = smartPlaylistId?.let { emptyListMessage(smartPlaylistTitleFromId(it)) }
                ?: "No results for \"$raw\""
            updatePlaybackState(PlaybackStateCompat.STATE_ERROR, message)
            return
        }

        val finalPlaylistName = when {
            focusLabel != null -> focusLabel
            queryForSongs.isBlank() -> "All Songs"
            else -> "Search: $queryForSongs"
        }

        playQueueAndSaveSnapshot(matches, wantsShuffle, finalPlaylistName)
    }

    /**
     * Repeat One is saved between sessions and can be switched on from the car without the
     * phone showing it, so a fresh shuffle or Play All would otherwise replay its first song
     * forever (#519). Repeat All is kept because it still plays the whole new queue.
     */
    private fun resetRepeatOneForNewQueue() {
        if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ONE) {
            applyRepeatMode(PlaybackStateCompat.REPEAT_MODE_NONE)
        }
    }

    /**
     * Play after the queue has played to its end: start again from the first song, or for a
     * shuffled queue, a fresh shuffle of the same songs (#517).
     */
    private fun restartFinishedQueue() {
        pendingResumePositionMs = null
        beginNewPass()
        updateSessionQueue()
        playTrack(playlistQueue[currentQueueIndex])
    }

    /**
     * Goes back to the start of the queue for another pass. A shuffled queue gets a fresh
     * shuffle, so Repeat All doesn't replay the same order every time (#518), and the song that
     * just played doesn't open the new pass.
     */
    private fun beginNewPass() {
        if (queueIsShuffled) {
            playlistQueue = reshuffleForNewPass(
                playlistQueue,
                lastPlayed = playlistQueue.getOrNull(currentQueueIndex)
            )
        }
        currentQueueIndex = 0
    }

    /**
     * A shuffle plays each song once, even if the list has it twice (such as an .m3u that lists
     * it twice) (#518 point 9). Lists played in order keep their repeats.
     */
    private fun shuffledWithoutDuplicates(tracks: List<MediaFileInfo>): List<MediaFileInfo> =
        tracks.distinctBy { it.uriString }.shuffled()

    private fun applyRepeatMode(mode: Int) {
        repeatMode = mode
        session.setRepeatMode(mode)
        savePlaybackSnapshot()
    }

    private fun playQueueAndSaveSnapshot(
        tracks: List<MediaFileInfo>,
        wantsShuffle: Boolean,
        playlistName: String
    ) {
        playlistQueue = if (wantsShuffle) shuffledWithoutDuplicates(tracks) else tracks
        queueIsShuffled = wantsShuffle
        currentQueueIndex = 0
        currentPlaylistName = playlistName
        resetRepeatOneForNewQueue()
        updateSessionQueue()
        playTrack(playlistQueue[currentQueueIndex])
        savePlaybackSnapshot()
    }

    private fun tryPlaySmartPlaylist(smartPlaylistId: String, wantsShuffle: Boolean): Boolean {
        val smartTracks = resolveSmartPlaylistTracksById(smartPlaylistId)
        if (smartTracks != null && smartTracks.isNotEmpty()) {
            playQueueAndSaveSnapshot(
                smartTracks,
                wantsShuffle,
                smartPlaylistTitleFromId(smartPlaylistId)
            )
            return true
        }
        return false
    }

    private suspend fun tryPlayRegularPlaylist(
        playlistNameQuery: String,
        wantsShuffle: Boolean
    ): Boolean {
        if (playlistNameQuery.isBlank()) return false
        val playlist = mediaCacheService.discoveredPlaylists.firstOrNull {
            it.displayName.removeSuffix(".m3u").contains(playlistNameQuery, ignoreCase = true)
        }
        if (playlist != null) {
            val tracks = readPlaylistTracks(playlist.uriString)
            if (tracks.isNotEmpty()) {
                playQueueAndSaveSnapshot(
                    tracks,
                    wantsShuffle,
                    playlist.displayName.removeSuffix(".m3u")
                )
                return true
            }
        }
        return false
    }

    // Songs only, unless a genre asks for Podcasts or Recordings (#530).
    private fun refine(
        base: List<MediaFileInfo>?,
        filter: (MediaFileInfo) -> Boolean
    ): List<MediaFileInfo> {
        val source = base ?: mediaCacheService.cachedMusicFiles
        return source.filter(filter)
    }

    private fun filesForGenreQuery(base: List<MediaFileInfo>?, query: String): List<MediaFileInfo> {
        val source = base ?: mediaCacheService.cachedFiles
        return source.filter { matchesGenreQuery(it, query) }
    }

    private fun findMatchesByExplicitFields(
        extras: Bundle?
    ): Pair<List<MediaFileInfo>?, String?> {
        val requestedArtist = extras?.getString(EXTRA_MEDIA_ARTIST_KEY)?.trim().orEmpty()
        val requestedAlbum = extras?.getString(EXTRA_MEDIA_ALBUM_KEY)?.trim().orEmpty()
        val requestedGenre = extras?.getString(EXTRA_MEDIA_GENRE_KEY)?.trim().orEmpty()
        val requestedTitle = extras?.getString(EXTRA_MEDIA_TITLE_KEY)?.trim().orEmpty()

        var focusedMatches: List<MediaFileInfo>? = null
        var focusLabel: String? = null

        if (requestedArtist.isNotBlank()) {
            focusedMatches = refine(focusedMatches) { file ->
                file.artist?.contains(requestedArtist, ignoreCase = true) == true
            }
            focusLabel = "Artist: $requestedArtist"
        }
        if (requestedAlbum.isNotBlank()) {
            focusedMatches = refine(focusedMatches) { file ->
                file.album?.contains(requestedAlbum, ignoreCase = true) == true
            }
            focusLabel = "Album: $requestedAlbum"
        }
        if (requestedGenre.isNotBlank()) {
            focusedMatches = filesForGenreQuery(focusedMatches, requestedGenre)
            focusLabel = "Genre: $requestedGenre"
        }
        if (requestedTitle.isNotBlank()) {
            focusedMatches = refine(focusedMatches) { file ->
                file.cleanTitle.contains(requestedTitle, ignoreCase = true)
            }
            focusLabel = "Title: $requestedTitle"
        }

        return Pair(focusedMatches, focusLabel)
    }

    private fun findMatchesByFocus(
        focusQuery: String,
        mediaFocus: String
    ): Pair<List<MediaFileInfo>?, String?> {
        if (focusQuery.isBlank()) return Pair(null, null)

        val focusArtist = mediaFocus.equals(FOCUS_ARTIST, ignoreCase = true)
        val focusAlbum = mediaFocus.equals(FOCUS_ALBUM, ignoreCase = true)
        val focusGenre = mediaFocus.equals(FOCUS_GENRE, ignoreCase = true)
        val focusTitle = mediaFocus.equals(FOCUS_TITLE, ignoreCase = true)

        val focusedMatches = when {
            focusArtist -> mediaCacheService.cachedMusicFiles.filter { file ->
                file.artist?.contains(focusQuery, ignoreCase = true) == true
            }
            focusAlbum -> mediaCacheService.cachedMusicFiles.filter { file ->
                file.album?.contains(focusQuery, ignoreCase = true) == true
            }
            focusGenre -> filesForGenreQuery(null, focusQuery)
            focusTitle -> mediaCacheService.cachedMusicFiles.filter { file ->
                file.cleanTitle.contains(focusQuery, ignoreCase = true)
            }
            else -> null
        }
        val focusLabel = when {
            focusArtist -> "Artist: $focusQuery"
            focusAlbum -> "Album: $focusQuery"
            focusGenre -> "Genre: $focusQuery"
            focusTitle -> "Title: $focusQuery"
            else -> null
        }
        return Pair(focusedMatches, focusLabel)
    }

    @VisibleForTesting
    internal fun findFocusedMatches(
        raw: String,
        cleanedQuery: String,
        extras: Bundle?
    ): Pair<List<MediaFileInfo>?, String?> {
        val (explicitMatches, explicitLabel) = findMatchesByExplicitFields(extras)
        if (explicitMatches != null) {
            return Pair(explicitMatches, explicitLabel)
        }

        val mediaFocus = extras?.getString(EXTRA_MEDIA_FOCUS_KEY)?.trim().orEmpty()
        val focusQuery = cleanedQuery.ifBlank { raw }.trim()

        return findMatchesByFocus(focusQuery, mediaFocus)
    }

    private suspend fun ensureCacheReadyForSearch() {
        if (mediaCacheService.hasCachedFiles()) return
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val uriString = prefs.getString(KEY_TREE_URI, null) ?: return
        val limit = prefs.getInt(KEY_SCAN_LIMIT, MediaCacheService.MAX_CACHE_SIZE)
        val uri = Uri.parse(uriString)
        val hasPermission = contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!hasPermission) return
        withContext(Dispatchers.IO) {
            mediaCacheService.loadPersistedCache(this@MyMusicService, uri, limit)
                ?.let { loadedLibraryScannedAt = it.scannedAt }
        }
    }

    @VisibleForTesting
    internal fun smartPlaylistIdFromQuery(query: String): String? {
        val needle = query.lowercase().trim()
        if (needle.isBlank()) return null
        return when {
            // First, so "play my favorite Christmas songs" plays Christmas songs, which
            // Favorites leaves out while they're hidden (#546).
            CHRISTMAS_QUERY_REGEX.containsMatchIn(needle) -> SMART_PLAYLIST_CHRISTMAS
            WORSHIP_QUERY_REGEX.containsMatchIn(needle) -> SMART_PLAYLIST_WORSHIP
            moodFromQuery(needle) != null -> moodFromQuery(needle)?.smartId
            needle.contains("favorite") -> SMART_PLAYLIST_FAVORITES
            needle.contains("recently added") || needle == "recent" || needle.contains(" recent") ->
                SMART_PLAYLIST_RECENTLY_ADDED
            needle.contains("most played") || (needle.contains("most") && needle.contains("played")) ->
                SMART_PLAYLIST_MOST_PLAYED
            needle.contains("haven't heard") ||
                needle.contains("havent heard") ||
                needle.contains("not heard") ||
                needle.contains("unheard") -> SMART_PLAYLIST_NOT_HEARD_RECENTLY
            needle.contains("flag") -> SMART_PLAYLIST_FLAGGED
            else -> null
        }
    }

    private fun moodFromQuery(needle: String): Mood? =
        MOOD_QUERY_REGEXES.entries.firstOrNull { it.value.containsMatchIn(needle) }?.key

    private fun smartPlaylistTitleFromId(smartId: String): String {
        return when (smartId) {
            SMART_PLAYLIST_FAVORITES -> "Favorites"
            SMART_PLAYLIST_RECENTLY_ADDED -> "Recently Added"
            SMART_PLAYLIST_MOST_PLAYED -> "Most Played"
            SMART_PLAYLIST_NOT_HEARD_RECENTLY -> "Haven't Heard In A While"
            SMART_PLAYLIST_FLAGGED -> "Flagged"
            SMART_PLAYLIST_CHRISTMAS -> CHRISTMAS_PLAYLIST_TITLE
            SMART_PLAYLIST_WORSHIP -> WORSHIP_PLAYLIST_TITLE
            else -> Mood.fromSmartId(smartId)?.title ?: smartId
        }
    }

    /**
     * The playlist a hidden song is queued from when it's played outside any list: Christmas
     * if it's a hidden Christmas song, else Worship. Null when the song isn't hidden.
     */
    private fun hiddenSongPlaylistId(file: MediaFileInfo): String? {
        val hiding = mediaCacheService.hiding
        return when {
            hiding.christmas && isChristmasMusic(file) -> SMART_PLAYLIST_CHRISTMAS
            hiding.worship && isWorshipMusic(file) -> SMART_PLAYLIST_WORSHIP
            else -> null
        }
    }

    private fun resolveSmartPlaylistTracksById(smartId: String): List<MediaFileInfo>? {
        if (smartId == SMART_PLAYLIST_CHRISTMAS) {
            // Every Christmas song, hidden from the other lists or not (#546).
            return mediaCacheService.christmasFiles
                .sortedWith(compareBy({ it.album.orEmpty().lowercase() }, { it.cleanTitle.lowercase() }))
        }
        if (smartId == SMART_PLAYLIST_WORSHIP) {
            // Every hymn and worship song, hidden from the other lists or not (#548).
            return mediaCacheService.worshipFiles
                .sortedWith(compareBy({ it.album.orEmpty().lowercase() }, { it.cleanTitle.lowercase() }))
        }
        Mood.fromSmartId(smartId)?.let { mood ->
            return moodSongs(mediaCacheService.moodCandidates, MoodRatings.scores.value, mood, today())
        }
        // The queue stands in only before the library has loaded: once it has, an empty list
        // means every song is hidden, and the queue may be full of those hidden songs.
        val all = if (mediaCacheService.hasCachedFiles()) {
            mediaCacheService.cachedMusicFiles
        } else {
            playlistQueue
        }
        if (all.isEmpty()) return null
        return when (smartId) {
            SMART_PLAYLIST_FAVORITES -> {
                val favorites = SongMarks.read(this, SongMark.FAVORITE)
                all.filter { it.uriString in favorites }
            }
            SMART_PLAYLIST_FLAGGED -> {
                val flagged = SongMarks.read(this, SongMark.FLAG)
                all.filter { it.uriString in flagged }
            }
            SMART_PLAYLIST_RECENTLY_ADDED -> {
                all.sortedByDescending { it.addedAtMs ?: Long.MIN_VALUE }
            }
            SMART_PLAYLIST_MOST_PLAYED -> {
                val playCounts = PlayHistory.read(this).counts
                all.asSequence().mapNotNull { file ->
                    val plays = playCounts[file.uriString] ?: 0
                    if (plays > 0) file to plays else null
                }.sortedByDescending { it.second }.map { it.first }.toList()
            }
            SMART_PLAYLIST_NOT_HEARD_RECENTLY -> {
                val lastPlayedAt = PlayHistory.read(this).lastPlayedAt
                all.sortedWith(
                    compareBy<MediaFileInfo> { lastPlayedAt[it.uriString] != null }
                        .thenBy { lastPlayedAt[it.uriString] ?: Long.MIN_VALUE }
                        .thenBy { it.cleanTitle.lowercase() }
                )
            }
            else -> null
        }
    }

    private fun abandonAudioFocus() {
        resumeOnAudioFocusGain = false
        unduckIfNeeded()
        val request = audioFocusRequest ?: return
        audioManager.abandonAudioFocusRequest(request)
        audioFocusRequest = null
    }

    private fun releaseMediaPlayer() {
        mediaPlayer?.apply {
            setOnPreparedListener(null)
            setOnCompletionListener(null)
            setOnErrorListener(null)
            try {
                stop()
            } catch (_: IllegalStateException) {
            }
            release()
        }
        mediaPlayer = null
        unrecordedPlay = null
        outroPending = false
        pausedInOutro = false
    }

    private fun handlePause() {
        if (mediaPlayer == null && cancelMissingSkip()) {
            // Paused while moving on from a missing song: Play starts the song it was moving to.
            abandonAudioFocus()
            releaseWakeLockBetweenSongs()
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
            savePlaybackSnapshot()
            return
        }
        if (mediaPlayer?.isPlaying == true) {
            mediaPlayer?.pause()
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
            savePlaybackSnapshot()
        } else if (mediaPlayer != null && startPending && !pausedBeforeStart) {
            // Paused before the song started: hold it, rather than starting it once it's ready.
            pausedBeforeStart = true
            skipPendingAnnouncement()
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
            savePlaybackSnapshot()
        } else if (outroPending) {
            outroPending = false
            pausedInOutro = true
            clearPendingIntro()
            releaseWakeLockBetweenSongs()
            updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
            savePlaybackSnapshot()
        }
    }

    /** Plays the paused song, or lets a held start go ahead once the song is ready. */
    private fun resumePlayer() {
        val player = mediaPlayer ?: return
        if (startPending) {
            pausedBeforeStart = false
            return
        }
        if (pausedInOutro) {
            pausedInOutro = false
            onTrackCompleted()
            return
        }
        if (!player.isPlaying) {
            player.start()
            updatePlaybackState(PlaybackStateCompat.STATE_PLAYING)
            // Only counts a song that was paused before it had started.
            recordPlayOnce(player)
            savePlaybackSnapshot()
        }
    }

    private fun holdWakeLockBetweenSongs() {
        runCatching { gapWakeLock.acquire(GAP_WAKE_LOCK_TIMEOUT_MS) }
            .onFailure { Log.w("MyMusicService", "Could not hold wake lock between songs", it) }
    }

    private fun releaseWakeLockBetweenSongs() {
        runCatching { if (gapWakeLock.isHeld) gapWakeLock.release() }
    }

    @VisibleForTesting
    internal fun isGapWakeLockHeldForTesting(): Boolean = gapWakeLock.isHeld

    @VisibleForTesting
    internal fun hasAudioFocusRequestForTesting(): Boolean = audioFocusRequest != null

    private fun teardownPlayer() {
        releaseWakeLockBetweenSongs()
        resumeOnAudioFocusGain = false
        // Read before the player goes.
        val lastPosition = positionToSaveMs()
        releaseMediaPlayer()
        abandonAudioFocus()
        savePlaybackSnapshot(positionMsOverride = lastPosition)
    }

    private fun handleStop() {
        cancelMissingSkip()
        clearMissingRun()
        cancelAudioFocusWait()
        teardownPlayer()
        updatePlaybackState(PlaybackStateCompat.STATE_STOPPED)
        consecutivePlaybackErrors = 0
    }

    @VisibleForTesting
    internal fun updatePlaybackState(
        state: Int,
        errorMessage: String? = null,
        positionMsOverride: Long? = null,
        updateNotification: Boolean = true,
    ) {
        logPlaybackState(state)
        val position = positionMsOverride ?: mediaPlayer?.currentPosition?.toLong() ?: 0L
        scheduleEndOfTrackPreGeneration(state, position)
        val speed = if (state == PlaybackStateCompat.STATE_PLAYING) 1f else 0f
        val playbackActions = resolvePlaybackActions(
            state = state,
            queueSize = playlistQueue.size,
            queueIndex = currentQueueIndex,
            canSeek = mediaPlayer != null
        )

        val builder = PlaybackStateCompat.Builder()
            .setActions(playbackActions)
            .setState(state, position, speed, SystemClock.elapsedRealtime())

        if (state == PlaybackStateCompat.STATE_ERROR && errorMessage != null) {
            builder.setErrorMessage(
                PlaybackStateCompat.ERROR_CODE_APP_ERROR,
                errorMessage
            )
        } else {
            builder.setErrorMessage(
                PlaybackStateCompat.ERROR_CODE_UNKNOWN_ERROR,
                null
            )
        }

        if (playlistQueue.isNotEmpty() && currentQueueIndex >= 0) {
            builder.setActiveQueueItemId(currentQueueIndex.toLong())
        } else {
            builder.setActiveQueueItemId(PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN)
        }

        // Add the flag and favorite buttons for Android Auto
        val currentUri = currentFileInfo?.uriString ?: currentMediaId
        if (currentUri != null) {
            val isFlagged = currentUri in SongMarks.read(this, SongMark.FLAG)
            builder.addCustomAction(
                CUSTOM_ACTION_FLAG,
                if (isFlagged) "Unflag" else "Flag",
                if (isFlagged) R.drawable.ic_flag_filled else R.drawable.ic_flag
            )
            val isFavorite = currentUri in SongMarks.read(this, SongMark.FAVORITE)
            builder.addCustomAction(
                CUSTOM_ACTION_FAVORITE,
                if (isFavorite) "Remove from favorites" else "Add to favorites",
                if (isFavorite) R.drawable.ic_car_favorite_filled else R.drawable.ic_car_favorite
            )
        }

        session.setPlaybackState(builder.build())
        if (updateNotification) updateNowPlayingNotification(state)
    }

    /**
     * Redraws the flag and favorite buttons after a song is marked, here or on the phone. The
     * rest of the state stays as it was: an error keeps its message, and a restored song that
     * has no player yet keeps its position.
     */
    private fun refreshMarkButtons() {
        val last = lastPlaybackState() ?: return
        if (last.state == PlaybackStateCompat.STATE_NONE) return
        val isPlaying = last.state == PlaybackStateCompat.STATE_PLAYING
        updatePlaybackState(
            last.state,
            errorMessage = last.errorMessage?.toString(),
            positionMsOverride = if (isPlaying) null else last.position,
            updateNotification = false
        )
    }

    @VisibleForTesting
    internal fun resolvePlaybackActions(
        state: Int,
        queueSize: Int,
        queueIndex: Int,
        canSeek: Boolean
    ): Long {
        val baseActions = when (state) {
            PlaybackStateCompat.STATE_PLAYING -> {
                PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_STOP
            }
            PlaybackStateCompat.STATE_PAUSED -> {
                PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_STOP
            }
            PlaybackStateCompat.STATE_STOPPED -> {
                PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
            }
            else -> {
                PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID
            }
        }

        val queueActions = if (queueSize > 1 && queueIndex >= 0) {
            var actions = 0L
            if (queueIndex < queueSize - 1) {
                actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_NEXT
            }
            if (queueIndex > 0) {
                actions = actions or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
            }
            actions or PlaybackStateCompat.ACTION_SKIP_TO_QUEUE_ITEM
        } else {
            0L
        }

        val seekActions = if (canSeek) PlaybackStateCompat.ACTION_SEEK_TO else 0L
        val repeatActions = PlaybackStateCompat.ACTION_SET_REPEAT_MODE
        // Prepare only does something before any state is published (see publishRestoredState).
        val prepareActions = if (state == PlaybackStateCompat.STATE_NONE) PlaybackStateCompat.ACTION_PREPARE else 0L
        return baseActions or queueActions or seekActions or repeatActions or prepareActions
    }

    private suspend fun updateMetadata(fileInfo: MediaFileInfo) {
        val runtimeMetadata = MediaMetadataHelper.extractMetadata(this, fileInfo.uriString)
        val title = runtimeMetadata?.title?.takeIf { it.isNotBlank() }
            ?: fileInfo.cleanTitle
        val artist = runtimeMetadata?.artist ?: fileInfo.artist
        val album = runtimeMetadata?.album ?: fileInfo.album
        val duration = runtimeMetadata?.durationMs?.toLongOrNull() ?: fileInfo.durationMs ?: 0L
        val year = runtimeMetadata?.year?.toLongOrNull() ?: (fileInfo.year ?: 0).toLong()
        
        val embeddedArtBitmap = runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(this, Uri.parse(fileInfo.uriString))
                retriever.embeddedPicture?.let { decodeSampledBitmapFromBytes(it) }
            } finally {
                try { retriever.release() } catch (_: Exception) { }
            }
        }.onFailure { Timber.w(it, "Failed to read embedded art via MMR") }.getOrNull()

        val albumArtBitmap = if (embeddedArtBitmap != null) {
            embeddedArtBitmap
        } else {
            val media3Art = runCatching {
                extractArtworkFromMedia3(this@MyMusicService, fileInfo.uriString)?.let { artBytes ->
                    decodeSampledBitmapFromBytes(artBytes)
                }
            }.onFailure { Timber.w(it, "Failed to read embedded art via media3") }.getOrNull()
            media3Art ?: runCatching {
                Mp4CoverExtractor.extractCoverArt(this@MyMusicService, fileInfo.uriString)?.let { artBytes ->
                    decodeSampledBitmapFromBytes(artBytes)
                }
            }.onFailure { Timber.w(it, "Failed to read art from MP4 atoms") }.getOrNull()
            ?: runCatching {
                extractFolderArt(this@MyMusicService, Uri.parse(fileInfo.uriString))
            }.onFailure { Timber.w(it, "Failed to read folder art") }.getOrNull()
            ?: loadPlaceholderArt()
        }

        val genre = runtimeMetadata?.genre ?: fileInfo.genre
        val builder = MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, fileInfo.uriString)
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, artist)
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, album)
            .putString(MediaMetadataCompat.METADATA_KEY_GENRE, genre)
            .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, duration)
            .putLong(MediaMetadataCompat.METADATA_KEY_YEAR, year)
        albumArtBitmap?.let { bitmap ->
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, bitmap)
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_ART, bitmap)
            builder.putBitmap(MediaMetadataCompat.METADATA_KEY_DISPLAY_ICON, bitmap)
        }
        val metadata = builder.build()
        // Reading tags and artwork takes a while; if another song has become current since,
        // this one's details mustn't replace its.
        if (currentMediaId != fileInfo.uriString) return
        lastMetadata = metadata
        session.setMetadata(metadata)
        refreshNotificationAfterMetadata()
    }

    /**
     * Brings the now-playing notification up to date with new details, only when there is a
     * player: a restored song nobody has played this session (#541) mustn't post one.
     */
    @VisibleForTesting
    internal fun refreshNotificationAfterMetadata() {
        if (mediaPlayer == null) return
        updateNowPlayingNotification(lastPlaybackState()?.state ?: PlaybackStateCompat.STATE_NONE)
    }

    @OptIn(markerClass = [UnstableApi::class])
    private suspend fun extractArtworkFromMedia3(context: Context, uriString: String): ByteArray? {
        return try {
            val mediaItem = androidx.media3.common.MediaItem.fromUri(uriString)
            MetadataRetriever.Builder(context, mediaItem).build().use { retriever ->
                val trackGroups = retriever.retrieveTrackGroups().await()
                for (i in 0 until trackGroups.length) {
                    val trackGroup = trackGroups[i]
                    for (j in 0 until trackGroup.length) {
                        val metadata = trackGroup.getFormat(j).metadata ?: continue
                        for (k in 0 until metadata.length()) {
                            when (val entry = metadata[k]) {
                                is ApicFrame -> return@use entry.pictureData
                                is PictureFrame -> return@use entry.pictureData
                            }
                        }
                    }
                }
                null
            }
        } catch (e: Exception) {
            null
        }
    }

    @VisibleForTesting
    internal fun calculateAlbumArtInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int = ALBUM_ART_TARGET_SIZE_PX,
        reqHeight: Int = ALBUM_ART_TARGET_SIZE_PX
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1

        if (height > reqHeight || width > reqWidth) {
            while (height / (inSampleSize * 2) >= reqHeight || width / (inSampleSize * 2) >= reqWidth) {
                inSampleSize *= 2
            }
        }

        return inSampleSize.coerceAtLeast(1)
    }

    private fun decodeSampledBitmapFromBytes(bytes: ByteArray): Bitmap? {
        if (bytes.isEmpty()) return null
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOptions)
        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateAlbumArtInSampleSize(boundsOptions)
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOptions)
    }

    @VisibleForTesting
    internal fun decodeSampledBitmapFromStream(openInputStream: () -> InputStream?): Bitmap? {
        val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        val boundsStream = openInputStream() ?: return null
        boundsStream.use { BitmapFactory.decodeStream(it, null, boundsOptions) }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = calculateAlbumArtInSampleSize(boundsOptions)
        }
        return openInputStream()?.use { BitmapFactory.decodeStream(it, null, decodeOptions) }
    }

    // LruCache for found folder-art bitmaps; separate set tracks folders with no art
    // to avoid repeated SAF lookups. Both are cleared when the library is rescanned.
    private val folderArtCache = object : LruCache<String, Bitmap>(FOLDER_ART_CACHE_MAX_KB) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val folderArtNotFound = mutableSetOf<String>()

    @Volatile
    private var cachedPlaceholderArt: Bitmap? = null

    private fun loadPlaceholderArt(): Bitmap? {
        cachedPlaceholderArt?.let { return it }
        val drawable = ContextCompat.getDrawable(this, R.drawable.ic_album_placeholder) ?: return null
        val width = if (drawable.intrinsicWidth > 0) drawable.intrinsicWidth else 512
        val height = if (drawable.intrinsicHeight > 0) drawable.intrinsicHeight else 512
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        cachedPlaceholderArt = bitmap
        return bitmap
    }

    private fun extractFolderArt(context: Context, trackUri: Uri): Bitmap? {
        val docId = try { DocumentsContract.getDocumentId(trackUri) } catch (_: Exception) { return null }
        val parentDocId = docId.substringBeforeLast('/')
        if (parentDocId == docId) return null // track is at tree root, no parent folder

        if (folderArtNotFound.contains(parentDocId)) return null
        folderArtCache[parentDocId]?.let { return it }

        for (name in FOLDER_ART_CANDIDATES) {
            val siblingUri = try {
                DocumentsContract.buildDocumentUriUsingTree(trackUri, "$parentDocId/$name")
            } catch (_: Exception) { continue }
            val bitmap = try {
                decodeSampledBitmapFromStream {
                    context.contentResolver.openInputStream(siblingUri)
                }
            } catch (e: Exception) {
                Timber.w(e, "Failed to open folder art: $siblingUri")
                null
            }
            if (bitmap != null) {
                folderArtCache.put(parentDocId, bitmap)
                return bitmap
            }
        }

        folderArtNotFound.add(parentDocId)
        return null
    }

    private fun ensureNotificationChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val existing = manager.getNotificationChannel(NOW_PLAYING_CHANNEL_ID)
        if (existing != null) return
        val channel = NotificationChannel(
            NOW_PLAYING_CHANNEL_ID,
            "Now Playing",
            NotificationManager.IMPORTANCE_LOW
        )
        manager.createNotificationChannel(channel)
    }

    private fun lastPlaybackState(): PlaybackStateCompat? =
        session.controller?.playbackState

    private fun buildNowPlayingNotification(state: Int): android.app.Notification {
        val metadata = lastMetadata ?: session.controller?.metadata
        val title = metadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE) ?: "My Media Player"
        val artist = metadata?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)
        val art = metadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ART) ?:
            metadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
        val isPlaying = state == PlaybackStateCompat.STATE_PLAYING
        val hasPrev = playlistQueue.size > 1 && currentQueueIndex > 0
        val hasNext = playlistQueue.size > 1 && currentQueueIndex < playlistQueue.size - 1

        val builder = NotificationCompat.Builder(this, NOW_PLAYING_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_player)
            .setColor(0xFFFF9900.toInt())
            .setContentTitle(title)
            .setContentText(artist)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)

        if (art != null) {
            builder.setLargeIcon(art)
        }

        val contentIntent = session.controller?.sessionActivity
        if (contentIntent != null) {
            builder.setContentIntent(contentIntent)
        }

        if (hasPrev) {
            builder.addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_media_previous,
                    "Previous",
                    MediaButtonReceiver.buildMediaButtonPendingIntent(
                        this,
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                    )
                )
            )
        }

        val playPauseAction = if (isPlaying) {
            NotificationCompat.Action(
                android.R.drawable.ic_media_pause,
                "Pause",
                MediaButtonReceiver.buildMediaButtonPendingIntent(
                    this,
                    PlaybackStateCompat.ACTION_PAUSE
                )
            )
        } else {
            NotificationCompat.Action(
                android.R.drawable.ic_media_play,
                "Play",
                MediaButtonReceiver.buildMediaButtonPendingIntent(
                    this,
                    PlaybackStateCompat.ACTION_PLAY
                )
            )
        }
        builder.addAction(playPauseAction)

        if (hasNext) {
            builder.addAction(
                NotificationCompat.Action(
                    android.R.drawable.ic_media_next,
                    "Next",
                    MediaButtonReceiver.buildMediaButtonPendingIntent(
                        this,
                        PlaybackStateCompat.ACTION_SKIP_TO_NEXT
                    )
                )
            )
        }

        val compactIndices = when {
            hasPrev && hasNext -> intArrayOf(0, 1, 2)
            hasPrev || hasNext -> intArrayOf(0, 1)
            else -> intArrayOf(0)
        }

        builder.setStyle(
            androidx.media.app.NotificationCompat.MediaStyle()
                .setMediaSession(session.sessionToken)
                .setShowActionsInCompactView(*compactIndices)
        )

        return builder.build()
    }

    private fun buildLaunchIntent(): PendingIntent? {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun updateNowPlayingNotification(state: Int) {
        val notification = buildNowPlayingNotification(state)
        runCatching {
            when (state) {
                PlaybackStateCompat.STATE_PLAYING -> {
                    startForeground(NOW_PLAYING_NOTIFICATION_ID, notification)
                    ensureStartedService()
                }
                PlaybackStateCompat.STATE_PAUSED -> {
                    stopForeground(STOP_FOREGROUND_DETACH)
                    notificationManager.notify(NOW_PLAYING_NOTIFICATION_ID, notification)
                }
                else -> {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    notificationManager.cancel(NOW_PLAYING_NOTIFICATION_ID)
                    // Not on ERROR: a failed request (e.g. an unknown playlist) can report it while
                    // a song is still playing. handlePlaybackError releases when it gives up.
                    if (state == PlaybackStateCompat.STATE_STOPPED) releaseStartedService()
                }
            }
        }.onFailure {
            Log.w("MyMusicService", "Failed to update now playing notification", it)
        }
    }

    internal fun buildHomeItems(): List<MediaItem> {
        val items = mutableListOf<MediaItem>()
        val childListExtras = Bundle().apply {
            putInt(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
        val playlistCount = mediaCacheService.discoveredPlaylists.size
        val songCount = mediaCacheService.cachedMusicFiles.size
        // Any songs, hidden or not, so the Christmas and Worship playlists stay reachable when every song
        // is hidden. A library of only podcasts has no smart playlists to show.
        if (playlistCount > 0 || mediaCacheService.allMusicFiles.isNotEmpty()) {
            val playlistSubtitle = if (playlistCount > 0)
                "$playlistCount playlist${if (playlistCount != 1) "s" else ""}"
            else
                "Smart Playlists"
            items.add(
                createBrowsableMediaItem(
                    mediaId = PLAYLISTS_ID,
                    title = "Playlists",
                    subtitle = playlistSubtitle,
                    icon = CarIcon.PLAYLISTS,
                    extras = childListExtras
                )
            )
        }

        if (songCount > 0) {
            ensureMetadataIndexes()
            val genreCount = mediaCacheService.genres().size
            val decadeCount = mediaCacheService.decades().size
            val albumCount = mediaCacheService.albums().size
            val artistCount = mediaCacheService.artists().size

            items.add(
                createBrowsableMediaItem(
                    mediaId = GENRES_ID,
                    title = "Genres",
                    subtitle = "$genreCount genre${if (genreCount != 1) "s" else ""}",
                    icon = CarIcon.GENRES,
                    extras = childListExtras
                )
            )
            // A classical-only library has no decades (#544): don't offer an empty list.
            if (decadeCount > 0) {
                items.add(
                    createBrowsableMediaItem(
                        mediaId = DECADES_ID,
                        title = "Decades",
                        subtitle = "$decadeCount decade${if (decadeCount != 1) "s" else ""}",
                        icon = CarIcon.DECADES,
                        extras = childListExtras
                    )
                )
            }
            items.add(
                createBrowsableMediaItem(
                    mediaId = ALBUMS_ID,
                    title = "Albums",
                    subtitle = "$albumCount album${if (albumCount != 1) "s" else ""}",
                    icon = CarIcon.ALBUMS,
                    extras = childListExtras
                )
            )
            items.add(
                createBrowsableMediaItem(
                    mediaId = ARTISTS_ID,
                    title = "Artists",
                    subtitle = "$artistCount artist${if (artistCount != 1) "s" else ""}",
                    icon = CarIcon.ARTISTS,
                    extras = childListExtras
                )
            )
            items.add(
                createBrowsableMediaItem(
                    mediaId = SONGS_ID,
                    title = "Songs",
                    subtitle = "$songCount song${if (songCount != 1) "s" else ""}",
                    icon = CarIcon.SONGS,
                    extras = childListExtras
                )
            )
        }
        return items
    }

    private fun createBrowsableMediaItem(
        mediaId: String,
        title: String,
        subtitle: String,
        icon: CarIcon,
        extras: Bundle
    ): MediaItem {
        return MediaItem(
            MediaDescriptionCompat.Builder()
                .setMediaId(mediaId)
                .setTitle(title)
                .setSubtitle(subtitle)
                .setIconUri(icon.uri(this))
                .setExtras(extras)
                .build(),
            MediaItem.FLAG_BROWSABLE
        )
    }

    @VisibleForTesting
    internal fun resolvePendingQueueIfNeeded() {
        val uris = pendingQueueRestoreUris ?: return
        pendingQueueRestoreUris = null
        val savedIndex = currentQueueIndex
        resolveQueueUris(uris, savedIndex)
        updateSessionQueue()
    }

    @VisibleForTesting
    internal fun currentPlaylistQueue(): List<MediaFileInfo> = playlistQueue

    @VisibleForTesting
    internal fun queueFileWritesForTesting(): Int = queueStore.writeCount

    @VisibleForTesting
    internal fun sessionQueueUpdatesForTesting(): Int = sessionQueueUpdates

    @VisibleForTesting
    internal fun flushQueueWritesForTesting() = queueStore.flush()

    @VisibleForTesting
    internal fun hasPendingQueueRestore(): Boolean = pendingQueueRestoreUris != null

    @VisibleForTesting
    internal fun seedPendingQueueRestoreForTesting(uris: List<String>, index: Int) {
        pendingQueueRestoreUris = uris
        currentQueueIndex = index
    }

    private fun resolveQueueUris(uris: List<String>, savedIndex: Int) {
        val byUri = mediaCacheService.getFileIndexByUri()
        playlistQueue = uris.map { uri ->
            byUri[uri] ?: MediaFileInfo(
                uriString = uri,
                displayName = uri,
                sizeBytes = 0L,
                title = uri
            )
        }
        val clampedIndex = savedIndex.coerceIn(-1, playlistQueue.lastIndex)
        currentQueueIndex = if (clampedIndex >= 0) clampedIndex else 0
        // The index is saved with every snapshot but the queue only when it changes, so after a
        // crash they can disagree; the saved song then decides where in the queue we are.
        val savedMediaUri = getPrefs(this).getString(KEY_RESUME_MEDIA_URI, null)
        if (savedMediaUri != null && playlistQueue.getOrNull(currentQueueIndex)?.uriString != savedMediaUri) {
            playlistQueue.indexOfFirst { it.uriString == savedMediaUri }.takeIf { it >= 0 }?.let { currentQueueIndex = it }
        }
        if (!queueRestoredFromLegacyPrefs) queueStore.markWritten(playlistQueue)
    }

    @VisibleForTesting
    internal fun lastMetadataForTesting(): MediaMetadataCompat? = lastMetadata

    @VisibleForTesting
    internal fun pendingResumePositionForTesting(): Long? = pendingResumePositionMs

    /** The saved song to resume, if any: the queue's current song, or the last one played. */
    private fun resumableTrack(): MediaFileInfo? {
        if (queueFinished) return null
        val uri = currentMediaId ?: return null
        return playlistQueue.getOrNull(currentQueueIndex)?.takeIf { it.uriString == uri }
            ?: mediaCacheService.getFileByUri(uri)
            ?: currentFileInfo?.takeIf { it.uriString == uri }
    }

    /** The recent root's one item: the song to resume, played by [RECENT_ITEM_PREFIX]. */
    @VisibleForTesting
    internal fun buildRecentItems(): List<MediaItem> {
        val track = resumableTrack() ?: return emptyList()
        // Before the cache loads, a restored song may only know its URI: use the file name in it.
        val title = listOf(track.title, track.cleanTitle, track.displayName)
            .firstOrNull { !it.isNullOrBlank() && it != track.uriString }
            ?: Uri.decode(track.uriString).substringAfterLast('/').substringAfterLast(':')
                .substringBeforeLast('.')
                .takeIf { name ->
                    // A MediaStore URI ends in the song's ID, which isn't a name; a file can
                    // still be called "1989".
                    name.isNotBlank() &&
                        !(Uri.parse(track.uriString).authority == MediaStore.AUTHORITY && name.all { it.isDigit() })
                }
            ?: "Last played"
        val description = MediaDescriptionCompat.Builder()
            .setMediaId(RECENT_ITEM_PREFIX + track.uriString)
            .setTitle(title)
            .setSubtitle(track.artist)
            .setIconUri(CarIcon.TRACK.uri(this))
            .build()
        return listOf(MediaItem(description, MediaItem.FLAG_PLAYABLE))
    }

    /**
     * Shows the restored song in the session as paused at its saved position, so Android Auto
     * and the system media controls show what Play will resume (#541). Only while nothing is
     * playing or starting and the session has no state yet. No notification: a song nobody has
     * played in this session mustn't put one on the phone.
     */
    private fun publishRestoredState() {
        if (mediaPlayer != null || startPending) return
        val current = session.controller.playbackState?.state ?: PlaybackStateCompat.STATE_NONE
        if (current != PlaybackStateCompat.STATE_NONE) return
        val track = resumableTrack() ?: return
        currentFileInfo = track
        // What the library already knows, at once; the full tags and artwork follow.
        val basic = MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, track.uriString)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.cleanTitle)
                .apply {
                    track.artist?.let { putString(MediaMetadataCompat.METADATA_KEY_ARTIST, it) }
                    track.album?.let { putString(MediaMetadataCompat.METADATA_KEY_ALBUM, it) }
                    track.durationMs?.let { putLong(MediaMetadataCompat.METADATA_KEY_DURATION, it) }
                }
                .build()
        lastMetadata = basic
        session.setMetadata(basic)
        serviceScope.launch { updateMetadata(track) }
        updatePlaybackState(
            PlaybackStateCompat.STATE_PAUSED,
            positionMsOverride = pendingResumePositionMs ?: 0L,
            updateNotification = false
        )
    }

    @VisibleForTesting
    internal fun restorePlaybackSnapshot() {
        val prefs = getPrefs(this@MyMusicService)
        repeatMode = prefs.getInt(KEY_RESUME_REPEAT_MODE, PlaybackStateCompat.REPEAT_MODE_NONE)
        session.setRepeatMode(repeatMode)
        queueIsShuffled = prefs.getBoolean(KEY_RESUME_QUEUE_SHUFFLED, false)
        queueFinished = prefs.getBoolean(KEY_RESUME_QUEUE_FINISHED, false)
        pausedInOutro = prefs.getBoolean(KEY_RESUME_PAUSED_IN_OUTRO, false)

        val savedQueueUris = queueStore.read()
        queueRestoredFromLegacyPrefs = savedQueueUris == null && prefs.contains(KEY_RESUME_QUEUE_URIS)
        val queueUris = savedQueueUris ?: prefs.getString(KEY_RESUME_QUEUE_URIS, null).orEmpty()
            .split('\n').filter { it.isNotBlank() }
        if (queueUris.isNotEmpty() && mediaCacheService.hasCachedFiles()) {
            resolveQueueUris(queueUris, prefs.getInt(KEY_RESUME_QUEUE_INDEX, -1))
            currentPlaylistName = prefs.getString(KEY_RESUME_QUEUE_TITLE, null)
            updateSessionQueue()
        } else if (queueUris.isNotEmpty()) {
            // Cache isn't loaded yet (the common cold-start case) — every lookup
            // below would miss, so resolving now would build a full-size queue of
            // placeholder MediaFileInfo (title = raw URI) and ship it over Binder
            // via updateSessionQueue(), duplicating the real cache load that's
            // about to run in loadCachedTreeIfAvailable(). Defer until that
            // finishes (see resolvePendingQueueIfNeeded()), so this resolves once,
            // with real data (#382).
            pendingQueueRestoreUris = queueUris
            currentQueueIndex = prefs.getInt(KEY_RESUME_QUEUE_INDEX, -1)
            currentPlaylistName = prefs.getString(KEY_RESUME_QUEUE_TITLE, null)
        } else {
            playlistQueue = emptyList()
            currentQueueIndex = -1
            currentPlaylistName = null
            updateSessionQueue()
        }

        val savedMediaUri = prefs.getString(KEY_RESUME_MEDIA_URI, null)
        if (!savedMediaUri.isNullOrBlank()) {
            currentMediaId = savedMediaUri
            currentFileInfo = playlistQueue.firstOrNull { it.uriString == savedMediaUri }
                ?: mediaCacheService.getFileByUri(savedMediaUri)
                ?: MediaFileInfo(
                    uriString = savedMediaUri,
                    displayName = savedMediaUri,
                    sizeBytes = 0L,
                    title = savedMediaUri
                )
            if (currentQueueIndex < 0 && playlistQueue.isNotEmpty()) {
                currentQueueIndex = playlistQueue.indexOfFirst { it.uriString == savedMediaUri }
            }
        }

        val savedPosition = prefs.getLong(KEY_RESUME_POSITION_MS, 0L)
        pendingResumePositionMs = if (savedPosition > 0L) savedPosition else null
    }

    @VisibleForTesting
    internal suspend fun handlePlaySingleItemForTesting(mediaId: String) = handlePlaySingleItem(mediaId)

    @VisibleForTesting
    internal suspend fun handlePlaySmartPlaylistForTesting(smartId: String) =
        handlePlaySmartPlaylist(SMART_PLAYLIST_PREFIX + smartId)

    @VisibleForTesting
    internal fun setRepeatModeForTesting(mode: Int) = applyRepeatMode(mode)

    @VisibleForTesting
    internal fun playProvidedUriListForTesting(uris: List<String>, shuffle: Boolean, queueTitle: String) =
        playProvidedUriList(uris, shuffle, queueTitle, setSearchResults = false)

    @VisibleForTesting
    internal fun handlePlayUiListForTesting(extras: Bundle) = callback.handlePlayUiList(extras)

    @VisibleForTesting
    internal fun handlePlaySearchListForTesting(extras: Bundle) = callback.handlePlaySearchList(extras)

    @VisibleForTesting
    internal fun handlePlayForTesting() = callback.onPlay()

    @VisibleForTesting
    internal fun handlePauseForTesting() = callback.onPause()

    @VisibleForTesting
    internal fun handleSkipToNextForTesting() = callback.onSkipToNext()

    @VisibleForTesting
    internal fun handleSkipToPreviousForTesting() = callback.onSkipToPrevious()

    @VisibleForTesting
    internal fun handleSeekToForTesting(positionMs: Long) = callback.onSeekTo(positionMs)

    @VisibleForTesting
    internal fun handlePlaybackErrorForTesting(message: String) {
        consecutivePlaybackErrors = MAX_CONSECUTIVE_PLAYBACK_ERRORS
        handlePlaybackError(message)
    }

    @VisibleForTesting
    internal fun handleStopForTesting() = handleStop()

    @VisibleForTesting
    internal fun onTrackCompletedForTesting() = onTrackCompleted()

    @VisibleForTesting
    internal fun currentQueueIndexForTesting(): Int = currentQueueIndex

    @VisibleForTesting
    internal fun currentMediaIdForTesting(): String? = currentMediaId

    @VisibleForTesting
    internal fun setQueueIndexForTesting(index: Int) {
        currentQueueIndex = index
    }

    @VisibleForTesting
    internal fun queuePreservationGuardWouldFire(mediaId: String): Boolean =
        playlistQueue.isNotEmpty() &&
            currentQueueIndex in playlistQueue.indices &&
            playlistQueue[currentQueueIndex].uriString == mediaId

    @VisibleForTesting
    internal fun savePlaybackSnapshot(positionMsOverride: Long? = null) {
        val currentUri = currentMediaId ?: currentFileInfo?.uriString
        val position = positionMsOverride ?: positionToSaveMs()
        val editor = getPrefs(this@MyMusicService)
            .edit()
            .putString(KEY_RESUME_MEDIA_URI, currentUri)
            .putLong(KEY_RESUME_POSITION_MS, position)
            .putInt(KEY_RESUME_REPEAT_MODE, repeatMode)
            .putBoolean(KEY_RESUME_QUEUE_SHUFFLED, queueIsShuffled)
            .putBoolean(KEY_RESUME_QUEUE_FINISHED, queueFinished)
            .putBoolean(KEY_RESUME_PAUSED_IN_OUTRO, pausedInOutro)
        // While a queue restore is still pending (#382), playlistQueue is
        // deliberately empty — writing it now would permanently overwrite the
        // real saved queue still sitting in prefs before it's ever resolved
        // (e.g. if onDestroy() or onPlay() triggers a snapshot save mid cold-start).
        // Leave the existing KEY_RESUME_QUEUE_* values untouched until resolved.
        if (pendingQueueRestoreUris == null) {
            editor
                .putInt(KEY_RESUME_QUEUE_INDEX, currentQueueIndex)
                .putString(KEY_RESUME_QUEUE_TITLE, currentPlaylistName)
            queueRestoredFromLegacyPrefs = false
            queueStore.saveIfChanged(playlistQueue) {
                // Only once the file holds the queue, so a kill in between can't lose it. Runs on
                // the writer thread, and only after a successful write.
                val prefs = getPrefs(this@MyMusicService)
                if (prefs.contains(KEY_RESUME_QUEUE_URIS)) prefs.edit().remove(KEY_RESUME_QUEUE_URIS).apply()
            }
        }
        editor.apply()
    }

    /**
     * The position a snapshot should keep. Until the player has prepared and sought to it, the
     * saved resume position still stands: no player yet, or one still preparing, reads 0.
     */
    private fun positionToSaveMs(): Long = pendingResumePositionMs ?: currentPositionSafeMs()

    private fun currentPositionSafeMs(): Long =
        runCatching { mediaPlayer?.currentPosition?.toLong() ?: 0L }.getOrDefault(0L)

    private fun unduckIfNeeded() {
        if (!isDuckedForFocusLoss) return
        mediaPlayer?.setVolume(1.0f, 1.0f)
        isDuckedForFocusLoss = false
    }

    private fun bundleOfContentStyle(key: String, value: Int): Bundle =
        Bundle().apply { putInt(key, value) }
}
