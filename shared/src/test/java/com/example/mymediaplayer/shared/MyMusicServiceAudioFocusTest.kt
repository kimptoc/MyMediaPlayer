package com.example.mymediaplayer.shared

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import java.time.Duration

/**
 * Issue #518: a refused or delayed audio-focus request at a track change must leave the
 * track paused and waiting (retrying, or resuming on AUDIOFOCUS_GAIN), not stop playback
 * with STATE_ERROR.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceAudioFocusTest {

    private lateinit var service: MyMusicService
    private lateinit var audioManager: AudioManager

    private val song1 = MediaFileInfo(
        uriString = "content://test/song1",
        displayName = "song1.mp3",
        sizeBytes = 100L,
        title = "Song One"
    )
    private val song2 = MediaFileInfo(
        uriString = "content://test/song2",
        displayName = "song2.mp3",
        sizeBytes = 200L,
        title = "Song Two"
    )

    @After
    fun resetTagReading() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
    }

    @Before
    fun setup() {
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
        BrowseLog.resetForTesting()
        // Reads each song's tags inline, so it starts as soon as the main looper is idled.
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        service = Robolectric.buildService(MyMusicService::class.java).create().get()
        audioManager = service.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(service, Uri.parse(song1.uriString)),
            ShadowMediaPlayer.MediaInfo(1000, 0)
        )
        ShadowMediaPlayer.addMediaInfo(
            DataSource.toDataSource(service, Uri.parse(song2.uriString)),
            ShadowMediaPlayer.MediaInfo(1000, 0)
        )
        setField("playlistQueue", listOf(song1, song2))
        setField("currentQueueIndex", 1)
    }

    @Test
    fun logsWhatStartedAndStoppedTheMusic() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()
        (getField("audioFocusChangeListener") as AudioManager.OnAudioFocusChangeListener)
            .onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)

        val file = java.io.File(service.cacheDir, "log.txt")
        assertTrue(BrowseLog.get(service).exportTo(file))
        val lines = file.readLines().map { it.substring("2026-12-30 11:32:05.000 ".length) }
        assertEquals(
            listOf(
                "request: play, from unknown", "audio focus requested: granted", "playback state: playing",
                "audio focus changed: lost", "playback state: paused"
            ),
            lines.dropWhile { !it.startsWith("request: play") }
        )
    }

    @Test
    fun losingTheAudioToAnotherApp_isRememberedUntilThisOnePlaysAgain() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()
        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        idleFor(Duration.ofSeconds(5))
        assertFalse(otherAppTookOver())

        // A radio stream takes a while to start.
        shadowOf(audioManager).setIsMusicActive(true)
        idleFor(Duration.ofSeconds(2))
        assertTrue(otherAppTookOver())

        getCallback().onPlay()
        idle()
        assertFalse(otherAppTookOver())
    }

    @Test
    fun losingTheAudioAsTheCarDisconnects_isNotATakeover() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()
        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        idleFor(Duration.ofMinutes(1))
        shadowOf(audioManager).setIsMusicActive(true)
        idleFor(Duration.ofMinutes(1))

        assertFalse(otherAppTookOver())
    }

    @Test
    fun refusedFocus_leavesTrackPausedAndRetries() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        getCallback().onPlay()
        idle()

        assertTrue(service.isAwaitingAudioFocus())
        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())
        assertEquals(song2.uriString, (getField("currentFileInfo") as MediaFileInfo?)?.uriString)
        assertNull(getField("mediaPlayer"))

        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        idleFor(Duration.ofSeconds(3))

        assertFalse(service.isAwaitingAudioFocus())
        assertTrue((getField("mediaPlayer") as MediaPlayer).isPlaying)
    }

    @Test
    fun bluetoothAutoPlay_showsItsNotificationEvenIfTheSongCannotStartYet() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        service.onStartCommand(android.content.Intent(MyMusicService.ACTION_BT_AUTOPLAY), 0, 1)

        assertNotNull(shadowOf(service).lastForegroundNotification)
        // Robolectric doesn't pass on the service's own play request, so make it here.
        getCallback().onPlay()
        idle()
        assertTrue("the song is still waiting", service.isAwaitingAudioFocus())
        assertNull(getField("mediaPlayer"))
    }

    @Test
    fun refusedFocus_stopsRetryingAfterLimit_butPlayStillResumes() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)

        getCallback().onPlay()
        idle()
        idleFor(Duration.ofSeconds(60))

        assertFalse(service.isAwaitingAudioFocus())
        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())

        // Retries have stopped: focus becoming available doesn't start anything by itself.
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        idleFor(Duration.ofSeconds(30))
        assertNull(getField("mediaPlayer"))

        getCallback().onPlay()
        idle()

        assertFalse(service.isAwaitingAudioFocus())
        assertTrue((getField("mediaPlayer") as MediaPlayer).isPlaying)
    }

    @Test
    fun delayedFocus_startsTrackOnFocusGain() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_DELAYED)

        getCallback().onPlay()
        idle()

        assertTrue(service.isAwaitingAudioFocus())
        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())

        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()

        assertFalse(service.isAwaitingAudioFocus())
        assertTrue((getField("mediaPlayer") as MediaPlayer).isPlaying)
    }

    @Test
    fun pauseWhileWaiting_cancelsRetry() {
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        getCallback().onPlay()
        idle()

        getCallback().onPause()
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        idleFor(Duration.ofSeconds(3))

        assertFalse(service.isAwaitingAudioFocus())
        assertNull(getField("mediaPlayer"))
    }

    @Test
    fun pauseWhileResumeAwaitsDelayedFocus_abandonsRequest() {
        val player = MediaPlayer()
        player.setDataSource(service, Uri.parse(song1.uriString))
        player.prepare()
        setField("mediaPlayer", player)
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_DELAYED)

        getCallback().onPlay()
        assertFalse(player.isPlaying)

        getCallback().onPause()

        assertNotNull(shadowOf(audioManager).lastAbandonedAudioFocusRequest)
        assertNull(getField("audioFocusRequest"))
    }

    // #541: a parked video, or any other app, takes the sound while a song's outro is being spoken.
    @Test
    fun focusLostDuringTheOutro_staysPaused_andPlayMovesOn() {
        val voice = playSongOneUntilItsOutro()

        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertTrue(shadowOf(voice).isStopped)
        idleFor(Duration.ofSeconds(60))

        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())
        assertEquals(song1.uriString, service.currentMediaIdForTesting())
        assertNull("mustn't take the sound back", getField("audioFocusRequest"))

        getCallback().onPlay()
        idle()

        assertEquals(song2.uriString, service.currentMediaIdForTesting())
        assertEquals(PlaybackStateCompat.STATE_PLAYING, playbackState())
    }

    @Test
    fun focusLostForAMomentDuringTheOutro_movesOnOnceItsBack() {
        playSongOneUntilItsOutro()

        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        idleFor(Duration.ofSeconds(60))
        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())
        assertEquals(song1.uriString, service.currentMediaIdForTesting())

        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_GAIN)
        idle()

        assertEquals(song2.uriString, service.currentMediaIdForTesting())
        assertEquals(PlaybackStateCompat.STATE_PLAYING, playbackState())
    }

    @Test
    fun skippingWhilePausedInTheOutro_playsTheNextSongOnce() {
        playSongOneUntilItsOutro()
        getCallback().onPause()

        getCallback().onSkipToNext()
        idle()
        assertEquals(song2.uriString, service.currentMediaIdForTesting())

        getCallback().onPause()
        getCallback().onPlay()
        idle()
        assertEquals("resumes, rather than moving on again", song2.uriString, service.currentMediaIdForTesting())
        assertEquals(PlaybackStateCompat.STATE_PLAYING, playbackState())
    }

    @Test
    fun pausedInTheOutro_playStillMovesOnAfterTheServiceRestarts() {
        playSongOneUntilItsOutro()
        getCallback().onPause()
        service.flushQueueWritesForTesting()

        service = Robolectric.buildService(MyMusicService::class.java).create().get()
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()

        assertEquals(song2.uriString, service.currentMediaIdForTesting())
        val player = getField("mediaPlayer") as MediaPlayer
        assertTrue(player.isPlaying)
        assertTrue("starts from the beginning, not where song one ended", player.currentPosition < 500)
    }

    @Test
    fun goingBackDuringTheOutro_carriesOnFromThere() {
        val voice = playSongOneUntilItsOutro()

        getCallback().onSeekTo(200)
        idle()

        assertTrue(shadowOf(voice).isStopped)
        assertEquals(song1.uriString, service.currentMediaIdForTesting())
        assertTrue((getField("mediaPlayer") as MediaPlayer).isPlaying)
        assertEquals(PlaybackStateCompat.STATE_PLAYING, playbackState())
    }

    @Test
    fun goingBackWhilePausedInTheOutro_playsFromThere() {
        playSongOneUntilItsOutro()
        getCallback().onPause()

        getCallback().onSeekTo(200)
        getCallback().onPlay()
        idle()

        assertEquals(song1.uriString, service.currentMediaIdForTesting())
        val player = getField("mediaPlayer") as MediaPlayer
        assertTrue(player.isPlaying)
        assertTrue("${player.currentPosition}", player.currentPosition in 200..500)
    }

    @Test
    fun focusLostDuringTheIntro_stopsTheVoice_andPlayStartsTheSong() {
        val voice = speakWithoutFinishing()
        setField("trackVoiceIntroEnabled", true)
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()
        waitToSpeak(voice)
        assertFalse((getField("mediaPlayer") as MediaPlayer).isPlaying)

        getFocusListener().onAudioFocusChange(AudioManager.AUDIOFOCUS_LOSS)
        assertTrue(shadowOf(voice).isStopped)
        idleFor(Duration.ofSeconds(60))

        assertFalse((getField("mediaPlayer") as MediaPlayer).isPlaying)
        assertEquals(PlaybackStateCompat.STATE_PAUSED, playbackState())

        getCallback().onPlay()
        idle()
        assertTrue((getField("mediaPlayer") as MediaPlayer).isPlaying)
    }

    private fun playSongOneUntilItsOutro(): TextToSpeech {
        val voice = speakWithoutFinishing()
        setField("trackVoiceOutroEnabled", true)
        setField("currentQueueIndex", 0)
        setFocusResponse(AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        getCallback().onPlay()
        idle()
        idleFor(Duration.ofMillis(1100))
        waitToSpeak(voice)
        assertEquals(song1.uriString, service.currentMediaIdForTesting())
        return voice
    }

    /** The announcement is looked up in the background first. */
    private fun waitToSpeak(voice: TextToSpeech) {
        val deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos()
        while (shadowOf(voice).lastSpokenText == null && System.nanoTime() < deadline) {
            Thread.sleep(10)
            idle()
        }
        assertNotNull(shadowOf(voice).lastSpokenText)
    }

    /** A voice that nobody hears back from, so an announcement lasts until something stops it. */
    private fun speakWithoutFinishing(): TextToSpeech {
        val voice = TextToSpeech(service) {}
        setField("textToSpeech", voice)
        setField("ttsReady", true)
        return voice
    }

    private fun otherAppTookOver(): Boolean =
        MyMusicService.getPrefs(service).getBoolean(MyMusicService.KEY_OTHER_APP_TOOK_OVER, false)

    private fun setFocusResponse(response: Int) {
        shadowOf(audioManager).setNextFocusRequestResponse(response)
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun idleFor(duration: Duration) = shadowOf(Looper.getMainLooper()).idleFor(duration)

    private fun playbackState(): Int? =
        MediaControllerCompat(service, service.sessionToken!!).playbackState?.state

    private fun getCallback(): MediaSessionCompat.Callback =
        getField("callback") as MediaSessionCompat.Callback

    private fun getFocusListener(): AudioManager.OnAudioFocusChangeListener =
        getField("audioFocusChangeListener") as AudioManager.OnAudioFocusChangeListener

    private fun setField(name: String, value: Any?) {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(service, value)
    }

    private fun getField(name: String): Any? {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(service)
    }
}
