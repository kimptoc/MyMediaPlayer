package com.example.mymediaplayer

import android.app.Application
import android.net.Uri
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.mymediaplayer.shared.LibraryHiding
import com.example.mymediaplayer.shared.isChristmasMusic
import com.example.mymediaplayer.shared.isWorshipMusic
import com.example.mymediaplayer.shared.Mood
import com.example.mymediaplayer.shared.MoodRatings
import com.example.mymediaplayer.shared.MoodScore
import com.example.mymediaplayer.shared.moodCandidatesOf
import com.example.mymediaplayer.shared.moodSongs
import com.example.mymediaplayer.shared.MediaCacheService
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.MyMusicService
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.ScanContext
import com.example.mymediaplayer.shared.PlaylistService
import com.example.mymediaplayer.shared.SongMark
import com.example.mymediaplayer.shared.SongMarks
import com.example.mymediaplayer.shared.StorageProfile
import android.provider.MediaStore
import android.support.v4.media.session.PlaybackStateCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ScanState(
    val isScanning: Boolean = false,
    val scannedFiles: List<MediaFileInfo> = emptyList(),
    val discoveredPlaylists: List<PlaylistInfo> = emptyList(),
    val scanMessage: String? = null,
    val scanProgress: String? = null,
    val lastScanLimit: Int = MediaCacheService.MAX_CACHE_SIZE,
    val deepScanEnabled: Boolean = false,
    val folderMessage: String? = null
)

data class PlaybackState(
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val playbackError: String? = null,
    val currentTrackName: String? = null,
    val currentArtistName: String? = null,
    val currentAlbum: String? = null,
    val currentGenre: String? = null,
    val currentYear: Long = 0L,
    val currentMediaId: String? = null,
    val currentPositionMs: Long = 0L,
    val positionUpdatedAtElapsedMs: Long = 0L,
    val playbackSpeed: Float = 0f,
    val durationMs: Long = 0L,
    val isPlayingPlaylist: Boolean = false,
    val queueTitle: String? = null,
    val queuePosition: String? = null,
    val queueItems: List<QueueEntry> = emptyList(),
    val activeQueueId: Long = -1L,
    val repeatMode: Int = 0,
    val hasNext: Boolean = false,
    val hasPrev: Boolean = false
)

data class QueueEntry(
    val queueId: Long,
    val mediaId: String?,
    val title: String
)

data class LibraryState(
    val selectedTab: LibraryTab = LibraryTab.Songs,
    val albumSortMode: AlbumSortMode = AlbumSortMode.Name,
    val selectedAlbum: String? = null,
    val selectedGenre: String? = null,
    val selectedArtist: String? = null,
    val filteredSongs: List<MediaFileInfo> = emptyList(),
    val albums: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val artists: List<String> = emptyList(),
    val isMetadataLoading: Boolean = false
)

data class SearchState(
    val searchQuery: String = "",
    val searchResults: List<MediaFileInfo> = emptyList(),
    val previousSearchQueries: List<String> = emptyList()
)

data class PlaylistMgmtState(
    val selectedPlaylist: PlaylistInfo? = null,
    val playlistSongs: List<MediaFileInfo> = emptyList(),
    val isPlaylistLoading: Boolean = false,
    val lastPlaylistCount: Int = 3,
    val manualPlaylistSongs: List<MediaFileInfo> = emptyList(),
    val playlistMessage: String? = null,
    val songPlaylistsDialogSong: MediaFileInfo? = null,
    val songPlaylistsContainingUris: Set<String> = emptySet(),
    val songPlaylistsToRemove: Set<String> = emptySet(),
    val songPlaylistsLoading: Boolean = false,
    val playlistSongCounts: Map<String, Int> = emptyMap()
)

private fun PlaylistMgmtState.isSelected(playlist: PlaylistInfo) =
    selectedPlaylist?.uriString == playlist.uriString

data class MainUiState(
    val scan: ScanState = ScanState(),
    val playback: PlaybackState = PlaybackState(),
    val library: LibraryState = LibraryState(),
    val search: SearchState = SearchState(),
    val playlist: PlaylistMgmtState = PlaylistMgmtState(),
    val favoriteUris: Set<String> = emptySet(),
    val flaggedUris: Set<String> = emptySet(),
    val playCounts: Map<String, Int> = emptyMap(),
    val isPreferencesLoading: Boolean = true,
    val lastPlayedAt: Map<String, Long> = emptyMap(),
    // Which kinds of song are left out of the main lists today: Christmas (#546), worship (#548).
    val hiding: LibraryHiding = LibraryHiding.NONE,
    // How songs feel, for the Energy and Calm playlists (#578).
    val moodScores: Map<String, MoodScore> = emptyMap()
)

enum class LibraryTab(val label: String) {
    Songs("Songs"),
    Playlists("Playlists"),
    Albums("Albums"),
    Genres("Genres"),
    Artists("Artists")
}

enum class AlbumSortMode(val label: String) {
    Name("Name"),
    DateAddedDesc("Date Added")
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    companion object {
        private val PREFS_NAME get() = StorageProfile.name("mymediaplayer_prefs")
        private const val KEY_PLAY_COUNTS = "play_counts"
        private const val KEY_LAST_PLAYED_AT = "last_played_at"
        private const val KEY_SEARCH_HISTORY = "search_history"
        private const val MAX_SEARCH_HISTORY = 10
        const val SMART_PREFIX = "smart:"
        const val SMART_FAVORITES = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_FAVORITES
        const val SMART_FLAGGED = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_FLAGGED
        const val SMART_RECENTLY_ADDED = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_RECENTLY_ADDED
        const val SMART_MOST_PLAYED = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_MOST_PLAYED
        const val SMART_NOT_HEARD_RECENTLY = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_NOT_HEARD_RECENTLY
        const val SMART_CHRISTMAS = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_CHRISTMAS
        const val SMART_WORSHIP = SMART_PREFIX + MyMusicService.SMART_PLAYLIST_WORSHIP

        fun smartUriOf(mood: Mood): String = SMART_PREFIX + mood.smartId

        fun buildScanCacheKey(treeUri: Uri, maxFiles: Int, deepScan: Boolean): String =
            "${treeUri}|$maxFiles|deep=$deepScan"
    }

    private val mediaCacheService = MediaCacheService()
    private val playlistService = PlaylistService()
    // ConcurrentHashMap because trimMemory() can clear() from the main thread while
    // scan coroutines on Dispatchers.IO are concurrently reading/writing the same map.
    private val scanCache =
        ConcurrentHashMap<String, Pair<List<MediaFileInfo>, List<PlaylistInfo>>>()
    private val pendingPlaylistSongCountLoads: MutableSet<String> =
        ConcurrentHashMap.newKeySet()
    private var treeUri: Uri? = null
    private var libraryRestoreClaimed = false

    /**
     * Scan limit waiting on the media permission prompt. Kept here, not in the activity, so a
     * rotation while the prompt is open doesn't drop the scan the user is about to allow.
     */
    var pendingWholeDriveScanLimit: Int? = null
    private var playlistTreeUri: Uri? = null
    private var metadataKey: String? = null
    // Bumped when the lists must be reloaded, so an older load that finishes later doesn't
    // overwrite the newer lists.
    @Volatile
    private var metadataEpoch: Int = 0

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState

    /** Held here because Android only keeps a weak reference to it. */
    private val songMarksListener = SongMarks.addListener(application, ::showSongMarks)

