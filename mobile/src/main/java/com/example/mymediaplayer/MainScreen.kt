package com.example.mymediaplayer

import android.graphics.Bitmap
import android.os.SystemClock
import android.support.v4.media.session.PlaybackStateCompat
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.Checkbox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.mymediaplayer.shared.CHRISTMAS_PLAYLIST_TITLE
import com.example.mymediaplayer.shared.LibraryHiding
import com.example.mymediaplayer.shared.WORSHIP_PLAYLIST_TITLE
import com.example.mymediaplayer.shared.MIN_MOOD_SONGS
import com.example.mymediaplayer.shared.Mood
import com.example.mymediaplayer.shared.moodCandidatesOf
import com.example.mymediaplayer.shared.moodSongCount
import com.example.mymediaplayer.shared.inDecadeLists
import com.example.mymediaplayer.shared.isChristmasMusic
import com.example.mymediaplayer.shared.isWorshipMusic
import com.example.mymediaplayer.shared.libraryGenreOf
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.R as SharedR
import com.example.mymediaplayer.shared.smartPlaylistTileRes


data class TrustedBluetoothDevice(
    val address: String,
    val name: String?
)

internal data class AlbumSearchHit(
    val album: String,
    val matchedCount: Int,
    val songs: List<MediaFileInfo>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
    uiState: MainUiState,
    onSelectFolderWithLimit: (Int, Boolean) -> Unit,
    onChoosePlaylistSaveFolder: () -> Unit,
    onScanWholeDriveWithLimit: (Int) -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleRepeat: () -> Unit,
    onQueueItemSelected: (Long) -> Unit,
    onCreatePlaylist: (Int) -> Unit,
    onPlaylistMessageDismissed: () -> Unit,
    onFolderMessageDismissed: () -> Unit,
    onScanMessageDismissed: () -> Unit,
    onTabSelected: (LibraryTab) -> Unit,
    onAlbumSelected: (String) -> Unit,
    onAlbumSortModeChanged: (AlbumSortMode) -> Unit,
    onGenreSelected: (String) -> Unit,
    onArtistSelected: (String) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onClearCategorySelection: () -> Unit,
    onClearSearch: () -> Unit,
    onPlaylistSelected: (PlaylistInfo) -> Unit,
    onClearPlaylistSelection: () -> Unit,
    onEnsurePlaylistSongCount: (PlaylistInfo) -> Unit,
    onDeletePlaylist: (PlaylistInfo) -> Unit,
    onRenamePlaylist: (PlaylistInfo, String) -> Unit,
    onSavePlaylistEdits: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    // The second argument names the queue; null means the open tab's own name.
    onPlaySongs: (List<MediaFileInfo>, String?) -> Unit,
    onShuffleSongs: (List<MediaFileInfo>, String?) -> Unit,
    onPlaySearchResults: (List<MediaFileInfo>) -> Unit,
    onShuffleSearchResults: (List<MediaFileInfo>) -> Unit,
    onPlayPlaylist: (PlaylistInfo) -> Unit,
    onShufflePlaylistSongs: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onAddToExistingPlaylist: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onCreatePlaylistFromSongs: (String, List<MediaFileInfo>) -> PlaylistInfo?,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    onToggleFlag: (String) -> Unit,
    onOpenSongPlaylists: (MediaFileInfo) -> Unit,
    onToggleSongInPlaylist: (PlaylistInfo, Boolean) -> Unit,
    onConfirmSongPlaylistsChanges: () -> Unit,
    onCancelSongPlaylistsDialog: () -> Unit,
    nowPlayingArt: Bitmap?,
    showPlaylistSaveFolderPrompt: Boolean,
    onDismissPlaylistSaveFolderPrompt: () -> Unit,
    onSetPlaylistSaveFolderNow: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val (menuExpanded, setMenuExpanded) = remember { mutableStateOf(false) }
    val (showPlaylistDialog, setShowPlaylistDialog) = remember { mutableStateOf(false) }
    val (playlistCountText, setPlaylistCountText) = remember { mutableStateOf("3") }
    val (showScanDialog, setShowScanDialog) = remember { mutableStateOf(false) }
    val (scanCountText, setScanCountText) = remember { mutableStateOf(uiState.scan.lastScanLimit.toString()) }
    val (scanDeepMode, setScanDeepMode) = remember { mutableStateOf(uiState.scan.deepScanEnabled) }
    val (scanWholeDriveMode, setScanWholeDriveMode) = remember { mutableStateOf(false) }
    val (showAddToPlaylistDialog, setShowAddToPlaylistDialog) = remember { mutableStateOf(false) }
    val (showCreateFromSelectionDialog, setShowCreateFromSelectionDialog) = remember { mutableStateOf(false) }
    val (createFromSelectionNameText, setCreateFromSelectionNameText) = remember { mutableStateOf("") }
    val (pendingAddFiles, setPendingAddFiles) = remember { mutableStateOf<List<MediaFileInfo>>(emptyList()) }
    val (localCreatedPlaylists, setLocalCreatedPlaylists) = remember { mutableStateOf<List<PlaylistInfo>>(emptyList()) }
    val (isSearchSelectionMode, setIsSearchSelectionMode) = remember { mutableStateOf(false) }
    val (selectedSearchUris, setSelectedSearchUris) = remember { mutableStateOf<Set<String>>(emptySet()) }
    val (showDeletePlaylistDialog, setShowDeletePlaylistDialog) = remember { mutableStateOf(false) }
    val (pendingDeletePlaylist, setPendingDeletePlaylist) = remember { mutableStateOf<PlaylistInfo?>(null) }
    val (deletePlaylistReason, setDeletePlaylistReason) = remember { mutableStateOf<String?>(null) }
    val (showRenamePlaylistDialog, setShowRenamePlaylistDialog) = remember { mutableStateOf(false) }
    val (pendingRenamePlaylist, setPendingRenamePlaylist) = remember { mutableStateOf<PlaylistInfo?>(null) }
    val (renamePlaylistNameText, setRenamePlaylistNameText) = remember { mutableStateOf("") }
    val (showRemovePlaylistSongDialog, setShowRemovePlaylistSongDialog) = remember { mutableStateOf(false) }
    val (pendingRemoveSong, setPendingRemoveSong) = remember { mutableStateOf<MediaFileInfo?>(null) }
    val (showSongPlaylistsDialog, setShowSongPlaylistsDialog) = remember { mutableStateOf(false) }
    val (showQueueDialog, setShowQueueDialog) = remember { mutableStateOf(false) }
    val (showExpandedNowPlayingDialog, setShowExpandedNowPlayingDialog) = remember { mutableStateOf(false) }
    val (songsFavoritesOnly, setSongsFavoritesOnly) = rememberSaveable { mutableStateOf(false) }
    val (searchFavoritesOnly, setSearchFavoritesOnly) = rememberSaveable { mutableStateOf(false) }
    val (isSearchExpanded, setIsSearchExpanded) = rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.search.searchQuery) {
        if (uiState.search.searchQuery.isNotBlank()) {
            setIsSearchExpanded(true)
        }
    }

    LaunchedEffect(uiState.search.searchQuery, uiState.search.searchResults) {
        val intersected = selectedSearchUris.intersect(uiState.search.searchResults.map { it.uriString }.toSet())
        setSelectedSearchUris(intersected)
        if (intersected.isEmpty()) {
            setIsSearchSelectionMode(false)
        }
    }

    LaunchedEffect(uiState.scan.discoveredPlaylists) {
        if (localCreatedPlaylists.isNotEmpty()) {
            val knownUris = uiState.scan.discoveredPlaylists.mapTo(HashSet()) { it.uriString }
            setLocalCreatedPlaylists(localCreatedPlaylists.filterNot { it.uriString in knownUris })
        }
    }

    LaunchedEffect(uiState.playlist.playlistMessage) {
        val message = uiState.playlist.playlistMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onPlaylistMessageDismissed()
        }
    }

    LaunchedEffect(uiState.scan.folderMessage) {
        val message = uiState.scan.folderMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onFolderMessageDismissed()
        }
    }

    LaunchedEffect(uiState.scan.scanMessage) {
        val message = uiState.scan.scanMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            onScanMessageDismissed()
        }
    }

    LaunchedEffect(uiState.playback.playbackError) {
        val message = uiState.playback.playbackError
        if (message != null) {
            snackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(uiState.playlist.songPlaylistsDialogSong?.uriString) {
        val song = uiState.playlist.songPlaylistsDialogSong
        if (song != null) {
            setShowSongPlaylistsDialog(true)
        } else {
            setShowSongPlaylistsDialog(false)
        }
    }

    LaunchedEffect(showSongPlaylistsDialog) {
        // When the user dismisses the dialog without confirming, clear the ViewModel state.
        if (!showSongPlaylistsDialog && uiState.playlist.songPlaylistsDialogSong != null) {
            onCancelSongPlaylistsDialog()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSearchExpanded) {
                        TextField(
                            value = uiState.search.searchQuery,
                            onValueChange = onSearchQueryChanged,
                            placeholder = {
                                Text(
                                    "Search title, artist, album, genre",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyLarge,
                            shape = MaterialTheme.shapes.extraLarge,
                            modifier = Modifier.fillMaxWidth(),
                            colors = TextFieldDefaults.colors(
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                            )
                        )
                    } else if (isShortWideWindow()) {
                        LibraryTabRow(uiState.library.selectedTab, onTabSelected)
                    } else {
                        Text("MyMediaPlayer")
                    }
                },
                navigationIcon = {
                    if (isSearchExpanded) {
                        IconButton(onClick = {
                            setIsSearchExpanded(false)
                            onClearSearch()
                        }) { Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = "Back") }
                    }
                },
                actions = {
                    MainScreenTopBarActions(
                        isSearchExpanded = isSearchExpanded,
                        searchQuery = uiState.search.searchQuery,
                        menuExpanded = menuExpanded,
                        setMenuExpanded = setMenuExpanded,
                        setIsSearchExpanded = setIsSearchExpanded,
                        setScanCountText = setScanCountText,
                        setScanDeepMode = setScanDeepMode,
                        setShowScanDialog = setShowScanDialog,
                        setPlaylistCountText = setPlaylistCountText,
                        setShowPlaylistDialog = setShowPlaylistDialog,
                        onOpenSettings = onOpenSettings,
                        onClearSearch = onClearSearch,
                        lastScanLimit = uiState.scan.lastScanLimit,
                        deepScanEnabled = uiState.scan.deepScanEnabled,
                        lastPlaylistCount = uiState.playlist.lastPlaylistCount,
                        hasScannedFiles = uiState.scan.scannedFiles.isNotEmpty()
                    )
                }
            )
        },
        bottomBar = {
            if (uiState.playback.currentTrackName != null) {
                PlaybackBar(
                    trackName = uiState.playback.currentTrackName,
                    artistName = uiState.playback.currentArtistName,
                    isPlaying = uiState.playback.isPlaying,
                    artwork = nowPlayingArt,
                    onPlayPause = onPlayPause,
                    onOpenExpanded = { setShowExpandedNowPlayingDialog(true) }
                )
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        MainScreenContent(
            padding = padding,
            uiState = uiState,
            onFileClick = onFileClick,
            onStop = onStop,
            onNext = onNext,
            onPrev = onPrev,
            onTabSelected = onTabSelected,
            onAlbumSelected = onAlbumSelected,
            onAlbumSortModeChanged = onAlbumSortModeChanged,
            onGenreSelected = onGenreSelected,
            onArtistSelected = onArtistSelected,
            onSearchQueryChanged = onSearchQueryChanged,
            onClearCategorySelection = onClearCategorySelection,
            onClearSearch = onClearSearch,
            onPlaylistSelected = onPlaylistSelected,
            onClearPlaylistSelection = onClearPlaylistSelection,
            onEnsurePlaylistSongCount = onEnsurePlaylistSongCount,
            onSavePlaylistEdits = onSavePlaylistEdits,
            onPlaySongs = onPlaySongs,
            onShuffleSongs = onShuffleSongs,
            onPlaySearchResults = onPlaySearchResults,
            onShuffleSearchResults = onShuffleSearchResults,
            onPlayPlaylist = onPlayPlaylist,
            onShufflePlaylistSongs = onShufflePlaylistSongs,
            onToggleFavorite = onToggleFavorite,
            onOpenSongPlaylists = onOpenSongPlaylists,
            setShowAddToPlaylistDialog = setShowAddToPlaylistDialog,
            setPendingAddFiles = setPendingAddFiles,
            isSearchSelectionMode = isSearchSelectionMode,
            setIsSearchSelectionMode = setIsSearchSelectionMode,
            selectedSearchUris = selectedSearchUris,
            setSelectedSearchUris = setSelectedSearchUris,
            setShowDeletePlaylistDialog = setShowDeletePlaylistDialog,
            setPendingDeletePlaylist = setPendingDeletePlaylist,
            setDeletePlaylistReason = setDeletePlaylistReason,
            setShowRenamePlaylistDialog = setShowRenamePlaylistDialog,
            setPendingRenamePlaylist = setPendingRenamePlaylist,
            setRenamePlaylistNameText = setRenamePlaylistNameText,
            setShowRemovePlaylistSongDialog = setShowRemovePlaylistSongDialog,
            setPendingRemoveSong = setPendingRemoveSong,
            songsFavoritesOnly = songsFavoritesOnly,
            setSongsFavoritesOnly = setSongsFavoritesOnly,
            searchFavoritesOnly = searchFavoritesOnly,
            setSearchFavoritesOnly = setSearchFavoritesOnly,
            isSearchExpanded = isSearchExpanded,
            setIsSearchExpanded = setIsSearchExpanded,
        )
    }

    PlaylistDialogs(
        maxScannedFilesCount = remember(uiState.scan.scannedFiles, uiState.hiding) {
            libraryMusicFilesOf(uiState.scan.scannedFiles, uiState.hiding).size
        },
        discoveredPlaylists = uiState.scan.discoveredPlaylists,
        playlistCountText = playlistCountText,
        setPlaylistCountText = setPlaylistCountText,
        showPlaylistDialog = showPlaylistDialog,
        setShowPlaylistDialog = setShowPlaylistDialog,
        onCreatePlaylist = onCreatePlaylist,
        pendingAddFiles = pendingAddFiles,
        setPendingAddFiles = setPendingAddFiles,
        localCreatedPlaylists = localCreatedPlaylists,
        showAddToPlaylistDialog = showAddToPlaylistDialog,
        setShowAddToPlaylistDialog = setShowAddToPlaylistDialog,
        setShowCreateFromSelectionDialog = setShowCreateFromSelectionDialog,
        setCreateFromSelectionNameText = setCreateFromSelectionNameText,
        onAddToExistingPlaylist = onAddToExistingPlaylist,
        showCreateFromSelectionDialog = showCreateFromSelectionDialog,
        createFromSelectionNameText = createFromSelectionNameText,
        onCreatePlaylistFromSongs = onCreatePlaylistFromSongs,
        onChoosePlaylistSaveFolder = onChoosePlaylistSaveFolder,
        setLocalCreatedPlaylists = setLocalCreatedPlaylists,
        showDeletePlaylistDialog = showDeletePlaylistDialog,
        setShowDeletePlaylistDialog = setShowDeletePlaylistDialog,
        pendingDeletePlaylist = pendingDeletePlaylist,
        deletePlaylistReason = deletePlaylistReason,
        onDeletePlaylist = onDeletePlaylist,
        showRenamePlaylistDialog = showRenamePlaylistDialog,
        setShowRenamePlaylistDialog = setShowRenamePlaylistDialog,
        pendingRenamePlaylist = pendingRenamePlaylist,
        setPendingRenamePlaylist = setPendingRenamePlaylist,
        renamePlaylistNameText = renamePlaylistNameText,
        setRenamePlaylistNameText = setRenamePlaylistNameText,
        onRenamePlaylist = onRenamePlaylist,
        showRemovePlaylistSongDialog = showRemovePlaylistSongDialog,
        setShowRemovePlaylistSongDialog = setShowRemovePlaylistSongDialog,
        pendingRemoveSong = pendingRemoveSong,
        onConfirmRemoveSong = removeSong@{
            val song = pendingRemoveSong ?: return@removeSong
            val playlist = uiState.playlist.selectedPlaylist ?: return@removeSong
            val updated = uiState.playlist.playlistSongs.filterNot { it.uriString == song.uriString }
            if (updated.size == uiState.playlist.playlistSongs.size) return@removeSong
            if (updated.isEmpty()) {
                setDeletePlaylistReason("This is the last song in the playlist.")
                setPendingDeletePlaylist(playlist)
                setShowDeletePlaylistDialog(true)
                return@removeSong
            }
            onSavePlaylistEdits(playlist, updated)
        },
        setPendingRemoveSong = setPendingRemoveSong,
        showSongPlaylistsDialog = showSongPlaylistsDialog,
        setShowSongPlaylistsDialog = setShowSongPlaylistsDialog,
        songPlaylistsDialogSong = uiState.playlist.songPlaylistsDialogSong,
        songPlaylistsDialogContaining = uiState.playlist.songPlaylistsContainingUris,
        onToggleSongInPlaylist = onToggleSongInPlaylist,
        onConfirmSongPlaylistsChanges = onConfirmSongPlaylistsChanges,
        isSongPlaylistsLoading = uiState.playlist.songPlaylistsLoading
    )

    ScanDialogs(
        scanCountText = scanCountText,
        setScanCountText = setScanCountText,
        scanWholeDriveMode = scanWholeDriveMode,
        setScanWholeDriveMode = setScanWholeDriveMode,
        scanDeepMode = scanDeepMode,
        setScanDeepMode = setScanDeepMode,
        showScanDialog = showScanDialog,
        setShowScanDialog = setShowScanDialog,
        onScanWholeDriveWithLimit = onScanWholeDriveWithLimit,
        onSelectFolderWithLimit = onSelectFolderWithLimit
    )

    PlaybackDialogs(
        playbackState = uiState.playback,
        flaggedUris = uiState.flaggedUris,
        nowPlayingArt = nowPlayingArt,
        showExpandedNowPlayingDialog = showExpandedNowPlayingDialog,
        setShowExpandedNowPlayingDialog = setShowExpandedNowPlayingDialog,
        onSeekTo = onSeekTo,
        onPlayPause = onPlayPause,
        onPrev = onPrev,
        onNext = onNext,
        onToggleFlag = onToggleFlag,
        onToggleRepeat = onToggleRepeat,
        showQueueDialog = showQueueDialog,
        setShowQueueDialog = setShowQueueDialog,
        onQueueItemSelected = onQueueItemSelected
    )

    SettingsDialogs(
        showPlaylistSaveFolderPrompt = showPlaylistSaveFolderPrompt,
        onDismissPlaylistSaveFolderPrompt = onDismissPlaylistSaveFolderPrompt,
        onSetPlaylistSaveFolderNow = onSetPlaylistSaveFolderNow
    )
}

@Composable
private fun RecentSearchesSection(
    queries: List<String>,
    onSearchSelected: (String) -> Unit
) {
    Text(
        text = "Recent searches",
        style = MaterialTheme.typography.titleSmall
    )
    Spacer(modifier = Modifier.height(4.dp))
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items(queries) { query ->
            TextButton(onClick = { onSearchSelected(query) }) {
                Text(query, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun DeletePlaylistDialogContent(
    pendingDeletePlaylist: PlaylistInfo?,
    onDismissRequest: () -> Unit,
    onDeletePlaylist: (PlaylistInfo) -> Unit,
    reason: String? = null
) {
    val target = pendingDeletePlaylist
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Delete playlist") },
        text = {
            Text(
                buildString {
                    if (reason != null) {
                        append(reason)
                        append(" ")
                    }
                    append("Delete ${target?.displayName?.removeSuffix(".m3u") ?: "this playlist"}?")
                }
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (target != null) onDeletePlaylist(target)
                }
            ) {
                Text("Delete", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RemovePlaylistSongDialogContent(
    pendingRemoveSong: MediaFileInfo?,
    onDismissRequest: () -> Unit,
    onConfirmRemove: () -> Unit
) {
    val target = pendingRemoveSong
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Remove song from playlist") },
        text = {
            Text(
                "Remove \"${target?.cleanTitle ?: target?.displayName ?: "this song"}\" from the playlist?"
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (target != null) onConfirmRemove()
                }
            ) {
                Text("Remove", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun RenamePlaylistDialogContent(
    pendingRenamePlaylist: PlaylistInfo?,
    renamePlaylistNameText: String,
    onRenamePlaylistNameTextChange: (String) -> Unit,
    onDismissRequest: () -> Unit,
    onRenamePlaylist: (PlaylistInfo, String) -> Unit
) {
    val target = pendingRenamePlaylist
    val trimmedName = renamePlaylistNameText.trim()
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Rename playlist") },
        text = {
            Column {
                Text("Enter a new name")
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = renamePlaylistNameText,
                    onValueChange = onRenamePlaylistNameTextChange,
                    singleLine = true,
                    placeholder = { Text("e.g. Road Trip") }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (target != null) onRenamePlaylist(target, trimmedName)
                },
                enabled = target != null && trimmedName.isNotEmpty()
            ) {
                Text("Rename")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun QueueItem(
    item: QueueEntry,
    activeQueueId: Long,
    onQueueItemSelected: (Long) -> Unit
) {
    val isActive = item.queueId == activeQueueId
    TextButton(
        onClick = {
            onQueueItemSelected(item.queueId)
        },
        enabled = !isActive,
        colors = ButtonDefaults.textButtonColors(
            disabledContentColor = MaterialTheme.colorScheme.primary
        )
    ) {
        Text(
            text = if (isActive) "▶ ${item.title}" else item.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun QueueDialogContent(
    queueTitle: String?,
    queueItems: List<QueueEntry>,
    activeQueueId: Long,
    onDismissRequest: () -> Unit,
    onQueueItemSelected: (Long) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = {
            Text(queueTitle ?: "Queue")
        },
        text = {
            if (queueItems.isEmpty()) {
                Text("Queue is empty")
            } else {
                LazyColumn {
                    items(queueItems) { item ->
                        QueueItem(
                            item = item,
                            activeQueueId = activeQueueId,
                            onQueueItemSelected = onQueueItemSelected
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Close")
            }
        }
    )
}

@Composable
fun PlaylistSaveFolderPromptDialogContent(
    onDismissRequest: () -> Unit,
    onSetPlaylistSaveFolderNow: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Set Playlist Save Folder") },
        text = {
            Text("Choose a folder where new playlists (.m3u) will be saved.")
        },
        confirmButton = {
            TextButton(onClick = onSetPlaylistSaveFolderNow) {
                Text("Set now")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Later")
            }
        }
    )
}

@Composable
fun CreateFromSelectionDialogContent(
    createFromSelectionNameText: String,
    onCreateFromSelectionNameTextChange: (String) -> Unit,
    pendingAddFiles: List<MediaFileInfo>,
    onCreatePlaylistFromSongs: (String, List<MediaFileInfo>) -> PlaylistInfo?,
    onChoosePlaylistSaveFolder: () -> Unit,
    onPlaylistCreated: (PlaylistInfo) -> Unit,
    onDismissRequest: () -> Unit
) {
    val nameTrimmed = createFromSelectionNameText.trim()
    val files = pendingAddFiles
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("New playlist") },
        text = {
            Column {
                Text("Playlist name (optional)")
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = createFromSelectionNameText,
                    onValueChange = onCreateFromSelectionNameTextChange,
                    singleLine = true,
                    placeholder = { Text("Leave blank for auto name") }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val created = onCreatePlaylistFromSongs(nameTrimmed, files)
                    if (created != null) {
                        onPlaylistCreated(created)
                    }
                },
                enabled = files.isNotEmpty()
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onChoosePlaylistSaveFolder) {
                    Text("Choose save folder")
                }
                TextButton(onClick = onDismissRequest) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun AddToPlaylistDialogContent(
    pendingAddFiles: List<MediaFileInfo>,
    localCreatedPlaylists: List<PlaylistInfo>,
    discoveredPlaylists: List<PlaylistInfo>,
    onDismissRequest: () -> Unit,
    onCreateNewPlaylistClick: () -> Unit,
    onAddToExistingPlaylist: (PlaylistInfo, List<MediaFileInfo>) -> Unit
) {
    val files = pendingAddFiles
    val firstName = files.firstOrNull()?.cleanTitle ?: "songs"
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Text(
                    if (files.size <= 1) {
                        "Choose a playlist for $firstName"
                    } else {
                        "Choose a playlist for ${files.size} songs"
                    }
                )
                Spacer(modifier = Modifier.height(8.dp))
                TextButton(
                    onClick = {
                        if (files.isNotEmpty()) {
                            onCreateNewPlaylistClick()
                        }
                    },
                    enabled = files.isNotEmpty()
                ) {
                    Text("Create new playlist")
                }
                val visiblePlaylists = (localCreatedPlaylists + discoveredPlaylists)
                    .distinctBy { it.uriString }
                if (visiblePlaylists.isEmpty()) {
                    Text(
                        text = "No existing playlists",
                        style = MaterialTheme.typography.bodySmall
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                    ) {
                        items(visiblePlaylists) { playlist ->
                            TextButton(
                                onClick = {
                                    if (files.isNotEmpty()) onAddToExistingPlaylist(playlist, files)
                                },
                                enabled = files.isNotEmpty()
                            ) {
                                Text(playlist.displayName.removeSuffix(".m3u"))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Close")
            }
        }
    )
}

@Composable
fun ScanDialogContent(
    scanCountText: String,
    onScanCountTextChange: (String) -> Unit,
    scanWholeDriveMode: Boolean,
    onScanWholeDriveModeChange: (Boolean) -> Unit,
    scanDeepMode: Boolean,
    onScanDeepModeChange: (Boolean) -> Unit,
    onDismissRequest: () -> Unit,
    onScanWholeDriveWithLimit: (Int) -> Unit,
    onSelectFolderWithLimit: (Int, Boolean) -> Unit
) {
    val countValue = scanCountText.toIntOrNull()
    val isValid = countValue != null && countValue > 0
    val helperText = when {
        countValue == null -> "Enter a number greater than 0."
        countValue <= 0 -> "Enter a number greater than 0."
        else -> "OK"
    }

    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Scan Music") },
        text = {
            Column {
                Text("How many songs should be scanned?")
                Spacer(modifier = Modifier.height(8.dp))
                TextField(
                    value = scanCountText,
                    onValueChange = onScanCountTextChange,
                    singleLine = true,
                    placeholder = { Text("e.g. 50000") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Checkbox(
                        checked = scanWholeDriveMode,
                        onCheckedChange = onScanWholeDriveModeChange
                    )
                    Text("Whole drive (uses device media index)")
                }
                if (!scanWholeDriveMode) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = scanDeepMode,
                            onCheckedChange = onScanDeepModeChange
                        )
                        Text("Deep scan (slower, tries unknown file types — result is cached for fast startups)")
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = helperText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isValid) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.error
                    }
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (isValid) {
                        onDismissRequest()
                        if (scanWholeDriveMode) {
                            onScanWholeDriveWithLimit(countValue!!)
                        } else {
                            onSelectFolderWithLimit(countValue!!, scanDeepMode)
                        }
                    }
                },
                enabled = isValid
            ) {
                Text(if (scanWholeDriveMode) "Scan" else "Continue")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismissRequest) {
                Text("Cancel")
            }
        }
    )
}

fun getPlaylistCountValidation(maxCount: Int, playlistCountText: String): Pair<Boolean, String> {
    val countValue = playlistCountText.toIntOrNull()
    val isValid = countValue != null && countValue in 1..maxCount
    val helperText = when {
        maxCount == 0 -> "No songs to pick from. Scan a folder, or show hidden songs in Settings."
        countValue == null -> "Enter a number between 1 and $maxCount."
        countValue < 1 || countValue > maxCount -> "Enter a number between 1 and $maxCount."
        else -> "OK"
    }
    return Pair(isValid, helperText)
}

@Composable
fun CreateRandomPlaylistDialogContentText(
    playlistCountText: String,
    onPlaylistCountTextChange: (String) -> Unit,
    helperText: String,
    isValid: Boolean
) {
    Column {
        Text("How many songs should be added?")
        Spacer(modifier = Modifier.height(8.dp))
        TextField(
            value = playlistCountText,
            onValueChange = onPlaylistCountTextChange,
            singleLine = true,
            placeholder = { Text("e.g. 3") }
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = helperText,
            style = MaterialTheme.typography.labelSmall,
            color = if (isValid) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.error
            }
        )
    }
}

@Composable
fun CreateRandomPlaylistConfirmButton(
    isValid: Boolean,
    onConfirm: () -> Unit
) {
    TextButton(
        onClick = onConfirm,
        enabled = isValid
    ) {
        Text("Create")
    }
}

@Composable
fun CreateRandomPlaylistDismissButton(
    onDismissRequest: () -> Unit
) {
    TextButton(onClick = onDismissRequest) {
        Text("Cancel")
    }
}

@Composable
fun CreateRandomPlaylistDialog(
    maxCount: Int,
    playlistCountText: String,
    onPlaylistCountTextChange: (String) -> Unit,
    onDismissRequest: () -> Unit,
    onCreatePlaylist: (Int) -> Unit
) {
    val (isValid, helperText) = getPlaylistCountValidation(maxCount, playlistCountText)
    val countValue = playlistCountText.toIntOrNull()

    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text("Create Random Playlist") },
        text = {
            CreateRandomPlaylistDialogContentText(
                playlistCountText = playlistCountText,
                onPlaylistCountTextChange = onPlaylistCountTextChange,
                helperText = helperText,
                isValid = isValid
            )
        },
        confirmButton = {
            CreateRandomPlaylistConfirmButton(
                isValid = isValid,
                onConfirm = {
                    if (isValid && countValue != null) {
                        onDismissRequest()
                        onCreatePlaylist(countValue)
                    }
                }
            )
        },
        dismissButton = {
            CreateRandomPlaylistDismissButton(onDismissRequest = onDismissRequest)
        }
    )
}

@Composable
private fun CategoryTabContent(
    title: String,
    categoryIconRes: Int,
    categories: List<String>,
    categoryCounts: Map<String, Int>,
    isLoading: Boolean,
    selectedLabel: String?,
    onCategorySelected: (String) -> Unit,
    onClearCategorySelection: () -> Unit,
    headerContent: (@Composable () -> Unit)? = null,
    enableAlphaIndex: Boolean = false,
    songs: List<MediaFileInfo>,
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    favoriteUris: Set<String>,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    currentMediaId: String?
) {
    if (isLoading) {
        CircularProgressIndicator()
        return
    }

    if (categories.isEmpty()) {
        Text("No $title found")
        return
    }

    val letters = if (enableAlphaIndex) {
        categories.mapNotNull {
            it.trim().firstOrNull()?.uppercaseChar()?.takeIf { c -> c in 'A'..'Z' }?.toString()
        }.distinct().sorted()
    } else {
        emptyList()
    }
    val (selectedLetter, setSelectedLetter) = rememberSaveable(title) { mutableStateOf<String?>(null) }

    // The song list's own header names the open category, so skip its card when height is short.
    val showCategories = selectedLabel == null || !isShortWideWindow()
    Column {
        if (headerContent != null && showCategories) {
            headerContent()
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (showCategories) CategoryListSection(
            categories = categories,
            categoryCounts = categoryCounts,
            selectedLabel = selectedLabel,
            selectedLetter = selectedLetter,
            categoryIconRes = categoryIconRes,
            enableAlphaIndex = enableAlphaIndex,
            letters = letters,
            onSelectedLetterChanged = { setSelectedLetter(it) },
            onCategorySelected = onCategorySelected
        )

        if (showCategories) Spacer(modifier = Modifier.height(8.dp))

        CategorySongsSection(
            title = title,
            selectedLabel = selectedLabel,
            songs = songs,
            isPlaying = isPlaying,
            isPlayingPlaylist = isPlayingPlaylist,
            hasNext = hasNext,
            hasPrev = hasPrev,
            onClearCategorySelection = onClearCategorySelection,
            onPlay = onPlay,
            onShuffle = onShuffle,
            onStop = onStop,
            onNext = onNext,
            onPrev = onPrev,
            onFileClick = onFileClick,
            onAddToPlaylist = onAddToPlaylist,
            onShowSongPlaylists = onShowSongPlaylists,
            favoriteUris = favoriteUris,
            onToggleFavorite = onToggleFavorite,
            currentMediaId = currentMediaId
        )
    }
}

@Composable
private fun CategoryListSection(
    categories: List<String>,
    categoryCounts: Map<String, Int>,
    selectedLabel: String?,
    selectedLetter: String?,
    categoryIconRes: Int,
    enableAlphaIndex: Boolean,
    letters: List<String>,
    onSelectedLetterChanged: (String?) -> Unit,
    onCategorySelected: (String) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyColumn {
            val filteredCategories = if (selectedLetter == null) {
                categories
            } else {
                categories.filter {
                    it.trim().firstOrNull()?.uppercaseChar()?.toString() == selectedLetter
                }
            }
            val visibleCategories = if (selectedLabel == null) {
                filteredCategories
            } else {
                filteredCategories.filter { it == selectedLabel }
            }
            if (selectedLabel == null && enableAlphaIndex && letters.isNotEmpty()) {
                item {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        item {
                            TextButton(
                                onClick = { onSelectedLetterChanged(null) },
                                modifier = Modifier.wrapContentWidth()
                            ) {
                                Text("All")
                            }
                        }
                        items(letters) { letter ->
                            TextButton(
                                onClick = { onSelectedLetterChanged(letter) },
                                modifier = Modifier.wrapContentWidth()
                            ) {
                                Text(letter)
                            }
                        }
                    }
                }
            }
            items(visibleCategories) { category ->
                val displayTitle = categoryCounts[category]?.let { count ->
                    "$category ($count)"
                } ?: category
                CategoryCard(
                    title = displayTitle,
                    iconRes = categoryIconRes,
                    isSelected = category == selectedLabel,
                    isCompact = selectedLabel != null,
                    onClick = { onCategorySelected(category) }
                )
            }
        }
    }
}

@Composable
private fun CategorySongsSection(
    title: String,
    selectedLabel: String?,
    songs: List<MediaFileInfo>,
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    onClearCategorySelection: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    favoriteUris: Set<String>,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    currentMediaId: String?
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            if (selectedLabel != null) {
                val isShortScreen = isShortWideWindow()
                val header: @Composable () -> Unit = {
                    ListHeader(isShortScreen) {
                        TextButton(onClick = onClearCategorySelection) {
                            Text("Back to all $title")
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Songs in $selectedLabel",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        PlaybackButtonsRow(
                            isPlaying = isPlaying,
                            isPlayingPlaylist = isPlayingPlaylist,
                            hasNext = hasNext,
                            hasPrev = hasPrev,
                            showNavForNonPlaylist = true,
                            onPlay = onPlay,
                            onShuffle = onShuffle,
                            onStop = onStop,
                            onNext = onNext,
                            onPrev = onPrev
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
                if (!isShortScreen || songs.isEmpty()) header()
                if (songs.isEmpty()) {
                    Text("No songs in $selectedLabel")
                } else {
                    // A new album opened over this one, as from search, starts at the top (#570).
                    val listState = key(selectedLabel) { rememberLazyListState() }
                    LazyColumn(state = listState) {
                        if (isShortScreen) item { header() }
                        items(songs) { file ->
                            FileCard(
                                file = file,
                                isCurrentTrack = file.uriString == currentMediaId,
                                onClick = { onFileClick(file) },
                                onAddToPlaylist = { onAddToPlaylist(file) },
                                onShowSongPlaylists = { onShowSongPlaylists(file) },
                                isFavorite = file.uriString in favoriteUris,
                                onToggleFavorite = { onToggleFavorite(file) }
                            )
                        }
                    }
                }
            } else {
                Text("Select a $title to view songs")
            }
        }
    }
}

private inline fun buildCounts(
    files: List<MediaFileInfo>,
    crossinline selector: (MediaFileInfo) -> String
): Map<String, Int> = files.groupingBy(selector).eachCount()

internal fun filterSongsByDecade(files: List<MediaFileInfo>, decade: String?): List<MediaFileInfo> =
    if (decade != null) {
        files.filter { inDecadeLists(it) && decadeLabelForYear(it.year) == decade }
    } else {
        files
    }

// Search still finds podcasts and recordings, but the album index leaves them out, so their
// albums aren't offered as hits: they would open to nothing.
internal fun buildAlbumSearchHits(
    results: List<MediaFileInfo>,
    musicFiles: List<MediaFileInfo>
): List<AlbumSearchHit> {
    val allByAlbum = musicFiles.groupBy { albumLabel(it) }
    return results
        .filter { it.isMusic }
        .groupBy { albumLabel(it) }
        .map { (album, matches) ->
            AlbumSearchHit(
                album = album,
                matchedCount = matches.size,
                songs = allByAlbum[album].orEmpty()
            )
        }
        .sortedBy { it.album.lowercase() }
}

internal fun musicFilesOf(files: List<MediaFileInfo>): List<MediaFileInfo> =
    files.filter { it.isMusic }

/**
 * The songs in the main lists: [musicFilesOf], less the Christmas and worship songs [hiding]
 * leaves out (#546, #548).
 */
internal fun libraryMusicFilesOf(files: List<MediaFileInfo>, hiding: LibraryHiding): List<MediaFileInfo> =
    files.filter { it.isMusic && !hiding.hides(it) }

/** Every file in the Genres tab: podcasts and recordings too, but not hidden songs. */
internal fun libraryFilesOf(files: List<MediaFileInfo>, hiding: LibraryHiding): List<MediaFileInfo> =
    if (hiding.hidesAnything) files.filterNot(hiding::hides) else files

internal fun buildAlbumCounts(files: List<MediaFileInfo>): Map<String, Int> =
    buildCounts(files) { it.album?.ifBlank { null } ?: "Unknown Album" }

internal fun buildArtistCounts(files: List<MediaFileInfo>): Map<String, Int> =
    buildCounts(files) { it.artist?.ifBlank { null } ?: "Unknown Artist" }

internal fun buildGenreCounts(files: List<MediaFileInfo>): Map<String, Int> =
    buildCounts(files, ::libraryGenreOf)

private fun buildSmartPlaylistCounts(
    files: List<MediaFileInfo>,
    christmasCount: Int,
    worshipCount: Int,
    favoriteUris: Set<String>,
    flaggedUris: Set<String>,
    playCounts: Map<String, Int>
): Map<String, Int> = mapOf(
    MainViewModel.SMART_FAVORITES to files.count { it.uriString in favoriteUris },
    MainViewModel.SMART_FLAGGED to files.count { it.uriString in flaggedUris },
    MainViewModel.SMART_RECENTLY_ADDED to files.size,
    MainViewModel.SMART_MOST_PLAYED to files.count { (playCounts[it.uriString] ?: 0) > 0 },
    MainViewModel.SMART_NOT_HEARD_RECENTLY to files.size,
    MainViewModel.SMART_CHRISTMAS to christmasCount,
    MainViewModel.SMART_WORSHIP to worshipCount
)

// Names the Songs tab's queue after its filters, so a decade list isn't called "All Songs".
internal fun songsQueueTitle(selectedDecade: String?, favoritesOnly: Boolean): String = when {
    favoritesOnly && selectedDecade != null -> "Favorites ($selectedDecade)"
    favoritesOnly -> "Favorites"
    selectedDecade != null -> selectedDecade
    else -> "All Songs"
}

internal fun decadeLabelForYear(year: Int?): String {
    if (year == null || year <= 0) return "Unknown Decade"
    val decade = (year / 10) * 10
    return "${decade}s"
}

private fun albumLabel(file: MediaFileInfo): String =
    file.album?.ifBlank { null } ?: "Unknown Album"

private fun toggleAlbumFavorite(
    songs: List<MediaFileInfo>,
    favoriteUris: Set<String>,
    allFavorited: Boolean,
    onToggleFavorite: (MediaFileInfo) -> Unit
) {
    val targetFavorite = !allFavorited
    songs.forEach { song ->
        val currentlyFavorite = song.uriString in favoriteUris
        if (currentlyFavorite != targetFavorite) {
            onToggleFavorite(song)
        }
    }
}

@Composable
private fun AlbumSearchResultsSection(
    query: String,
    albumHits: List<AlbumSearchHit>,
    favoriteUris: Set<String>,
    onOpenAlbum: (String) -> Unit,
    onAddAlbumToPlaylist: (List<MediaFileInfo>) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit
) {
    if (albumHits.isEmpty()) {
        Text("No albums for \"$query\"")
        return
    }
    Text(
        text = "Album Results (${albumHits.size})",
        style = MaterialTheme.typography.titleMedium
    )
    Spacer(modifier = Modifier.height(8.dp))
    val listState = key(query) { rememberLazyListState() }
    LazyColumn(state = listState) {
        items(albumHits) { hit ->
            AlbumSearchHitCard(
                hit = hit,
                favoriteUris = favoriteUris,
                onOpenAlbum = onOpenAlbum,
                onAddAlbumToPlaylist = onAddAlbumToPlaylist,
                onToggleFavorite = onToggleFavorite
            )
        }
    }
}

@Composable
private fun AlbumSearchHitCard(
    hit: AlbumSearchHit,
    favoriteUris: Set<String>,
    onOpenAlbum: (String) -> Unit,
    onAddAlbumToPlaylist: (List<MediaFileInfo>) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit
) {
    val allFavorited = hit.songs.isNotEmpty() &&
        hit.songs.all { it.uriString in favoriteUris }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Text(
                text = hit.album,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${hit.matchedCount} matched • ${hit.songs.size} track(s)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onOpenAlbum(hit.album) }) {
                    Text("Open")
                }
                TextButton(
                    onClick = {
                        toggleAlbumFavorite(hit.songs, favoriteUris, allFavorited, onToggleFavorite)
                    },
                    enabled = hit.songs.isNotEmpty()
                ) {
                    Text(if (allFavorited) "Unfavorite album" else "Favorite album")
                }
                TextButton(
                    onClick = { onAddAlbumToPlaylist(hit.songs) },
                    enabled = hit.songs.isNotEmpty()
                ) {
                    Text("Add album")
                }
            }
        }
    }
}

@Composable
private fun SearchResultsActionRow(
    searchFavoritesOnly: Boolean,
    onToggleSearchFavoritesOnly: () -> Unit,
    visibleSearchResults: List<MediaFileInfo>,
    onAddAll: (List<MediaFileInfo>) -> Unit,
    isSearchSelectionMode: Boolean,
    onToggleSearchSelectionMode: () -> Unit,
    selectedSearchUris: Set<String>,
    onSelectAll: (Set<String>) -> Unit,
    onClearSelection: () -> Unit,
    onAddSelected: (List<MediaFileInfo>) -> Unit
) {
    val searchUrisSet = selectedSearchUris.toSet()
    val selectedSearchResults = visibleSearchResults.filter {
        it.uriString in searchUrisSet
    }

    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            TextButton(onClick = onToggleSearchFavoritesOnly) {
                Text(if (searchFavoritesOnly) "All results" else "Favorites only")
            }
        }
        item {
            TextButton(
                onClick = { onAddAll(visibleSearchResults) }
            ) {
                Text("Add all")
            }
        }
        item {
            TextButton(
                onClick = onToggleSearchSelectionMode
            ) {
                Text(if (isSearchSelectionMode) "Cancel selection" else "Select")
            }
        }
        if (isSearchSelectionMode) {
            item {
                TextButton(
                    onClick = {
                        onSelectAll(visibleSearchResults.map { it.uriString }.toSet())
                    },
                    enabled = selectedSearchResults.size < visibleSearchResults.size
                ) {
                    Text("Select all")
                }
            }
            item {
                TextButton(
                    onClick = onClearSelection,
                    enabled = selectedSearchResults.isNotEmpty()
                ) {
                    Text("Clear selection")
                }
            }
            item {
                TextButton(
                    onClick = { onAddSelected(selectedSearchResults) },
                    enabled = selectedSearchResults.isNotEmpty()
                ) {
                    Text("Add selected (${selectedSearchResults.size})")
                }
            }
        }
    }
}

@Composable
private fun SongsListSection(
    title: String,
    // What the list is showing, such as its search or filters. When it changes, the list goes back to the top.
    contentKey: String,
    songs: List<MediaFileInfo>,
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    favoriteUris: Set<String>,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    enableSelection: Boolean = false,
    selectedUris: Set<String> = emptySet(),
    onSelectionToggle: (MediaFileInfo) -> Unit = {},
    currentMediaId: String?,
    filters: @Composable () -> Unit = {}
) {
    val isShortScreen = isShortWideWindow()
    if (songs.isEmpty()) {
        filters()
        Text("No songs found")
        return
    }
    val header: @Composable () -> Unit = {
        ListHeader(isShortScreen) {
            filters()
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Spacer(modifier = Modifier.height(8.dp))
            PlaybackButtonsRow(
                isPlaying = isPlaying,
                isPlayingPlaylist = isPlayingPlaylist,
                hasNext = hasNext,
                hasPrev = hasPrev,
                showNavForNonPlaylist = true,
                onPlay = onPlay,
                onShuffle = onShuffle,
                onStop = onStop,
                onNext = onNext,
                onPrev = onPrev
            )
            Spacer(modifier = Modifier.height(8.dp))
        }
    }
    if (!isShortScreen) header()
    val listState = key(contentKey) { rememberLazyListState() }
    LazyColumn(state = listState) {
        // Scrolls away with the songs when there is little height.
        if (isShortScreen) item { header() }
        items(songs) { file ->
            FileCard(
                file = file,
                isCurrentTrack = file.uriString == currentMediaId,
                onClick = { onFileClick(file) },
                onAddToPlaylist = { onAddToPlaylist(file) },
                onShowSongPlaylists = { onShowSongPlaylists(file) },
                isFavorite = file.uriString in favoriteUris,
                onToggleFavorite = { onToggleFavorite(file) },
                isSelectionEnabled = enableSelection,
                isSelected = file.uriString in selectedUris,
                onSelectionToggle = { onSelectionToggle(file) }
            )
        }
    }
}

@Composable
private fun PlaylistsSection(
    playlists: List<PlaylistInfo>,
    songCounts: Map<String, Int>,
    onEnsurePlaylistSongCount: (PlaylistInfo) -> Unit,
    selectedPlaylist: PlaylistInfo?,
    playlistSongs: List<MediaFileInfo>,
    isLoading: Boolean,
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    queueTitle: String?,
    hasNext: Boolean,
    hasPrev: Boolean,
    onPlaylistSelected: (PlaylistInfo) -> Unit,
    onClearPlaylistSelection: () -> Unit,
    onRequestDeletePlaylist: (PlaylistInfo) -> Unit,
    onRequestRenamePlaylist: (PlaylistInfo) -> Unit,
    onRequestRemoveSong: (MediaFileInfo) -> Unit,
    onSavePlaylistEdits: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onPlayPlaylist: (PlaylistInfo) -> Unit,
    onShufflePlaylistSongs: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    favoriteUris: Set<String>,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    currentMediaId: String?
) {
    if (playlists.isEmpty()) {
        Text("No playlists found")
        return
    }

    if (selectedPlaylist == null) {
        PlaylistList(
            playlists = playlists,
            songCounts = songCounts,
            onEnsurePlaylistSongCount = onEnsurePlaylistSongCount,
            onRequestRenamePlaylist = onRequestRenamePlaylist,
            onRequestDeletePlaylist = onRequestDeletePlaylist,
            onPlaylistSelected = onPlaylistSelected
        )
    } else {
        PlaylistDetails(
            selectedPlaylist = selectedPlaylist,
            playlistSongs = playlistSongs,
            isLoading = isLoading,
            isPlaying = isPlaying,
            isPlayingPlaylist = isPlayingPlaylist,
            queueTitle = queueTitle,
            hasNext = hasNext,
            hasPrev = hasPrev,
            onClearPlaylistSelection = onClearPlaylistSelection,
            onSavePlaylistEdits = onSavePlaylistEdits,
            onRequestRemoveSong = onRequestRemoveSong,
            onPlayPlaylist = onPlayPlaylist,
            onShufflePlaylistSongs = onShufflePlaylistSongs,
            onStop = onStop,
            onNext = onNext,
            onPrev = onPrev,
            onFileClick = onFileClick,
            onAddToPlaylist = onAddToPlaylist,
            onShowSongPlaylists = onShowSongPlaylists,
            favoriteUris = favoriteUris,
            onToggleFavorite = onToggleFavorite,
            currentMediaId = currentMediaId
        )
    }
}

@Composable
private fun PlaylistList(
    playlists: List<PlaylistInfo>,
    songCounts: Map<String, Int>,
    onEnsurePlaylistSongCount: (PlaylistInfo) -> Unit,
    onRequestRenamePlaylist: (PlaylistInfo) -> Unit,
    onRequestDeletePlaylist: (PlaylistInfo) -> Unit,
    onPlaylistSelected: (PlaylistInfo) -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        LazyColumn {
            items(playlists) { playlist ->
                val isSmart = playlist.uriString.startsWith(MainViewModel.SMART_PREFIX)
                val songCount = songCounts[playlist.uriString]
                if (!isSmart && songCount == null) {
                    LaunchedEffect(playlist.uriString) {
                        onEnsurePlaylistSongCount(playlist)
                    }
                }
                PlaylistCard(
                    playlist = playlist,
                    songCount = songCount,
                    isCompact = false,
                    isSmart = isSmart,
                    onRename = { if (!isSmart) onRequestRenamePlaylist(playlist) },
                    onDelete = { if (!isSmart) onRequestDeletePlaylist(playlist) },
                    onClick = { onPlaylistSelected(playlist) }
                )
            }
        }
    }
}


@Composable
private fun PlaylistSongsContent(
    isEditing: Boolean,
    editableSongs: List<MediaFileInfo>,
    playlistSongs: List<MediaFileInfo>,
    editSearchQuery: String,
    setEditSearchQuery: (String) -> Unit,
    dedupeOnSave: Boolean,
    setDedupeOnSave: (Boolean) -> Unit,
    currentMediaId: String?,
    favoriteUris: Set<String>,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    onRequestRemoveSong: ((MediaFileInfo) -> Unit)?,
    onShowSongPlaylists: ((MediaFileInfo) -> Unit)?,
    setEditableSongs: (List<MediaFileInfo>) -> Unit,
    draggingIndex: Int?,
    setDraggingIndex: (Int?) -> Unit,
    draggingOffsetY: Float,
    setDraggingOffsetY: (Float) -> Unit,
    dragSwapThresholdPx: Float
) {
    val displayedSongs = if (isEditing) editableSongs else playlistSongs
    if (isEditing) {
        PlaylistEditFilterRow(
            editSearchQuery = editSearchQuery,
            setEditSearchQuery = setEditSearchQuery,
            dedupeOnSave = dedupeOnSave,
            setDedupeOnSave = setDedupeOnSave
        )
        Spacer(modifier = Modifier.height(8.dp))
    }

    if (displayedSongs.isEmpty()) {
        Text("No songs in playlist")
    } else {
        if (!isEditing) {
            PlaylistViewList(
                displayedSongs = displayedSongs,
                currentMediaId = currentMediaId,
                favoriteUris = favoriteUris,
                onFileClick = onFileClick,
                onAddToPlaylist = onAddToPlaylist,
                onToggleFavorite = onToggleFavorite,
                onRequestRemoveSong = onRequestRemoveSong,
                onShowSongPlaylists = onShowSongPlaylists
            )
        } else {
            val filteredRows = if (editSearchQuery.isNotBlank()) {
                val needle = editSearchQuery.trim().lowercase()
                editableSongs.withIndex().filter { indexed ->
                    val file = indexed.value
                    val haystack = listOfNotNull(
                        file.cleanTitle,
                        file.artist,
                        file.album
                    ).joinToString(" ").lowercase()
                    haystack.contains(needle)
                }
            } else {
                editableSongs.withIndex().toList()
            }
            PlaylistEditList(
                filteredRows = filteredRows,
                editSearchQuery = editSearchQuery,
                editableSongs = editableSongs,
                setEditableSongs = setEditableSongs,
                draggingIndex = draggingIndex,
                setDraggingIndex = setDraggingIndex,
                draggingOffsetY = draggingOffsetY,
                setDraggingOffsetY = setDraggingOffsetY,
                dragSwapThresholdPx = dragSwapThresholdPx
            )
        }
    }
}

@Composable
private fun PlaylistDetails(
    selectedPlaylist: PlaylistInfo,
    playlistSongs: List<MediaFileInfo>,
    isLoading: Boolean,
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    queueTitle: String?,
    hasNext: Boolean,
    hasPrev: Boolean,
    onClearPlaylistSelection: () -> Unit,
    onSavePlaylistEdits: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onRequestRemoveSong: (MediaFileInfo) -> Unit,
    onPlayPlaylist: (PlaylistInfo) -> Unit,
    onShufflePlaylistSongs: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    favoriteUris: Set<String>,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    currentMediaId: String?
) {
    val (isEditing, setIsEditing) = remember(selectedPlaylist.uriString) { mutableStateOf(false) }
    val (editableSongs, setEditableSongs) = remember(selectedPlaylist.uriString) { mutableStateOf<List<MediaFileInfo>>(emptyList()) }
    val (draggingIndex, setDraggingIndex) = remember(selectedPlaylist.uriString) { mutableStateOf<Int?>(null) }
    var draggingOffsetY by remember(selectedPlaylist.uriString) { mutableFloatStateOf(0f) }
    val (dedupeOnSave, setDedupeOnSave) = remember(selectedPlaylist.uriString) { mutableStateOf(false) }
    val (editSearchQuery, setEditSearchQuery) = remember(selectedPlaylist.uriString) { mutableStateOf("") }
    val (showDiscardChangesDialog, setShowDiscardChangesDialog) = remember(selectedPlaylist.uriString) { mutableStateOf(false) }
    val (pendingClearSelection, setPendingClearSelection) = remember(selectedPlaylist.uriString) { mutableStateOf(false) }
    val dragSwapThresholdPx = with(androidx.compose.ui.platform.LocalDensity.current) { 56.dp.toPx() }

    LaunchedEffect(selectedPlaylist.uriString, playlistSongs, isEditing) {
        if (!isEditing) {
            setEditableSongs(playlistSongs)
            setDedupeOnSave(false)
            setEditSearchQuery("")
        }
    }
    val hasUnsavedChanges = isEditing && (editableSongs != playlistSongs || dedupeOnSave)

    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            val selectedPlaylistTitle = selectedPlaylist.displayName.removeSuffix(".m3u")
            val isSelectedPlaylistActive = isPlayingPlaylist &&
                queueTitle?.trim()?.equals(selectedPlaylistTitle, ignoreCase = true) == true

            ListHeader(isShortWideWindow()) {
                PlaylistHeader(
                    selectedPlaylist = selectedPlaylist,
                    playlistSongs = playlistSongs,
                    isEditing = isEditing,
                    editableSongs = editableSongs,
                    dedupeOnSave = dedupeOnSave,
                    hasUnsavedChanges = hasUnsavedChanges,
                    onClearPlaylistSelection = onClearPlaylistSelection,
                    setPendingClearSelection = setPendingClearSelection,
                    setShowDiscardChangesDialog = setShowDiscardChangesDialog,
                    setIsEditing = setIsEditing,
                    setEditableSongs = setEditableSongs,
                    setDraggingIndex = setDraggingIndex,
                    setDraggingOffsetY = { draggingOffsetY = it },
                    setDedupeOnSave = setDedupeOnSave,
                    setEditSearchQuery = setEditSearchQuery,
                    onSavePlaylistEdits = onSavePlaylistEdits
                )

                Spacer(modifier = Modifier.height(8.dp))

                if (!isLoading) {
                    PlaybackButtonsRow(
                        isPlaying = isPlaying && isSelectedPlaylistActive,
                        isPlayingPlaylist = isSelectedPlaylistActive,
                        hasNext = hasNext,
                        hasPrev = hasPrev,
                        showShuffleWhenPlaying = true,
                        onPlay = { onPlayPlaylist(selectedPlaylist) },
                        onShuffle = { onShufflePlaylistSongs(selectedPlaylist, playlistSongs) },
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev
                    )
                }
            }

            if (isLoading) {
                CircularProgressIndicator()
                return@Column
            }

            Spacer(modifier = Modifier.height(8.dp))

            PlaylistSongsContent(
                isEditing = isEditing,
                editableSongs = editableSongs,
                playlistSongs = playlistSongs,
                editSearchQuery = editSearchQuery,
                setEditSearchQuery = setEditSearchQuery,
                dedupeOnSave = dedupeOnSave,
                setDedupeOnSave = setDedupeOnSave,
                currentMediaId = currentMediaId,
                favoriteUris = favoriteUris,
                onFileClick = onFileClick,
                onAddToPlaylist = onAddToPlaylist,
                onToggleFavorite = onToggleFavorite,
                onRequestRemoveSong = if (selectedPlaylist.uriString.startsWith(MainViewModel.SMART_PREFIX)) {
                    null
                } else {
                    onRequestRemoveSong
                },
                onShowSongPlaylists = if (selectedPlaylist.uriString.startsWith(MainViewModel.SMART_PREFIX)) {
                    null
                } else {
                    { file -> onShowSongPlaylists(file) }
                },
                setEditableSongs = setEditableSongs,
                draggingIndex = draggingIndex,
                setDraggingIndex = setDraggingIndex,
                draggingOffsetY = draggingOffsetY,
                setDraggingOffsetY = { draggingOffsetY = it },
                dragSwapThresholdPx = dragSwapThresholdPx
            )
        }
    }

    if (showDiscardChangesDialog) {
        DiscardChangesDialog(
            setShowDiscardChangesDialog = setShowDiscardChangesDialog,
            setIsEditing = setIsEditing,
            setEditableSongs = setEditableSongs,
            playlistSongs = playlistSongs,
            setDedupeOnSave = setDedupeOnSave,
            setEditSearchQuery = setEditSearchQuery,
            pendingClearSelection = pendingClearSelection,
            setPendingClearSelection = setPendingClearSelection,
            onClearPlaylistSelection = onClearPlaylistSelection
        )
    }
}

@Composable
private fun PlaylistHeader(
    selectedPlaylist: PlaylistInfo,
    playlistSongs: List<MediaFileInfo>,
    isEditing: Boolean,
    editableSongs: List<MediaFileInfo>,
    dedupeOnSave: Boolean,
    hasUnsavedChanges: Boolean,
    onClearPlaylistSelection: () -> Unit,
    setPendingClearSelection: (Boolean) -> Unit,
    setShowDiscardChangesDialog: (Boolean) -> Unit,
    setIsEditing: (Boolean) -> Unit,
    setEditableSongs: (List<MediaFileInfo>) -> Unit,
    setDraggingIndex: (Int?) -> Unit,
    setDraggingOffsetY: (Float) -> Unit,
    setDedupeOnSave: (Boolean) -> Unit,
    setEditSearchQuery: (String) -> Unit,
    onSavePlaylistEdits: (PlaylistInfo, List<MediaFileInfo>) -> Unit
) {
    TextButton(
        onClick = {
            if (hasUnsavedChanges) {
                setPendingClearSelection(true)
                setShowDiscardChangesDialog(true)
            } else {
                onClearPlaylistSelection()
            }
        }
    ) {
        Text("Back to all playlists")
    }
    Spacer(modifier = Modifier.height(4.dp))

    Text(
        text = selectedPlaylist.displayName.removeSuffix(".m3u"),
        style = MaterialTheme.typography.titleMedium
    )
    Spacer(modifier = Modifier.height(4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!isEditing) {
            TextButton(
                onClick = {
                    setEditableSongs(playlistSongs)
                    setIsEditing(true)
                },
                enabled = playlistSongs.isNotEmpty() &&
                    !selectedPlaylist.uriString.startsWith(MainViewModel.SMART_PREFIX)
            ) {
                Text("Edit")
            }
        } else {
            TextButton(
                onClick = {
                    val songsToSave = if (dedupeOnSave) {
                        editableSongs.distinctBy { it.uriString }
                    } else {
                        editableSongs
                    }
                    onSavePlaylistEdits(selectedPlaylist, songsToSave)
                    setEditableSongs(songsToSave)
                    setIsEditing(false)
                    setDraggingIndex(null)
                    setDraggingOffsetY(0f)
                    setDedupeOnSave(false)
                    setEditSearchQuery("")
                },
                enabled = editableSongs.isNotEmpty()
            ) {
                Text("Save")
            }
            TextButton(
                onClick = {
                    setEditableSongs(playlistSongs)
                    setIsEditing(false)
                    setDraggingIndex(null)
                    setDraggingOffsetY(0f)
                    setDedupeOnSave(false)
                    setEditSearchQuery("")
                }
            ) {
                Text("Cancel")
            }
        }
    }
}

@Composable
private fun PlaylistEditFilterRow(
    editSearchQuery: String,
    setEditSearchQuery: (String) -> Unit,
    dedupeOnSave: Boolean,
    setDedupeOnSave: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TextField(
            value = editSearchQuery,
            onValueChange = { setEditSearchQuery(it) },
            singleLine = true,
            placeholder = { Text("Filter songs while editing") },
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = { setDedupeOnSave(!dedupeOnSave) }) {
            Text(if (dedupeOnSave) "Dedup: On" else "Dedup: Off")
        }
    }
}

@Composable
private fun DiscardChangesDialog(
    setShowDiscardChangesDialog: (Boolean) -> Unit,
    setIsEditing: (Boolean) -> Unit,
    setEditableSongs: (List<MediaFileInfo>) -> Unit,
    playlistSongs: List<MediaFileInfo>,
    setDedupeOnSave: (Boolean) -> Unit,
    setEditSearchQuery: (String) -> Unit,
    pendingClearSelection: Boolean,
    setPendingClearSelection: (Boolean) -> Unit,
    onClearPlaylistSelection: () -> Unit
) {
    AlertDialog(
        onDismissRequest = { setShowDiscardChangesDialog(false) },
        title = { Text("Discard changes?") },
        text = { Text("You have unsaved playlist edits.") },
        confirmButton = {
            TextButton(
                onClick = {
                    setShowDiscardChangesDialog(false)
                    setIsEditing(false)
                    setEditableSongs(playlistSongs)
                    setDedupeOnSave(false)
                    setEditSearchQuery("")
                    val clearSelection = pendingClearSelection
                    setPendingClearSelection(false)
                    if (clearSelection) onClearPlaylistSelection()
                }
            ) {
                Text("Discard", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(
                onClick = {
                    setShowDiscardChangesDialog(false)
                    setPendingClearSelection(false)
                }
            ) {
                Text("Keep editing")
            }
        }
    )
}

@Composable
private fun PlaylistViewList(
    displayedSongs: List<MediaFileInfo>,
    currentMediaId: String?,
    favoriteUris: Set<String>,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    onRequestRemoveSong: ((MediaFileInfo) -> Unit)?,
    onShowSongPlaylists: ((MediaFileInfo) -> Unit)? = null
) {
    LazyColumn {
        items(displayedSongs) { file ->
            FileCard(
                file = file,
                isCurrentTrack = file.uriString == currentMediaId,
                onClick = { onFileClick(file) },
                onAddToPlaylist = { onAddToPlaylist(file) },
                onShowSongPlaylists = onShowSongPlaylists?.let { callback -> { callback(file) } },
                isFavorite = file.uriString in favoriteUris,
                onToggleFavorite = { onToggleFavorite(file) },
                onRemoveFromPlaylist = onRequestRemoveSong?.let { callback -> { callback(file) } }
            )
        }
    }
}

@Composable
private fun PlaylistEditList(
    filteredRows: List<IndexedValue<MediaFileInfo>>,
    editSearchQuery: String,
    editableSongs: List<MediaFileInfo>,
    setEditableSongs: (List<MediaFileInfo>) -> Unit,
    draggingIndex: Int?,
    setDraggingIndex: (Int?) -> Unit,
    draggingOffsetY: Float,
    setDraggingOffsetY: (Float) -> Unit,
    dragSwapThresholdPx: Float
) {
    LazyColumn {
        items(filteredRows, key = { "${it.index}|${it.value.uriString}" }) { row ->
            val sourceIndex = row.index
            val file = row.value
            val canDrag = editSearchQuery.isBlank()
            val dragModifier = if (canDrag) {
                Modifier.pointerInput(sourceIndex, editableSongs) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = {
                            setDraggingIndex(sourceIndex)
                            setDraggingOffsetY(0f)
                        },
                        onDragEnd = {
                            setDraggingIndex(null)
                            setDraggingOffsetY(0f)
                        },
                        onDragCancel = {
                            setDraggingIndex(null)
                            setDraggingOffsetY(0f)
                        },
                        onDrag = { change, dragAmount ->
                            if (draggingIndex != sourceIndex) return@detectDragGesturesAfterLongPress
                            change.consume()
                            val newOffsetY = draggingOffsetY + dragAmount.y
                            setDraggingOffsetY(newOffsetY)
                            if (newOffsetY > dragSwapThresholdPx && sourceIndex < editableSongs.lastIndex) {
                                val list = editableSongs.toMutableList()
                                val tmp = list[sourceIndex + 1]
                                list[sourceIndex + 1] = list[sourceIndex]
                                list[sourceIndex] = tmp
                                setEditableSongs(list)
                                setDraggingIndex(sourceIndex + 1)
                                setDraggingOffsetY(newOffsetY - dragSwapThresholdPx)
                            } else if (newOffsetY < -dragSwapThresholdPx && sourceIndex > 0) {
                                val list = editableSongs.toMutableList()
                                val tmp = list[sourceIndex - 1]
                                list[sourceIndex - 1] = list[sourceIndex]
                                list[sourceIndex] = tmp
                                setEditableSongs(list)
                                setDraggingIndex(sourceIndex - 1)
                                setDraggingOffsetY(newOffsetY + dragSwapThresholdPx)
                            }
                        }
                    )
                }
            } else {
                Modifier
            }
            EditableSongCard(
                file = file,
                canDrag = canDrag,
                isDragging = draggingIndex == sourceIndex,
                draggingOffsetY = draggingOffsetY,
                dragModifier = dragModifier,
                onRemove = {
                    if (sourceIndex in editableSongs.indices) {
                        val list = editableSongs.toMutableList()
                        list.removeAt(sourceIndex)
                        setEditableSongs(list)
                    }
                }
            )
        }
    }
}

@Composable
private fun PlaybackButtonsRow(
    isPlaying: Boolean,
    isPlayingPlaylist: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    showNavForNonPlaylist: Boolean = false,
    showShuffleWhenPlaying: Boolean = false,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (isPlaying) {
            if (isPlayingPlaylist || showNavForNonPlaylist) {
                TextButton(onClick = onPrev, enabled = hasPrev) { Text("Previous") }
                TextButton(onClick = onNext, enabled = hasNext) { Text("Next") }
            }
            if (showShuffleWhenPlaying) {
                TextButton(onClick = onShuffle) { Text("Shuffle") }
            }
            TextButton(onClick = onStop) { Text("Stop") }
        } else {
            Button(
                onClick = onPlay,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) { IconLabel(R.drawable.ic_play, "Play") }
            Button(
                onClick = onShuffle,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurface
                )
            ) { IconLabel(R.drawable.ic_shuffle, "Shuffle") }
        }
    }
}

