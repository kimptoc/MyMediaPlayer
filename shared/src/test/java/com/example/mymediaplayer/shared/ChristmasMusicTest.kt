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
        artist: String? = null,
        album: String? = null,
        genre: String? = null,
        uri: String = "content://media/external/audio/media/1",
        isPodcast: Boolean = false
    ) = MediaFileInfo(
        uriString = uri,
        displayName = "song.mp3",
        sizeBytes = 1L,
        title = title,
        artist = artist,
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
    fun christmasArtistMarksChristmasMusic() {
        // #549: tagged as Blues on an unknown album, so only the artist gives it away.
        assertTrue(isChristmasMusic(song(artist = "Christmas Chorale", album = "Unknown Album", genre = "Blues")))
        assertTrue(isChristmasMusic(song(artist = "The Xmas Band")))
        assertFalse(isChristmasMusic(song(artist = "Billie Holiday")))
        assertFalse(isChristmasMusic(song(artist = "Noel Gallagher")))
        assertFalse(isChristmasMusic(song(artist = "Carol King")))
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
    fun holidayAndCarolAlbumsMarkChristmasMusic() {
        // #551: Christmas albums are often tagged with their musical genre.
        assertTrue(isChristmasMusic(song(album = "Wishes: A Holiday Album", genre = "Smooth Jazz")))
        assertTrue(isChristmasMusic(song(album = "Carols By Candlelight", genre = "Miscellaneous")))
        assertTrue(isChristmasMusic(song(album = "The Greatest Holiday Classics", genre = "Jazz")))
    }

    @Test
    fun wellKnownChristmasSongTitlesMarkChristmasMusic() {
        // #551: well-known songs on ordinary albums.
        assertTrue(isChristmasMusic(song(title = "Silent Night", album = "Greatest Hits")))
        assertTrue(isChristmasMusic(song(title = "The First Noel", album = "Greatest Hits")))
        assertTrue(isChristmasMusic(song(title = "Cantique De Noël", album = "Arias")))
        assertTrue(isChristmasMusic(song(title = "Let It Snow! Let It Snow!", album = "Songbook")))
        assertTrue(isChristmasMusic(song(title = "Mary's Boy Child", album = "The Best Of")))
        assertTrue(isChristmasMusic(song(title = "Mary’s Boy Child", album = "The Best Of")))
        assertTrue(isChristmasMusic(song(title = "Baby, It's Cold Outside", album = "Songbook")))
        assertTrue(isChristmasMusic(song(title = "O Come All Ye Faithful", album = "Hymns")))
        assertTrue(isChristmasMusic(song(title = "Hark! The Herald Angels Sing", album = "Hymns")))
        assertTrue(isChristmasMusic(song(title = "Oh Holy Night", album = "Hymns")))
        assertTrue(isChristmasMusic(song(title = "Oh Come, Oh Come, Emmanuel", album = "Hymns")))
        assertTrue(isChristmasMusic(song(title = "Ordinary Song", album = "Hits", genre = "Carols")))
        assertTrue(isChristmasMusic(song(title = "Dance of the Sugar Plum Fairy (The Nutcracker)")))
    }

    @Test
    fun similarTitlesAreNotChristmasMusic() {
        assertFalse(isChristmasMusic(song(title = "Boogie Wonderland", album = "I Am", genre = "Disco")))
        assertFalse(isChristmasMusic(song(title = "Santa Fe", album = "Bon Jovi", genre = "Rock")))
        assertFalse(isChristmasMusic(song(title = "Holiday", album = "Greatest Hits", genre = "Pop")))
        assertFalse(isChristmasMusic(song(title = "Caroline", album = "Greatest Hits", genre = "Pop")))
        assertFalse(isChristmasMusic(song(title = "Ordinary Song", album = "Caroline", genre = "Pop")))
        assertFalse(isChristmasMusic(song(title = "Ordinary Song", album = "Hits", genre = "Caroline")))
    }

    @Test
    fun noelFolderIsNotChristmasMusic() {
        val uri = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/" +
            "primary%3AMusic%2FNoel%20Richards%2Fsong.mp3"
        assertFalse(isChristmasMusic(song(uri = uri)))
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
