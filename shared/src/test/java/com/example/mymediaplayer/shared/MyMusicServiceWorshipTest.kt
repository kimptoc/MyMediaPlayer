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

// #548: the worship setting and the Worship smart playlist in the car.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class MyMusicServiceWorshipTest {

    private val rock = MediaFileInfo(
        uriString = "content://media/external/audio/media/1", displayName = "a.mp3", sizeBytes = 1L,
        title = "Rock Song", artist = "Band", album = "Loud", genre = "Rock", addedAtMs = 1L
    )
    private val hymn = MediaFileInfo(
        uriString = "content://media/external/audio/media/2", displayName = "b.mp3", sizeBytes = 1L,
        title = "Abide With Me", artist = "Choir", album = "Evening Hymns", genre = "Hymns", addedAtMs = 2L
    )
    private val carol = MediaFileInfo(
        uriString = "content://media/external/audio/media/3", displayName = "c.mp3", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Carols", genre = "Christmas", addedAtMs = 3L
    )

    private val sunday = LocalDate.of(2026, 12, 20)
    private val monday = LocalDate.of(2026, 12, 21)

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
        service.mediaCacheService.addAllFiles(listOf(rock, hymn, carol))
        return service
    }

    @Test
    fun worshipPlaylistIsListedWithTheOtherSmartPlaylists() {
        val titles = service(monday).playlistEntriesForBrowse(emptyList()).map { it.title }
        assertTrue(titles.contains(WORSHIP_PLAYLIST_TITLE))
    }

    @Test
    fun alwaysHide_hidesThemButKeepsThemInTheWorshipPlaylist() {
        val service = service(monday)
        service.applyWorshipVisibility(WorshipVisibility.ALWAYS_HIDE)

        assertTrue(service.mediaCacheService.hideWorship)
        assertFalse(service.mediaCacheService.hideChristmas)
        assertEquals(listOf(rock, carol), service.mediaCacheService.cachedMusicFiles)
        assertEquals(listOf(carol, rock), service.resolveSmartPlaylistTracksById("recently_added"))
        assertEquals(listOf(hymn), service.resolveSmartPlaylistTracksById(MyMusicService.SMART_PLAYLIST_WORSHIP))
    }

    @Test
    fun worshipAndChristmasSettingsAreKeptApart() {
        val service = service(LocalDate.of(2026, 7, 6))
        service.applyWorshipVisibility(WorshipVisibility.ALWAYS_HIDE)
        service.applyChristmasVisibility(ChristmasVisibility.ALWAYS_HIDE)
        assertEquals(listOf(rock), service.mediaCacheService.cachedMusicFiles)

        service.applyWorshipVisibility(WorshipVisibility.ALWAYS_SHOW)
        assertEquals(listOf(rock, hymn), service.mediaCacheService.cachedMusicFiles)
        assertTrue(service.mediaCacheService.hideChristmas)
    }

    @Test
    fun hideExceptSunday_showsThemOnSundayAndHidesThemOnMondayAtTheNextBrowse() {
        val service = service(sunday)
        service.applyWorshipVisibility(WorshipVisibility.HIDE_EXCEPT_SUNDAY)
        assertFalse(service.mediaCacheService.hideWorship)

        service.today = { monday }
        assertTrue(service.refreshLibraryHiding())
        assertTrue(service.mediaCacheService.hideWorship)
        assertFalse(service.refreshLibraryHiding())
    }

    @Test
    fun settingIsKeptAcrossRestarts() {
        val service = service(monday)
        MyMusicService.getPrefs(service).edit()
            .putString("worship_visibility", WorshipVisibility.ALWAYS_HIDE.storageValue)
            .commit()

        val restarted = Robolectric.buildService(MyMusicService::class.java).create().get()
        assertEquals(WorshipVisibility.ALWAYS_HIDE, restarted.worshipVisibility)
        assertTrue(restarted.mediaCacheService.hideWorship)
    }

    @Test
    fun voiceRequestForWorshipMusicPlaysTheWorshipPlaylist() {
        val service = service(monday)
        for (q in listOf(
            "hymns", "hymn", "worship music", "some worship songs", "church music", "gospel music",
            "christian songs", "praise and worship", "my favorite hymns", "hymns on shuffle",
            "christian hymns", "gospel hymns", "hymns and worship songs"
        )) {
            assertEquals(q, MyMusicService.SMART_PLAYLIST_WORSHIP, service.smartPlaylistIdFromQuery(q))
        }
        // Christmas still wins for Christmas requests.
        assertEquals(MyMusicService.SMART_PLAYLIST_CHRISTMAS, service.smartPlaylistIdFromQuery("christmas music"))
    }

    @Test
    fun voiceRequestForASongNameIsASongSearch() {
        val service = service(monday)
        assertEquals(null, service.smartPlaylistIdFromQuery("amazing grace"))
        assertEquals(null, service.smartPlaylistIdFromQuery("hymn for the weekend"))
        assertEquals(null, service.smartPlaylistIdFromQuery("take me to church"))
    }

    @Test
    fun tappingAHiddenWorshipSongElsewhereQueuesTheWorshipPlaylist() = kotlinx.coroutines.runBlocking {
        val hymn2 = hymn.copy(uriString = "content://media/external/audio/media/4", title = "Be Thou My Vision")
        val service = service(monday)
        service.mediaCacheService.addAllFiles(listOf(hymn2))
        service.applyWorshipVisibility(WorshipVisibility.ALWAYS_HIDE)
        setField(service, "lastBrowseParentId", MyMusicService.SONGS_ID)

        service.handlePlaySingleItemForTesting(hymn2.uriString)

        assertEquals(listOf(hymn, hymn2), service.currentPlaylistQueue())
        assertEquals(WORSHIP_PLAYLIST_TITLE, getField(service, "currentPlaylistName"))
    }

    @Test
    fun tappingASongInTheWorshipPlaylistQueuesThePlaylist() = kotlinx.coroutines.runBlocking {
        val service = service(monday)
        setField(service, "lastBrowseParentId", "smart_playlist:" + MyMusicService.SMART_PLAYLIST_WORSHIP)

        service.handlePlaySingleItemForTesting(hymn.uriString)

        assertEquals(listOf(hymn), service.currentPlaylistQueue())
        assertEquals(WORSHIP_PLAYLIST_TITLE, getField(service, "currentPlaylistName"))
    }

    private fun getField(service: MyMusicService, name: String): Any? {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        return field.get(service)
    }

    private fun setField(service: MyMusicService, name: String, value: Any?) {
        val field = MyMusicService::class.java.getDeclaredField(name)
        field.isAccessible = true
        field.set(service, value)
    }
}
