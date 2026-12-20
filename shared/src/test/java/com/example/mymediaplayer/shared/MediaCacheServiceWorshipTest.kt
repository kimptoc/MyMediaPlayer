package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

// #548: hidden worship songs leave the main lists but stay in search and the Worship list.
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaCacheServiceWorshipTest {

    private val rock = MediaFileInfo(
        uriString = "uri1", displayName = "a.mp3", sizeBytes = 1L,
        title = "Rock Song", artist = "Band", album = "Loud", genre = "Rock", year = 1991
    )
    private val hymn = MediaFileInfo(
        uriString = "uri2", displayName = "b.mp3", sizeBytes = 1L,
        title = "Abide With Me", artist = "Choir", album = "Hymns Ancient & Modern", genre = "Hymns", year = 1975
    )
    private val carol = MediaFileInfo(
        uriString = "uri3", displayName = "c.mp3", sizeBytes = 1L,
        title = "Silent Night", artist = "Choir", album = "Carols", genre = "Christmas", year = 1980
    )

    private fun cache(hiding: LibraryHiding) = MediaCacheService().apply {
        addAllFiles(listOf(rock, hymn, carol))
        this.hiding = hiding
        buildAlbumArtistIndexesFromCache()
    }

    @Test
    fun hiddenWorshipSongsLeaveMainListsAndIndexes() {
        val cache = cache(LibraryHiding(worship = true))
        assertEquals(listOf(rock, carol), cache.cachedMusicFiles)
        assertEquals(listOf("Carols", "Loud"), cache.albums())
        assertTrue(cache.songsForDecade("1970s").isEmpty())
    }

    @Test
    fun hiddenWorshipSongsStayInSearchAndWorshipList() {
        val cache = cache(LibraryHiding(worship = true))
        assertEquals(listOf(hymn), cache.searchFiles("abide"))
        assertEquals(listOf(hymn), cache.worshipFiles)
        assertEquals(3, cache.allMusicFiles.size)
    }

    @Test
    fun bothKindsCanBeHiddenAtOnce() {
        val cache = cache(LibraryHiding(christmas = true, worship = true))
        assertEquals(listOf(rock), cache.cachedMusicFiles)
        assertEquals(listOf("Loud"), cache.albums())
        assertEquals(listOf(carol), cache.christmasFiles)
        assertEquals(listOf(hymn), cache.worshipFiles)
    }

    @Test
    fun shortcutsChangeOnlyTheirOwnKind() {
        val cache = cache(LibraryHiding.NONE)
        cache.hideWorship = true
        cache.hideChristmas = true
        assertEquals(LibraryHiding(christmas = true, worship = true), cache.hiding)
        cache.hideChristmas = false
        assertEquals(LibraryHiding(worship = true), cache.hiding)
        assertFalse(cache.hasAlbumArtistIndexes())
        assertEquals(listOf(rock, carol), cache.cachedMusicFiles)
    }

    @Test
    fun worshipListFollowsNewFiles() {
        val cache = cache(LibraryHiding.NONE)
        assertEquals(listOf(hymn), cache.worshipFiles)
        val hymn2 = hymn.copy(uriString = "uri4", title = "Be Thou My Vision")
        cache.addAllFiles(listOf(hymn2))
        assertEquals(listOf(hymn, hymn2), cache.worshipFiles)
    }
}
