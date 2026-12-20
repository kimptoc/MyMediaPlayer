package com.example.mymediaplayer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.MediaCacheService
import com.example.mymediaplayer.shared.LibraryHiding
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.PODCAST_GENRE
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.bucketGenre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// #546: the phone hides Christmas songs from its main lists, as the service does.
@RunWith(RobolectricTestRunner::class)
class PhoneChristmasFilterTest {

    private val song = MediaFileInfo(
        uriString = "content://test/song", displayName = "Song", sizeBytes = 1L,
        title = "Song", artist = "Band", album = "Loud", genre = "Rock", addedAtMs = 1L
    )
    private val carol = MediaFileInfo(
        uriString = "content://test/carol", displayName = "Carol", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Carols", genre = "Christmas", addedAtMs = 2L
    )
    private val podcast = MediaFileInfo(
        uriString = "content://test/podcast", displayName = "Episode", sizeBytes = 1L,
        title = "Christmas Special", genre = "Podcast", isPodcast = true
    )
    private val files = listOf(song, carol, podcast)

    @Test
    fun libraryMusicFiles_leaveOutChristmasSongsOnlyWhileHidden() {
        assertEquals(listOf(song, carol), libraryMusicFilesOf(files, LibraryHiding.NONE))
        assertEquals(listOf(song), libraryMusicFilesOf(files, LibraryHiding(christmas = true)))
    }

    @Test
    fun genreCounts_leaveOutHiddenChristmasSongsButKeepPodcasts() {
        assertEquals(
            mapOf(bucketGenre("Rock") to 1, PODCAST_GENRE to 1),
            buildGenreCounts(libraryFilesOf(files, LibraryHiding(christmas = true)))
        )
    }

    @Test
    fun hiddenChristmasSongs_leaveSmartPlaylistsButStayInTheChristmasPlaylistAndSearch() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(scan = ScanState(scannedFiles = files, lastScanLimit = 10), isPreferencesLoading = false)
        )
        viewModel.setHideChristmas(true)
        assertTrue(viewModel.uiState.value.hiding.christmas)

        viewModel.selectPlaylist(PlaylistInfo(uriString = MainViewModel.SMART_RECENTLY_ADDED, displayName = "r.m3u"))
        assertEquals(listOf(song), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.selectPlaylist(PlaylistInfo(uriString = MainViewModel.SMART_CHRISTMAS, displayName = "c.m3u"))
        assertEquals(listOf(carol), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.clearSelectedPlaylist()
        viewModel.updateSearchQuery("silent")
        assertEquals(listOf(carol), viewModel.uiState.value.search.searchResults)
    }

    @Test
    fun showingThemAgain_reloadsListsThatWereEmptyBecauseEverySongWasHidden() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(scan = ScanState(scannedFiles = listOf(carol), lastScanLimit = 10), isPreferencesLoading = false)
        )
        val cacheField = viewModel.javaClass.getDeclaredField("mediaCacheService")
        cacheField.isAccessible = true
        val cache = cacheField.get(viewModel) as MediaCacheService
        cache.addAllFiles(listOf(carol))
        viewModel.setHideChristmas(true)
        viewModel.selectTab(LibraryTab.Albums)
        // Every list is empty once loaded, as the only song is hidden.
        waitFor { cache.hasAlbumArtistIndexes() && !viewModel.uiState.value.library.isMetadataLoading }
        val loaded = viewModel.uiState.value.library
        assertEquals(emptyList<String>(), loaded.albums + loaded.genres + loaded.artists)

        viewModel.setHideChristmas(false)
        waitFor { viewModel.uiState.value.library.albums == listOf("Carols") }
    }

    private fun waitFor(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!condition()) {
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            check(System.currentTimeMillis() < deadline) { "timed out" }
            Thread.sleep(10)
        }
    }

    @Test
    fun showingThemAgain_putsThemBackInSmartPlaylists() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(scan = ScanState(scannedFiles = files, lastScanLimit = 10), isPreferencesLoading = false)
        )
        viewModel.setHideChristmas(true)
        viewModel.selectPlaylist(PlaylistInfo(uriString = MainViewModel.SMART_RECENTLY_ADDED, displayName = "r.m3u"))
        viewModel.setHideChristmas(false)
        assertEquals(listOf(carol, song), viewModel.uiState.value.playlist.playlistSongs)
    }
}
