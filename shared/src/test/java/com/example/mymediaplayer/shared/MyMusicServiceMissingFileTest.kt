package com.example.mymediaplayer.shared

import android.net.Uri
import android.os.Looper
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import kotlinx.coroutines.Dispatchers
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
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit

/** #535: songs whose files have gone are re-linked or skipped quietly, not counted as errors. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceMissingFileTest {

    private val missingUris = mutableSetOf<String>()

    @Before
    fun setup() {
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        MyMusicService.isFileMissing = { _, uri -> uri.toString() in missingUris }
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
    }

    @After
    fun reset() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
        MyMusicService.isFileMissing = { _, _ -> false }
    }

    @Test
    fun missingSongs_areDroppedFromQueue_andPlaybackMovesOn() {
        val service = newService()
        val missing = (1..5).map { track("content://media/external/audio/media/$it", "gone$it.mp3") }
        val present = track("content://media/external/audio/media/99", "here.mp3")
        missing.forEach { markMissing(service, it) }
        markPlayable(service, present)
        setQueue(service, missing + present, index = 0)

        playTrack(service, missing[0])
        shadowOf(Looper.getMainLooper()).idle()

        // More missing songs than the error budget allows, yet it reached the playable one.
        assertEquals(listOf(present), queue(service))
        assertEquals(0, queueIndex(service))
        assertEquals(present.uriString, currentMediaId(service))
        assertEquals(0, field<Int>(service, "consecutivePlaybackErrors"))
        assertEquals(PlaybackStateCompat.STATE_PLAYING, state(service))
    }

    @Test
    fun spokenNoticeThatNeverFinishes_stillMovesOnAfterItsTimeout() {
        val service = newService()
        val gone = track("content://media/external/audio/media/1", "gone.mp3")
        val next = track("content://media/external/audio/media/2", "next.mp3")
        markMissing(service, gone)
        markPlayable(service, next, durationMs = 120_000)
        setQueue(service, listOf(gone, next), index = 0)
        // Voice intros on, with a TTS engine that never reports finishing.
        setField(service, "trackVoiceIntroEnabled", true)
        setField(service, "textToSpeech", android.speech.tts.TextToSpeech(service) {})
        setField(service, "ttsReady", true)

        playTrack(service, gone)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(gone.uriString, currentMediaId(service))

        // The announcement's own timeout fires.
        shadowOf(Looper.getMainLooper()).idleFor(21, TimeUnit.SECONDS)

        assertEquals(next.uriString, currentMediaId(service))
        // The next song's own intro stalls the same way; once it times out, the song plays.
        shadowOf(Looper.getMainLooper()).idleFor(21, TimeUnit.SECONDS)
        assertEquals(PlaybackStateCompat.STATE_PLAYING, state(service))
    }

    @Test
    fun pauseWhileMovingOn_cancelsTheMove_andPlayResumesTheNextSong() {
        val service = newService()
        val gone = track("content://media/external/audio/media/1", "gone.mp3")
        val next = track("content://media/external/audio/media/2", "next.mp3")
        markMissing(service, gone)
        markPlayable(service, next)
        setQueue(service, listOf(gone, next), index = 0)

        playTrack(service, gone)
        assertTrue(service.isGapWakeLockHeldForTesting())
        assertTrue(service.hasAudioFocusRequestForTesting())
        service.handlePauseForTesting()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(gone.uriString, currentMediaId(service))
        assertEquals(PlaybackStateCompat.STATE_PAUSED, state(service))
        assertFalse(service.isGapWakeLockHeldForTesting())
        assertFalse(service.hasAudioFocusRequestForTesting())

        service.handlePlayForTesting()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(next.uriString, currentMediaId(service))
    }

    @Test
    fun allRemainingMissing_stopsWithError() {
        val service = newService()
        val a = track("content://media/external/audio/media/1", "a.mp3")
        val b = track("content://media/external/audio/media/2", "b.mp3")
        markMissing(service, a)
        markMissing(service, b)
        setQueue(service, listOf(a, b), index = 0)

        playTrack(service, a)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PlaybackStateCompat.STATE_ERROR, state(service))
        assertEquals(emptyList<MediaFileInfo>(), queue(service))
    }

    @Test
    fun missingSong_withOneReSyncedCopy_playsTheCopy() {
        val service = newService()
        val old = track("content://media/external/audio/media/1", "Dirt Cheap.m4a")
        val copy = track("content://media/external/audio/media/200", "Dirt Cheap.m4a")
        val other = track("content://media/external/audio/media/2", "other.mp3")
        service.mediaCacheService.addFile(copy)
        markMissing(service, old)
        markPlayable(service, copy)
        markPlayable(service, other)
        setQueue(service, listOf(old, other), index = 0)

        playTrack(service, old)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(copy, other), queue(service))
        assertEquals(copy.uriString, currentMediaId(service))
    }

    @Test
    fun missingSong_withTwoPossibleCopies_isSkipped() {
        val service = newService()
        val old = track("content://media/external/audio/media/1", "01 Intro.mp3")
        service.mediaCacheService.addFile(track("content://media/external/audio/media/300", "01 Intro.mp3"))
        service.mediaCacheService.addFile(track("content://media/external/audio/media/301", "01 Intro.mp3"))
        val next = track("content://media/external/audio/media/2", "next.mp3")
        markMissing(service, old)
        markPlayable(service, next)
        setQueue(service, listOf(old, next), index = 0)

        playTrack(service, old)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(next), queue(service))
        assertEquals(next.uriString, currentMediaId(service))
    }

    @Test
    fun reSyncedCopyAlsoMissing_isNotRetried_andSongIsSkipped() {
        val service = newService()
        val old = track("content://media/external/audio/media/1", "song.mp3")
        val copy = track("content://media/external/audio/media/200", "song.mp3")
        val next = track("content://media/external/audio/media/2", "next.mp3")
        service.mediaCacheService.addFile(old)
        service.mediaCacheService.addFile(copy)
        markMissing(service, old)
        markMissing(service, copy)
        markPlayable(service, next)
        setQueue(service, listOf(old, next), index = 0)

        playTrack(service, old)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(next), queue(service))
        assertEquals(next.uriString, currentMediaId(service))
    }

    @Test
    fun fileNotFoundFromThePlayer_isTreatedAsMissing() {
        val service = newService()
        val gone = track("content://media/external/audio/media/1", "gone.mp3")
        val next = track("content://media/external/audio/media/2", "next.mp3")
        ShadowMediaPlayer.addException(
            DataSource.toDataSource(service, Uri.parse(gone.uriString)),
            FileNotFoundException("No item at ${gone.uriString}")
        )
        markPlayable(service, next)
        setQueue(service, listOf(gone, next), index = 0)

        playTrack(service, gone)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(listOf(next), queue(service))
        assertEquals(next.uriString, currentMediaId(service))
    }

    @Test
    fun missingSongOffTheQueue_thatStopsPlayback_clearsTheRun() {
        val service = newService()
        val gone = track("content://media/external/audio/media/1", "gone.mp3")
        markMissing(service, gone)
        // Played on its own, not from the queue, so the normal error path stops playback.
        setQueue(service, emptyList(), index = -1)
        setField(service, "consecutivePlaybackErrors", 2)
        // As left by an earlier announced run, so the reset below has something to clear.
        setField(service, "missingNoticeGiven", true)

        playTrack(service, gone)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(PlaybackStateCompat.STATE_ERROR, state(service))
        assertEquals(emptySet<String>(), field<Set<String>>(service, "missingRunUris"))
        assertFalse(field<Boolean>(service, "missingNoticeGiven"))
    }

    @Test
    fun otherReadErrors_stillCountAsPlaybackErrors() {
        val service = newService()
        val broken = track("content://media/external/audio/media/1", "broken.mp3")
        val next = track("content://media/external/audio/media/2", "next.mp3")
        ShadowMediaPlayer.addException(
            DataSource.toDataSource(service, Uri.parse(broken.uriString)),
            java.io.IOException("unreadable")
        )
        markPlayable(service, next)
        setQueue(service, listOf(broken, next), index = 0)

        playTrack(service, broken)
        // Counted before the next song prepares and resets the count.
        assertEquals(1, field<Int>(service, "consecutivePlaybackErrors"))
        shadowOf(Looper.getMainLooper()).idle()

        // Not missing, so it stays in the queue and the existing error skip applies.
        assertEquals(listOf(broken, next), queue(service))
        assertEquals(1, queueIndex(service))
    }

    private fun newService(): MyMusicService =
        Robolectric.buildService(MyMusicService::class.java).create().get()

    private fun track(uri: String, name: String) =
        MediaFileInfo(uriString = uri, displayName = name, sizeBytes = 1L)

    // As on a device: MediaPlayer reports a bare IOException, and the provider has no file.
    private fun markMissing(service: MyMusicService, file: MediaFileInfo) {
        missingUris += file.uriString
        ShadowMediaPlayer.addException(
            DataSource.toDataSource(service, Uri.parse(file.uriString)),
            java.io.IOException("setDataSource failed.: status=0x80000000")
        )
    }

    private fun markPlayable(service: MyMusicService, file: MediaFileInfo, durationMs: Int = 1000) {
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(service, Uri.parse(file.uriString)),
            ShadowMediaPlayer.MediaInfo(durationMs, 0)
        )
    }

    private fun playTrack(service: MyMusicService, file: MediaFileInfo) {
        val method = MyMusicService::class.java.getDeclaredMethod("playTrack", MediaFileInfo::class.java)
        method.isAccessible = true
        method.invoke(service, file)
    }

    private fun setQueue(service: MyMusicService, tracks: List<MediaFileInfo>, index: Int) {
        setField(service, "playlistQueue", tracks)
        setField(service, "currentQueueIndex", index)
    }

    private fun queue(service: MyMusicService): List<MediaFileInfo> = field(service, "playlistQueue")
    private fun queueIndex(service: MyMusicService): Int = field(service, "currentQueueIndex")
    private fun currentMediaId(service: MyMusicService): String? = field(service, "currentMediaId")

    private fun state(service: MyMusicService): Int? =
        MediaControllerCompat(service, service.sessionToken!!).playbackState?.state

    @Suppress("UNCHECKED_CAST")
    private fun <T> field(service: MyMusicService, name: String): T {
        val f = MyMusicService::class.java.getDeclaredField(name)
        f.isAccessible = true
        return f.get(service) as T
    }

    private fun setField(service: MyMusicService, name: String, value: Any?) {
        val f = MyMusicService::class.java.getDeclaredField(name)
        f.isAccessible = true
        f.set(service, value)
    }
}