    init {
        val prefs = getApplication<Application>()
            .getSharedPreferences(PREFS_NAME, Application.MODE_PRIVATE)
        val rawPlayCounts = prefs.getString(KEY_PLAY_COUNTS, null)
        val rawLastPlayedAt = prefs.getString(KEY_LAST_PLAYED_AT, null)
        val searchHistory = decodeSearchHistory(prefs.getString(KEY_SEARCH_HISTORY, null))

        _uiState.value = _uiState.value.copy(
            favoriteUris = SongMarks.read(application, SongMark.FAVORITE),
            flaggedUris = SongMarks.read(application, SongMark.FLAG),
            search = _uiState.value.search.copy(previousSearchQueries = searchHistory)
        )

        MoodRatings.load(application)
        viewModelScope.launch {
            MoodRatings.scores.collect { scores ->
                if (_uiState.value.moodScores == scores) return@collect
                _uiState.update { it.copy(moodScores = scores) }
                refreshSmartPlaylistSelection()
            }
        }

        viewModelScope.launch {
            val (playCounts, lastPlayedAt) = try {
                withContext(Dispatchers.IO) {
                    val p = decodePlayCounts(rawPlayCounts)
                    val l = decodeLastPlayedAt(rawLastPlayedAt)
                    p to l
                }
            } catch (e: Exception) {
                emptyMap<String, Int>() to emptyMap<String, Long>()
            }

            _uiState.update { currentState ->
                currentState.copy(
                    playCounts = playCounts,
                    lastPlayedAt = lastPlayedAt,
                    isPreferencesLoading = false
                )
            }
        }
    }

    override fun onCleared() {
        SongMarks.removeListener(getApplication(), songMarksListener)
        recordSearchQuery(_uiState.value.search.searchQuery)
        super.onCleared()
        mediaCacheService.clearCache()
        scanCache.clear()
    }

    fun trimMemory() {
        mediaCacheService.trimMemory()
        scanCache.clear()
    }

    internal fun resetAfterScan(
        files: List<MediaFileInfo>,
        playlists: List<PlaylistInfo>,
        maxFiles: Int,
        deepScan: Boolean = false,
        scanMessage: String? = null,
        scanProgress: String? = null
    ): MainUiState {
        val current = _uiState.value
        return current.copy(
            scan = current.scan.copy(
                isScanning = false,
                scannedFiles = files,
                discoveredPlaylists = sortPlaylists(playlists),
                lastScanLimit = maxFiles,
                deepScanEnabled = deepScan,
                scanMessage = scanMessage,
                scanProgress = scanProgress
            ),
            library = LibraryState(),
            playlist = current.playlist.copy(
                selectedPlaylist = null,
                playlistSongs = emptyList(),
                isPlaylistLoading = false,
                manualPlaylistSongs = emptyList(),
                playlistSongCounts = emptyMap()
            ),
            search = current.search.copy(
                searchResults = applySearchResults(files, current.search.searchQuery)
            )
        )
    }

    fun onDirectorySelected(
        treeUri: Uri,
        maxFiles: Int,
        deepScan: Boolean = false,
        forceRescan: Boolean = false
    ) {
        val key = buildScanCacheKey(treeUri, maxFiles, deepScan)
        if (!forceRescan) {
            val cached = scanCache[key]
            if (cached != null) {
                mediaCacheService.clearCache()
                mediaCacheService.addAllFiles(cached.first)
                mediaCacheService.addAllPlaylists(cached.second)
                _uiState.value = resetAfterScan(cached.first, cached.second, maxFiles, deepScan)
                reimportPlaylistsFromSaveFolderIfNeeded()
                metadataKey = null
                return
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            if (!forceRescan) {
                val persisted =
                    mediaCacheService.loadPersistedCache(getApplication(), treeUri, maxFiles)
                if (persisted != null && persisted.files.isNotEmpty()) {
                    scanCache[key] = persisted.files to persisted.playlists
                    _uiState.value = resetAfterScan(
                        persisted.files,
                        persisted.playlists,
                        maxFiles,
                        deepScan = deepScan
                    )
                    reimportPlaylistsFromSaveFolderIfNeeded()
                    metadataKey = null
                    return@launch
                }
            }
            val current = _uiState.value
            _uiState.value = current.copy(
                scan = current.scan.copy(
                    isScanning = true,
                    scannedFiles = emptyList(),
                    discoveredPlaylists = emptyList(),
                    lastScanLimit = maxFiles,
                    deepScanEnabled = deepScan,
                    scanMessage = null,
                    scanProgress = "Scanning… 0 songs"
                ),
                library = LibraryState(),
                playlist = current.playlist.copy(
                    selectedPlaylist = null,
                    playlistSongs = emptyList(),
                    isPlaylistLoading = false
                )
            )
            val stats = mediaCacheService.scanDirectory(
                ScanContext(
                    context = getApplication(),
                    treeUri = treeUri,
                    maxFiles = maxFiles,
                    deepScan = deepScan,
                    onProgress = { songsFound, foldersScanned ->
                        val cur = _uiState.value
                        _uiState.value = cur.copy(
                            scan = cur.scan.copy(
                                scanProgress = "Scanning… $songsFound songs • $foldersScanned folders",
                                scannedFiles = mediaCacheService.cachedFiles
                            )
                        )
                    }
                )
            )
            val files = mediaCacheService.cachedFiles
            val playlists = mediaCacheService.discoveredPlaylists
            scanCache[key] = files to playlists
            mediaCacheService.persistCache(getApplication(), treeUri, maxFiles)
            val message = formatDirectoryScanMessage(stats)
            _uiState.value = resetAfterScan(
                files,
                playlists,
                maxFiles,
                deepScan = deepScan,
                scanMessage = message
            )
            reimportPlaylistsFromSaveFolderIfNeeded()
            metadataKey = null
        }
    }

    private fun applyCachedScanResult(
        files: List<com.example.mymediaplayer.shared.MediaFileInfo>,
        playlists: List<com.example.mymediaplayer.shared.PlaylistInfo>,
        maxFiles: Int,
        message: String,
        deepScan: Boolean = false
    ) {
        _uiState.value = resetAfterScan(files, playlists, maxFiles, deepScan = deepScan, scanMessage = message)
        reimportPlaylistsFromSaveFolderIfNeeded()
        metadataKey = null
    }

    private fun loadFromMemoryCache(key: String, maxFiles: Int, message: String, deepScan: Boolean = false): Boolean {
        val cached = scanCache[key] ?: return false
        mediaCacheService.clearCache()
        mediaCacheService.addAllFiles(cached.first)
        mediaCacheService.addAllPlaylists(cached.second)
        applyCachedScanResult(cached.first, cached.second, maxFiles, message, deepScan)
        return true
    }

    private fun loadFromPersistedCache(key: String, uri: Uri, maxFiles: Int, message: String, deepScan: Boolean = false): Boolean {
        val persisted = mediaCacheService.loadPersistedCache(getApplication(), uri, maxFiles)
        if (persisted != null && persisted.files.isNotEmpty()) {
            scanCache[key] = persisted.files to persisted.playlists
            applyCachedScanResult(persisted.files, persisted.playlists, maxFiles, message, deepScan)
            return true
        }
        return false
    }

    private fun prepareScanState(maxFiles: Int, deepScan: Boolean, scanProgressMsg: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            scan = current.scan.copy(
                isScanning = true,
                scannedFiles = emptyList(),
                discoveredPlaylists = emptyList(),
                lastScanLimit = maxFiles,
                deepScanEnabled = deepScan,
                scanMessage = null,
                scanProgress = scanProgressMsg
            ),
            library = LibraryState(),
            playlist = current.playlist.copy(
                selectedPlaylist = null,
                playlistSongs = emptyList(),
                isPlaylistLoading = false
            )
        )
    }

