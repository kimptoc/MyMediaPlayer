package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

// #546: the Christmas setting and the Christmas smart playlist in the car.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceChristmasTest {

    private val rock = MediaFileInfo(
        uriString = "content://media/external/audio/media/1", displayName = "a.mp3", sizeBytes = 1L,
        title = "Rock Song", artist = "Band", album = "Loud", genre = "Rock", addedAtMs = 1L
    )
    private val carol = MediaFileInfo(
        uriString = "content://media/external/audio/media/2", displayName = "b.mp3", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Christmas Carols", genre = "Christmas", addedAtMs = 2L
    )

    @Before
    fun setup() {
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
    }

    @Suppress("UNCHECKED_CAST")
    private fun MyMusicService.resolveSmartPlaylistTracksById(smartId: String): List<MediaFileInfo>? {
        val method = MyMusicService::class.java.getDeclaredMethod("resolveSmartPlaylistTracksById", String::class.java)
        method.isAccessible = true
        return method.invoke(this, smartId) as List<MediaFileInfo>?
    }

    private fun service(on: LocalDate): MyMusicService {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.today = { on }
        service.mediaCacheService.addAllFiles(listOf(rock, carol))
        return service
    }

    @Test
    fun christmasPlaylistIsListedWithTheOtherSmartPlaylists() {
        val titles = service(LocalDate.of(2026, 7, 1)).playlistEntriesForBrowse(emptyList()).map { it.title }
        assertTrue(titles.contains(CHRISTMAS_PLAYLIST_TITLE))
    }

    @Test
    fun hideOutOfSeason_hidesInJulyButKeepsThemInTheChristmasPlaylist() {
        val service = service(LocalDate.of(2026, 7, 1))
        service.applyChristmasVisibility(ChristmasVisibility.HIDE_OUT_OF_SEASON)

        assertTrue(service.mediaCacheService.hideChristmas)
        assertEquals(listOf(rock), service.mediaCacheService.cachedMusicFiles)
        assertEquals(listOf(rock), service.resolveSmartPlaylistTracksById("recently_added"))
        assertEquals(listOf(carol), service.resolveSmartPlaylistTracksById(MyMusicService.SMART_PLAYLIST_CHRISTMAS))
    }

    @Test
    fun hideOutOfSeason_showsThemInDecember() {
        val service = service(LocalDate.of(2026, 12, 20))
        service.applyChristmasVisibility(ChristmasVisibility.HIDE_OUT_OF_SEASON)

        assertFalse(service.mediaCacheService.hideChristmas)
        assertEquals(listOf(carol, rock), service.resolveSmartPlaylistTracksById("recently_added"))
    }

    @Test
    fun seasonEndingHidesThemAtTheNextBrowse() {
        val service = service(LocalDate.of(2027, 1, 6))
        service.applyChristmasVisibility(ChristmasVisibility.HIDE_OUT_OF_SEASON)
        assertFalse(service.mediaCacheService.hideChristmas)

        service.today = { LocalDate.of(2027, 1, 7) }
        assertTrue(service.refreshChristmasHiding())
        assertTrue(service.mediaCacheService.hideChristmas)
        assertFalse(service.refreshChristmasHiding())
    }

    @Test
    fun settingIsKeptAcrossRestarts() {
        val service = service(LocalDate.of(2026, 7, 1))
        MyMusicService.getPrefs(service).edit()
            .putString("christmas_visibility", ChristmasVisibility.ALWAYS_HIDE.storageValue)
            .commit()

        val restarted = Robolectric.buildService(MyMusicService::class.java).create().get()
        assertEquals(ChristmasVisibility.ALWAYS_HIDE, restarted.christmasVisibility)
        assertTrue(restarted.mediaCacheService.hideChristmas)
    }

    @Test
    fun voiceRequestForChristmasMusicPlaysTheChristmasPlaylist() {
        val service = service(LocalDate.of(2026, 12, 20))
        assertEquals(MyMusicService.SMART_PLAYLIST_CHRISTMAS, service.smartPlaylistIdFromQuery("christmas music"))
        assertEquals(MyMusicService.SMART_PLAYLIST_CHRISTMAS, service.smartPlaylistIdFromQuery("my favorite xmas songs"))
        assertEquals("favorites", service.smartPlaylistIdFromQuery("my favorites"))
    }
}
