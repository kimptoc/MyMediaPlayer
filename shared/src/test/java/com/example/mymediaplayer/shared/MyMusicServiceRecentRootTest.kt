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
    private val controllers = mutableListOf<org.robolectric.android.controller.ServiceController<MyMusicService>>()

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
        service = newService()
        songs.forEach { service.mediaCacheService.addFile(it) }
        registerPlayableSongs(service)
    }

    @After
    fun reset() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
        controllers.forEach { runCatching { it.destroy() } }
    }

    private fun destroy(target: MyMusicService) {
        val controller = controllers.first { it.get() === target }
        controller.destroy()
        controllers.remove(controller)
    }

    private fun newService(): MyMusicService =
        Robolectric.buildService(MyMusicService::class.java).also { controllers += it }.create().get()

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
        assertEquals(CarIcon.TRACK.uri(restarted), items[0].description.iconUri)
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
        // The full tags and artwork arrive later and end by refreshing the notification; with no
        // player that must post nothing. (Under Robolectric the artwork lookup never finishes, so
        // that step is driven directly.)
        restarted.refreshNotificationAfterMetadata()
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
    fun prepare_isOfferedOnlyBeforeAnyState() {
        val none = service.resolvePlaybackActions(PlaybackStateCompat.STATE_NONE, 5, 2, canSeek = false)
        val paused = service.resolvePlaybackActions(PlaybackStateCompat.STATE_PAUSED, 5, 2, canSeek = false)
        val playing = service.resolvePlaybackActions(PlaybackStateCompat.STATE_PLAYING, 5, 2, canSeek = true)

        assertNotEquals(0L, none and PlaybackStateCompat.ACTION_PREPARE)
        assertEquals(0L, paused and PlaybackStateCompat.ACTION_PREPARE)
        assertEquals(0L, playing and PlaybackStateCompat.ACTION_PREPARE)
    }

    @Test
    fun stoppingTheRestoredSong_keepsItsSavedPosition() = runBlocking {
        val restarted = restartAfterPlayingThirdSong(positionMs = 400)
        restarted.onLibraryLoaded()
        idle()

        restarted.handleStopForTesting()
        idle()

        val again = restart(from = restarted)
        assertEquals(400L, again.pendingResumePositionForTesting())
    }

    // The come-back-tomorrow case: the process dies after the library loaded, before any Play.
    @Test
    fun savedPosition_survivesTheLibraryLoadingAndARestart() = runBlocking {
        val restarted = restartAfterPlayingThirdSong(positionMs = 400)
        restarted.onLibraryLoaded()
        idle()
        // An orderly shutdown (app closed, unbound) saves the snapshot once more.
        destroy(restarted)

        val again = restart(from = restarted)

        assertEquals(400L, again.pendingResumePositionForTesting())
    }

    @Test
    fun savedPosition_survivesClosingWhileTheSongIsStillPreparing() = runBlocking {
        val restarted = restartAfterPlayingThirdSong(positionMs = 400)
        restarted.onLibraryLoaded()
        idle()
        // Song 3 takes 5 s to prepare; idle() doesn't advance the clock, so it is still
        // preparing when the app closes.
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(restarted, Uri.parse(songs[2].uriString)),
            ShadowMediaPlayer.MediaInfo(1000, 5000)
        )
        restarted.handlePlayForTesting()
        idle()
        assertEquals(songs[2].uriString, restarted.currentMediaIdForTesting())
        destroy(restarted)

        val again = restart(from = restarted)

        assertEquals(400L, again.pendingResumePositionForTesting())
    }

    @Test
    fun prepare_isOfferedAtStart() {
        val state = MediaControllerCompat(service, service.sessionToken!!).playbackState

        assertEquals(PlaybackStateCompat.STATE_NONE, state?.state)
        assertNotEquals(0L, state!!.actions and PlaybackStateCompat.ACTION_PREPARE)
    }

    @Test
    fun recentItem_mediaStoreUriBeforeTheLibraryLoads_isLastPlayed() {
        val track = MediaFileInfo(
            uriString = "content://media/external/audio/media/1234",
            displayName = "content://media/external/audio/media/1234",
            sizeBytes = 0L,
            title = "content://media/external/audio/media/1234"
        )
        val field = MyMusicService::class.java.getDeclaredField("currentFileInfo").apply { isAccessible = true }
        field.set(service, track)
        MyMusicService::class.java.getDeclaredField("currentMediaId").apply { isAccessible = true }
            .set(service, track.uriString)

        assertEquals("Last played", service.buildRecentItems().single().description.title.toString())
    }

    @Test
    fun recentItem_fileNamedWithDigits_keepsItsName() {
        val uri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2F1989.mp3"
        val track = MediaFileInfo(uriString = uri, displayName = uri, sizeBytes = 0L, title = uri)
        MyMusicService::class.java.getDeclaredField("currentFileInfo").apply { isAccessible = true }.set(service, track)
        MyMusicService::class.java.getDeclaredField("currentMediaId").apply { isAccessible = true }.set(service, uri)

        assertEquals("1989", service.buildRecentItems().single().description.title.toString())
    }

    @Test
    fun recentItem_beforeTheLibraryLoads_isNamedFromTheFile() {
        restartAfterPlayingThirdSong()
        MyMusicService.clearPrefsCacheForTesting()
        // A fresh process whose library hasn't loaded: the saved song is only a URI.
        val cold = newService()

        val items = cold.buildRecentItems()

        assertEquals(1, items.size)
        assertEquals("song3", items[0].description.title.toString())
        assertNotNull(items[0].description.iconUri)
    }

    /** Plays the list, moves to the third song, stops, and starts a fresh service from the snapshot. */
    private fun restartAfterPlayingThirdSong(positionMs: Int = 0): MyMusicService {
        playUiList()
        repeat(2) {
            service.handleSkipToNextForTesting()
            idle()
        }
        if (positionMs > 0) {
            service.handleSeekToForTesting(positionMs.toLong())
            idle()
        }
        service.handleStopForTesting()
        idle()
        return restart()
    }

    /**
     * A fresh service over the saved snapshot, with the library in its cache. Its onCreate ran
     * the restore before the library was there, so the queue is still pending until
     * onLibraryLoaded.
     */
    private fun restart(from: MyMusicService = service): MyMusicService {
        val notifications = from.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notifications.cancelAll()
        MyMusicService.clearPrefsCacheForTesting()
        val restarted = newService()
        songs.forEach { restarted.mediaCacheService.addFile(it) }
        registerPlayableSongs(restarted)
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