    private fun finalizeScan(key: String, uri: Uri, maxFiles: Int, message: String, deepScan: Boolean = false) {
        val files = mediaCacheService.cachedFiles
        val playlists = mediaCacheService.discoveredPlaylists
        scanCache[key] = files to playlists
        if (!deepScan) {
            mediaCacheService.persistCache(getApplication(), uri, maxFiles)
        }
        applyCachedScanResult(files, playlists, maxFiles, message, deepScan)
    }

    fun scanWholeDevice(maxFiles: Int, forceRescan: Boolean = false) {
        val key = "whole_device|$maxFiles"
        val message = "Whole-drive scan loaded from cache"

        if (!forceRescan && loadFromMemoryCache(key, maxFiles, message)) return

        viewModelScope.launch(Dispatchers.IO) {
            val wholeDeviceUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            if (!forceRescan && loadFromPersistedCache(key, wholeDeviceUri, maxFiles, message)) return@launch

            prepareScanState(maxFiles, false, "Scanning whole drive… 0 songs")

            val stats = mediaCacheService.scanWholeDevice(getApplication(), maxFiles) { songsFound, _ ->
                val cur = _uiState.value
                _uiState.value = cur.copy(
                    scan = cur.scan.copy(
                        scanProgress = "Scanning whole drive… $songsFound songs",
                        scannedFiles = mediaCacheService.cachedFiles
                    )
                )
            }

            val scanMessage = formatWholeDeviceScanMessage(stats)
            finalizeScan(key, wholeDeviceUri, maxFiles, scanMessage)
        }
    }

    private fun formatDirectoryScanMessage(stats: com.example.mymediaplayer.shared.ScanStats): String {
        val seconds = stats.durationMs / 1000.0
        val typeSummary = stats.extensionCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .joinToString(", ") { "${it.key}:${it.value}" }
            .ifBlank { "n/a" }
        val skipSummary = if (stats.skippedReasons.isEmpty()) {
            "none"
        } else {
            stats.skippedReasons.entries
                .sortedByDescending { it.value }
                .take(3)
                .joinToString(", ") { "${it.key}:${it.value}" }
        }
        val modeLabel = if (stats.deepScan) "Deep" else "Normal"
        return "$modeLabel scan complete in %.1fs • Folders: %d • Songs: %d • Types: %s • Skipped: %s • Probed: %d"
            .format(
                seconds,
                stats.foldersScanned,
                stats.songsFound,
                typeSummary,
                skipSummary,
                stats.probedCandidates
            )
    }

    private fun formatWholeDeviceScanMessage(stats: com.example.mymediaplayer.shared.ScanStats): String {
        val seconds = stats.durationMs / 1000.0
        val typeSummary = stats.extensionCounts.entries
            .sortedByDescending { it.value }
            .take(5)
            .joinToString(", ") { "${it.key}:${it.value}" }
            .ifBlank { "n/a" }
        return "Whole-drive scan complete in %.1fs • Songs: %d • Types: %s"
            .format(seconds, stats.songsFound, typeSummary)
    }

    /**
     * True the first time it's called for this ViewModel, so the activity restores the saved
     * library once and not again each time rotation recreates it. A new process gets a new
     * ViewModel, so it restores again after process death.
     */
    fun claimLibraryRestore(): Boolean {
        if (libraryRestoreClaimed) return false
        libraryRestoreClaimed = true
        return true
    }

    fun setTreeUri(uri: Uri) {
        treeUri = uri
        metadataKey = null
    }

    fun setPlaylistTreeUri(uri: Uri, showMessage: Boolean = true) {
        playlistTreeUri = uri
        importPlaylistsFromSaveFolder(uri, showMessage = showMessage)
    }

    private fun resolvePlaylistTreeUri(): Uri? = playlistTreeUri ?: treeUri

    /** Sets the playlist save folder without importing from it. */
    @androidx.annotation.VisibleForTesting
    internal fun setPlaylistTreeUriForTesting(uri: Uri?) {
        playlistTreeUri = uri
    }

    private fun importPlaylistsFromSaveFolder(uri: Uri, showMessage: Boolean = true) {
        viewModelScope.launch(Dispatchers.IO) {
            val imported = playlistService.listPlaylistsInTree(getApplication(), uri)
            if (imported.isEmpty()) return@launch
            val current = _uiState.value
            val merged = sortPlaylists((current.scan.discoveredPlaylists + imported).distinctBy { it.uriString })
            mediaCacheService.clearPlaylists()
            mediaCacheService.addAllPlaylists(merged)
            _uiState.value = current.copy(
                scan = current.scan.copy(discoveredPlaylists = merged),
                playlist = current.playlist.copy(
                    playlistMessage = if (showMessage) {
                        "Loaded ${imported.size} playlist(s) from save folder"
                    } else {
                        current.playlist.playlistMessage
                    }
                )
            )
            val key = treeUri?.let { buildScanCacheKey(it, current.scan.lastScanLimit, current.scan.deepScanEnabled) }
            if (key != null) {
                val cached = scanCache[key]
                if (cached != null) {
                    scanCache[key] = cached.first to merged
                }
            }
        }
    }

    private fun reimportPlaylistsFromSaveFolderIfNeeded() {
        val uri = playlistTreeUri ?: return
        importPlaylistsFromSaveFolder(uri, showMessage = false)
    }

    fun selectTab(tab: LibraryTab) {
        val current = _uiState.value
        val lib = current.library
        val previousTab = lib.selectedTab
        _uiState.value = current.copy(
            library = lib.copy(
                selectedTab = tab,
                selectedAlbum = if (tab == LibraryTab.Albums) lib.selectedAlbum else null,
                selectedGenre = if (tab == LibraryTab.Genres) lib.selectedGenre else null,
                selectedArtist = if (tab == LibraryTab.Artists) lib.selectedArtist else null,
                filteredSongs = if (
                    tab == LibraryTab.Albums ||
                    tab == LibraryTab.Genres ||
                    tab == LibraryTab.Artists
                ) {
                    lib.filteredSongs
                } else {
                    emptyList()
                }
            )
        )
        if (previousTab != tab) {
            rerunSearchWithCurrentQuery()
        }
        if (
            tab == LibraryTab.Albums ||
            tab == LibraryTab.Genres ||
            tab == LibraryTab.Artists
        ) {
            ensureMetadataLoaded()
        }
    }

