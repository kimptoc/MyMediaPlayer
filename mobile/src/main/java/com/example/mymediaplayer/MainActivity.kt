package com.example.mymediaplayer

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import androidx.core.content.edit
import androidx.core.net.toUri
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.Manifest
import android.app.SearchManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.graphics.Bitmap
import android.widget.Toast
import java.io.File
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.lifecycleScope
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.example.mymediaplayer.shared.ApiKeyStore
import com.example.mymediaplayer.shared.BrowseLog
import com.example.mymediaplayer.shared.ChristmasVisibility
import com.example.mymediaplayer.shared.shouldHideChristmas
import com.example.mymediaplayer.shared.LibraryHiding
import com.example.mymediaplayer.shared.WorshipVisibility
import com.example.mymediaplayer.shared.MoodRatings
import com.example.mymediaplayer.shared.shouldHideWorship
import com.example.mymediaplayer.shared.MediaCacheService
import com.example.mymediaplayer.shared.MyMusicService
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.StorageProfile
import com.example.mymediaplayer.shared.UriListTransfer
import com.example.mymediaplayer.shared.UriListTransfer.ACTION_PLAY_SEARCH_LIST
import com.example.mymediaplayer.shared.UriListTransfer.ACTION_PLAY_UI_LIST
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_SEARCH_URIS
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_SEARCH_SHUFFLE
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_URIS
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_SHUFFLE
import com.example.mymediaplayer.shared.UriListTransfer.EXTRA_LIST_TITLE
import com.example.mymediaplayer.shared.playlistShortId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.app.NotificationManagerCompat

class MainActivity : ComponentActivity() {

    companion object {
        private val PREFS_NAME get() = StorageProfile.name("mymediaplayer_prefs")
        private const val KEY_TREE_URI = "tree_uri"
        private const val KEY_PLAYLIST_TREE_URI = "playlist_tree_uri"
        private const val KEY_SCAN_LIMIT = "scan_limit"
        private const val KEY_SCAN_DEEP = "scan_deep"
        private const val KEY_SCAN_WHOLE_DRIVE = "scan_whole_drive"
        private const val KEY_NOTIF_PROMPTED = "notif_prompted"
        private const val KEY_NOTIF_PROMPT_STATE = "notif_prompt_state"
        private const val NOTIF_PROMPT_UNKNOWN = 0
        private const val NOTIF_PROMPT_REQUESTED = 1
        private const val NOTIF_PROMPT_GRANTED = 2
        private const val NOTIF_PROMPT_DENIED = 3
        private const val KEY_TRACK_VOICE_INTRO_ENABLED = "track_voice_intro_enabled"
        private const val KEY_TRACK_VOICE_OUTRO_ENABLED = "track_voice_outro_enabled"
        private const val KEY_DEBUG_CLOUD_ANNOUNCEMENTS = "debug_cloud_announcements"
        private const val KEY_BT_AUTOPLAY_ENABLED = "bt_autoplay_enabled"
        private const val KEY_BT_AUTOPLAY_ADDRESSES = "bt_autoplay_addresses"
        private const val KEY_BT_AUTOPLAY_DEVICES = "bt_autoplay_devices"
        private const val KEY_BT_LAST_AUTOPLAY_MS = "bt_last_autoplay_ms"
        private const val KEY_BT_LAST_EVENT_MS = "bt_last_event_ms"
        private const val KEY_BT_LAST_REASON = "bt_last_reason"
        private const val KEY_BT_LAST_DEVICE = "bt_last_device"
        private const val KEY_BT_LAST_DEVICE_NAME = "bt_last_device_name"
        private const val ACTION_MEDIA_PLAY_FROM_SEARCH = "android.media.action.MEDIA_PLAY_FROM_SEARCH"
        private const val ACTION_SET_MEDIA_FILES = "SET_MEDIA_FILES"
        private const val ACTION_REFRESH_LIBRARY = "REFRESH_LIBRARY"
        private const val ACTION_SET_PLAYLISTS = "SET_PLAYLISTS"
        private const val ACTION_SHUFFLE_PREFIX = "action:shuffle:"
        private const val PLAYLIST_SHORT_PREFIX = "pl:"
        private const val ACTION_SET_TRACK_VOICE_INTRO = "SET_TRACK_VOICE_INTRO"
        private const val ACTION_SET_TRACK_VOICE_OUTRO = "SET_TRACK_VOICE_OUTRO"
        private const val ACTION_SET_DEBUG_CLOUD = "SET_DEBUG_CLOUD"
        private const val ACTION_SET_CHRISTMAS_VISIBILITY = "SET_CHRISTMAS_VISIBILITY"
        private const val EXTRA_CHRISTMAS_VISIBILITY = "christmas_visibility"
        private const val KEY_CHRISTMAS_VISIBILITY = "christmas_visibility"
        private const val ACTION_SET_WORSHIP_VISIBILITY = "SET_WORSHIP_VISIBILITY"
        private const val EXTRA_WORSHIP_VISIBILITY = "worship_visibility"
        private const val KEY_WORSHIP_VISIBILITY = "worship_visibility"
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
        // Songs per ACTION_SET_MEDIA_FILES Bundle, which carries full metadata for each song.
        // Separate from UriListTransfer.MAX_URIS_PER_PART, which counts bare URIs.
        private const val MAX_MEDIA_FILES_FOR_BUNDLE = 500
    }

    private val viewModel: MainViewModel by viewModels()

    private var mediaBrowser: MediaBrowserCompat? = null
    private var mediaController: MediaControllerCompat? = null
    // The whole files, not just their URIs, so a rescan that only changes tags or flags is resent.
    private var lastSentFiles: List<com.example.mymediaplayer.shared.MediaFileInfo>? = null
    // Compared by identity: each scan or reload gives a new list, and the service then
    // reloads only if the saved cache is newer than what it holds.
    private var lastSentLargeLibrary: List<com.example.mymediaplayer.shared.MediaFileInfo>? = null
    private var lastSentPlaylistUris: List<String>? = null
    private var pendingScanLimit: Int = MediaCacheService.MAX_CACHE_SIZE
    private var pendingDeepScan: Boolean = false

    private var lastPlaybackState: PlaybackStateCompat? = null
    private var lastMetadata: MediaMetadataCompat? = null
    private var lastRepeatMode: Int = 0
    private var lastQueue: List<MediaSessionCompat.QueueItem>? = null
    private var lastMappedQueue: List<QueueEntry> = emptyList()
    private val bluetoothAutoPlayEnabled = mutableStateOf(false)
    private val trustedBluetoothDevices = mutableStateOf<List<TrustedBluetoothDevice>>(emptyList())
    private val bluetoothDiagnostics = mutableStateOf("No Bluetooth auto-play events yet")
    private var pendingVoiceSearchQuery: String? = null
    private var pendingVoiceSearchExtras: Bundle? = null
    private val showPlaylistSaveFolderPrompt = mutableStateOf(false)
    private val trackVoiceIntroEnabled = mutableStateOf(false)
    private val trackVoiceOutroEnabled = mutableStateOf(false)
    private val christmasVisibility = mutableStateOf(ChristmasVisibility.DEFAULT)
    private val worshipVisibility = mutableStateOf(WorshipVisibility.DEFAULT)
    private val moodRatingEnabled = mutableStateOf(false)
    private var lastRatedLibrary: List<com.example.mymediaplayer.shared.MediaFileInfo>? = null
    private val cloudAnnouncementKiloKey = mutableStateOf("")
    private val cloudAnnouncementTtsKey = mutableStateOf("")
    private val cloudAnnouncementGeminiKey = mutableStateOf("")
    private val ttsBackend = mutableStateOf(com.example.mymediaplayer.shared.TtsBackend.STANDARD.storageValue)
    private val debugCloudAnnouncements = mutableStateOf(false)
    private val nowPlayingArt = mutableStateOf<Bitmap?>(null)
    private val showSettings = mutableStateOf(false)

