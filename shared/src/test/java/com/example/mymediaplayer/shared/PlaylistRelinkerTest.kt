package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaylistRelinkerTest {

    private fun ms(id: Int) = "content://media/external/audio/media/$id"
    private fun file(id: Int, name: String) = MediaFileInfo(ms(id), name, 100L, title = "T$id")
    private fun entry(id: Int, name: String) = MediaFileInfo(ms(id), name, 0L, title = name)

    @Test
    fun entryStillInLibrary_isKept() {
        val library = listOf(file(1, "a.m4a"))
        val result = PlaylistRelinker.relink(listOf(entry(1, "a.m4a")), library) { it.toSet() }
        assertEquals(ms(1), result.tracks.single().uriString)
        assertEquals(0, result.relinkedCount)
    }

    @Test
    fun missingEntry_withUniqueNameMatch_isRelinked() {
        val library = listOf(file(200, "1-05 Dirt Cheap 1.m4a"), file(201, "other.m4a"))
        val result = PlaylistRelinker.relink(
            listOf(entry(186879, "1-05 Dirt Cheap 1.m4a")),
            library
        ) { it.toSet() }
        assertEquals(ms(200), result.tracks.single().uriString)
        assertEquals("T200", result.tracks.single().title)
        assertEquals(1, result.relinkedCount)
    }

    @Test
    fun missingEntry_withAmbiguousNameMatch_isLeftAlone() {
        val library = listOf(file(200, "06 I Want You.mp3"), file(300, "06 I Want You.mp3"))
        val result = PlaylistRelinker.relink(listOf(entry(5, "06 I Want You.mp3")), library) { it.toSet() }
        assertEquals(ms(5), result.tracks.single().uriString)
        assertEquals(0, result.relinkedCount)
    }

    @Test
    fun missingEntry_withNoNameMatch_isLeftAlone() {
        val library = listOf(file(200, "x.m4a"))
        val result = PlaylistRelinker.relink(listOf(entry(5, "gone.m4a")), library) { it.toSet() }
        assertEquals(ms(5), result.tracks.single().uriString)
        assertEquals(0, result.relinkedCount)
    }

    @Test
    fun entryNotInLibraryButStillPresentOnDevice_isLeftAlone() {
        val library = listOf(file(200, "a.m4a"))
        val result = PlaylistRelinker.relink(listOf(entry(5, "a.m4a")), library) { emptySet() }
        assertEquals(ms(5), result.tracks.single().uriString)
        assertEquals(0, result.relinkedCount)
    }

    @Test
    fun nonMediaStoreEntry_isNeverRelinked() {
        val saf = "content://com.android.externalstorage.documents/tree/x/document/a.m4a"
        val library = listOf(file(200, "a.m4a"))
        var asked = false
        val result = PlaylistRelinker.relink(
            listOf(MediaFileInfo(saf, "a.m4a", 0L)),
            library
        ) { asked = true; it.toSet() }
        assertEquals(saf, result.tracks.single().uriString)
        assertEquals(0, result.relinkedCount)
        assertEquals(false, asked)
    }

    @Test
    fun emptyLibrary_changesNothing() {
        val entries = listOf(entry(5, "a.m4a"))
        val result = PlaylistRelinker.relink(entries, emptyList()) { it.toSet() }
        assertEquals(entries, result.tracks)
        assertEquals(0, result.relinkedCount)
    }

    @Test
    fun mixedPlaylist_keepsOrderAndCountsOnlyRelinked() {
        val library = listOf(file(1, "keep.m4a"), file(200, "moved.m4a"))
        val result = PlaylistRelinker.relink(
            listOf(entry(1, "keep.m4a"), entry(99, "moved.m4a"), entry(98, "gone.m4a")),
            library
        ) { it.toSet() }
        assertEquals(listOf(ms(1), ms(200), ms(98)), result.tracks.map { it.uriString })
        assertEquals(1, result.relinkedCount)
    }

    @Test
    fun missingCheck_isOneBatchOfOnlyTheCandidates() {
        val library = listOf(file(1, "keep.m4a"), file(200, "a.m4a"), file(201, "b.m4a"))
        val calls = mutableListOf<List<String>>()
        PlaylistRelinker.relink(
            listOf(entry(1, "keep.m4a"), entry(98, "a.m4a"), entry(99, "b.m4a"), entry(97, "gone.m4a")),
            library
        ) { calls += it; it.toSet() }
        assertEquals(listOf(listOf(ms(98), ms(99))), calls)
    }
}
