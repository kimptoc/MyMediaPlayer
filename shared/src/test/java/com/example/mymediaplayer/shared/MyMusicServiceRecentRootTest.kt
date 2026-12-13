package com.example.mymediaplayer.shared

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.Process
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.MediaBrowserServiceCompat.BrowserRoot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/**
 * #541: Android's "what were you last playing" root, the restored song shown before Play,
 * and prepare support.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceRecentRootTest {

    private lateinit var service: MyMusicService

    private val songs = (1..5).map {
        MediaFileInfo(
            uriString = "content://test/song$it",
            displayName = "song$it.mp3",
            sizeBytes = 1L,
            title = "Song $it"
        )
    }

    private val recentHints = Bundle().apply { putBoolean(BrowserRoot.EXTRA_RECENT, true) }

    @Before
    fun setup() {
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
        service = Robolectric.buildService(MyMusicService::class.java).create().get()
        songs.forEach { service.mediaCacheService.addFile(it) }
        registerPlayableSongs(service)
    }

    @After
    fun reset() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
    }

    @Test
    fun recentRoot_withNothingSaved_isNull() {
        assertNull(service.onGetRoot("com.android.systemui", Process.myUid(), recentHints))
    }

    @Test
    fun recentRoot_afterPlaying_offersTheSongToResume() {
        val restarted = restartAfterPlayingThirdSong()

        val root = restarted.onGetRoot("com.android.systemui", Process.myUid(), recentHints)

        assertNotNull(root)
        assertEquals(MyMusicService.RECENT_ROOT_ID, root!!.rootId)
        assertTrue(root.extras!!.getBoolean(BrowserRoot.EXTRA_RECENT))
        val items = restarted.buildRecentItems()
        assertEquals(1, items.size)
        assertEquals(MyMusicService.RECENT_ITEM_PREFIX + songs[2].uriString, items[0].mediaId)
        assertEquals("Song 3", items[0].description.title.toString())
        assertTrue(items[0].isPlayable)
    }

    @Test
    fun recentRoot_afterQueueFinished_isNull() {
        playUiList()
        repeat(songs.lastIndex) {
            service.handleSkipToNextForTesting()
            idle()
        }
        service.onTrackCompletedForTesting()
        idle()

        val restarted = restart()

        assertNull(restarted.onGetRoot("com.android.systemui", Process.myUid(), recentHints))
    }

    @Test
    fun restoredSong_isShownPaused_withoutANotification() = runBlocking {
        val restarted = restartAfterPlayingThirdSong()

        restarted.onLibraryLoaded()
        idle()

        val controller = MediaControllerCompat(restarted, restarted.sessionToken!!)
        assertEquals(PlaybackStateCompat.STATE_PAUSED, controller.playbackState?.state)
        // Robolectric's session doesn't hand metadata on to controllers; read what was published.
        assertEquals("Song 3", restarted.lastMetadataForTesting()?.getString(MediaMetadataCompat.METADATA_KEY_TITLE))
        val notifications = restarted.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertEquals(0, shadowOf(notifications).allNotifications.size)
    }

    @Test
    fun playingTheRecentItem_resumesTheSavedQueue() = runBlocking {
        val restarted = restartAfterPlayingThirdSong()
        restarted.onLibraryLoaded()
        idle()

        MediaControllerCompat(restarted, restarted.sessionToken!!).transportControls
            .playFromMediaId(MyMusicService.RECENT_ITEM_PREFIX + songs[2].uriString, null)
        idle()

        assertEquals(songs[2].uriString, restarted.currentMediaIdForTesting())
        assertEquals(2, restarted.currentQueueIndexForTesting())
        // Resumed the queue, not replaced it with the one song.
        assertEquals(songs.map { it.uriString }, restarted.currentPlaylistQueue().map { it.uriString })
    }

    @Test
    fun prepare_isOfferedWhenNotPlaying() {
        val paused = service.resolvePlaybackActions(PlaybackStateCompat.STATE_PAUSED, 5, 2, canSeek = false)
        val playing = service.resolvePlaybackActions(PlaybackStateCompat.STATE_PLAYING, 5, 2, canSeek = true)

        assertNotEquals(0L, paused and PlaybackStateCompat.ACTION_PREPARE)
        assertEquals(0L, playing and PlaybackStateCompat.ACTION_PREPARE)
    }

    /** Plays the list, moves to the third song, stops, and starts a fresh service from the snapshot. */
    private fun restartAfterPlayingThirdSong(): MyMusicService {
        playUiList()
        repeat(2) {
            service.handleSkipToNextForTesting()
            idle()
        }
        service.handleStopForTesting()
        idle()
        return restart()
    }

    private fun restart(): MyMusicService {
        val notifications = service.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifications.cancelAll()
        MyMusicService.clearPrefsCacheForTesting()
        val restarted = Robolectric.buildService(MyMusicService::class.java).create().get()
        songs.forEach { restarted.mediaCacheService.addFile(it) }
        registerPlayableSongs(restarted)
        restarted.restorePlaybackSnapshot()
        return restarted
    }

    private fun playUiList() {
        service.playProvidedUriListForTesting(songs.map { it.uriString }, false, "Test list")
        idle()
    }

    private fun registerPlayableSongs(target: MyMusicService) {
        songs.forEach {
            ShadowMediaPlayer.addMediaInfo(
                DataSource.toDataSource(target, Uri.parse(it.uriString)),
                ShadowMediaPlayer.MediaInfo(1000, 0)
            )
        }
    }

    private fun idle() {
        shadowOf(Looper.getMainLooper()).idle()
    }
}