    private val bluetoothPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (!granted) {
                Toast.makeText(
                    this,
                    "Bluetooth permission denied",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    private val controllerCallback = object : MediaControllerCompat.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackStateCompat?) {
            lastPlaybackState = state
            pushPlaybackState()
            pushQueueState()
        }

        override fun onMetadataChanged(metadata: MediaMetadataCompat?) {
            lastMetadata = metadata
            nowPlayingArt.value =
                metadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART)
                    ?: metadata?.getBitmap(MediaMetadataCompat.METADATA_KEY_ART)
            pushPlaybackState()
        }

        override fun onQueueChanged(queue: MutableList<MediaSessionCompat.QueueItem>?) {
            pushQueueState()
        }

        override fun onQueueTitleChanged(title: CharSequence?) {
            pushQueueState()
        }

        override fun onRepeatModeChanged(repeatMode: Int) {
            lastRepeatMode = repeatMode
            viewModel.updateRepeatMode(repeatMode)
        }
    }

    private val connectionCallback = object : MediaBrowserCompat.ConnectionCallback() {
        override fun onConnected() {
            val browser = mediaBrowser ?: return
            val controller = MediaControllerCompat(this@MainActivity, browser.sessionToken)
            mediaController = controller
            MediaControllerCompat.setMediaController(this@MainActivity, controller)
            controller.registerCallback(controllerCallback)
            lastPlaybackState = controller.playbackState
            lastMetadata = controller.metadata
            lastRepeatMode = controller.repeatMode
            pushPlaybackState()
            pushQueueState()
            viewModel.updateRepeatMode(lastRepeatMode)
            sendTrackVoiceIntroSettingToService()
            sendTrackVoiceOutroSettingToService()
            sendChristmasVisibilityToService()
            sendWorshipVisibilityToService()
            dispatchPendingVoiceSearchIfNeeded()

            // Clear dedup state and re-send data to the (possibly recreated)
            // service instance. Clearing alone isn't enough because StateFlow
            // won't re-emit if the value hasn't changed.
            lastSentFiles = null
            lastSentLargeLibrary = null
            lastSentPlaylistUris = null
            val scanState = viewModel.uiState.value.scan
            if (scanState.scannedFiles.isNotEmpty()) {
                sendFilesToServiceIfNeeded(scanState.scannedFiles)
            }
            if (scanState.discoveredPlaylists.isNotEmpty()) {
                sendPlaylistsToServiceIfNeeded(scanState.discoveredPlaylists)
            }
        }
    }

    private val openDocumentTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            // Demo mode must not reach the user's own folders (#564).
            uri?.takeUnless { StorageProfile.isDemo }?.let {
                contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
                    putString(KEY_TREE_URI, it.toString())
                    putInt(KEY_SCAN_LIMIT, pendingScanLimit)
                    putBoolean(KEY_SCAN_DEEP, pendingDeepScan)
                    putBoolean(KEY_SCAN_WHOLE_DRIVE, false)
                }
                viewModel.setTreeUri(it)
                viewModel.onDirectorySelected(it, pendingScanLimit, deepScan = pendingDeepScan, forceRescan = true)
            }
        }

    private val openPlaylistDocumentTree =
        registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            // Demo mode must not reach the user's own folders (#564).
            uri?.takeUnless { StorageProfile.isDemo }?.let {
                contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit(commit = true) {
                    putString(KEY_PLAYLIST_TREE_URI, it.toString())
                }
                viewModel.setPlaylistTreeUri(it)
                showPlaylistSaveFolderPrompt.value = false
                Toast.makeText(this, "Playlist save folder updated", Toast.LENGTH_SHORT).show()
            }
        }

    private val requestPostNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit(commit = true) {
                putBoolean(KEY_NOTIF_PROMPTED, true)
                putInt(
                    KEY_NOTIF_PROMPT_STATE,
                    if (granted) NOTIF_PROMPT_GRANTED else NOTIF_PROMPT_DENIED
                )
            }
        }

    private val requestMediaReadPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            val limit = viewModel.pendingWholeDriveScanLimit
            viewModel.pendingWholeDriveScanLimit = null
            if (granted && limit != null) {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
                    putInt(KEY_SCAN_LIMIT, limit)
                    putBoolean(KEY_SCAN_WHOLE_DRIVE, true)
                }
                viewModel.scanWholeDevice(limit, forceRescan = true)
            } else if (!granted) {
                Toast.makeText(this, "Media permission denied", Toast.LENGTH_SHORT).show()
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC

        loadPreferences()

        refreshBluetoothState()
        maybeRequestPostNotifications()

        // The ViewModel keeps its library across rotation; reloading it would reset the library
        // view and re-announce the cache load (#516).
        if (viewModel.claimLibraryRestore()) restoreLastTreeUri()
        showPlaylistSaveFolderPrompt.value = !hasValidPlaylistSaveFolder()

        setupMediaBrowser()
        // A recreated activity gets its launch intent again; acting on it would replay
        // e.g. a voice search and restart playback.
        if (savedInstanceState == null) handleIncomingIntent(intent)

        observeViewModel()

        setContent {
            MediaPlayerAppContent()
        }
    }

    @androidx.compose.runtime.Composable
    private fun MediaPlayerAppContent() {
        MyMediaPlayerTheme {
            val uiState = viewModel.uiState.collectAsState()
            if (showSettings.value) {
                SettingsAppContent()
            } else {
                MainAppContent(uiState.value)
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun SettingsAppContent() {
        SettingsScreen(
            trackVoiceIntroEnabled = trackVoiceIntroEnabled.value,
            trackVoiceOutroEnabled = trackVoiceOutroEnabled.value,
            onToggleTrackVoiceIntro = { toggleTrackVoiceIntro() },
            onToggleTrackVoiceOutro = { toggleTrackVoiceOutro() },
            christmasVisibility = christmasVisibility.value,
            onSetChristmasVisibility = ::setChristmasVisibility,
            worshipVisibility = worshipVisibility.value,
            onSetWorshipVisibility = ::setWorshipVisibility,
            moodRatingEnabled = moodRatingEnabled.value,
            moodRatingStatus = MoodRatings.status.collectAsState().value,
            onSetMoodRatingEnabled = ::setMoodRatingEnabled,
            cloudAnnouncementKiloKey = cloudAnnouncementKiloKey.value,
            cloudAnnouncementTtsKey = cloudAnnouncementTtsKey.value,
            cloudAnnouncementGeminiKey = cloudAnnouncementGeminiKey.value,
            ttsBackend = ttsBackend.value,
            debugCloudAnnouncements = debugCloudAnnouncements.value,
            onSetDebugCloudAnnouncements = { enabled ->
                debugCloudAnnouncements.value = enabled
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
                    putBoolean(KEY_DEBUG_CLOUD_ANNOUNCEMENTS, enabled)
                }
                sendDebugCloudSettingToService(enabled)
            },
            onSaveCloudAnnouncementSettings = ::saveCloudAnnouncementSettings,
            bluetoothAutoPlayEnabled = bluetoothAutoPlayEnabled.value,
            onToggleBluetoothAutoPlay = { toggleBluetoothAutoPlay() },
            onAddCurrentBluetoothDevice = { addCurrentBluetoothDeviceToAllowlist() },
            trustedBluetoothDevices = trustedBluetoothDevices.value,
            bluetoothDiagnostics = bluetoothDiagnostics.value,
            onRemoveTrustedBluetoothDevice = { address -> removeTrustedBluetoothDevice(address) },
            onClearTrustedBluetoothDevices = { clearTrustedBluetoothDevices() },
            onRefreshBluetoothDiagnostics = { refreshBluetoothState() },
            onChoosePlaylistSaveFolder = { openPlaylistDocumentTree.launch(null) },
            onShareBrowseLog = ::shareBrowseLog,
            onBack = { showSettings.value = false }
        )
    }

    /** Offers the log of Android Auto's browsing (#570) to the app the user picks. */
    private fun shareBrowseLog() {
        lifecycleScope.launch {
            val file = File(cacheDir, "logs/android-auto-log.txt")
            val hasLog = try {
                withContext(Dispatchers.IO) { BrowseLog.get(this@MainActivity).exportTo(file) }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                Log.w("MainActivity", "Could not copy the Android Auto log", e)
                Toast.makeText(this@MainActivity, "Couldn't copy the Android Auto log", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (!hasLog) {
                Toast.makeText(this@MainActivity, "No Android Auto log yet", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.files", file)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(send, "Share Android Auto log"))
        }
    }


    private fun handleSelectFolderWithLimit(limit: Int, deepScan: Boolean) {
        pendingScanLimit = limit
        pendingDeepScan = deepScan
        openDocumentTree.launch(null)
    }

    private fun playPlaylist(
        playlist: com.example.mymediaplayer.shared.PlaylistInfo,
        scannedFiles: List<com.example.mymediaplayer.shared.MediaFileInfo>,
        discoveredPlaylists: List<com.example.mymediaplayer.shared.PlaylistInfo>
    ) {
        sendFilesToServiceIfNeeded(scannedFiles)
        sendPlaylistsToServiceIfNeeded(discoveredPlaylists)
        val mediaId = getPlaylistMediaId(playlist.uriString)
        mediaController?.transportControls?.playFromMediaId(mediaId, null)
    }

    private fun shufflePlaylistSongs(
        playlist: com.example.mymediaplayer.shared.PlaylistInfo,
        songs: List<com.example.mymediaplayer.shared.MediaFileInfo>,
        scannedFiles: List<com.example.mymediaplayer.shared.MediaFileInfo>,
        discoveredPlaylists: List<com.example.mymediaplayer.shared.PlaylistInfo>
    ) {
        if (songs.isNotEmpty()) {
            sendFilesToServiceIfNeeded(scannedFiles)
            sendPlaylistsToServiceIfNeeded(discoveredPlaylists)
            val mediaId = getPlaylistShuffleMediaId(playlist.uriString)
            mediaController?.transportControls?.playFromMediaId(mediaId, null)
        }
    }

    private fun launchOpenPlaylistDocumentTree() {
        openPlaylistDocumentTree.launch(null)
    }

    private fun handleFileClick(file: com.example.mymediaplayer.shared.MediaFileInfo) {
        playFile(file, viewModel.uiState.value.scan.scannedFiles)
    }

    private fun handlePlayPause() {
        togglePlayPause(viewModel.uiState.value.playback.isPlaying)
    }

    private fun handleToggleRepeat() {
        toggleRepeatMode(viewModel.uiState.value.playback.repeatMode)
    }

    private fun handlePlaySongs(songs: List<com.example.mymediaplayer.shared.MediaFileInfo>, queueTitle: String?) {
        playUiList(
            songs = songs,
            shuffle = false,
            queueTitle = queueTitle ?: queueTitleForCurrentUiList(viewModel.uiState.value)
        )
    }

    private fun handleShuffleSongs(songs: List<com.example.mymediaplayer.shared.MediaFileInfo>, queueTitle: String?) {
        playUiList(
            songs = songs,
            shuffle = true,
            queueTitle = queueTitle ?: queueTitleForCurrentUiList(viewModel.uiState.value)
        )
    }

    private fun handlePlaySearchResults(songs: List<com.example.mymediaplayer.shared.MediaFileInfo>) {
        playSearchResults(songs, shuffle = false)
    }

    private fun handleShuffleSearchResults(songs: List<com.example.mymediaplayer.shared.MediaFileInfo>) {
        playSearchResults(songs, shuffle = true)
    }

    private fun handleToggleFavorite(file: com.example.mymediaplayer.shared.MediaFileInfo) {
        viewModel.toggleFavorite(file.uriString)
    }

    private fun handleDismissPlaylistSaveFolderPrompt() {
        showPlaylistSaveFolderPrompt.value = false
    }

    private fun handleSetPlaylistSaveFolderNow() {
        showPlaylistSaveFolderPrompt.value = false
        openPlaylistDocumentTree.launch(null)
    }

    private fun handleOpenSettings() {
        showSettings.value = true
    }

    private fun handlePlayPlaylist(playlist: com.example.mymediaplayer.shared.PlaylistInfo) {
        playPlaylist(playlist, viewModel.uiState.value.scan.scannedFiles, viewModel.uiState.value.scan.discoveredPlaylists)
    }

    private fun handleShufflePlaylistSongs(playlist: com.example.mymediaplayer.shared.PlaylistInfo, songs: List<com.example.mymediaplayer.shared.MediaFileInfo>) {
        shufflePlaylistSongs(playlist, songs, viewModel.uiState.value.scan.scannedFiles, viewModel.uiState.value.scan.discoveredPlaylists)
    }

    @androidx.compose.runtime.Composable
    private fun MainAppContent(uiState: MainUiState) {
        MainScreen(
            uiState = uiState,
            onSelectFolderWithLimit = ::handleSelectFolderWithLimit,
            onChoosePlaylistSaveFolder = ::launchOpenPlaylistDocumentTree,
            onScanWholeDriveWithLimit = ::handleScanWholeDriveWithLimit,
            onFileClick = ::handleFileClick,
            onPlayPause = ::handlePlayPause,
            onStop = ::stopPlayback,
            onNext = ::skipToNext,
            onPrev = ::skipToPrevious,
            onToggleRepeat = ::handleToggleRepeat,
            onQueueItemSelected = ::skipToQueueItem,
            onSeekTo = ::seekTo,
            onCreatePlaylist = viewModel::createRandomPlaylist,
            onPlaylistMessageDismissed = viewModel::clearPlaylistMessage,
            onFolderMessageDismissed = viewModel::clearFolderMessage,
            onScanMessageDismissed = viewModel::clearScanMessage,
            onTabSelected = viewModel::selectTab,
            onAlbumSelected = viewModel::selectAlbum,
            onAlbumSortModeChanged = viewModel::setAlbumSortMode,
            onGenreSelected = viewModel::selectGenre,
            onArtistSelected = viewModel::selectArtist,
            onSearchQueryChanged = viewModel::updateSearchQuery,
            onClearSearch = viewModel::clearSearch,
            onClearCategorySelection = viewModel::clearCategorySelection,
            onPlaylistSelected = viewModel::selectPlaylist,
            onClearPlaylistSelection = viewModel::clearSelectedPlaylist,
            onEnsurePlaylistSongCount = viewModel::ensurePlaylistSongCount,
            onDeletePlaylist = viewModel::deletePlaylist,
            onRenamePlaylist = viewModel::renamePlaylist,
            onSavePlaylistEdits = viewModel::savePlaylistEdits,
            onPlaySongs = ::handlePlaySongs,
            onShuffleSongs = ::handleShuffleSongs,
            onPlaySearchResults = ::handlePlaySearchResults,
            onShuffleSearchResults = ::handleShuffleSearchResults,
            onAddToExistingPlaylist = viewModel::addManyToExistingPlaylist,
            onCreatePlaylistFromSongs = viewModel::createPlaylistFromSongs,
            onToggleFavorite = ::handleToggleFavorite,
            onToggleFlag = viewModel::toggleFlaggedUri,
            onOpenSongPlaylists = viewModel::openSongPlaylistsDialog,
            onToggleSongInPlaylist = viewModel::toggleSongPlaylistRemoval,
            onConfirmSongPlaylistsChanges = viewModel::confirmSongPlaylistsDialogChanges,
            onCancelSongPlaylistsDialog = viewModel::cancelSongPlaylistsDialog,
            nowPlayingArt = nowPlayingArt.value,
            showPlaylistSaveFolderPrompt = showPlaylistSaveFolderPrompt.value,
            onDismissPlaylistSaveFolderPrompt = ::handleDismissPlaylistSaveFolderPrompt,
            onSetPlaylistSaveFolderNow = ::handleSetPlaylistSaveFolderNow,
            onOpenSettings = ::handleOpenSettings,
            onPlayPlaylist = ::handlePlayPlaylist,
            onShufflePlaylistSongs = ::handleShufflePlaylistSongs
        )
    }

    private fun playFile(
        file: com.example.mymediaplayer.shared.MediaFileInfo,
        scannedFiles: List<com.example.mymediaplayer.shared.MediaFileInfo>
    ) {
        sendFilesToServiceIfNeeded(scannedFiles)
        mediaController?.transportControls?.playFromMediaId(file.uriString, null)
    }

    private fun togglePlayPause(isPlaying: Boolean) {
        if (isPlaying) {
            mediaController?.transportControls?.pause()
        } else {
            mediaController?.transportControls?.play()
        }
    }

    private fun stopPlayback() {
        mediaController?.transportControls?.stop()
    }

    private fun skipToNext() {
        mediaController?.transportControls?.skipToNext()
    }

    private fun skipToPrevious() {
        mediaController?.transportControls?.skipToPrevious()
    }

    private fun toggleRepeatMode(currentMode: Int) {
        mediaController?.transportControls?.setRepeatMode(nextRepeatMode(currentMode))
    }

    private fun skipToQueueItem(queueId: Long) {
        mediaController?.transportControls?.skipToQueueItem(queueId)
    }

    private fun seekTo(positionMs: Long) {
        mediaController?.transportControls?.seekTo(positionMs)
    }

    private fun observeViewModel() {
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                // Send the library once a scan has finished, not at each progress update.
                if (state.scan.scannedFiles.isNotEmpty() && !state.scan.isScanning) {
                    sendFilesToServiceIfNeeded(state.scan.scannedFiles)
                    rateMoodsIfNeeded(state.scan.scannedFiles)
                }
                if (state.scan.discoveredPlaylists.isNotEmpty()) {
                    sendPlaylistsToServiceIfNeeded(state.scan.discoveredPlaylists)
                }
            }
        }
    }

    /** Rates a newly scanned library's songs for the mood playlists, if that's turned on (#578). */
    private fun rateMoodsIfNeeded(files: List<com.example.mymediaplayer.shared.MediaFileInfo>) {
        if (files === lastRatedLibrary) return
        lastRatedLibrary = files
        MoodRatings.rateLibrary(this, files)
    }

    private fun setMoodRatingEnabled(enabled: Boolean) {
        moodRatingEnabled.value = enabled
        MoodRatings.setEnabled(this, enabled)
        if (enabled) rateMoodsNow()
    }

    /** Rates the library as it stands, or once the scan that's going has finished. */
    private fun rateMoodsNow() {
        lastRatedLibrary = null
        val scan = viewModel.uiState.value.scan
        if (!scan.isScanning) rateMoodsIfNeeded(scan.scannedFiles)
    }

    private fun setupMediaBrowser() {
        mediaBrowser = MediaBrowserCompat(
            this,
            ComponentName(this, MyMusicService::class.java),
            connectionCallback,
            null
        ).apply { connect() }
    }

    private fun loadPreferences() {
        bluetoothAutoPlayEnabled.value = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_BT_AUTOPLAY_ENABLED, false)
        trackVoiceIntroEnabled.value = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_TRACK_VOICE_INTRO_ENABLED, false)
        trackVoiceOutroEnabled.value = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_TRACK_VOICE_OUTRO_ENABLED, false)
        debugCloudAnnouncements.value = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
            .getBoolean(KEY_DEBUG_CLOUD_ANNOUNCEMENTS, false)
        christmasVisibility.value = ChristmasVisibility.fromStorage(
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_CHRISTMAS_VISIBILITY, null)
        )
        worshipVisibility.value = WorshipVisibility.fromStorage(
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).getString(KEY_WORSHIP_VISIBILITY, null)
        )
        applyHidingToLibrary()
        moodRatingEnabled.value = MoodRatings.isEnabled(this)
        val encryptedPrefs = com.example.mymediaplayer.shared.ApiKeyStore.getPrefs(this)
        cloudAnnouncementKiloKey.value = encryptedPrefs
            ?.getString(com.example.mymediaplayer.shared.ApiKeyStore.KEY_KILO, "") ?: ""
        cloudAnnouncementTtsKey.value = encryptedPrefs
            ?.getString(com.example.mymediaplayer.shared.ApiKeyStore.KEY_CLOUD_TTS, "") ?: ""
        cloudAnnouncementGeminiKey.value = encryptedPrefs
            ?.getString(com.example.mymediaplayer.shared.ApiKeyStore.KEY_GEMINI, "") ?: ""
        ttsBackend.value = com.example.mymediaplayer.shared.TtsBackend.fromStorage(
            encryptedPrefs?.getString(com.example.mymediaplayer.shared.ApiKeyStore.KEY_TTS_BACKEND, null)
        ).storageValue
    }

    private fun maybeRequestPostNotifications() {
        if (StorageProfile.isDemo) return // The answer would apply to the real app too.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        if (
            prefs.getBoolean(KEY_NOTIF_PROMPTED, false) &&
            prefs.getInt(KEY_NOTIF_PROMPT_STATE, NOTIF_PROMPT_UNKNOWN) == NOTIF_PROMPT_UNKNOWN
        ) {
            // Migrate legacy "already prompted" flag to the new explicit prompt state.
            prefs.edit(commit = true) {
                putInt(KEY_NOTIF_PROMPT_STATE, NOTIF_PROMPT_REQUESTED)
            }
        }
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val enabled = NotificationManagerCompat.from(this).areNotificationsEnabled()
        if (granted || enabled) {
            prefs.edit(commit = true) {
                putBoolean(KEY_NOTIF_PROMPTED, true)
                putInt(KEY_NOTIF_PROMPT_STATE, NOTIF_PROMPT_GRANTED)
            }
            return
        }
        val promptState = prefs.getInt(KEY_NOTIF_PROMPT_STATE, NOTIF_PROMPT_UNKNOWN)
        if (promptState != NOTIF_PROMPT_UNKNOWN) return
        prefs.edit(commit = true) {
            putBoolean(KEY_NOTIF_PROMPTED, true)
            putInt(KEY_NOTIF_PROMPT_STATE, NOTIF_PROMPT_REQUESTED)
        }
        requestPostNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    override fun onResume() {
        super.onResume()
        // The Christmas season, or a Sunday, may have started or ended since the app was last opened.
        applyHidingToLibrary()
        // A scan that's still going rates its songs when it ends.
        val scan = viewModel.uiState.value.scan
        if (!scan.isScanning) MoodRatings.carryOn(this, scan.scannedFiles)
    }

    override fun onDestroy() {
        mediaController?.unregisterCallback(controllerCallback)
        mediaBrowser?.disconnect()
        super.onDestroy()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            viewModel.trimMemory()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun pushPlaybackState() {
        val state = lastPlaybackState?.state ?: PlaybackStateCompat.STATE_NONE
        val mediaId = lastMetadata?.getString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID)
        val trackName = lastMetadata?.getString(MediaMetadataCompat.METADATA_KEY_TITLE)
        val artistName = lastMetadata?.getString(MediaMetadataCompat.METADATA_KEY_ARTIST)
        val album = lastMetadata?.getString(MediaMetadataCompat.METADATA_KEY_ALBUM)
        val genre = lastMetadata?.getString(MediaMetadataCompat.METADATA_KEY_GENRE)
        val year = lastMetadata?.getLong(MediaMetadataCompat.METADATA_KEY_YEAR) ?: 0L
        val durationMs = lastMetadata?.getLong(MediaMetadataCompat.METADATA_KEY_DURATION) ?: 0L
        val positionMs = (lastPlaybackState?.position ?: 0L).coerceAtLeast(0L)
        val updatedAtMs = (lastPlaybackState?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime())
            .coerceAtLeast(0L)
        val speed = lastPlaybackState?.playbackSpeed ?: if (state == PlaybackStateCompat.STATE_PLAYING) {
            1f
        } else {
            0f
        }
        val errorMessage = if (state == PlaybackStateCompat.STATE_ERROR) {
            lastPlaybackState?.errorMessage?.toString()
        } else null
        viewModel.updatePlaybackState(
            state = state,
            mediaId = mediaId,
            trackName = trackName,
            artistName = artistName,
            album = album,
            genre = genre,
            year = year,
            positionMs = positionMs,
            positionUpdatedAtElapsedMs = updatedAtMs,
            playbackSpeed = speed,
            durationMs = durationMs,
            errorMessage = errorMessage
        )
    }

    private fun pushQueueState() {
        val controller = mediaController ?: return
        val queueTitle = controller.queueTitle?.toString()

        val currentQueue = controller.queue
        val queueItems = if (currentQueue === lastQueue) {
            lastMappedQueue
        } else {
            val mapped = currentQueue?.map { item ->
                val description: MediaDescriptionCompat = item.description
                QueueEntry(
                    queueId = item.queueId,
                    mediaId = description.mediaId,
                    title = description.title?.toString() ?: description.mediaId ?: "Unknown"
                )
            } ?: emptyList()
            lastQueue = currentQueue
            lastMappedQueue = mapped
            mapped
        }

        val activeQueueId = lastPlaybackState?.activeQueueItemId ?: -1L
        viewModel.updateQueueState(queueTitle, queueItems, activeQueueId)
    }

    private fun restoreLastTreeUri() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val playlistUriString = prefs.getString(KEY_PLAYLIST_TREE_URI, null)
        if (playlistUriString != null) {
            val playlistUri = playlistUriString.toUri()
            val hasPlaylistPermission = contentResolver.persistedUriPermissions.any {
                it.uri == playlistUri && it.isReadPermission
            }
            if (hasPlaylistPermission) {
                viewModel.setPlaylistTreeUri(playlistUri, showMessage = false)
            } else {
                prefs.edit { remove(KEY_PLAYLIST_TREE_URI) }
            }
        }
        val limit = prefs.getInt(KEY_SCAN_LIMIT, pendingScanLimit)
        if (prefs.getBoolean(KEY_SCAN_WHOLE_DRIVE, false)) {
            if (hasMediaReadPermission()) {
                viewModel.scanWholeDevice(limit)
            } else {
                viewModel.pendingWholeDriveScanLimit = limit
                requestMediaReadPermission.launch(requiredMediaReadPermission())
            }
            return
        }
        val uriString = prefs.getString(KEY_TREE_URI, null) ?: return
        val uri = uriString.toUri()
        val deepScan = prefs.getBoolean(KEY_SCAN_DEEP, false)
        val hasPermission = contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isReadPermission
        }
        if (!hasPermission) {
            prefs.edit { remove(KEY_TREE_URI) }
            viewModel.setFolderMessage("Folder access expired. Please select a folder again.")
            return
        }
        viewModel.setTreeUri(uri)
        pendingScanLimit = limit
        pendingDeepScan = deepScan
        viewModel.onDirectorySelected(uri, limit, deepScan = deepScan)
    }

    private fun sendFilesToServiceIfNeeded(files: List<com.example.mymediaplayer.shared.MediaFileInfo>) {
        val controller = mediaController ?: return
        if (files.size > MAX_MEDIA_FILES_FOR_BUNDLE) {
            if (files === lastSentLargeLibrary) return
            controller.transportControls.sendCustomAction(ACTION_REFRESH_LIBRARY, null)
            lastSentLargeLibrary = files
            return
        }
        if (files == lastSentFiles) return
        val uris = files.map { it.uriString }

        val size = files.size
        val names = ArrayList<String>(size)
        val sizes = LongArray(size)
        val titles = ArrayList<String>(size)
        val artists = ArrayList<String>(size)
        val albums = ArrayList<String>(size)
        val genres = ArrayList<String>(size)
        val durations = LongArray(size)
        val years = IntArray(size)
        val addedAt = LongArray(size)
        val isPodcast = BooleanArray(size)
        val isRecording = BooleanArray(size)

        for (i in 0 until size) {
            val file = files[i]
            names.add(file.displayName)
            sizes[i] = file.sizeBytes
            titles.add(file.title.orEmpty())
            artists.add(file.artist.orEmpty())
            albums.add(file.album.orEmpty())
            genres.add(file.genre.orEmpty())
            durations[i] = file.durationMs ?: -1L
            years[i] = file.year ?: 0
            addedAt[i] = file.addedAtMs ?: -1L
            isPodcast[i] = file.isPodcast
            isRecording[i] = file.isRecording
        }

        val bundle = Bundle().apply {
            putStringArrayList(EXTRA_URIS, ArrayList(uris))
            putStringArrayList(EXTRA_NAMES, names)
            putLongArray(EXTRA_SIZES, sizes)
            putStringArrayList(EXTRA_TITLES, titles)
            putStringArrayList(EXTRA_ARTISTS, artists)
            putStringArrayList(EXTRA_ALBUMS, albums)
            putStringArrayList(EXTRA_GENRES, genres)
            putLongArray(EXTRA_DURATIONS, durations)
            putIntArray(EXTRA_YEARS, years)
            putLongArray(EXTRA_ADDED_AT, addedAt)
            putBooleanArray(EXTRA_IS_PODCAST, isPodcast)
            putBooleanArray(EXTRA_IS_RECORDING, isRecording)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_MEDIA_FILES, bundle)
        lastSentFiles = files
        lastSentLargeLibrary = null
    }

    private fun sendPlaylistsToServiceIfNeeded(playlists: List<PlaylistInfo>) {
        val controller = mediaController ?: return
        val uris = playlists.mapTo(ArrayList<String>(playlists.size)) { it.uriString }
        if (uris == lastSentPlaylistUris) return
        val names = playlists.mapTo(ArrayList<String>(playlists.size)) { it.displayName }
        val bundle = Bundle().apply {
            putStringArrayList(EXTRA_PLAYLIST_URIS, uris)
            putStringArrayList(EXTRA_PLAYLIST_NAMES, names)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_PLAYLISTS, bundle)
        lastSentPlaylistUris = uris
    }

    private fun playSearchResults(songs: List<com.example.mymediaplayer.shared.MediaFileInfo>, shuffle: Boolean) {
        val controller = mediaController ?: return
        if (songs.isEmpty()) return
        sendFilesToServiceIfNeeded(viewModel.uiState.value.scan.scannedFiles)
        sendUriList(controller, ACTION_PLAY_SEARCH_LIST, EXTRA_SEARCH_URIS, songs.map { it.uriString }) {
            putBoolean(EXTRA_SEARCH_SHUFFLE, shuffle)
        }
    }

    private fun playUiList(
        songs: List<com.example.mymediaplayer.shared.MediaFileInfo>,
        shuffle: Boolean,
        queueTitle: String
    ) {
        val controller = mediaController ?: return
        if (songs.isEmpty()) return
        sendFilesToServiceIfNeeded(viewModel.uiState.value.scan.scannedFiles)
        sendUriList(controller, ACTION_PLAY_UI_LIST, EXTRA_LIST_URIS, songs.map { it.uriString }) {
            putBoolean(EXTRA_LIST_SHUFFLE, shuffle)
            putString(EXTRA_LIST_TITLE, queueTitle)
        }
    }

    // Sends the list in parts that each fit in a Bundle; the service plays it once all have arrived.
    // The parts are one-way calls sent back to back, with no acknowledgement. 4,735 songs (10 parts)
    // arrived intact on an S25; if much larger lists drop parts, the service should ack each one.
    private fun sendUriList(
        controller: MediaControllerCompat,
        action: String,
        urisKey: String,
        uris: List<String>,
        options: Bundle.() -> Unit
    ) {
        val parts = UriListTransfer.split(uris)
        val transferId = java.util.UUID.randomUUID().toString()
        parts.forEachIndexed { index, part ->
            val bundle = Bundle().apply {
                putStringArrayList(urisKey, ArrayList(part))
                putString(UriListTransfer.EXTRA_TRANSFER_ID, transferId)
                putInt(UriListTransfer.EXTRA_PART_INDEX, index)
                putInt(UriListTransfer.EXTRA_PART_COUNT, parts.size)
                options()
            }
            controller.transportControls.sendCustomAction(action, bundle)
        }
    }

    private fun queueTitleForCurrentUiList(state: MainUiState): String {
        val lib = state.library
        return when (lib.selectedTab) {
            LibraryTab.Albums -> lib.selectedAlbum ?: "Albums"
            LibraryTab.Genres -> lib.selectedGenre ?: "Genres"
            LibraryTab.Artists -> lib.selectedArtist ?: "Artists"
            else -> "All Songs"
        }
    }

    private fun sendTrackVoiceIntroSettingToService() {
        val controller = mediaController ?: return
        val bundle = Bundle().apply {
            putBoolean(EXTRA_TRACK_VOICE_INTRO_ENABLED, trackVoiceIntroEnabled.value)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_TRACK_VOICE_INTRO, bundle)
    }

    private fun sendTrackVoiceOutroSettingToService() {
        val controller = mediaController ?: return
        val bundle = Bundle().apply {
            putBoolean(EXTRA_TRACK_VOICE_OUTRO_ENABLED, trackVoiceOutroEnabled.value)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_TRACK_VOICE_OUTRO, bundle)
    }

    private fun sendChristmasVisibilityToService() {
        val controller = mediaController ?: return
        val bundle = Bundle().apply {
            putString(EXTRA_CHRISTMAS_VISIBILITY, christmasVisibility.value.storageValue)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_CHRISTMAS_VISIBILITY, bundle)
    }

    private fun sendWorshipVisibilityToService() {
        val controller = mediaController ?: return
        val bundle = Bundle().apply {
            putString(EXTRA_WORSHIP_VISIBILITY, worshipVisibility.value.storageValue)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_WORSHIP_VISIBILITY, bundle)
    }

    /** Hides or shows Christmas (#546) and worship (#548) songs in the phone's lists for today. */
    private fun applyHidingToLibrary() {
        val today = java.time.LocalDate.now()
        viewModel.setLibraryHiding(
            LibraryHiding(
                christmas = shouldHideChristmas(christmasVisibility.value, today),
                worship = shouldHideWorship(worshipVisibility.value, today)
            )
        )
    }

    private fun setChristmasVisibility(visibility: ChristmasVisibility) {
        if (christmasVisibility.value == visibility) return
        christmasVisibility.value = visibility
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putString(KEY_CHRISTMAS_VISIBILITY, visibility.storageValue)
        }
        applyHidingToLibrary()
        sendChristmasVisibilityToService()
    }

    private fun setWorshipVisibility(visibility: WorshipVisibility) {
        if (worshipVisibility.value == visibility) return
        worshipVisibility.value = visibility
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putString(KEY_WORSHIP_VISIBILITY, visibility.storageValue)
        }
        applyHidingToLibrary()
        sendWorshipVisibilityToService()
    }

    private fun sendDebugCloudSettingToService(enabled: Boolean) {
        val controller = mediaController ?: return
        val bundle = Bundle().apply {
            putBoolean("debug_cloud_enabled", enabled)
        }
        controller.transportControls.sendCustomAction(ACTION_SET_DEBUG_CLOUD, bundle)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action != ACTION_MEDIA_PLAY_FROM_SEARCH) return

        val rawQuery = try {
            intent.getStringExtra(SearchManager.QUERY) ?: ""
        } catch (e: Exception) {
            Log.w("MainActivity", "Failed to read voice search query extra", e)
            ""
        }
        val safeQuery = if (rawQuery.length > 500) rawQuery.substring(0, 500) else rawQuery

        val safeExtras = Bundle()
        val allowedKeys = listOf(
            android.provider.MediaStore.EXTRA_MEDIA_FOCUS,
            android.provider.MediaStore.EXTRA_MEDIA_TITLE,
            android.provider.MediaStore.EXTRA_MEDIA_ARTIST,
            android.provider.MediaStore.EXTRA_MEDIA_ALBUM,
            android.provider.MediaStore.EXTRA_MEDIA_GENRE,
            android.provider.MediaStore.EXTRA_MEDIA_PLAYLIST
        )
        for (key in allowedKeys) {
            try {
                val value = intent.getStringExtra(key)
                if (value != null) {
                    safeExtras.putString(key, if (value.length > 500) value.substring(0, 500) else value)
                }
            } catch (e: Exception) {
                Log.w("MainActivity", "Failed to explicitly extract voice search extra", e)
            }
        }

        pendingVoiceSearchQuery = safeQuery
        pendingVoiceSearchExtras = safeExtras
        dispatchPendingVoiceSearchIfNeeded()
    }

    private fun dispatchPendingVoiceSearchIfNeeded() {
        val controller = mediaController ?: return
        val query = pendingVoiceSearchQuery ?: return
        val extras = pendingVoiceSearchExtras ?: Bundle()
        controller.transportControls.playFromSearch(query, extras)
        pendingVoiceSearchQuery = null
        pendingVoiceSearchExtras = null
    }

    private fun handleScanWholeDriveWithLimit(limit: Int) {
        if (hasMediaReadPermission()) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
                putInt(KEY_SCAN_LIMIT, limit)
                putBoolean(KEY_SCAN_WHOLE_DRIVE, true)
            }
            viewModel.scanWholeDevice(limit, forceRescan = true)
        } else {
            viewModel.pendingWholeDriveScanLimit = limit
            requestMediaReadPermission.launch(requiredMediaReadPermission())
        }
    }

    private fun toggleBluetoothAutoPlay() {
        if (!hasBluetoothConnectPermission()) {
            requestBluetoothConnectPermission()
            return
        }
        bluetoothAutoPlayEnabled.value = !bluetoothAutoPlayEnabled.value
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putBoolean(KEY_BT_AUTOPLAY_ENABLED, bluetoothAutoPlayEnabled.value)
        }
        refreshBluetoothState()
        Toast.makeText(
            this,
            if (bluetoothAutoPlayEnabled.value) "Bluetooth auto-play enabled" else "Bluetooth auto-play disabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleTrackVoiceIntro() {
        trackVoiceIntroEnabled.value = !trackVoiceIntroEnabled.value
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putBoolean(KEY_TRACK_VOICE_INTRO_ENABLED, trackVoiceIntroEnabled.value)
        }
        sendTrackVoiceIntroSettingToService()
        Toast.makeText(
            this,
            if (trackVoiceIntroEnabled.value) "Track voice intro enabled" else "Track voice intro disabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun toggleTrackVoiceOutro() {
        trackVoiceOutroEnabled.value = !trackVoiceOutroEnabled.value
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putBoolean(KEY_TRACK_VOICE_OUTRO_ENABLED, trackVoiceOutroEnabled.value)
        }
        sendTrackVoiceOutroSettingToService()
        Toast.makeText(
            this,
            if (trackVoiceOutroEnabled.value) "Track voice outro enabled" else "Track voice outro disabled",
            Toast.LENGTH_SHORT
        ).show()
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun addCurrentBluetoothDeviceToAllowlist() {
        if (!hasBluetoothConnectPermission()) {
            requestBluetoothConnectPermission()
            return
        }
        val manager = getSystemService(BLUETOOTH_SERVICE) as? BluetoothManager
        findConnectedAudioDevices(applicationContext, manager?.adapter) { connected ->
            if (!isDestroyed) trustBluetoothDevices(connected)
        }
    }

    private fun trustBluetoothDevices(connected: List<BluetoothDevice>) {
        val additions = connected.mapNotNull { device ->
            val address = runCatching { device.address }.getOrNull() ?: return@mapNotNull null
            @SuppressLint("MissingPermission")
            val name = runCatching { device.name }.getOrNull()
            address to name
        }.toMap()
        if (additions.isEmpty()) {
            Toast.makeText(this, "No connected Bluetooth audio device", Toast.LENGTH_SHORT).show()
            return
        }
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val existing = readTrustedBluetoothDevices(prefs).toMutableMap()
        existing.putAll(additions)
        persistTrustedBluetoothDevices(prefs, existing)
        refreshBluetoothState()
        Toast.makeText(this, "Trusted ${additions.size} Bluetooth device(s)", Toast.LENGTH_SHORT).show()
    }

    private fun removeTrustedBluetoothDevice(address: String) {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val existing = readTrustedBluetoothDevices(prefs).toMutableMap()
        if (existing.remove(address) == null) return
        persistTrustedBluetoothDevices(prefs, existing)
        refreshBluetoothState()
        Toast.makeText(this, "Removed trusted device", Toast.LENGTH_SHORT).show()
    }

    private fun clearTrustedBluetoothDevices() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        persistTrustedBluetoothDevices(prefs, emptyMap())
        refreshBluetoothState()
        Toast.makeText(this, "Cleared trusted devices", Toast.LENGTH_SHORT).show()
    }

    private fun requestBluetoothConnectPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            bluetoothPermissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
        }
    }

    private fun hasBluetoothConnectPermission(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun requiredMediaReadPermission(): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    }

    private fun hasMediaReadPermission(): Boolean {
        if (StorageProfile.isDemo) return true // Nothing on the device is read.
        return ContextCompat.checkSelfPermission(
            this,
            requiredMediaReadPermission()
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun hasValidPlaylistSaveFolder(): Boolean {
        if (StorageProfile.isDemo) return true // Don't ask for one.
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val uriString = prefs.getString(KEY_PLAYLIST_TREE_URI, null) ?: return false
        val uri = uriString.toUri()
        return contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == uri && perm.isReadPermission
        }
    }

    private fun refreshBluetoothState() {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        trustedBluetoothDevices.value = readTrustedBluetoothDevices(prefs)
            .map { (address, name) -> TrustedBluetoothDevice(address = address, name = name) }
            .sortedWith(
                compareBy<TrustedBluetoothDevice> { it.name?.lowercase(Locale.US) ?: "\uFFFF" }
                    .thenBy { it.address.lowercase(Locale.US) }
            )
        val lastEvent = prefs.getLong(KEY_BT_LAST_EVENT_MS, 0L)
        val lastTrigger = prefs.getLong(KEY_BT_LAST_AUTOPLAY_MS, 0L)
        val lastReason = prefs.getString(KEY_BT_LAST_REASON, "none") ?: "none"
        val lastDevice = prefs.getString(KEY_BT_LAST_DEVICE, null)
        val lastDeviceName = prefs.getString(KEY_BT_LAST_DEVICE_NAME, null)
        bluetoothDiagnostics.value = buildString {
            appendLine("Enabled: ${if (bluetoothAutoPlayEnabled.value) "Yes" else "No"}")
            appendLine("Trusted devices: ${trustedBluetoothDevices.value.size}")
            appendLine("Last reason: $lastReason")
            val displayDevice = when {
                !lastDeviceName.isNullOrBlank() && !lastDevice.isNullOrBlank() ->
                    "$lastDeviceName ($lastDevice)"
                !lastDeviceName.isNullOrBlank() -> lastDeviceName
                !lastDevice.isNullOrBlank() -> lastDevice
                else -> "n/a"
            }
            appendLine("Last device: $displayDevice")
            appendLine(
                "Last event (elapsed): " +
                    if (lastEvent > 0L) formatElapsed(lastEvent) else "n/a"
            )
            append(
                "Last trigger (elapsed): " +
                    if (lastTrigger > 0L) formatElapsed(lastTrigger) else "n/a"
            )
        }
    }

    private fun getPlaylistMediaId(uriString: String): String {
        return if (uriString.startsWith(MainViewModel.SMART_PREFIX)) {
            val smartId = uriString.removePrefix(MainViewModel.SMART_PREFIX)
            MyMusicService.SMART_PLAYLIST_PREFIX + Uri.encode(smartId)
        } else {
            "playlist:" + playlistShortId(uriString)
        }
    }

    private fun getPlaylistShuffleMediaId(uriString: String): String {
        val listKey = if (uriString.startsWith(MainViewModel.SMART_PREFIX)) {
            val smartId = uriString.removePrefix(MainViewModel.SMART_PREFIX)
            MyMusicService.SMART_PLAYLIST_PREFIX + Uri.encode(smartId)
        } else {
            PLAYLIST_SHORT_PREFIX + playlistShortId(uriString)
        }
        return ACTION_SHUFFLE_PREFIX + listKey
    }

    private fun formatElapsed(elapsedMs: Long): String {
        val totalSeconds = elapsedMs / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    }

    private fun trimSubstring(s: String, start: Int, end: Int): String {
        var first = start
        while (first < end && s[first].isWhitespace()) {
            first++
        }
        var last = end
        while (last > first && s[last - 1].isWhitespace()) {
            last--
        }
        if (first >= last) return ""
        return s.substring(first, last)
    }

    private fun readTrustedBluetoothDevices(
        prefs: android.content.SharedPreferences
    ): Map<String, String?> {
        val raw = prefs.getString(KEY_BT_AUTOPLAY_DEVICES, null).orEmpty()
        val decoded = mutableMapOf<String, String?>()
        val length = raw.length
        var start = 0
        while (start < length) {
            var nextNewLine = raw.indexOf('\n', start)
            if (nextNewLine == -1) {
                nextNewLine = length
            }
            var tabIndex = -1
            for (i in start until nextNewLine) {
                if (raw[i] == '\t') {
                    tabIndex = i
                    break
                }
            }
            if (tabIndex == -1) {
                val address = trimSubstring(raw, start, nextNewLine)
                if (address.isNotEmpty()) {
                    decoded[address] = null
                }
            } else {
                val address = trimSubstring(raw, start, tabIndex)
                if (address.isNotEmpty()) {
                    val name = trimSubstring(raw, tabIndex + 1, nextNewLine)
                    decoded[address] = if (name.isEmpty()) null else name
                }
            }
            start = nextNewLine + 1
        }
        val legacy = prefs.getStringSet(KEY_BT_AUTOPLAY_ADDRESSES, emptySet()) ?: emptySet()
        legacy.forEach { address ->
            if (address.isNotBlank() && address !in decoded) {
                decoded[address] = null
            }
        }
        return decoded
    }

    private fun saveCloudAnnouncementSettings(
        kilo: String,
        tts: String,
        gemini: String,
        backend: String,
        onValidated: () -> Unit
    ) {
        if (StorageProfile.isDemo) return onValidated() // No keys, and no network calls to check them.
        val selectedBackend = com.example.mymediaplayer.shared.TtsBackend.fromStorage(backend)
        cloudAnnouncementKiloKey.value = kilo
        cloudAnnouncementTtsKey.value = tts
        cloudAnnouncementGeminiKey.value = gemini
        ttsBackend.value = selectedBackend.storageValue
        ApiKeyStore.getPrefs(this)?.edit {
            putString(ApiKeyStore.KEY_KILO, kilo)
            putString(ApiKeyStore.KEY_CLOUD_TTS, tts)
            putString(ApiKeyStore.KEY_GEMINI, gemini)
            putString(ApiKeyStore.KEY_TTS_BACKEND, selectedBackend.storageValue)
        }
        // Rating may have been waiting for a Gemini key.
        rateMoodsNow()
        lifecycleScope.launch {
            val (kiloResult, ttsResult) = ApiKeyStore.validateKeys(this@MainActivity)
            val kiloMsg = when (kiloResult) {
                is ApiKeyStore.ValidationResult.Success -> if (kilo.isBlank()) "Kilo API: Anonymous mode" else "Kilo API: OK"
                is ApiKeyStore.ValidationResult.Error -> "Kilo API: ${kiloResult.message}"
            }
            val ttsMsg = when (ttsResult) {
                is ApiKeyStore.ValidationResult.Success -> if (tts.isBlank()) "Google TTS: Using on-device" else "Google TTS: OK"
                is ApiKeyStore.ValidationResult.Error -> "Google TTS: Not configured (using on-device)"
            }
            // Only validate (and bill) the Gemini key when the Gemini API engine is selected.
            val geminiMsg: String? = if (selectedBackend == com.example.mymediaplayer.shared.TtsBackend.GEMINI_API) {
                if (gemini.isBlank()) {
                    "Gemini API: Not configured"
                } else {
                    when (val result = ApiKeyStore.validateGeminiKey(gemini)) {
                        is ApiKeyStore.ValidationResult.Success -> "Gemini API: OK"
                        is ApiKeyStore.ValidationResult.Error -> "Gemini API: ${result.message}"
                    }
                }
            } else {
                null
            }
            val message = listOfNotNull(kiloMsg, ttsMsg, geminiMsg).joinToString("\n")
            Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
            onValidated()
        }
    }

    private fun persistTrustedBluetoothDevices(
        prefs: android.content.SharedPreferences,
        devices: Map<String, String?>
    ) {
        val clean = devices
            .filterKeys { it.isNotBlank() }
            .toSortedMap()
        val encoded = clean.entries.joinToString("\n") { entry ->
            // readTrustedBluetoothDevices only splits records on '\n'; a stray '\r' in a
            // device name (e.g. from an untrusted BLE broadcast name) must never reach the
            // encoded string or it would get silently absorbed into the surrounding record.
            val safeName = entry.value?.replace('\n', ' ')?.replace('\r', ' ')?.replace('\t', ' ') ?: ""
            "${entry.key}\t$safeName"
        }
        prefs.edit {
            putString(KEY_BT_AUTOPLAY_DEVICES, encoded)
            putStringSet(KEY_BT_AUTOPLAY_ADDRESSES, clean.keys)
        }
    }

}