/** A button label with a leading icon; the text already names the action. */
@Composable
private fun IconLabel(iconRes: Int, label: String) {
    Icon(painterResource(iconRes), contentDescription = null, modifier = Modifier.size(20.dp))
    Spacer(modifier = Modifier.width(8.dp))
    Text(label)
}

/** A filter or sort choice. A disabled pill is the choice in use, so it is highlighted, not faded. */
@Composable
private fun FilterPill(label: String, onClick: () -> Unit, enabled: Boolean = true) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    ) { Text(label) }
}

/** The leading picture of a list row: the same tiles Android Auto shows for this app. */
@Composable
private fun RowTile(iconRes: Int) {
    Image(
        painter = painterResource(iconRes),
        contentDescription = null,
        modifier = Modifier
            .size(48.dp)
            .clip(MaterialTheme.shapes.small)
    )
}

@Composable
private fun CategoryCard(
    title: String,
    iconRes: Int,
    isSelected: Boolean,
    isCompact: Boolean = false,
    onClick: () -> Unit
) {
    val colors = if (isSelected) {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (isCompact) 2.dp else 4.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onClick() },
        colors = colors
    ) {
        Row(
            modifier = Modifier.padding(if (isCompact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RowTile(iconRes)
            Text(
                text = title,
                style = if (isCompact) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
fun PlaybackBar(
    trackName: String,
    artistName: String?,
    isPlaying: Boolean,
    artwork: Bitmap? = null,
    onPlayPause: () -> Unit,
    onOpenExpanded: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpenExpanded() }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (artwork != null) {
                Image(
                    bitmap = artwork.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(MaterialTheme.shapes.small)
                )
            } else {
                RowTile(SharedR.drawable.ic_song_tile)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = trackName,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!artistName.isNullOrBlank()) {
                    Text(
                        text = artistName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            PlayPauseButton(isPlaying = isPlaying, onClick = onPlayPause, size = 48.dp)
        }
    }
}

@Composable
private fun PlayPauseButton(isPlaying: Boolean, onClick: () -> Unit, size: Dp) {
    FilledIconButton(
        onClick = onClick,
        shape = CircleShape,
        modifier = Modifier.size(size)
    ) {
        Icon(
            painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = if (isPlaying) "Pause" else "Play",
            modifier = Modifier.size(size / 2)
        )
    }
}

@Composable
fun ExpandedNowPlayingDialog(
    trackName: String,
    artistName: String?,
    album: String?,
    genre: String?,
    year: Long,
    artwork: Bitmap?,
    currentPositionMs: Long,
    positionUpdatedAtElapsedMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    hasPrev: Boolean,
    hasNext: Boolean,
    isPlayingPlaylist: Boolean,
    isFlagged: Boolean = false,
    repeatMode: Int = PlaybackStateCompat.REPEAT_MODE_NONE,
    onSeekTo: (Long) -> Unit,
    onPlayPause: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onToggleFlag: () -> Unit = {},
    onToggleRepeat: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val now = SystemClock.elapsedRealtime()
    val projectedPositionMs = if (isPlaying && playbackSpeed > 0f) {
        val elapsed = (now - positionUpdatedAtElapsedMs).coerceAtLeast(0L)
        currentPositionMs + (elapsed * playbackSpeed).toLong()
    } else {
        currentPositionMs
    }
    val durationSafe = durationMs.coerceAtLeast(0L)
    val clampedProjectedMs = if (durationSafe > 0L) {
        projectedPositionMs.coerceIn(0L, durationSafe)
    } else {
        projectedPositionMs.coerceAtLeast(0L)
    }
    var isSeeking by remember { mutableStateOf(false) }
    var seekValueMs by remember(
        trackName,
        artistName,
        currentPositionMs,
        positionUpdatedAtElapsedMs,
        durationMs,
        isPlaying
    ) {
        mutableFloatStateOf(clampedProjectedMs.toFloat())
    }

    // Continuously update progress while playing and user is not dragging the slider
    LaunchedEffect(isPlaying, currentPositionMs, positionUpdatedAtElapsedMs, playbackSpeed) {
        while (isPlaying && playbackSpeed > 0f) {
            kotlinx.coroutines.delay(250L)
            if (!isSeeking) {
                val elapsed = (SystemClock.elapsedRealtime() - positionUpdatedAtElapsedMs).coerceAtLeast(0L)
                val projected = currentPositionMs + (elapsed * playbackSpeed).toLong()
                seekValueMs = if (durationSafe > 0L) {
                    projected.coerceIn(0L, durationSafe).toFloat()
                } else {
                    projected.coerceAtLeast(0L).toFloat()
                }
            }
        }
    }

    // A phone on its side is too short for one column, so the controls go beside the track details.
    // Portrait split-screen is short too, but too narrow for two columns, so it scrolls instead.
    val isShortScreen = isShortWideWindow()
    val trackDetails: @Composable ColumnScope.() -> Unit = {
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = "Album art",
                modifier = Modifier
                    .align(if (isShortScreen) Alignment.Start else Alignment.CenterHorizontally)
                    .size(if (isShortScreen) 96.dp else 220.dp)
                    .clip(MaterialTheme.shapes.medium)
            )
        }
        Text(
            trackName,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (!artistName.isNullOrBlank()) {
            Text(artistName, style = MaterialTheme.typography.bodyLarge)
        }
        val details = listOfNotNull(
            album?.takeIf { it.isNotBlank() },
            genre?.takeIf { it.isNotBlank() },
            if (year > 0L) year.toString() else null
        ).joinToString(" • ")
        if (details.isNotEmpty()) {
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    val controls: @Composable ColumnScope.() -> Unit = {
        if (durationSafe > 0L) {
            Slider(
                value = seekValueMs.coerceIn(0f, durationSafe.toFloat()),
                onValueChange = {
                    isSeeking = true
                    seekValueMs = it
                },
                valueRange = 0f..durationSafe.toFloat(),
                onValueChangeFinished = {
                    isSeeking = false
                    onSeekTo(seekValueMs.toLong())
                },
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceBright
                )
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    formatPlaybackDuration(seekValueMs.toLong()),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    formatPlaybackDuration(durationSafe),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPlayingPlaylist) {
                SkipButton(R.drawable.ic_skip_previous, "Prev", enabled = hasPrev, onClick = onPrev)
            }
            PlayPauseButton(isPlaying = isPlaying, onClick = onPlayPause, size = if (isShortScreen) 56.dp else 72.dp)
            if (isPlayingPlaylist) {
                SkipButton(R.drawable.ic_skip_next, "Next", enabled = hasNext, onClick = onNext)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            TextButton(
                onClick = onToggleRepeat,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (isRepeatActive(repeatMode)) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            ) {
                IconLabel(
                    if (repeatMode == PlaybackStateCompat.REPEAT_MODE_ONE) {
                        R.drawable.ic_repeat_one
                    } else {
                        R.drawable.ic_repeat
                    },
                    repeatModeLabel(repeatMode)
                )
            }
            TextButton(
                onClick = onToggleFlag,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = if (isFlagged) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            ) {
                IconLabel(
                    if (isFlagged) SharedR.drawable.ic_flag_filled else SharedR.drawable.ic_flag,
                    if (isFlagged) "Unflag" else "Flag"
                )
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = !isShortScreen),
        title = if (isShortScreen) null else ({ Text("Now Playing") }),
        text = {
            if (isShortScreen) {
                Row(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = trackDetails
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        content = controls
                    )
                }
            } else {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    trackDetails()
                    controls()
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private const val SHORT_SCREEN_HEIGHT_DP = 480
private const val WIDE_SCREEN_MIN_WIDTH_DP = 600

/** A phone on its side: too short to stack everything, but wide enough to put things side by side. */
@Composable
private fun isShortWideWindow(): Boolean = LocalConfiguration.current.run {
    screenHeightDp < SHORT_SCREEN_HEIGHT_DP && screenWidthDp >= WIDE_SCREEN_MIN_WIDTH_DP
}

/** What sits above a song list: stacked normally, side by side on a phone on its side. */
@Composable
private fun ListHeader(isShortScreen: Boolean, content: @Composable () -> Unit) {
    if (isShortScreen) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) { content() }
    } else {
        Column { content() }
    }
}

@Composable
private fun SkipButton(iconRes: Int, label: String, enabled: Boolean, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        enabled = enabled,
        colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
        modifier = Modifier.size(56.dp)
    ) {
        Icon(painterResource(iconRes), contentDescription = label, modifier = Modifier.size(36.dp))
    }
}

/** Cycles the phone's repeat button: Off → All → One → Off. */
internal fun nextRepeatMode(currentMode: Int): Int = when (currentMode) {
    PlaybackStateCompat.REPEAT_MODE_ALL, PlaybackStateCompat.REPEAT_MODE_GROUP -> PlaybackStateCompat.REPEAT_MODE_ONE
    PlaybackStateCompat.REPEAT_MODE_ONE -> PlaybackStateCompat.REPEAT_MODE_NONE
    else -> PlaybackStateCompat.REPEAT_MODE_ALL
}

internal fun isRepeatActive(repeatMode: Int): Boolean =
    repeatMode == PlaybackStateCompat.REPEAT_MODE_ALL ||
        repeatMode == PlaybackStateCompat.REPEAT_MODE_GROUP ||
        repeatMode == PlaybackStateCompat.REPEAT_MODE_ONE

internal fun repeatModeLabel(repeatMode: Int): String = when {
    !isRepeatActive(repeatMode) -> "Repeat: Off"
    repeatMode == PlaybackStateCompat.REPEAT_MODE_ONE -> "Repeat: One"
    else -> "Repeat: All"
}

internal fun formatPlaybackDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

/** Auto playlists each have their own tile, so they stand out from the user's own. */
internal fun playlistTileRes(playlist: PlaylistInfo): Int =
    if (playlist.uriString.startsWith(MainViewModel.SMART_PREFIX)) {
        smartPlaylistTileRes(playlist.uriString.removePrefix(MainViewModel.SMART_PREFIX))
    } else {
        SharedR.drawable.ic_auto_playlists
    }

@Composable
fun PlaylistCard(
    playlist: PlaylistInfo,
    songCount: Int? = null,
    isCompact: Boolean = false,
    isSmart: Boolean = false,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = if (isCompact) 2.dp else 4.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onClick() },
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(if (isCompact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val displayTitle = playlist.displayName.removeSuffix(".m3u").let { name ->
                songCount?.let { count -> "$name ($count)" } ?: name
            }
            RowTile(playlistTileRes(playlist))
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = displayTitle,
                style = if (isCompact) {
                    MaterialTheme.typography.bodyMedium
                } else {
                    MaterialTheme.typography.bodyLarge
                },
                modifier = Modifier.weight(1f)
            )
            if (!isSmart) {
                TextButton(onClick = onRename) {
                    Text("Rename")
                }
                TextButton(onClick = onDelete) {
                    Text("Delete")
                }
            }
        }
    }
}

@Composable
fun EditableSongCard(
    file: MediaFileInfo,
    canDrag: Boolean,
    isDragging: Boolean,
    draggingOffsetY: Float,
    dragModifier: Modifier,
    onRemove: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier
                .padding(12.dp)
                .graphicsLayer {
                    translationY = if (isDragging) draggingOffsetY else 0f
                }
                .then(dragModifier),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = file.cleanTitle,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (canDrag) "Drag" else "Filtered",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            TextButton(
                onClick = onRemove
            ) { Text("Remove") }
        }
    }
}

@Composable
fun FileCard(
    file: MediaFileInfo,
    isCurrentTrack: Boolean,
    onClick: () -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    isSelectionEnabled: Boolean = false,
    isSelected: Boolean = false,
    onSelectionToggle: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onShowSongPlaylists: (() -> Unit)? = null
) {
    val colors = if (isCurrentTrack) {
        CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    } else {
        CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
    }

    val actionColors = ButtonDefaults.textButtonColors(
        contentColor = if (isCurrentTrack) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        }
    )

    val isShortScreen = isShortWideWindow()
    val actions: @Composable () -> Unit = {
        if (onAddToPlaylist != null) {
            TextButton(onClick = onAddToPlaylist, colors = actionColors) {
                Text("Add")
            }
        }
        if (onShowSongPlaylists != null) {
            TextButton(onClick = onShowSongPlaylists, colors = actionColors) {
                Text("Lists")
            }
        }
        if (onRemoveFromPlaylist != null) {
            TextButton(onClick = onRemoveFromPlaylist) {
                Text("Remove", color = MaterialTheme.colorScheme.error)
            }
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .clip(MaterialTheme.shapes.medium)
            .clickable { onClick() },
        colors = colors
    ) {
        Column(modifier = Modifier.padding(start = 12.dp, top = 8.dp, end = 4.dp, bottom = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RowTile(SharedR.drawable.ic_song_tile)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isCurrentTrack) {
                            Icon(
                                painterResource(R.drawable.ic_equalizer),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(18.dp)
                            )
                        }
                        Text(
                            text = file.cleanTitle,
                            style = MaterialTheme.typography.bodyLarge
                        )
                    }
                    val secondary = buildSongDetails(file)
                    if (secondary.isNotEmpty()) {
                        Text(
                            text = secondary,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isCurrentTrack) {
                                LocalContentColor.current
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                if (isShortScreen) actions()
                if (isSelectionEnabled && onSelectionToggle != null) {
                    Checkbox(
                        checked = isSelected,
                        onCheckedChange = { onSelectionToggle() }
                    )
                }
                if (onToggleFavorite != null) {
                    IconButton(onClick = onToggleFavorite) {
                        Icon(
                            painterResource(
                                if (isFavorite) R.drawable.ic_favorite else R.drawable.ic_favorite_border
                            ),
                            contentDescription = if (isFavorite) "Unfavorite" else "Favorite",
                            tint = if (isFavorite) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }
                }
            }
            if (!isShortScreen && (onAddToPlaylist != null || onRemoveFromPlaylist != null || onShowSongPlaylists != null)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    actions()
                }
            }
        }
    }
}

private fun buildSongDetails(file: MediaFileInfo): String {
    val parts = mutableListOf<String>()
    file.artist?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    file.album?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    file.durationMs?.let { parts.add(formatDuration(it)) }
    file.year?.let { if (it > 0) parts.add(it.toString()) }
    return parts.joinToString(" • ")
}

@androidx.annotation.VisibleForTesting
internal fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
private fun SongsTabContent(
    songsFavoritesOnly: Boolean,
    onToggleSongsFavoritesOnly: () -> Unit,
    selectedDecade: String?,
    availableDecades: List<String>,
    onDecadeSelected: (String?) -> Unit,
    scannedFiles: List<MediaFileInfo>,
    favoriteUris: Set<String>,
    isPlayingPlaylist: Boolean,
    hasNext: Boolean,
    hasPrev: Boolean,
    onPlaySongs: (List<MediaFileInfo>, String?) -> Unit,
    onShuffleSongs: (List<MediaFileInfo>, String?) -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onFileClick: (MediaFileInfo) -> Unit,
    onAddToPlaylist: (MediaFileInfo) -> Unit,
    onShowSongPlaylists: (MediaFileInfo) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    currentMediaId: String?
) {
    val filteredByDecade = remember(scannedFiles, selectedDecade) {
        filterSongsByDecade(scannedFiles, selectedDecade)
    }
    val songsForTab = remember(filteredByDecade, songsFavoritesOnly, favoriteUris) {
        if (songsFavoritesOnly) {
            filteredByDecade.filter { it.uriString in favoriteUris }
        } else {
            filteredByDecade
        }
    }

    SongsListSection(
        title = if (songsFavoritesOnly) {
            "Favorites (${songsForTab.size})"
        } else {
            "${songsForTab.size} file(s) found"
        },
        contentKey = "$selectedDecade|$songsFavoritesOnly",
        songs = songsForTab,
        favoriteUris = favoriteUris,
        isPlaying = false,
        isPlayingPlaylist = isPlayingPlaylist,
        hasNext = hasNext,
        hasPrev = hasPrev,
        onPlay = { onPlaySongs(songsForTab, songsQueueTitle(selectedDecade, songsFavoritesOnly)) },
        onShuffle = { onShuffleSongs(songsForTab, songsQueueTitle(selectedDecade, songsFavoritesOnly)) },
        onStop = onStop,
        onNext = onNext,
        onPrev = onPrev,
        onFileClick = onFileClick,
        onAddToPlaylist = onAddToPlaylist,
        onShowSongPlaylists = onShowSongPlaylists,
        onToggleFavorite = onToggleFavorite,
        currentMediaId = currentMediaId,
        filters = {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterPill(
                    label = if (songsFavoritesOnly) "Show all songs" else "Favorites only",
                    onClick = onToggleSongsFavoritesOnly
                )

                val (decadeMenuExpanded, setDecadeMenuExpanded) = remember { mutableStateOf(false) }
                Box {
                    FilterPill(
                        label = "Decade: ${selectedDecade ?: "All"}",
                        onClick = { setDecadeMenuExpanded(true) }
                    )
                    DropdownMenu(
                        expanded = decadeMenuExpanded,
                        onDismissRequest = { setDecadeMenuExpanded(false) }
                    ) {
                        DropdownMenuItem(
                            text = { Text("All") },
                            onClick = {
                                setDecadeMenuExpanded(false)
                                onDecadeSelected(null)
                            }
                        )
                        availableDecades.forEach { decade ->
                            DropdownMenuItem(
                                text = { Text(decade) },
                                onClick = {
                                    setDecadeMenuExpanded(false)
                                    onDecadeSelected(decade)
                                }
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
        }
    )
}

@Composable
private fun MainScreenTopBarActions(
    isSearchExpanded: Boolean,
    searchQuery: String,
    menuExpanded: Boolean,
    setMenuExpanded: (Boolean) -> Unit,
    setIsSearchExpanded: (Boolean) -> Unit,
    setScanCountText: (String) -> Unit,
    setScanDeepMode: (Boolean) -> Unit,
    setShowScanDialog: (Boolean) -> Unit,
    setPlaylistCountText: (String) -> Unit,
    setShowPlaylistDialog: (Boolean) -> Unit,
    onOpenSettings: () -> Unit,
    onClearSearch: () -> Unit,
    lastScanLimit: Int,
    deepScanEnabled: Boolean,
    lastPlaylistCount: Int,
    hasScannedFiles: Boolean
) {
    if (!isSearchExpanded) {
        IconButton(onClick = { setIsSearchExpanded(true) }) {
            Icon(painterResource(R.drawable.ic_search), contentDescription = "Search")
        }
        IconButton(onClick = { setMenuExpanded(true) }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Menu")
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { setMenuExpanded(false) }
        ) {
            DropdownMenuItem(
                text = { Text("Select Folder") },
                onClick = {
                    setMenuExpanded(false)
                    setScanCountText(lastScanLimit.toString())
                    setScanDeepMode(deepScanEnabled)
                    setShowScanDialog(true)
                }
            )
            DropdownMenuItem(
                text = { Text("Create Random Playlist") },
                onClick = {
                    setMenuExpanded(false)
                    setPlaylistCountText(lastPlaylistCount.toString())
                    setShowPlaylistDialog(true)
                },
                enabled = hasScannedFiles
            )
            DropdownMenuItem(
                text = { Text("Settings") },
                onClick = {
                    setMenuExpanded(false)
                    onOpenSettings()
                }
            )
        }
    } else if (searchQuery.isNotEmpty()) {
        IconButton(onClick = onClearSearch) {
            Icon(painterResource(R.drawable.ic_close), contentDescription = "Clear")
        }
    }
}

@Composable
private fun LibraryTabRow(selectedTab: LibraryTab, onTabSelected: (LibraryTab) -> Unit) {
    val tabs = LibraryTab.values().toList()
    ScrollableTabRow(
        selectedTabIndex = tabs.indexOf(selectedTab),
        containerColor = MaterialTheme.colorScheme.surface,
        edgePadding = 0.dp,
        indicator = { tabPositions ->
            val index = tabs.indexOf(selectedTab)
            if (index in tabPositions.indices) {
                TabRowDefaults.SecondaryIndicator(
                    modifier = Modifier.tabIndicatorOffset(tabPositions[index]),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    ) {
        tabs.forEach { tab ->
            Tab(
                selected = selectedTab == tab,
                onClick = { onTabSelected(tab) },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                text = { Text(tab.label, maxLines = 1) }
            )
        }
    }
}

@Composable
private fun MainScreenContent(
    padding: androidx.compose.foundation.layout.PaddingValues,
    uiState: MainUiState,
    onFileClick: (MediaFileInfo) -> Unit,
    onStop: () -> Unit,
    onNext: () -> Unit,
    onPrev: () -> Unit,
    onTabSelected: (LibraryTab) -> Unit,
    onAlbumSelected: (String) -> Unit,
    onAlbumSortModeChanged: (AlbumSortMode) -> Unit,
    onGenreSelected: (String) -> Unit,
    onArtistSelected: (String) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onClearCategorySelection: () -> Unit,
    onClearSearch: () -> Unit,
    onPlaylistSelected: (PlaylistInfo) -> Unit,
    onClearPlaylistSelection: () -> Unit,
    onEnsurePlaylistSongCount: (PlaylistInfo) -> Unit,
    onSavePlaylistEdits: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onPlaySongs: (List<MediaFileInfo>, String?) -> Unit,
    onShuffleSongs: (List<MediaFileInfo>, String?) -> Unit,
    onPlaySearchResults: (List<MediaFileInfo>) -> Unit,
    onShuffleSearchResults: (List<MediaFileInfo>) -> Unit,
    onPlayPlaylist: (PlaylistInfo) -> Unit,
    onShufflePlaylistSongs: (PlaylistInfo, List<MediaFileInfo>) -> Unit,
    onToggleFavorite: (MediaFileInfo) -> Unit,
    onOpenSongPlaylists: (MediaFileInfo) -> Unit,
    setShowAddToPlaylistDialog: (Boolean) -> Unit,
    setPendingAddFiles: (List<MediaFileInfo>) -> Unit,
    isSearchSelectionMode: Boolean,
    setIsSearchSelectionMode: (Boolean) -> Unit,
    selectedSearchUris: Set<String>,
    setSelectedSearchUris: (Set<String>) -> Unit,
    setShowDeletePlaylistDialog: (Boolean) -> Unit,
    setPendingDeletePlaylist: (PlaylistInfo?) -> Unit,
    setDeletePlaylistReason: (String?) -> Unit,
    setShowRenamePlaylistDialog: (Boolean) -> Unit,
    setPendingRenamePlaylist: (PlaylistInfo?) -> Unit,
    setRenamePlaylistNameText: (String) -> Unit,
    setShowRemovePlaylistSongDialog: (Boolean) -> Unit,
    setPendingRemoveSong: (MediaFileInfo?) -> Unit,
    songsFavoritesOnly: Boolean,
    setSongsFavoritesOnly: (Boolean) -> Unit,
    searchFavoritesOnly: Boolean,
    setSearchFavoritesOnly: (Boolean) -> Unit,
    isSearchExpanded: Boolean,
    setIsSearchExpanded: (Boolean) -> Unit,
) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(start = 16.dp, top = 8.dp, end = 16.dp)
        ) {
            if (uiState.scan.isScanning) {
                CircularProgressIndicator(
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )
                uiState.scan.scanProgress?.let { progress ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = progress,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }
            }

            if (isSearchExpanded && uiState.search.searchQuery.isBlank() && uiState.search.previousSearchQueries.isNotEmpty()) {
                RecentSearchesSection(
                    queries = uiState.search.previousSearchQueries,
                    onSearchSelected = onSearchQueryChanged
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            // Podcasts and recordings live only in their own genre (#252, #530), so every other list uses musicFiles.
            // Hidden Christmas and worship songs are left out too, but stay in search and their
            // own playlists (#546, #548).
            val musicFiles = remember(uiState.scan.scannedFiles, uiState.hiding) {
                libraryMusicFilesOf(uiState.scan.scannedFiles, uiState.hiding)
            }
            val allMusicFiles = remember(uiState.scan.scannedFiles) { musicFilesOf(uiState.scan.scannedFiles) }
            if (uiState.search.searchQuery.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                val visibleSearchResults = if (searchFavoritesOnly) {
                    uiState.search.searchResults.filter { it.uriString in uiState.favoriteUris }
                } else {
                    uiState.search.searchResults
                }
                if (visibleSearchResults.isEmpty()) {
                    Text("No results for \"${uiState.search.searchQuery}\"")
                } else if (uiState.library.selectedTab == LibraryTab.Albums) {
                    // Albums the Albums tab can open: none made only of hidden songs, which are
                    // reached through the Christmas or Worship playlist instead (#546, #548).
                    val albumHits = buildAlbumSearchHits(
                        visibleSearchResults.filterNot(uiState.hiding::hides),
                        musicFiles
                    )
                    AlbumSearchResultsSection(
                        query = uiState.search.searchQuery,
                        albumHits = albumHits,
                        favoriteUris = uiState.favoriteUris,
                        onOpenAlbum = { album ->
                            setIsSearchExpanded(false)
                            onClearSearch()
                            onTabSelected(LibraryTab.Albums)
                            onAlbumSelected(album)
                        },
                        onAddAlbumToPlaylist = { songs ->
                            setPendingAddFiles(songs)
                            setShowAddToPlaylistDialog(true)
                        },
                        onToggleFavorite = onToggleFavorite
                    )
                } else {
                    SearchResultsActionRow(
                        searchFavoritesOnly = searchFavoritesOnly,
                        onToggleSearchFavoritesOnly = { setSearchFavoritesOnly(!searchFavoritesOnly) },
                        visibleSearchResults = visibleSearchResults,
                        onAddAll = {
                            setPendingAddFiles(it)
                            setShowAddToPlaylistDialog(true)
                        },
                        isSearchSelectionMode = isSearchSelectionMode,
                        onToggleSearchSelectionMode = {
                            setIsSearchSelectionMode(!isSearchSelectionMode)
                            if (!isSearchSelectionMode) setSelectedSearchUris(emptySet())
                        },
                        selectedSearchUris = selectedSearchUris,
                        onSelectAll = { setSelectedSearchUris(it) },
                        onClearSelection = { setSelectedSearchUris(emptySet()) },
                        onAddSelected = {
                            setPendingAddFiles(it)
                            setShowAddToPlaylistDialog(true)
                        }
                    )
                    SongsListSection(
                        title = "Search Results (${visibleSearchResults.size})",
                        contentKey = "${uiState.search.searchQuery}|$searchFavoritesOnly",
                        songs = visibleSearchResults,
                        favoriteUris = uiState.favoriteUris,
                        isPlaying = false,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlay = { onPlaySearchResults(visibleSearchResults) },
                        onShuffle = { onShuffleSearchResults(visibleSearchResults) },
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        onToggleFavorite = onToggleFavorite,
                        enableSelection = isSearchSelectionMode,
                        selectedUris = selectedSearchUris,
                        onSelectionToggle = { file ->
                            setSelectedSearchUris(if (file.uriString in selectedSearchUris) {
                                selectedSearchUris - file.uriString
                            } else {
                                selectedSearchUris + file.uriString
                            })
                        },
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }

            val albumCounts = remember(musicFiles) { buildAlbumCounts(musicFiles) }
            val artistCounts = remember(musicFiles) { buildArtistCounts(musicFiles) }
            val genreCounts = remember(uiState.scan.scannedFiles, uiState.hiding) {
                buildGenreCounts(libraryFilesOf(uiState.scan.scannedFiles, uiState.hiding))
            }
            // In landscape the tabs are in the top bar, unless the search field is using it.
            if (!isShortWideWindow() || isSearchExpanded) {
                LibraryTabRow(uiState.library.selectedTab, onTabSelected)
                Spacer(modifier = Modifier.height(12.dp))
            }

            when (uiState.library.selectedTab) {
                LibraryTab.Songs -> {
                    val (selectedDecade, setSelectedDecade) = rememberSaveable { mutableStateOf<String?>(null) }
                    val availableDecades = remember(musicFiles) {
                        musicFiles
                            .filter(::inDecadeLists)
                            .map { decadeLabelForYear(it.year) }
                            .filter { it != "Unknown Decade" }
                            .distinct()
                            .sorted()
                    }
                    SongsTabContent(
                        songsFavoritesOnly = songsFavoritesOnly,
                        onToggleSongsFavoritesOnly = { setSongsFavoritesOnly(!songsFavoritesOnly) },
                        selectedDecade = selectedDecade,
                        availableDecades = availableDecades,
                        onDecadeSelected = { setSelectedDecade(it) },
                        scannedFiles = musicFiles,
                        favoriteUris = uiState.favoriteUris,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlaySongs = onPlaySongs,
                        onShuffleSongs = onShuffleSongs,
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        onToggleFavorite = onToggleFavorite,
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
                LibraryTab.Playlists -> {
                    val moodCandidates = remember(allMusicFiles) { moodCandidatesOf(allMusicFiles) }
                    // The moods with enough songs to be worth listing (#578).
                    val moodCounts = remember(moodCandidates, uiState.moodScores) {
                        Mood.entries
                            .associateWith { moodSongCount(moodCandidates, uiState.moodScores, it) }
                            .filterValues { it >= MIN_MOOD_SONGS }
                    }
                    val smartPlaylists = remember(
                        moodCounts.keys,
                        uiState.favoriteUris,
                        uiState.flaggedUris,
                        uiState.playCounts,
                        uiState.lastPlayedAt,
                        uiState.scan.scannedFiles
                    ) {
                        listOf(
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_FAVORITES,
                                displayName = "Favorites.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_FLAGGED,
                                displayName = "Flagged.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_RECENTLY_ADDED,
                                displayName = "Recently Added.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_MOST_PLAYED,
                                displayName = "Most Played.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_NOT_HEARD_RECENTLY,
                                displayName = "Haven't Heard In A While.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_CHRISTMAS,
                                displayName = "$CHRISTMAS_PLAYLIST_TITLE.m3u"
                            ),
                            PlaylistInfo(
                                uriString = MainViewModel.SMART_WORSHIP,
                                displayName = "$WORSHIP_PLAYLIST_TITLE.m3u"
                            )
                        ) + moodCounts.keys.map { mood ->
                            PlaylistInfo(
                                uriString = MainViewModel.smartUriOf(mood),
                                displayName = "${mood.title}.m3u"
                            )
                        }
                    }
                    val christmasCount = remember(allMusicFiles) { allMusicFiles.count(::isChristmasMusic) }
                    val worshipCount = remember(allMusicFiles) { allMusicFiles.count(::isWorshipMusic) }
                    val songCounts = remember(
                        musicFiles,
                        christmasCount,
                        worshipCount,
                        moodCounts,
                        uiState.favoriteUris,
                        uiState.flaggedUris,
                        uiState.playCounts,
                        uiState.playlist.playlistSongCounts
                    ) {
                        buildSmartPlaylistCounts(
                            files = musicFiles,
                            christmasCount = christmasCount,
                            worshipCount = worshipCount,
                            favoriteUris = uiState.favoriteUris,
                            flaggedUris = uiState.flaggedUris,
                            playCounts = uiState.playCounts
                        ) + moodCounts.mapKeys { (mood, _) -> MainViewModel.smartUriOf(mood) } +
                            uiState.playlist.playlistSongCounts
                    }
                    PlaylistsSection(
                        playlists = uiState.scan.discoveredPlaylists + smartPlaylists,
                        songCounts = songCounts,
                        onEnsurePlaylistSongCount = onEnsurePlaylistSongCount,
                        selectedPlaylist = uiState.playlist.selectedPlaylist,
                        playlistSongs = uiState.playlist.playlistSongs,
                        isLoading = uiState.playlist.isPlaylistLoading,
                        isPlaying = false,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        queueTitle = uiState.playback.queueTitle,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlaylistSelected = onPlaylistSelected,
                        onClearPlaylistSelection = onClearPlaylistSelection,
                        onRequestDeletePlaylist = {
                            setDeletePlaylistReason(null)
                            setPendingDeletePlaylist(it)
                            setShowDeletePlaylistDialog(true)
                        },
                        onRequestRenamePlaylist = {
                            setPendingRenamePlaylist(it)
                            setRenamePlaylistNameText(it.displayName.removeSuffix(".m3u"))
                            setShowRenamePlaylistDialog(true)
                        },
                        onRequestRemoveSong = { song ->
                            setPendingRemoveSong(song)
                            setShowRemovePlaylistSongDialog(true)
                        },
                        onSavePlaylistEdits = onSavePlaylistEdits,
                        onPlayPlaylist = onPlayPlaylist,
                        onShufflePlaylistSongs = onShufflePlaylistSongs,
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        favoriteUris = uiState.favoriteUris,
                        onToggleFavorite = onToggleFavorite,
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
                LibraryTab.Albums -> {
                    CategoryTabContent(
                        title = "Albums",
                        categoryIconRes = SharedR.drawable.ic_auto_albums,
                        categories = uiState.library.albums,
                        categoryCounts = albumCounts,
                        isLoading = uiState.library.isMetadataLoading,
                        selectedLabel = uiState.library.selectedAlbum,
                        onCategorySelected = onAlbumSelected,
                        onClearCategorySelection = onClearCategorySelection,
                        headerContent = {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                item {
                                    FilterPill(
                                        label = "Sort: Name",
                                        onClick = { onAlbumSortModeChanged(AlbumSortMode.Name) },
                                        enabled = uiState.library.albumSortMode != AlbumSortMode.Name
                                    )
                                }
                                item {
                                    FilterPill(
                                        label = "Sort: Date added",
                                        onClick = { onAlbumSortModeChanged(AlbumSortMode.DateAddedDesc) },
                                        enabled = uiState.library.albumSortMode != AlbumSortMode.DateAddedDesc
                                    )
                                }
                            }
                        },
                        songs = uiState.library.filteredSongs,
                        isPlaying = false,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlay = { onPlaySongs(uiState.library.filteredSongs, null) },
                        onShuffle = { onShuffleSongs(uiState.library.filteredSongs, null) },
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        favoriteUris = uiState.favoriteUris,
                        onToggleFavorite = onToggleFavorite,
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
                LibraryTab.Genres -> {
                    CategoryTabContent(
                        title = "Genres",
                        categoryIconRes = SharedR.drawable.ic_auto_genres,
                        categories = uiState.library.genres,
                        categoryCounts = genreCounts,
                        isLoading = uiState.library.isMetadataLoading,
                        selectedLabel = uiState.library.selectedGenre,
                        onCategorySelected = onGenreSelected,
                        onClearCategorySelection = onClearCategorySelection,
                        enableAlphaIndex = false,
                        songs = uiState.library.filteredSongs,
                        isPlaying = false,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlay = { onPlaySongs(uiState.library.filteredSongs, null) },
                        onShuffle = { onShuffleSongs(uiState.library.filteredSongs, null) },
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        favoriteUris = uiState.favoriteUris,
                        onToggleFavorite = onToggleFavorite,
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
                LibraryTab.Artists -> {
                    CategoryTabContent(
                        title = "Artists",
                        categoryIconRes = SharedR.drawable.ic_auto_artists,
                        categories = uiState.library.artists,
                        categoryCounts = artistCounts,
                        isLoading = uiState.library.isMetadataLoading,
                        selectedLabel = uiState.library.selectedArtist,
                        onCategorySelected = onArtistSelected,
                        onClearCategorySelection = onClearCategorySelection,
                        enableAlphaIndex = true,
                        songs = uiState.library.filteredSongs,
                        isPlaying = false,
                        isPlayingPlaylist = uiState.playback.isPlayingPlaylist,
                        hasNext = uiState.playback.hasNext,
                        hasPrev = uiState.playback.hasPrev,
                        onPlay = { onPlaySongs(uiState.library.filteredSongs, null) },
                        onShuffle = { onShuffleSongs(uiState.library.filteredSongs, null) },
                        onStop = onStop,
                        onNext = onNext,
                        onPrev = onPrev,
                        onFileClick = onFileClick,
                        onAddToPlaylist = {
                            setPendingAddFiles(listOf(it))
                            setShowAddToPlaylistDialog(true)
                        },
                        onShowSongPlaylists = onOpenSongPlaylists,
                        favoriteUris = uiState.favoriteUris,
                        onToggleFavorite = onToggleFavorite,
                        currentMediaId = uiState.playback.currentMediaId
                    )
                }
            }
        }
}
