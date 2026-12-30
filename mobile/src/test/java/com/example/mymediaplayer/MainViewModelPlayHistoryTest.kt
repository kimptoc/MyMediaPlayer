package com.example.mymediaplayer

import android.app.Application
import android.os.Looper
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.PlayHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** #585: the phone app shows the plays the service records, and doesn't count any itself. */
@RunWith(RobolectricTestRunner::class)
class MainViewModelPlayHistoryTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val prefs = app.getSharedPreferences("mymediaplayer_prefs", Application.MODE_PRIVATE)

    @Test
    fun playsRecordedWhileTheAppIsOpen_showStraightAway() {
        prefs.edit().putString("play_counts", "a\t1").putString("last_played_at", "a\t10").commit()
        val viewModel = MainViewModel(app)
        await { !viewModel.uiState.value.isPreferencesLoading }
        assertEquals(mapOf("a" to 1), viewModel.uiState.value.playCounts)

        // As the service does when a song starts, in the car or not.
        prefs.edit().putString("play_counts", "a\t2").putString("last_played_at", "a\t20").commit()

        await { viewModel.uiState.value.playCounts == mapOf("a" to 2) }
        assertEquals(mapOf("a" to 20L), viewModel.uiState.value.lastPlayedAt)
    }

    @Test
    fun openingTheAppPartwayThroughASong_doesNotCountIt() {
        prefs.edit().putString("play_counts", "a\t1").commit()
        val viewModel = MainViewModel(app)
        await { !viewModel.uiState.value.isPreferencesLoading }

        viewModel.updatePlaybackState(
            state = PlaybackStateCompat.STATE_PLAYING, mediaId = "a", trackName = "A", artistName = null,
            positionMs = 10_000L, positionUpdatedAtElapsedMs = 1_000L, playbackSpeed = 1f, durationMs = 180_000L
        )
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(mapOf("a" to 1), viewModel.uiState.value.playCounts)
        assertEquals(mapOf("a" to 1), PlayHistory.read(app).counts)
    }

    private fun await(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue("timed out", done())
    }
}
