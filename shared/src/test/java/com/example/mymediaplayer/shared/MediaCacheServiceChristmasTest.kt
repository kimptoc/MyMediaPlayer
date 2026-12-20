package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// #546: hidden Christmas songs leave the main lists but stay in search and the Christmas list.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaCacheServiceChristmasTest {

    private val rock = MediaFileInfo(
        uriString = "uri1", displayName = "a.mp3", sizeBytes = 1L,
        title = "Rock Song", artist = "Band", album = "Loud", genre = "Rock", year = 1991
    )
    private val carol = MediaFileInfo(
        uriString = "uri2", displayName = "b.mp3", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Christmas Carols", genre = "Christmas", year = 1975
    )
    private val festivePop = MediaFileInfo(
        uriString = "uri3", displayName = "c.mp3", sizeBytes = 1L,
        title = "Last Christmas", artist = "Band", album = "Loud", genre = "Pop", year = 1991
    )

    private fun cache(hide: Boolean) = MediaCacheService().apply {
        addAllFiles(listOf(rock, carol, festivePop))
        hideChristmas = hide
        buildAlbumArtistIndexesFromCache()
    }

    @Test
    fun shownByDefault() {
        val cache = MediaCacheService().apply { addAllFiles(listOf(rock, carol, festivePop)) }
        assertFalse(cache.hideChristmas)
        assertEquals(3, cache.cachedMusicFiles.size)
    }

    @Test
    fun hiddenSongsLeaveMainListsAndIndexes() {
        val cache = cache(hide = true)
        assertEquals(listOf(rock), cache.cachedMusicFiles)
        assertEquals(listOf("Loud"), cache.albums())
        assertEquals(listOf("Band"), cache.artists())
        assertEquals(listOf(rock), cache.songsForAlbum("Loud"))
        assertEquals(listOf(rock), cache.songsForDecade("1990s"))
        assertTrue(cache.songsForDecade("1970s").isEmpty())
        assertFalse(cache.genres().contains(bucketGenre("Christmas")))
    }

    @Test
    fun hiddenSongsStayInSearchAndChristmasList() {
        val cache = cache(hide = true)
        assertEquals(listOf(carol), cache.searchFiles("silent"))
        assertEquals(setOf(carol, festivePop), cache.christmasFiles.toSet())
        assertEquals(3, cache.allMusicFiles.size)
    }

    @Test
    fun changingTheSettingRebuildsTheLists() {
        val cache = cache(hide = true)
        assertTrue(cache.hasAlbumArtistIndexes())
        cache.hideChristmas = false
        assertFalse(cache.hasAlbumArtistIndexes())
        assertEquals(3, cache.cachedMusicFiles.size)
        cache.buildAlbumArtistIndexesFromCache()
        assertEquals(listOf("Christmas Carols", "Loud"), cache.albums())
    }
}
