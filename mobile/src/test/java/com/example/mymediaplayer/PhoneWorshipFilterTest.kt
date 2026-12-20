package com.example.mymediaplayer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.LibraryHiding
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.bucketGenre
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// #548: the phone hides hymns and worship songs from its main lists, as the service does.
@RunWith(RobolectricTestRunner::class)
class PhoneWorshipFilterTest {

    private val song = MediaFileInfo(
        uriString = "content://test/song", displayName = "Song", sizeBytes = 1L,
        title = "Song", artist = "Band", album = "Loud", genre = "Rock", addedAtMs = 1L
    )
    private val hymn = MediaFileInfo(
        uriString = "content://test/hymn", displayName = "Hymn", sizeBytes = 1L,
        title = "Abide With Me", artist = "Choir", album = "Evening", genre = "Hymns", addedAtMs = 2L
    )
    private val carol = MediaFileInfo(
        uriString = "content://test/carol", displayName = "Carol", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Carols", genre = "Christmas", addedAtMs = 3L
    )
    private val files = listOf(song, hymn, carol)

    @Test
    fun libraryMusicFiles_leaveOutEachKindOnlyWhileItIsHidden() {
        assertEquals(listOf(song, carol), libraryMusicFilesOf(files, LibraryHiding(worship = true)))
        assertEquals(listOf(song), libraryMusicFilesOf(files, LibraryHiding(christmas = true, worship = true)))
    }

    @Test
    fun genreCounts_leaveOutHiddenWorshipSongs() {
        assertEquals(
            mapOf(bucketGenre("Rock") to 1, bucketGenre("Christmas") to 1),
            buildGenreCounts(libraryFilesOf(files, LibraryHiding(worship = true)))
        )
    }

    @Test
    fun hiddenWorshipSongs_leaveSmartPlaylistsButStayInTheWorshipPlaylistAndSearch() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(scan = ScanState(scannedFiles = files, lastScanLimit = 10), isPreferencesLoading = false)
        )
        viewModel.setHideWorship(true)
        assertTrue(viewModel.uiState.value.hiding.worship)

        viewModel.selectPlaylist(PlaylistInfo(uriString = MainViewModel.SMART_RECENTLY_ADDED, displayName = "r.m3u"))
        assertEquals(listOf(carol, song), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.selectPlaylist(PlaylistInfo(uriString = MainViewModel.SMART_WORSHIP, displayName = "w.m3u"))
        assertEquals(listOf(hymn), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.clearSelectedPlaylist()
        viewModel.updateSearchQuery("abide")
        assertEquals(listOf(hymn), viewModel.uiState.value.search.searchResults)
    }

    @Test
    fun hidingWorship_keepsTheChristmasSetting() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(scan = ScanState(scannedFiles = files, lastScanLimit = 10), isPreferencesLoading = false)
        )
        viewModel.setHideChristmas(true)
        viewModel.setHideWorship(true)
        assertEquals(LibraryHiding(christmas = true, worship = true), viewModel.uiState.value.hiding)
        viewModel.setHideWorship(false)
        assertEquals(LibraryHiding(christmas = true), viewModel.uiState.value.hiding)
    }
}
