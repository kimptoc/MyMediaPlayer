package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// #546: which songs count as Christmas music, and when they're hidden.
class ChristmasMusicTest {

    private fun song(
        title: String? = "Song",
        album: String? = null,
        genre: String? = null,
        uri: String = "content://media/external/audio/media/1",
        isPodcast: Boolean = false
    ) = MediaFileInfo(
        uriString = uri,
        displayName = "song.mp3",
        sizeBytes = 1L,
        title = title,
        album = album,
        genre = genre,
        isPodcast = isPodcast
    )

    @Test
    fun genreTagMarksChristmasMusic() {
        assertTrue(isChristmasMusic(song(genre = "Christmas")))
        assertTrue(isChristmasMusic(song(genre = "Holiday")))
        assertTrue(isChristmasMusic(song(genre = "Xmas")))
        // The scan keeps only the first genre of a multi-genre tag, so this is what it passes on.
        assertTrue(isChristmasMusic(song(genre = "Christmas Pop")))
    }

    @Test
    fun albumOrTitleMarksChristmasMusic() {
        assertTrue(isChristmasMusic(song(album = "A Very Special Christmas")))
        assertTrue(isChristmasMusic(song(album = "Noël")))
        assertTrue(isChristmasMusic(song(album = "NOËL")))
        assertTrue(isChristmasMusic(song(genre = "NoËl")))
        assertTrue(isChristmasMusic(song(title = "Last Christmas", album = "Make It Big")))
        assertTrue(isChristmasMusic(song(title = "Happy Xmas (War Is Over)")))
        assertTrue(isChristmasMusic(song(title = "Christmastime Is Here")))
    }

    @Test
    fun christmasFolderMarksChristmasMusic() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/" +
            "primary%3AMusic%2FChristmas%2Fsong.mp3"
        assertTrue(isChristmasMusic(song(uri = uri)))
    }

    @Test
    fun mediaStoreUrisHaveNoFolderToMatch() {
        assertFalse(isChristmasMusic(song(uri = "content://media/external/audio/media/25")))
    }

    @Test
    fun otherSongsAreNotChristmasMusic() {
        assertFalse(isChristmasMusic(song(title = "Holiday", album = "Madonna", genre = "Pop")))
        assertFalse(isChristmasMusic(song(title = "Rock On", genre = "Rock")))
        assertFalse(isChristmasMusic(song(title = "Sunshine", album = "Noelle's Songs")))
        assertFalse(isChristmasMusic(song(title = null)))
    }

    @Test
    fun podcastsAreNeverChristmasMusic() {
        assertFalse(isChristmasMusic(song(title = "Christmas Special", isPodcast = true)))
    }

    @Test
    fun seasonRunsFromNovemberToTwelfthNight() {
        assertFalse(isChristmasSeason(LocalDate.of(2026, 10, 31)))
        assertTrue(isChristmasSeason(LocalDate.of(2026, 11, 1)))
        assertTrue(isChristmasSeason(LocalDate.of(2026, 12, 25)))
        assertTrue(isChristmasSeason(LocalDate.of(2027, 1, 6)))
        assertFalse(isChristmasSeason(LocalDate.of(2027, 1, 7)))
        assertFalse(isChristmasSeason(LocalDate.of(2027, 7, 1)))
    }

    @Test
    fun visibilitySettingDecidesWhenToHide() {
        val july = LocalDate.of(2026, 7, 1)
        val december = LocalDate.of(2026, 12, 1)
        assertFalse(shouldHideChristmas(ChristmasVisibility.ALWAYS_SHOW, july))
        assertTrue(shouldHideChristmas(ChristmasVisibility.ALWAYS_HIDE, december))
        assertTrue(shouldHideChristmas(ChristmasVisibility.HIDE_OUT_OF_SEASON, july))
        assertFalse(shouldHideChristmas(ChristmasVisibility.HIDE_OUT_OF_SEASON, december))
    }

    @Test
    fun visibilityIsReadBackFromStorage() {
        for (v in ChristmasVisibility.entries) {
            assertEquals(v, ChristmasVisibility.fromStorage(v.storageValue))
        }
        assertEquals(ChristmasVisibility.ALWAYS_SHOW, ChristmasVisibility.fromStorage(null))
        assertEquals(ChristmasVisibility.ALWAYS_SHOW, ChristmasVisibility.fromStorage("junk"))
    }
}
