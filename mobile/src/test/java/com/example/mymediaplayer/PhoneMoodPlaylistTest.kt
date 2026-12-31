package com.example.mymediaplayer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.MediaFileInfo
import com.example.mymediaplayer.shared.Mood
import com.example.mymediaplayer.shared.MoodScore
import com.example.mymediaplayer.shared.PlaylistInfo
import com.example.mymediaplayer.shared.moodKeyOf
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

// #578: the phone fills the mood playlists by the same rules as the car.
@RunWith(RobolectricTestRunner::class)
class PhoneMoodPlaylistTest {

    private fun song(title: String, genre: String) = MediaFileInfo(
        uriString = "content://test/$title", displayName = title, sizeBytes = 1L,
        title = title, artist = "Band", album = "Album", genre = genre
    )

    @Test
    fun moodPlaylists_useScoresThenGenreAndLeaveOutWorship() {
        val rated = song("Rated", "Rock")
        val ambient = song("Drift", "Ambient")
        val happy = song("Sunny", "Pop")
        val hymn = song("Abide With Me", "Hymns")
        val app = ApplicationProvider.getApplicationContext<Application>()
        clearPrefs(app)
        val viewModel = MainViewModel(app)
        seedUiState(
            viewModel,
            MainUiState(
                scan = ScanState(scannedFiles = listOf(rated, ambient, happy, hymn), lastScanLimit = 10),
                isPreferencesLoading = false,
                moodScores = mapOf(moodKeyOf(rated) to MoodScore(90, 60), moodKeyOf(happy) to MoodScore(60, 90), moodKeyOf(hymn) to MoodScore(10, 60))
            )
        )

        viewModel.selectPlaylist(PlaylistInfo(MainViewModel.smartUriOf(Mood.ENERGY), "Energy.m3u"))
        assertEquals(listOf(rated), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.selectPlaylist(PlaylistInfo(MainViewModel.smartUriOf(Mood.CALM), "Calm.m3u"))
        assertEquals(listOf(ambient), viewModel.uiState.value.playlist.playlistSongs)

        viewModel.selectPlaylist(PlaylistInfo(MainViewModel.smartUriOf(Mood.HAPPY), "Happy.m3u"))
        assertEquals(listOf(happy), viewModel.uiState.value.playlist.playlistSongs)
    }
}
