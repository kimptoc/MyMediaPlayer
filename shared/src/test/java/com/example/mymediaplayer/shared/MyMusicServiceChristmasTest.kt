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
        for (q in listOf("all christmas songs", "christmas music on shuffle", "christmas favorites", "xmas songs shuffled")) {
            assertEquals(q, MyMusicService.SMART_PLAYLIST_CHRISTMAS, service.smartPlaylistIdFromQuery(q))
        }
    }

    @Test
    fun voiceRequestForASongWithChristmasInItsNameIsASongSearch() {
        val service = service(LocalDate.of(2026, 12, 20))
        assertEquals(null, service.smartPlaylistIdFromQuery("last christmas"))
        assertEquals(null, service.smartPlaylistIdFromQuery("christmas wrapping"))
    }

    @Test
    fun otherSmartPlaylistsDontFallBackToTheQueueWhenEverySongIsHidden() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.today = { LocalDate.of(2026, 7, 1) }
        service.mediaCacheService.addAllFiles(listOf(carol))
        service.applyChristmasVisibility(ChristmasVisibility.ALWAYS_HIDE)
        setField(service, "playlistQueue", listOf(carol))

        assertEquals(emptyList<MediaFileInfo>(), service.resolveSmartPlaylistTracksById("recently_added").orEmpty())
        assertEquals(listOf(carol), service.resolveSmartPlaylistTracksById(MyMusicService.SMART_PLAYLIST_CHRISTMAS))
    }

    @Test
    fun carHomeStillOffersPlaylistsWhenEverySongIsHidden() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.today = { LocalDate.of(2026, 7, 1) }
        service.mediaCacheService.addAllFiles(listOf(carol))
        service.applyChristmasVisibility(ChristmasVisibility.ALWAYS_HIDE)

        val ids = service.buildHomeItems().map { it.mediaId }
        assertEquals(listOf(MyMusicService.PLAYLISTS_ID), ids)
    }

    @Test
    fun tappingASongInTheChristmasPlaylistQueuesThePlaylist() = kotlinx.coroutines.runBlocking {
        val carol2 = carol.copy(uriString = "content://media/external/audio/media/3", title = "White Christmas")
        val service = service(LocalDate.of(2026, 7, 1))
        service.mediaCacheService.addAllFiles(listOf(carol2))
        service.applyChristmasVisibility(ChristmasVisibility.ALWAYS_HIDE)
        setField(service, "lastBrowseParentId", "smart_playlist:" + MyMusicService.SMART_PLAYLIST_CHRISTMAS)

        service.handlePlaySingleItemForTesting(carol2.uriString)

        assertEquals(listOf(carol, carol2), service.currentPlaylistQueue())
        assertEquals(CHRISTMAS_PLAYLIST_TITLE, getField(service, "currentPlaylistName"))
    }

    @Test
    fun tappingASongInAnotherSmartPlaylistQueuesThatPlaylist() = kotlinx.coroutines.runBlocking {
        val service = service(LocalDate.of(2026, 12, 20))
        setField(service, "lastBrowseParentId", "smart_playlist:recently_added")

        service.handlePlaySingleItemForTesting(rock.uriString)

        // Recently Added puts the newer carol first; All Songs would keep library order.
        assertEquals(listOf(carol, rock), service.currentPlaylistQueue())
        assertEquals("Recently Added", getField(service, "currentPlaylistName"))
    }

    @Test
    fun tappingASearchResultThatIsntInTheOpenPlaylistQueuesTheSearchResults() = kotlinx.coroutines.runBlocking {
        val outsider = rock.copy(uriString = "content://media/external/audio/media/9", title = "Outsider", addedAtMs = 3L)
        val service = service(LocalDate.of(2026, 12, 20))
        MyMusicService.getPrefs(service).edit().putStringSet("favorite_uris", setOf(rock.uriString)).commit()
        service.mediaCacheService.addAllFiles(listOf(outsider))
        setField(service, "lastBrowseParentId", "smart_playlist:favorites")
        setField(service, "lastSearchResults", listOf(outsider, carol))

        service.handlePlaySingleItemForTesting(outsider.uriString)

        assertEquals(listOf(outsider, carol), service.currentPlaylistQueue())
    }

    private fun getField(service: MyMusicService, name: String): Any? {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(service)
    }

    @Test
    fun tappingAHiddenSongElsewhereQueuesTheChristmasPlaylist() = kotlinx.coroutines.runBlocking {
        val service = service(LocalDate.of(2026, 7, 1))
        service.applyChristmasVisibility(ChristmasVisibility.ALWAYS_HIDE)
        setField(service, "lastBrowseParentId", MyMusicService.SONGS_ID)

        service.handlePlaySingleItemForTesting(carol.uriString)

        assertEquals(listOf(carol), service.currentPlaylistQueue())
    }

    private fun setField(service: MyMusicService, name: String, value: Any?) {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(service, value)
    }
}
