package com.example.mymediaplayer.shared

import java.time.LocalDate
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
import org.robolectric.annotation.Config

// #578: the mood playlists in the car.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceMoodTest {

    private val songs = (1..6).map {
        MediaFileInfo(
            uriString = "content://media/external/audio/media/$it", displayName = "$it.mp3", sizeBytes = 1L,
            title = "Song $it", artist = "Band", album = "Album", genre = "Rock"
        )
    }

    @Before
    fun setup() {
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
        // Five energetic songs and one calm one.
        MoodRatings.resetForTesting(
            songs.withIndex().associate { (i, song) -> moodKeyOf(song) to MoodScore(if (i < 5) 90 else 20, 50) }
        )
    }

    @After
    fun tearDown() = MoodRatings.resetForTesting()

    private fun service(): MyMusicService {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.today = { LocalDate.of(2026, 12, 30) }
        service.mediaCacheService.addAllFiles(songs)
        return service
    }

    private fun MyMusicService.set(name: String, value: Any?) {
        MyMusicService::class.java.getDeclaredField(name).apply { isAccessible = true }.set(this, value)
    }

    @Test
    fun aMoodIsListedOnceItHasEnoughSongs() {
        val titles = service().playlistEntriesForBrowse(emptyList()).map { it.title }
        assertTrue(titles.contains("Energy"))
        assertFalse(titles.contains("Calm"))
    }

    @Test
    fun tappingASongQueuesTheWholePlaylist() = runBlocking {
        val service = service()
        service.set("lastBrowseParentId", "smart_playlist:" + Mood.ENERGY.smartId)
        service.handlePlaySingleItemForTesting(songs[2].uriString)
        assertEquals(songs.take(5).toSet(), service.currentPlaylistQueue().toSet())
    }

    @Test
    fun voiceRequestForAMoodPlaysIt() {
        val service = service()
        for (q in listOf("energetic music", "something energetic", "the energy playlist", "upbeat songs on shuffle")) {
            assertEquals(q, Mood.ENERGY.smartId, service.smartPlaylistIdFromQuery(q))
        }
        for (q in listOf("calm music", "some relaxing songs", "something calm", "chill music", "chill out music", "chillout mix")) {
            assertEquals(q, Mood.CALM.smartId, service.smartPlaylistIdFromQuery(q))
        }
        for (q in listOf("happy music", "something cheerful", "some feel good songs", "the happy playlist")) {
            assertEquals(q, Mood.HAPPY.smartId, service.smartPlaylistIdFromQuery(q))
        }
        for (q in listOf("mellow music", "something more mellow", "sad songs", "my mellow playlist on shuffle")) {
            assertEquals(q, Mood.MELLOW.smartId, service.smartPlaylistIdFromQuery(q))
        }
    }

    @Test
    fun voiceRequestForASongNameIsASongSearch() {
        val service = service()
        for (q in listOf("energy", "calm", "calm down", "mellow yellow", "keep calm songs of the sea", "relax", "happy", "don't worry be happy", "happy together", "sad", "sad but true")) {
            assertEquals(q, null, service.smartPlaylistIdFromQuery(q))
        }
    }
}
