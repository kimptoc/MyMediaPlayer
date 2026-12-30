package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import android.os.Looper
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/** #585: the service counts every play, and the phone and Android Auto share the counts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlayHistoryTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val controllers = mutableListOf<ServiceController<MyMusicService>>()
    private val songs = (1..3).map {
        MediaFileInfo(uriString = "content://test/$it", displayName = "$it.mp3", sizeBytes = 1L, title = "Song $it")
    }

    @Before
    fun setup() {
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
    }

    @After
    fun reset() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
        controllers.forEach { runCatching { it.destroy() } }
    }

    @Test
    fun eachSongStarted_isCountedOnce_withoutThePhoneApp() {
        val service = startService()
        val before = System.currentTimeMillis()
        play(service)
        awaitCounts(1 to 1)

        service.handlePauseForTesting()
        idle()
        service.handlePlayForTesting()
        idle()
        service.handleSkipToNextForTesting()
        idle()
        // The pause and play didn't count the first song again.
        awaitCounts(1 to 1, 2 to 1)
        assertTrue(PlayHistory.read(context).lastPlayedAt.getValue(songs[1].uriString) >= before)

        assertEquals(
            setOf("Song 1", "Song 2"),
            service.buildMediaItems("smart_playlist:most_played").map { it.description.title.toString() }
                .filter { it.startsWith("Song") }.toSet()
        )
    }

    @Test
    fun songPausedBeforeItStarts_isCountedOnceWhenItPlays() {
        val service = startService()
        service.playProvidedUriListForTesting(songs.map { it.uriString }, shuffle = false, queueTitle = "All Songs")
        service.handlePauseForTesting()
        idle()
        assertEquals(PlaybackStateCompat.STATE_PAUSED, service.state())
        assertEquals(emptyMap<String, Int>(), PlayHistory.read(context).counts)

        service.handlePlayForTesting()
        idle()
        assertEquals(PlaybackStateCompat.STATE_PLAYING, service.state())
        awaitCounts(1 to 1)

        service.handlePauseForTesting()
        idle()
        service.handlePlayForTesting()
        idle()
        service.handleSkipToNextForTesting()
        idle()
        awaitCounts(1 to 1, 2 to 1)
    }

    @Test
    fun repeatingASong_countsEachTime() {
        val service = startService()
        play(service)
        awaitCounts(1 to 1)
        service.setRepeatModeForTesting(PlaybackStateCompat.REPEAT_MODE_ONE)
        service.onTrackCompletedForTesting()
        idle()
        awaitCounts(1 to 2)
    }

    @Test
    fun resumingPartwayAfterARestart_keepsTheCount_butUpdatesTheTime() = runBlocking {
        val first = startService()
        play(first)
        awaitCounts(1 to 1)
        first.handleSeekToForTesting(400)
        idle()
        controllers.removeAt(0).destroy()
        val longAgo = 1_000L
        PlayHistory.record(context, songs[0].uriString, startedPartway = true, now = longAgo)

        MyMusicService.clearPrefsCacheForTesting()
        val restarted = startService()
        restarted.onLibraryLoaded()
        assertEquals(400L, restarted.pendingResumePositionForTesting())
        restarted.handlePlayForTesting()
        idle()

        await { PlayHistory.read(context).lastPlayedAt[songs[0].uriString] != longAgo }
        assertEquals(mapOf(songs[0].uriString to 1), PlayHistory.read(context).counts)
    }

    @Test
    fun historyInTheOldServiceSettings_keepsTheHigherCountAndLaterTime() {
        val old = context.getSharedPreferences("old_service_settings", Context.MODE_PRIVATE)
        old.edit().putString("play_counts", "a\t5\nold\t2").putString("last_played_at", "a\t10\nold\t20")
            .putString("other", "kept").commit()
        phoneSettings().edit().putString("play_counts", "a\t3\nnew\t1").putString("last_played_at", "a\t30\nnew\t40").commit()

        PlayHistory.moveFrom(old, context)

        val expected = PlayHistory(
            counts = mapOf("a" to 5, "old" to 2, "new" to 1),
            lastPlayedAt = mapOf("a" to 30L, "old" to 20L, "new" to 40L)
        )
        assertEquals(expected, PlayHistory.read(context))
        assertFalse(old.contains("play_counts"))
        assertFalse(old.contains("last_played_at"))
        assertEquals("kept", old.getString("other", null))

        PlayHistory.moveFrom(old, context)
        assertEquals(expected, PlayHistory.read(context))
    }

    @Test
    @Config(
        sdk = [34],
        shadows = [
            EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences::class,
            EncryptedPrefsManagerTest.ShadowMasterKeyBuilder::class
        ]
    )
    fun startingTheService_bringsItsOldCopyBackToThePhones() {
        EncryptedPrefsManager.createOrGet(context, "mymediaplayer_prefs_encrypted")!!.edit()
            .putBoolean("migration_completed", true).putString("play_counts", "a\t2").commit()
        phoneSettings().edit().putString("play_counts", "a\t7").commit()

        startService()

        assertEquals(mapOf("a" to 7), PlayHistory.read(context).counts)
        assertFalse(MyMusicService.getPrefs(context).contains("play_counts"))
    }

    @Test
    fun damagedLines_areSkipped() {
        phoneSettings().edit().putString("play_counts", "a\t2\nnonsense\nb\tx\n\t4\nc\t0")
            .putString("last_played_at", "a\t-1\nb\t9").commit()
        assertEquals(PlayHistory(mapOf("a" to 2), mapOf("b" to 9L)), PlayHistory.read(context))
    }

    private fun MyMusicService.state() = MediaControllerCompat(this, sessionToken!!).playbackState.state

    private fun phoneSettings() = context.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE)

    private fun startService(): MyMusicService {
        val controller = Robolectric.buildService(MyMusicService::class.java).create()
        controllers += controller
        val service = controller.get()
        idle()
        songs.forEach {
            service.mediaCacheService.addFile(it)
            ShadowMediaPlayer.addMediaInfo(
                DataSource.toDataSource(service, Uri.parse(it.uriString)), ShadowMediaPlayer.MediaInfo(1000, 0)
            )
        }
        return service
    }

    private fun play(service: MyMusicService) {
        service.playProvidedUriListForTesting(songs.map { it.uriString }, shuffle = false, queueTitle = "All Songs")
        idle()
    }

    private fun awaitCounts(vararg expected: Pair<Int, Int>) {
        val counts = expected.associate { (song, count) -> "content://test/$song" to count }
        await { PlayHistory.read(context).counts == counts }
        assertEquals(counts, PlayHistory.read(context).counts)
    }

    // Plays are recorded on a background thread.
    private fun await(done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            idle()
        }
        assertTrue("timed out: ${PlayHistory.read(context)}", done())
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