    fun selectAlbum(album: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            library = current.library.copy(
                selectedAlbum = album,
                selectedGenre = null,
                selectedArtist = null
            )
        )
        applyFilteredSongs()
    }

    fun selectGenre(genre: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            library = current.library.copy(
                selectedAlbum = null,
                selectedGenre = genre,
                selectedArtist = null
            )
        )
        applyFilteredSongs()
    }

    fun selectArtist(artist: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            library = current.library.copy(
                selectedAlbum = null,
                selectedGenre = null,
                selectedArtist = artist
            )
        )
        applyFilteredSongs()
    }

    fun setAlbumSortMode(mode: AlbumSortMode) {
        val current = _uiState.value
        if (current.library.albumSortMode == mode) return
        val sortedAlbums = if (mediaCacheService.hasAlbumArtistIndexes()) {
            sortedAlbumsForMode(mode)
        } else {
            current.library.albums
        }
        _uiState.value = current.copy(
            library = current.library.copy(
                albumSortMode = mode,
                albums = sortedAlbums
            )
        )
    }

    fun clearCategorySelection() {
        val current = _uiState.value
        _uiState.value = current.copy(
            library = current.library.copy(
                selectedAlbum = null,
                selectedGenre = null,
                selectedArtist = null,
                filteredSongs = emptyList()
            )
        )
    }

    fun updateSearchQuery(query: String) {
        val current = _uiState.value
        if (query.isBlank() && current.search.searchQuery.isNotBlank()) {
            recordSearchQuery(current.search.searchQuery)
        }
        val results = applySearchResults(searchCorpusForCurrentContext(current), query)
        _uiState.value = current.copy(
            search = current.search.copy(
                searchQuery = query,
                searchResults = results,
                previousSearchQueries = _uiState.value.search.previousSearchQueries
            )
        )
    }

    fun clearSearch() {
        val current = _uiState.value
        recordSearchQuery(current.search.searchQuery)
        _uiState.value = current.copy(
            search = current.search.copy(
                searchQuery = "",
                searchResults = emptyList(),
                previousSearchQueries = _uiState.value.search.previousSearchQueries
            )
        )
    }

    fun addToManualPlaylist(file: MediaFileInfo) {
        val current = _uiState.value
        if (current.playlist.manualPlaylistSongs.any { it.uriString == file.uriString }) return
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                manualPlaylistSongs = current.playlist.manualPlaylistSongs + file
            )
        )
    }

    fun createManualPlaylist(name: String) {
        val uri = resolvePlaylistTreeUri()
        val current = _uiState.value
        if (uri == null) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Select a folder first.")
            )
            return
        }
        if (current.playlist.manualPlaylistSongs.isEmpty()) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Add songs first.")
            )
            return
        }
        val result = playlistService.writePlaylistWithName(
            getApplication(),
            uri,
            current.playlist.manualPlaylistSongs,
            name
        )
        if (result != null) {
            val updatedPlaylists = sortPlaylists(current.scan.discoveredPlaylists + result)
            val key = treeUri?.let { "${it}|${current.scan.lastScanLimit}" }
            if (key != null) {
                val cached = scanCache[key]
                if (cached != null) {
                    scanCache[key] = cached.first to (cached.second + result)
                }
            }
            mediaCacheService.addPlaylist(result)
            _uiState.value = current.copy(
                scan = current.scan.copy(discoveredPlaylists = updatedPlaylists),
                playlist = current.playlist.copy(
                    playlistMessage = "Created ${result.displayName}",
                    manualPlaylistSongs = emptyList()
                )
            )
            treeUri?.let { tree ->
                val limit = current.scan.lastScanLimit
                viewModelScope.launch(Dispatchers.IO) {
                    mediaCacheService.persistCache(getApplication(), tree, limit)
                }
            }
        } else {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Failed to create playlist")
            )
        }
    }

    fun createPlaylistFromSongs(name: String, files: List<MediaFileInfo>): PlaylistInfo? {
        val uri = resolvePlaylistTreeUri()
        val current = _uiState.value
        if (uri == null) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Select a folder first.")
            )
            return null
        }
        if (files.isEmpty()) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Add songs first.")
            )
            return null
        }

        val trimmed = name.trim()
        val resolvedName = if (trimmed.isNotEmpty()) trimmed else "playlist_${System.currentTimeMillis()}"
        val result = playlistService.writePlaylistWithName(
            getApplication(),
            uri,
            files,
            resolvedName
        )

        if (result != null) {
            val updatedPlaylists = sortPlaylists(current.scan.discoveredPlaylists + result)
            val key = treeUri?.let { "${it}|${current.scan.lastScanLimit}" }
            if (key != null) {
                val cached = scanCache[key]
                if (cached != null) {
                    scanCache[key] = cached.first to (cached.second + result)
                }
            }
            mediaCacheService.addPlaylist(result)
            _uiState.value = current.copy(
                scan = current.scan.copy(discoveredPlaylists = updatedPlaylists),
                playlist = current.playlist.copy(
                    playlistMessage = "Created ${result.displayName}"
                )
            )
            treeUri?.let { tree ->
                val limit = current.scan.lastScanLimit
                viewModelScope.launch(Dispatchers.IO) {
                    mediaCacheService.persistCache(getApplication(), tree, limit)
                }
            }
            return result
        } else {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Failed to create playlist")
            )
            return null
        }
    }

    private data class RenameResult(
        val playlist: PlaylistInfo?,
        val usedFallback: Boolean,
        val oldDeleteFailed: Boolean
    )

    fun renamePlaylist(playlist: PlaylistInfo, newName: String) {
        val requestedName = newName.trim()
        if (requestedName.isEmpty()) {
            val current = _uiState.value
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Enter a playlist name")
            )
            return
        }
        val current = _uiState.value

        val renameResult = executeRename(playlist, requestedName)
        val renamed = renameResult.playlist

        if (renamed == null) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Failed to rename playlist")
            )
            return
        }

        updateStateAfterRename(playlist, renamed, renameResult.usedFallback, renameResult.oldDeleteFailed)
    }

    private fun executeRename(playlist: PlaylistInfo, requestedName: String): RenameResult {
        val renamedDirect = playlistService.renamePlaylist(
            getApplication(),
            playlist.uriString.toUri(),
            requestedName
        )
        var usedFallback = false
        var oldDeleteFailed = false
        val renamed = if (renamedDirect != null) {
            renamedDirect
        } else {
            val tree = treeUri
            if (tree == null) {
                null
            } else {
                usedFallback = true
                val oldUri = playlist.uriString.toUri()
                val existingSongs = playlistService.readPlaylist(getApplication(), oldUri)
                val recreated = playlistService.writePlaylistWithName(
                    getApplication(),
                    tree,
                    existingSongs,
                    requestedName
                )
                if (recreated != null) {
                    val deletedOld = playlistService.deletePlaylist(
                        getApplication(),
                        oldUri,
                        playlist.displayName,
                        tree
                    )
                    oldDeleteFailed = !deletedOld
                }
                recreated
            }
        }
        return RenameResult(renamed, usedFallback, oldDeleteFailed)
    }

    private fun updateStateAfterRename(
        playlist: PlaylistInfo,
        renamed: PlaylistInfo,
        usedFallback: Boolean,
        oldDeleteFailed: Boolean
    ) {
        val latest = _uiState.value
        var replaced = false
        val discoveredPlaylists = latest.scan.discoveredPlaylists
        val unSortedUpdatedPlaylists = ArrayList<PlaylistInfo>(discoveredPlaylists.size + 1)
        val pUri = playlist.uriString
        val pName = playlist.displayName

        for (i in discoveredPlaylists.indices) {
            val existing = discoveredPlaylists[i]
            if (existing.uriString == pUri || existing.displayName == pName) {
                replaced = true
                unSortedUpdatedPlaylists.add(renamed)
            } else {
                unSortedUpdatedPlaylists.add(existing)
            }
        }

        if (!replaced) {
            val pNameNoExt = pName.removeSuffix(".m3u")
            val iterator = unSortedUpdatedPlaylists.iterator()
            while(iterator.hasNext()) {
                val p = iterator.next()
                if (p.displayName == pName || p.displayName.removeSuffix(".m3u") == pNameNoExt) {
                    iterator.remove()
                }
            }
            unSortedUpdatedPlaylists.add(renamed)
        }
        val updatedPlaylists = sortPlaylists(unSortedUpdatedPlaylists)

        val key = treeUri?.let { "${it}|${latest.scan.lastScanLimit}" }
        if (key != null) {
            val cached = scanCache[key]
            if (cached != null) {
                scanCache[key] = cached.first to updatedPlaylists
            }
        }
        mediaCacheService.removePlaylistByUri(playlist.uriString)
        mediaCacheService.addPlaylist(renamed)
        _uiState.value = latest.copy(
            scan = latest.scan.copy(discoveredPlaylists = updatedPlaylists),
            playlist = latest.playlist.copy(
                selectedPlaylist = if (
                    latest.playlist.selectedPlaylist?.uriString == playlist.uriString ||
                    latest.playlist.selectedPlaylist?.displayName == playlist.displayName
                ) {
                    renamed
                } else {
                    latest.playlist.selectedPlaylist
                },
                playlistMessage = if (usedFallback && oldDeleteFailed) {
                    "Renamed, but couldn't delete old file"
                } else {
                    "Renamed to ${renamed.displayName.removeSuffix(".m3u")}"
                }
            )
        )
        treeUri?.let { tree ->
            val limit = latest.scan.lastScanLimit
            viewModelScope.launch(Dispatchers.IO) {
                mediaCacheService.persistCache(getApplication(), tree, limit)
            }
        }
    }

    fun addManyToExistingPlaylist(playlist: PlaylistInfo, files: List<MediaFileInfo>) {
        if (files.isEmpty()) return
        val uri = playlist.uriString.toUri()
        val success = playlistService.appendToPlaylist(getApplication(), uri, files)
        if (success) invalidatePlaylistSongCount(playlist.uriString)
        val current = _uiState.value
        if (success) {
            val updatedSongs = if (current.playlist.isSelected(playlist)) {
                val existingUris = current.playlist.playlistSongs.mapTo(HashSet<String>(current.playlist.playlistSongs.size + files.size)) { it.uriString }
                val additions = files.filter { existingUris.add(it.uriString) }
                current.playlist.playlistSongs + additions
            } else {
                current.playlist.playlistSongs
            }
            _uiState.value = current.copy(
                playlist = current.playlist.copy(
                    playlistSongs = updatedSongs,
                    playlistMessage = "Added ${files.size} song(s) to ${playlist.displayName.removeSuffix(".m3u")}"
                )
            )
        } else {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Failed to update playlist")
            )
        }
    }

    fun savePlaylistEdits(playlist: PlaylistInfo, songs: List<MediaFileInfo>) {
        if (songs.isEmpty()) {
            val current = _uiState.value
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Playlist cannot be empty")
            )
            return
        }
        val uri = playlist.uriString.toUri()
        val success = playlistService.overwritePlaylist(getApplication(), uri, songs)
        if (success) invalidatePlaylistSongCount(playlist.uriString)
        val current = _uiState.value
        if (success) {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(
                    playlistSongs = if (current.playlist.isSelected(playlist)) {
                        songs
                    } else {
                        current.playlist.playlistSongs
                    },
                    playlistMessage = "Saved ${playlist.displayName.removeSuffix(".m3u")}"
                )
            )
        } else {
            _uiState.value = current.copy(
                playlist = current.playlist.copy(playlistMessage = "Failed to save playlist")
            )
        }
    }

    fun removeSongFromPlaylists(song: MediaFileInfo, playlists: List<PlaylistInfo>) {
        val targets = playlists.filterNot { it.uriString.startsWith(SMART_PREFIX) }
        if (targets.isEmpty()) return
        val context = getApplication<Application>()
        val updatedSelections = HashMap<String, List<MediaFileInfo>>()
        val affectedNames = mutableListOf<String>()
        val skippedNames = mutableListOf<String>()
        val failedNames = mutableListOf<String>()
        for (playlist in targets) {
            val uri = playlist.uriString.toUri()
            val current = playlistService.readPlaylist(context, uri)
            val filtered = current.filterNot { it.uriString == song.uriString }
            if (filtered.size == current.size) continue
            if (filtered.isEmpty()) {
                skippedNames.add(playlist.displayName)
                continue
            }
            val ok = playlistService.overwritePlaylist(context, uri, filtered)
            if (ok) {
                invalidatePlaylistSongCount(playlist.uriString)
                updatedSelections[playlist.uriString] = filtered
                affectedNames.add(playlist.displayName)
            } else {
                failedNames.add(playlist.displayName)
            }
        }
        val latest = _uiState.value
        val newSelectedPlaylist = latest.playlist.selectedPlaylist
        val newPlaylistSongs = if (newSelectedPlaylist != null &&
            updatedSelections.containsKey(newSelectedPlaylist.uriString)
        ) {
            updatedSelections.getValue(newSelectedPlaylist.uriString)
        } else {
            latest.playlist.playlistSongs
        }
        val message = when {
            failedNames.isNotEmpty() -> "Failed to update ${failedNames.size} playlist(s)"
            skippedNames.isNotEmpty() ->
                "Removed from ${affectedNames.size}; left ${skippedNames.size} playlist(s) empty"
            affectedNames.isNotEmpty() ->
                "Removed from ${affectedNames.size} playlist(s)"
            else -> "Song not in selected playlists"
        }
        _uiState.value = latest.copy(
            playlist = latest.playlist.copy(
                playlistSongs = newPlaylistSongs,
                playlistMessage = message
            )
        )
    }

    fun deletePlaylist(playlist: PlaylistInfo) {
        viewModelScope.launch(Dispatchers.IO) {
            val uri = playlist.uriString.toUri()
            val success = playlistService.deletePlaylist(
                getApplication(),
                uri,
                playlist.displayName,
                resolvePlaylistTreeUri()
            )
            val current = _uiState.value
            if (!success) {
                _uiState.value = current.copy(
                    playlist = current.playlist.copy(playlistMessage = "Failed to delete playlist")
                )
                return@launch
            }

            val updatedPlaylists = sortPlaylists(current.scan.discoveredPlaylists.filterNot {
                it.uriString == playlist.uriString
            })
            val key = treeUri?.let { "${it}|${current.scan.lastScanLimit}" }
            if (key != null) {
                val cached = scanCache[key]
                if (cached != null) {
                    scanCache[key] = cached.first to updatedPlaylists
                }
            }
            mediaCacheService.removePlaylistByUri(playlist.uriString)

            val isSelectedPlaylist = current.playlist.isSelected(playlist)

            val updatedPlaylist = current.playlist.copy(
                playlistMessage = "Deleted ${playlist.displayName.removeSuffix(".m3u")}",
                playlistSongCounts = current.playlist.playlistSongCounts - playlist.uriString
            ).let {
                if (isSelectedPlaylist) {
                    it.copy(selectedPlaylist = null, playlistSongs = emptyList())
                } else {
                    it
                }
            }

            _uiState.value = current.copy(
                scan = current.scan.copy(discoveredPlaylists = updatedPlaylists),
                playlist = updatedPlaylist
            )
            treeUri?.let { tree ->
                val limit = current.scan.lastScanLimit
                mediaCacheService.persistCache(getApplication(), tree, limit)
            }
        }
    }

    fun selectPlaylist(playlist: PlaylistInfo) {
        if (playlist.uriString.startsWith(SMART_PREFIX)) {
            val current = _uiState.value
            _uiState.value = current.copy(
                playlist = current.playlist.copy(
                    selectedPlaylist = playlist,
                    playlistSongs = smartPlaylistSongs(playlist.uriString),
                    isPlaylistLoading = false
                )
            )
            rerunSearchWithCurrentQuery()
            return
        }
        val current = _uiState.value
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                selectedPlaylist = playlist,
                playlistSongs = emptyList(),
                isPlaylistLoading = true
            )
        )
        viewModelScope.launch(Dispatchers.IO) {
            // Only re-link against a finished scan: a partial library could give a
            // unique-but-wrong name match that would then be saved into the playlist.
            val scan = _uiState.value.scan
            val songs = playlistService.readPlaylistRelinked(
                getApplication(),
                playlist.uriString.toUri(),
                if (scan.isScanning) emptyList() else scan.scannedFiles
            )
            val cur = _uiState.value
            val byUri = cur.scan.scannedFiles.associateBy { it.uriString }
            val enriched = songs.map { song -> byUri[song.uriString] ?: song }
            _uiState.value = cur.copy(
                playlist = cur.playlist.copy(
                    playlistSongs = enriched,
                    isPlaylistLoading = false
                )
            )
            rerunSearchWithCurrentQuery()
        }
    }

    fun ensurePlaylistSongCount(playlist: PlaylistInfo) {
        if (playlist.uriString.startsWith(SMART_PREFIX)) return
        if (_uiState.value.playlist.playlistSongCounts.containsKey(playlist.uriString)) return
        if (!pendingPlaylistSongCountLoads.add(playlist.uriString)) return
        viewModelScope.launch(Dispatchers.IO) {
            val count = playlistService.readPlaylist(getApplication(), playlist.uriString.toUri()).size
            _uiState.update { current ->
                current.copy(
                    playlist = current.playlist.copy(
                        playlistSongCounts = current.playlist.playlistSongCounts + (playlist.uriString to count)
                    )
                )
            }
            pendingPlaylistSongCountLoads.remove(playlist.uriString)
        }
    }

    private fun invalidatePlaylistSongCount(uriString: String) {
        _uiState.update { current ->
            if (!current.playlist.playlistSongCounts.containsKey(uriString)) return@update current
            current.copy(
                playlist = current.playlist.copy(
                    playlistSongCounts = current.playlist.playlistSongCounts - uriString
                )
            )
        }
    }

    fun clearSelectedPlaylist() {
        val current = _uiState.value
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                selectedPlaylist = null,
                playlistSongs = emptyList(),
                isPlaylistLoading = false
            )
        )
        rerunSearchWithCurrentQuery()
    }

    fun createRandomPlaylist(count: Int) {
        val uri = resolvePlaylistTreeUri() ?: return
        val state = _uiState.value
        val files = libraryMusicFilesOf(state.scan.scannedFiles, state.hiding)
        if (files.isEmpty()) return
        val safeCount = count.coerceIn(1, files.size)
        val selected = files.shuffled().take(safeCount)
        viewModelScope.launch(Dispatchers.IO) {
            val result = playlistService.writePlaylist(getApplication(), uri, selected)
            val current = _uiState.value
            if (result != null) {
                val updatedPlaylists = sortPlaylists(current.scan.discoveredPlaylists + result)
                _uiState.value = current.copy(
                    scan = current.scan.copy(discoveredPlaylists = updatedPlaylists),
                    playlist = current.playlist.copy(
                        playlistMessage = "Created ${result.displayName}",
                        lastPlaylistCount = safeCount
                    )
                )
                val key = uri.toString()
                val existing = scanCache[key]
                if (existing != null) {
                    scanCache[key] = existing.first to updatedPlaylists
                }
            } else {
                _uiState.value = current.copy(
                    playlist = current.playlist.copy(
                        playlistMessage = "Failed to create playlist",
                        lastPlaylistCount = safeCount
                    )
                )
            }
        }
    }

    fun clearPlaylistMessage() {
        val current = _uiState.value
        _uiState.value = current.copy(
            playlist = current.playlist.copy(playlistMessage = null)
        )
    }

    fun openSongPlaylistsDialog(song: MediaFileInfo) {
        val current = _uiState.value
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                songPlaylistsDialogSong = song,
                songPlaylistsContainingUris = emptySet(),
                songPlaylistsToRemove = emptySet(),
                songPlaylistsLoading = true
            )
        )
        viewModelScope.launch(Dispatchers.IO) {
            val context = getApplication<Application>()
            val latest = _uiState.value
            val target = latest.playlist.songPlaylistsDialogSong
            if (target == null || target.uriString != song.uriString) return@launch
            val candidates = latest.scan.discoveredPlaylists
                .filterNot { it.uriString.startsWith(SMART_PREFIX) }
            val containing = HashSet<String>()
            for (candidate in candidates) {
                val songs = playlistService.readPlaylist(context, candidate.uriString.toUri())
                if (songs.any { it.uriString == song.uriString }) {
                    containing.add(candidate.uriString)
                }
            }
            // Check and write in one step, so closing the dialog meanwhile can't be undone.
            _uiState.update { cur ->
                if (cur.playlist.songPlaylistsDialogSong?.uriString != song.uriString) return@update cur
                cur.copy(
                    playlist = cur.playlist.copy(
                        songPlaylistsContainingUris = containing,
                        songPlaylistsLoading = false
                    )
                )
            }
        }
    }

    fun toggleSongPlaylistRemoval(playlist: PlaylistInfo, checked: Boolean) {
        val current = _uiState.value
        val song = current.playlist.songPlaylistsDialogSong ?: return
        val wasContaining = playlist.uriString in current.playlist.songPlaylistsContainingUris
        if (!wasContaining) return
        val updated = if (checked) {
            current.playlist.songPlaylistsToRemove - playlist.uriString
        } else {
            current.playlist.songPlaylistsToRemove + playlist.uriString
        }
        _uiState.value = current.copy(
            playlist = current.playlist.copy(songPlaylistsToRemove = updated)
        )
    }

    fun confirmSongPlaylistsDialogChanges() {
        val current = _uiState.value
        val song = current.playlist.songPlaylistsDialogSong ?: return
        val playlistsToRemove = current.scan.discoveredPlaylists
            .filter { it.uriString in current.playlist.songPlaylistsToRemove }
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                songPlaylistsDialogSong = null,
                songPlaylistsContainingUris = emptySet(),
                songPlaylistsToRemove = emptySet(),
                songPlaylistsLoading = false
            )
        )
        if (playlistsToRemove.isNotEmpty()) {
            removeSongFromPlaylists(song, playlistsToRemove)
        }
    }

    fun cancelSongPlaylistsDialog() {
        val current = _uiState.value
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                songPlaylistsDialogSong = null,
                songPlaylistsContainingUris = emptySet(),
                songPlaylistsToRemove = emptySet(),
                songPlaylistsLoading = false
            )
        )
    }

    fun setFolderMessage(message: String) {
        val current = _uiState.value
        _uiState.value = current.copy(
            scan = current.scan.copy(folderMessage = message)
        )
    }

    fun clearFolderMessage() {
        val current = _uiState.value
        _uiState.value = current.copy(
            scan = current.scan.copy(folderMessage = null)
        )
    }

    fun clearScanMessage() {
        val current = _uiState.value
        _uiState.value = current.copy(
            scan = current.scan.copy(scanMessage = null)
        )
    }

    /** Hides or shows Christmas songs in the main lists (#546). See [setLibraryHiding]. */
    fun setHideChristmas(hide: Boolean) = setLibraryHiding(_uiState.value.hiding.copy(christmas = hide))

    /** Hides or shows hymns and worship songs in the main lists (#548). See [setLibraryHiding]. */
    fun setHideWorship(hide: Boolean) = setLibraryHiding(_uiState.value.hiding.copy(worship = hide))

    /**
     * Sets which kinds of song are left out of the main lists. The album, artist and genre
     * lists are rebuilt now if they've been loaded, otherwise when their tab is next opened.
     */
    fun setLibraryHiding(hiding: LibraryHiding) {
        if (_uiState.value.hiding == hiding && mediaCacheService.hiding == hiding) return
        // Checked before the indexes are dropped: the lists may be empty because every
        // song was hidden, which still means they were loaded.
        val wasLoaded = metadataKey != null || mediaCacheService.hasAlbumArtistIndexes() ||
            _uiState.value.library.isMetadataLoading
        mediaCacheService.hiding = hiding
        metadataKey = null
        metadataEpoch++
        _uiState.update { it.copy(hiding = hiding) }
        if (wasLoaded) ensureMetadataLoaded()
        refreshSmartPlaylistSelection()
    }

    // songMarksListener shows the change.
    fun toggleFlaggedUri(uriString: String) {
        SongMarks.toggle(getApplication(), SongMark.FLAG, uriString)
    }

    fun toggleFavorite(uriString: String) {
        SongMarks.toggle(getApplication(), SongMark.FAVORITE, uriString)
    }

    /** Shows the saved favorites and flags, which Android Auto's buttons change too (#541). */
    private fun showSongMarks() {
        val favorites = SongMarks.read(getApplication(), SongMark.FAVORITE)
        val flagged = SongMarks.read(getApplication(), SongMark.FLAG)
        _uiState.update { it.copy(favoriteUris = favorites, flaggedUris = flagged) }
        refreshSmartPlaylistSelection()
    }

    fun updatePlaybackState(
        state: Int,
        mediaId: String?,
        trackName: String?,
        artistName: String?,
        album: String? = null,
        genre: String? = null,
        year: Long = 0L,
        positionMs: Long,
        positionUpdatedAtElapsedMs: Long,
        playbackSpeed: Float,
        durationMs: Long,
        errorMessage: String? = null
    ) {
        val current = _uiState.value
        var updatedPlayCounts = current.playCounts
        var updatedLastPlayedAt = current.lastPlayedAt
        if (
            state == PlaybackStateCompat.STATE_PLAYING &&
            !mediaId.isNullOrBlank() &&
            mediaId != current.playback.currentMediaId
        ) {
            val next = (current.playCounts[mediaId] ?: 0) + 1
            updatedPlayCounts = current.playCounts + (mediaId to next)
            updatedLastPlayedAt = current.lastPlayedAt + (mediaId to System.currentTimeMillis())
            persistPlayCounts(updatedPlayCounts)
            persistLastPlayedAt(updatedLastPlayedAt)
        }
        _uiState.value = current.copy(
            playback = current.playback.copy(
                isPlaying = (state == PlaybackStateCompat.STATE_PLAYING),
                isPaused = (state == PlaybackStateCompat.STATE_PAUSED),
                playbackError = errorMessage,
                currentTrackName = if (state == PlaybackStateCompat.STATE_STOPPED) null else trackName,
                currentArtistName = if (state == PlaybackStateCompat.STATE_STOPPED) null else artistName,
                currentAlbum = if (state == PlaybackStateCompat.STATE_STOPPED) null else album,
                currentGenre = if (state == PlaybackStateCompat.STATE_STOPPED) null else genre,
                currentYear = if (state == PlaybackStateCompat.STATE_STOPPED) 0L else year,
                currentMediaId = if (state == PlaybackStateCompat.STATE_STOPPED) null else mediaId,
                currentPositionMs = if (state == PlaybackStateCompat.STATE_STOPPED) 0L else positionMs,
                positionUpdatedAtElapsedMs = positionUpdatedAtElapsedMs,
                playbackSpeed = playbackSpeed,
                durationMs = if (state == PlaybackStateCompat.STATE_STOPPED) 0L else durationMs
            ),
            playCounts = updatedPlayCounts,
            lastPlayedAt = updatedLastPlayedAt
        )
        refreshSmartPlaylistSelection()
    }

    fun updateQueueState(queueTitle: String?, queueSize: Int, activeIndex: Int) {
        val current = _uiState.value
        _uiState.value = current.copy(
            playback = current.playback.copy(
                isPlayingPlaylist = queueTitle != null,
                queueTitle = queueTitle,
                queuePosition = if (queueTitle != null && queueSize > 0 && activeIndex >= 0) {
                    "${activeIndex + 1}/$queueSize"
                } else {
                    null
                },
                hasPrev = queueTitle != null && activeIndex > 0,
                hasNext = queueTitle != null && activeIndex >= 0 && activeIndex < queueSize - 1
            )
        )
    }

    fun updateQueueState(
        queueTitle: String?,
        queueItems: List<QueueEntry>,
        activeQueueId: Long
    ) {
        val activeIndex = queueItems.indexOfFirst { it.queueId == activeQueueId }
        updateQueueState(queueTitle, queueItems.size, activeIndex)
        val current = _uiState.value
        _uiState.value = current.copy(
            playback = current.playback.copy(
                queueItems = queueItems,
                activeQueueId = activeQueueId
            )
        )
    }

    fun updateRepeatMode(mode: Int) {
        val current = _uiState.value
        _uiState.value = current.copy(
            playback = current.playback.copy(repeatMode = mode)
        )
    }

    private fun ensureMetadataLoaded() {
        val current = _uiState.value
        val sourceKey = treeUri?.toString() ?: "whole_device:${current.scan.scannedFiles.size}"
        if (metadataKey == sourceKey && mediaCacheService.hasAlbumArtistIndexes()) return
        val epoch = metadataEpoch
        // Marked before launching, so a hiding-setting change made before the load
        // starts sees it and starts a replacement.
        _uiState.update { it.copy(library = it.library.copy(isMetadataLoading = true)) }

        viewModelScope.launch(Dispatchers.IO) {
            mediaCacheService.buildAlbumArtistIndexesFromCache()
            val artists = mediaCacheService.artists()
            val genres = mediaCacheService.genres()
            // A newer load started (a hiding setting changed): leave the lists to it.
            if (epoch != metadataEpoch) return@launch
            metadataKey = sourceKey
            val cur2 = _uiState.value
            _uiState.value = cur2.copy(
                library = cur2.library.copy(
                    albums = sortedAlbumsForMode(cur2.library.albumSortMode),
                    genres = genres,
                    artists = artists,
                    isMetadataLoading = false
                )
            )
            applyFilteredSongs()
        }
    }

    private fun applyFilteredSongs() {
        val current = _uiState.value
        val lib = current.library
        val filtered = when {
            lib.selectedAlbum != null ->
                mediaCacheService.songsForAlbum(lib.selectedAlbum)
            lib.selectedGenre != null ->
                mediaCacheService.songsForGenre(lib.selectedGenre)
            lib.selectedArtist != null ->
                mediaCacheService.songsForArtist(lib.selectedArtist)
            else -> emptyList()
        }
        _uiState.value = current.copy(
            library = lib.copy(filteredSongs = filtered)
        )
    }

    private fun searchCorpusForCurrentContext(state: MainUiState): List<MediaFileInfo> {
        val onPlaylistsTab = state.library.selectedTab == LibraryTab.Playlists
        val selectedPlaylist = state.playlist.selectedPlaylist
        return if (onPlaylistsTab && selectedPlaylist != null) {
            state.playlist.playlistSongs
        } else {
            // Songs only: podcasts and recordings are reached through their own genres (#530).
            musicFilesOf(state.scan.scannedFiles)
        }
    }

    private fun rerunSearchWithCurrentQuery() {
        _uiState.update { current ->
            val query = current.search.searchQuery
            if (query.isBlank()) return@update current
            val results = applySearchResults(searchCorpusForCurrentContext(current), query)
            current.copy(search = current.search.copy(searchResults = results))
        }
    }

    private fun applySearchResults(
        files: List<MediaFileInfo>,
        query: String
    ): List<MediaFileInfo> {
        val needle = query.trim().lowercase()
        if (needle.isBlank()) return emptyList()
        return files.filter { file ->
            val haystack = listOfNotNull(
                file.cleanTitle,
                file.artist,
                file.album,
                file.genre
            ).joinToString(" ").lowercase()
            haystack.contains(needle)
        }
    }

    private fun recordSearchQuery(query: String) {
        val normalized = query.trim()
        if (normalized.isBlank()) return
        val current = _uiState.value
        val updated = (listOf(normalized) + current.search.previousSearchQueries)
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_SEARCH_HISTORY)
        if (updated == current.search.previousSearchQueries) return
        persistSearchHistory(updated)
        _uiState.value = current.copy(
            search = current.search.copy(previousSearchQueries = updated)
        )
    }

    private fun persistSearchHistory(history: List<String>) {
        val encoded = history
            .map { it.replace('\n', ' ').replace('\t', ' ').trim() }
            .filter { it.isNotBlank() }
            .take(MAX_SEARCH_HISTORY)
            .joinToString("\n")
        getApplication<Application>()
            .getSharedPreferences(PREFS_NAME, Application.MODE_PRIVATE)
            .edit { putString(KEY_SEARCH_HISTORY, encoded) }
    }

    private fun decodeSearchHistory(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase(Locale.US) }
            .take(MAX_SEARCH_HISTORY)
            .toList()
    }

    private fun sortedAlbumsForMode(mode: AlbumSortMode): List<String> {
        return when (mode) {
            AlbumSortMode.Name -> mediaCacheService.albums()
            AlbumSortMode.DateAddedDesc -> mediaCacheService.albumsByLatestAddedDesc()
        }
    }

    private fun sortPlaylists(playlists: List<PlaylistInfo>): List<PlaylistInfo> {
        return playlists.sortedBy { it.displayName.lowercase(Locale.US) }
    }

    private fun smartPlaylistSongs(smartId: String): List<MediaFileInfo> {
        val current = _uiState.value
        if (current.isPreferencesLoading) return emptyList()
        // Matches the service's smart playlists, which leave out podcasts and recordings,
        // and hidden songs, except from the Christmas and Worship playlists, which hold every
        // song of their kind (#546, #548).
        val byAlbumThenTitle = compareBy<MediaFileInfo>(
            { it.album.orEmpty().lowercase(Locale.US) },
            { it.cleanTitle.lowercase(Locale.US) }
        )
        if (smartId == SMART_CHRISTMAS) {
            return current.scan.scannedFiles.filter(::isChristmasMusic).sortedWith(byAlbumThenTitle)
        }
        if (smartId == SMART_WORSHIP) {
            return current.scan.scannedFiles.filter(::isWorshipMusic).sortedWith(byAlbumThenTitle)
        }
        Mood.fromSmartId(smartId.removePrefix(SMART_PREFIX))?.let { mood ->
            return moodSongs(moodCandidatesOf(current.scan.scannedFiles), current.moodScores, mood)
        }
        val files = libraryMusicFilesOf(current.scan.scannedFiles, current.hiding)
        return when (smartId) {
            SMART_FAVORITES -> getFavoriteSongs(files, current.favoriteUris)
            SMART_FLAGGED -> getFlaggedSongs(files, current.flaggedUris)
            SMART_RECENTLY_ADDED -> getRecentlyAddedSongs(files)
            SMART_MOST_PLAYED -> getMostPlayedSongs(files, current.playCounts)
            SMART_NOT_HEARD_RECENTLY -> getNotHeardRecentlySongs(files, current.lastPlayedAt)
            else -> emptyList()
        }
    }

    private fun getFavoriteSongs(files: List<MediaFileInfo>, favoriteUris: Set<String>): List<MediaFileInfo> {
        return files.filter { it.uriString in favoriteUris }
    }

    private fun getFlaggedSongs(files: List<MediaFileInfo>, flaggedUris: Set<String>): List<MediaFileInfo> {
        return files.filter { it.uriString in flaggedUris }
    }

    private fun getRecentlyAddedSongs(files: List<MediaFileInfo>): List<MediaFileInfo> {
        return files.sortedByDescending { it.addedAtMs ?: Long.MIN_VALUE }
    }

    private fun getMostPlayedSongs(files: List<MediaFileInfo>, playCounts: Map<String, Int>): List<MediaFileInfo> {
        return files
            .mapNotNull { file ->
                val plays = playCounts[file.uriString] ?: 0
                if (plays > 0) file to plays else null
            }
            .sortedWith(
                compareByDescending<Pair<MediaFileInfo, Int>> { it.second }
                    .thenBy { it.first.cleanTitle.lowercase(Locale.US) }
            )
            .map { it.first }
    }

    private fun getNotHeardRecentlySongs(files: List<MediaFileInfo>, lastPlayedAt: Map<String, Long>): List<MediaFileInfo> {
        return files.sortedWith(
            compareBy<MediaFileInfo> { lastPlayedAt[it.uriString] != null }
                .thenBy { lastPlayedAt[it.uriString] ?: Long.MIN_VALUE }
                .thenBy { it.cleanTitle.lowercase(Locale.US) }
        )
    }

    private fun refreshSmartPlaylistSelection() {
        val current = _uiState.value
        val selected = current.playlist.selectedPlaylist ?: return
        if (!selected.uriString.startsWith(SMART_PREFIX)) return
        _uiState.value = current.copy(
            playlist = current.playlist.copy(
                playlistSongs = smartPlaylistSongs(selected.uriString)
            )
        )
    }

    private fun persistPlayCounts(playCounts: Map<String, Int>) {
        val encoded = playCounts.entries
            .filter { it.key.isNotBlank() && it.value > 0 }
            .joinToString("\n") { "${it.key}\t${it.value}" }
        getApplication<Application>()
            .getSharedPreferences(PREFS_NAME, Application.MODE_PRIVATE)
            .edit { putString(KEY_PLAY_COUNTS, encoded) }
    }

    private fun persistLastPlayedAt(lastPlayedAt: Map<String, Long>) {
        val encoded = lastPlayedAt.entries
            .filter { it.key.isNotBlank() && it.value > 0L }
            .joinToString("\n") { "${it.key}\t${it.value}" }
        getApplication<Application>()
            .getSharedPreferences(PREFS_NAME, Application.MODE_PRIVATE)
            .edit { putString(KEY_LAST_PLAYED_AT, encoded) }
    }

    private fun decodePlayCounts(raw: String?): Map<String, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = mutableMapOf<String, Int>()
        raw.lineSequence().forEach { line ->
            val split = line.split('\t', limit = 2)
            if (split.size != 2) return@forEach
            val uri = split[0].trim()
            val count = split[1].trim().toIntOrNull() ?: return@forEach
            if (uri.isNotEmpty() && count > 0) out[uri] = count
        }
        return out
    }

    private fun decodeLastPlayedAt(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = mutableMapOf<String, Long>()
        raw.lineSequence().forEach { line ->
            val split = line.split('\t', limit = 2)
            if (split.size != 2) return@forEach
            val uri = split[0].trim()
            val value = split[1].trim().toLongOrNull() ?: return@forEach
            if (uri.isNotEmpty() && value > 0L) out[uri] = value
        }
        return out
    }
}
