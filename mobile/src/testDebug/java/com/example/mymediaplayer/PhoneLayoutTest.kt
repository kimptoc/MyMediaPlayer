package com.example.mymediaplayer

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.PlaylistInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * #559: the real screens at the window sizes that have gone wrong before. Text is measured with real
 * fonts, so labels take the room they do on a phone. In testDebug because the activity these draw in
 * is only in debug builds.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    private val songs = (1..20).map { n ->
        MediaFileInfo(
            uriString = "content://test/song$n",
            displayName = "song$n.mp3",
            sizeBytes = 1L,
            title = "Song number $n",
            artist = "Test Artist",
            album = "Test Album",
            genre = "Rock",
            durationMs = 215_000L,
            year = 1994
        )
    }

    // Something is playing, so the mini-player takes its share of the height.
    private val library = MainUiState(
        scan = ScanState(scannedFiles = songs),
        playback = PlaybackState(currentTrackName = "Now playing title", currentArtistName = "Playing artist"),
        library = LibraryState(albums = listOf("Test Album"), artists = listOf("Test Artist"), genres = listOf("Rock")),
        isPreferencesLoading = false
    )

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun landscape_songsTab_showsASong() {
        compose.setContent { TestMainScreen(library) }

        compose.onNodeWithText("Song number 1").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun landscape_openAlbum_showsASong() {
        val openAlbum = library.library.copy(
            selectedTab = LibraryTab.Albums,
            selectedAlbum = "Test Album",
            filteredSongs = songs
        )
        compose.setContent { TestMainScreen(library.copy(library = openAlbum)) }

        compose.onNodeWithText("Songs in Test Album").assertExists()
        compose.onNodeWithText("Song number 1").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun landscape_openPlaylist_showsASong() {
        val playlist = PlaylistInfo("content://test/road-trip.m3u", "Road trip.m3u")
        compose.setContent {
            TestMainScreen(
                library.copy(
                    scan = library.scan.copy(discoveredPlaylists = listOf(playlist)),
                    library = library.library.copy(selectedTab = LibraryTab.Playlists),
                    playlist = PlaylistMgmtState(selectedPlaylist = playlist, playlistSongs = songs)
                )
            )
        }

        compose.onNodeWithText("Back to all playlists").assertExists()
        compose.onNodeWithText("Song number 1").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = LANDSCAPE_PHONE)
    fun landscape_nowPlaying_showsEveryControlWithoutScrolling() {
        compose.setContent { TestNowPlaying() }

        // Material widens the slider's touch area past its ends, so check its height, then the times at each end.
        val slider = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).fetchSemanticsNode()
        assertEquals(slider.size.height.toFloat(), slider.boundsInRoot.height, 1f)
        listOf("0:30", "3:35").forEach { compose.onNodeWithText(it).assertFullyVisible() }
        listOf("Prev", "Play", "Next").forEach { compose.onNodeWithContentDescription(it).assertFullyVisible() }
        listOf("Repeat: Off", "Flag", "Close").forEach { compose.onNodeWithText(it).assertFullyVisible() }
        assertEquals("distance the dialog can scroll", 0f, verticalScrollRange(), 0f)
    }

    // Too narrow for two columns, so this one scrolls rather than squashing the buttons.
    @Test
    @Config(qualifiers = "w411dp-h380dp-xhdpi")
    fun splitScreen_nowPlaying_keepsTheButtonsFullSize() {
        compose.setContent { TestNowPlaying() }

        mapOf("Prev" to 56.dp, "Play" to 72.dp, "Next" to 56.dp).forEach { (button, size) ->
            compose.onNodeWithContentDescription(button)
                .performScrollTo()
                .assertWidthIsEqualTo(size)
                .assertHeightIsEqualTo(size)
                .assertFullyVisible()
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp-xhdpi")
    fun narrowPhoneWithDoubleSizeText_wrapsTheFilterButtons() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                TestMainScreen(library)
            }
        }

        val favourites = compose.onNodeWithText("Favorites only")
        val decade = compose.onNodeWithText("Decade: All")
        listOf(favourites, decade).forEach {
            it.assertFullyVisible()
            assertEquals("lines of text in the button", 1, it.textLayout().lineCount)
        }
        assertTrue(
            "Decade goes on the line below",
            decade.getUnclippedBoundsInRoot().top >= favourites.getUnclippedBoundsInRoot().bottom
        )
    }

    // #570: opening an album from search while another one was open kept the other's scroll position.
    @Test
    @Config(qualifiers = PORTRAIT_PHONE)
    fun albumOpenedFromSearch_startsAtTheTop() {
        val otherSongs = songs.map {
            it.copy(uriString = it.uriString + "b", title = "Other ${it.title}", album = "Other Album")
        }
        val allSongs = songs + otherSongs
        fun albumOpen(name: String, albumSongs: List<MediaFileInfo>) = library.copy(
            scan = ScanState(scannedFiles = allSongs),
            library = library.library.copy(
                selectedTab = LibraryTab.Albums,
                albums = listOf("Test Album", "Other Album"),
                selectedAlbum = name,
                filteredSongs = albumSongs
            )
        )
        var state by mutableStateOf(albumOpen("Test Album", songs))
        compose.setContent { TestMainScreen(state) }
        scrollToLastSong()

        state = state.copy(search = SearchState(searchQuery = "Other", searchResults = otherSongs))
        compose.waitForIdle()
        state = albumOpen("Other Album", otherSongs)

        compose.onNodeWithText("Other Song number 1").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = PORTRAIT_PHONE)
    fun newSearch_startsAtTheTop() {
        fun searchFor(query: String, results: List<MediaFileInfo>) =
            library.copy(
                library = library.library.copy(selectedTab = LibraryTab.Artists),
                search = SearchState(searchQuery = query, searchResults = results)
            )
        var state by mutableStateOf(searchFor("song", songs))
        compose.setContent { TestMainScreen(state) }
        scrollToLastSong()

        state = searchFor("number", songs)

        compose.onNodeWithText("Song number 1").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = PORTRAIT_PHONE)
    fun newAlbumSearch_startsAtTheTop() {
        val albumSongs = songs.mapIndexed { i, song -> song.copy(album = "Album ${'A' + i}") }
        fun searchFor(query: String) = library.copy(
            scan = ScanState(scannedFiles = albumSongs),
            library = library.library.copy(selectedTab = LibraryTab.Albums, albums = emptyList()),
            search = SearchState(searchQuery = query, searchResults = albumSongs)
        )
        var state by mutableStateOf(searchFor("song"))
        compose.setContent { TestMainScreen(state) }
        scrollToLast("Album A")

        state = searchFor("number")

        compose.onNodeWithText("Album A").assertFullyVisible()
    }

    @Test
    @Config(qualifiers = PORTRAIT_PHONE)
    fun songsTab_startsAtTheTopWhenTheFilterChanges() {
        compose.setContent { TestMainScreen(library.copy(favoriteUris = songs.map { it.uriString }.toSet())) }
        scrollToLastSong()

        compose.onNodeWithText("Favorites only").performClick()

        compose.onNodeWithText("Song number 1").assertFullyVisible()
    }

    private fun scrollToLastSong() = scrollToLast("Song number 1")

    /** Scrolls the list that starts with [firstItem] to its end. */
    private fun scrollToLast(firstItem: String) {
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText(firstItem)))
            .performScrollToIndex(songs.lastIndex)
        compose.onNodeWithText(firstItem).assertDoesNotExist()
    }

    /** Unlike assertIsDisplayed, fails if any part is cut off. */
    private fun SemanticsNodeInteraction.assertFullyVisible(): SemanticsNodeInteraction {
        val node = fetchSemanticsNode()
        val visible = node.boundsInRoot
        val message = "${node.config}: ${node.size} laid out, $visible visible"
        assertTrue(message, node.size.width > 0 && node.size.height > 0)
        // Positions can fall between pixels.
        assertEquals(message, node.size.width.toFloat(), visible.width, 1f)
        assertEquals(message, node.size.height.toFloat(), visible.height, 1f)
        return this
    }

    private fun SemanticsNodeInteraction.textLayout(): TextLayoutResult {
        val results = mutableListOf<TextLayoutResult>()
        fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(results)
        return results.single()
    }

    private fun verticalScrollRange(): Float =
        compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            .fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)!!.maxValue()

    @Composable
    private fun TestNowPlaying() = MyMediaPlayerTheme {
        ExpandedNowPlayingDialog(
            trackName = "A song title that is long enough to need a second line in Now Playing",
            artistName = "Test Artist",
            album = "Test Album",
            genre = "Rock",
            year = 1994L,
            artwork = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888),
            currentPositionMs = 30_000L,
            positionUpdatedAtElapsedMs = 0L,
            durationMs = 215_000L,
            isPlaying = false,
            playbackSpeed = 1f,
            hasPrev = true,
            hasNext = true,
            isPlayingPlaylist = true,
            onSeekTo = {},
            onPlayPause = {},
            onPrev = {},
            onNext = {},
            onDismiss = {}
        )
    }

    @Composable
    private fun TestMainScreen(uiState: MainUiState) = MyMediaPlayerTheme {
        MainScreen(
            uiState = uiState,
            onSelectFolderWithLimit = { _, _ -> },
            onChoosePlaylistSaveFolder = {},
            onScanWholeDriveWithLimit = {},
            onFileClick = {},
            onPlayPause = {},
            onStop = {},
            onNext = {},
            onPrev = {},
            onSeekTo = {},
            onToggleRepeat = {},
            onQueueItemSelected = {},
            onCreatePlaylist = {},
            onPlaylistMessageDismissed = {},
            onFolderMessageDismissed = {},
            onScanMessageDismissed = {},
            onTabSelected = {},
            onAlbumSelected = {},
            onAlbumSortModeChanged = {},
            onGenreSelected = {},
            onArtistSelected = {},
            onSearchQueryChanged = {},
            onClearCategorySelection = {},
            onClearSearch = {},
            onPlaylistSelected = {},
            onClearPlaylistSelection = {},
            onEnsurePlaylistSongCount = {},
            onDeletePlaylist = {},
            onRenamePlaylist = { _, _ -> },
            onSavePlaylistEdits = { _, _ -> },
            onPlaySongs = { _, _ -> },
            onShuffleSongs = { _, _ -> },
            onPlaySearchResults = {},
            onShuffleSearchResults = {},
            onPlayPlaylist = {},
            onShufflePlaylistSongs = { _, _ -> },
            onAddToExistingPlaylist = { _, _ -> },
            onCreatePlaylistFromSongs = { _, _ -> null },
            onToggleFavorite = {},
            onToggleFlag = {},
            onOpenSongPlaylists = {},
            onToggleSongInPlaylist = { _, _ -> },
            onConfirmSongPlaylistsChanges = {},
            onCancelSongPlaylistsDialog = {},
            nowPlayingArt = null,
            showPlaylistSaveFolderPrompt = false,
            onDismissPlaylistSaveFolderPrompt = {},
            onSetPlaylistSaveFolderNow = {},
            onOpenSettings = {}
        )
    }

    private companion object {
        const val PORTRAIT_PHONE = "w411dp-h891dp-xhdpi"
        const val LANDSCAPE_PHONE = "w832dp-h384dp-land-xhdpi"
    }
}
