package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

// #548: which songs count as hymns or worship music, and when they're hidden.
class WorshipMusicTest {

    private fun song(
        title: String? = "Song",
        album: String? = null,
        genre: String? = null,
        uri: String = "content://media/external/audio/media/1",
        isPodcast: Boolean = false,
        isRecording: Boolean = false
    ) = MediaFileInfo(
        uriString = uri,
        displayName = "song.mp3",
        sizeBytes = 1L,
        title = title,
        album = album,
        genre = genre,
        isPodcast = isPodcast,
        isRecording = isRecording
    )

    @Test
    fun genreTagMarksWorshipMusic() {
        for (genre in listOf(
            "Hymns", "Hymn", "Worship", "Praise & Worship", "Gospel", "Southern Gospel",
            "Christian", "Contemporary Christian", "Christian Rock", "CCM", "Church", "Sacred", "Religious"
        )) {
            assertTrue(genre, isWorshipMusic(song(genre = genre)))
        }
    }

    @Test
    fun otherGenresDontCount() {
        for (genre in listOf("Rock", "Classical", "Choral", "Soul", "Christmas", "Pop")) {
            assertFalse(genre, isWorshipMusic(song(genre = genre)))
        }
    }

    @Test
    fun albumMarksWorshipMusic() {
        assertTrue(isWorshipMusic(song(album = "Hymns Ancient & Modern")))
        assertTrue(isWorshipMusic(song(album = "Worship Anthems")))
        assertTrue(isWorshipMusic(song(album = "The Methodist Hymnal")))
        assertTrue(isWorshipMusic(song(album = "Great Hymnals")))
        assertTrue(isWorshipMusic(song(genre = "Hymnals")))
        // "Gospel" in an album name alone isn't enough.
        assertFalse(isWorshipMusic(song(album = "The Gospel According to Rock")))
    }

    @Test
    fun titleAloneDoesntCount() {
        assertFalse(isWorshipMusic(song(title = "Hymn for the Weekend")))
        assertFalse(isWorshipMusic(song(title = "Amazing Grace")))
    }

    @Test
    fun folderMarksWorshipMusic() {
        assertTrue(isWorshipMusic(song(uri = "file:///storage/Music/Hymns/abide.mp3")))
        assertTrue(isWorshipMusic(song(uri = "content://com.android.externalstorage.documents/document/primary%3AMusic%2FChurch%20Music%2Fsong.mp3")))
        assertTrue(isWorshipMusic(song(uri = "file:///storage/Music/Worship/song.mp3")))
        // A band called The Church isn't church music.
        assertFalse(isWorshipMusic(song(uri = "file:///storage/Music/The Church/Under the Milky Way.mp3")))
        // Only folders count, not the file name.
        assertFalse(isWorshipMusic(song(uri = "file:///storage/Music/Rock/hymn.mp3")))
    }

    @Test
    fun wholeWordsOnly() {
        assertFalse(isWorshipMusic(song(genre = "Christiania Folk")))
        assertFalse(isWorshipMusic(song(album = "Hymnody Remixed")))
    }

    @Test
    fun podcastsAndRecordingsNeverCount() {
        assertFalse(isWorshipMusic(song(genre = "Worship", isPodcast = true)))
        assertFalse(isWorshipMusic(song(genre = "Hymns", isRecording = true)))
    }

    @Test
    fun visibility_hideExceptSundayFollowsTheDay() {
        val sunday = LocalDate.of(2026, 12, 20)
        val monday = LocalDate.of(2026, 12, 21)
        assertFalse(shouldHideWorship(WorshipVisibility.HIDE_EXCEPT_SUNDAY, sunday))
        assertTrue(shouldHideWorship(WorshipVisibility.HIDE_EXCEPT_SUNDAY, monday))
        assertTrue(shouldHideWorship(WorshipVisibility.ALWAYS_HIDE, sunday))
        assertFalse(shouldHideWorship(WorshipVisibility.ALWAYS_SHOW, monday))
    }

    @Test
    fun visibility_unknownStoredValueIsTheDefault() {
        assertEquals(WorshipVisibility.ALWAYS_SHOW, WorshipVisibility.fromStorage(null))
        assertEquals(WorshipVisibility.ALWAYS_SHOW, WorshipVisibility.fromStorage("nonsense"))
        for (v in WorshipVisibility.entries) assertEquals(v, WorshipVisibility.fromStorage(v.storageValue))
    }

    @Test
    fun libraryHiding_hidesEachKindOnlyWhenAsked() {
        val hymn = song(genre = "Hymns")
        val carol = song(genre = "Christmas")
        val christmasHymn = song(genre = "Hymns", album = "Christmas Hymns")
        val rock = song(genre = "Rock")

        assertFalse(LibraryHiding.NONE.hides(hymn))
        assertTrue(LibraryHiding(worship = true).hides(hymn))
        assertFalse(LibraryHiding(worship = true).hides(carol))
        assertTrue(LibraryHiding(christmas = true).hides(carol))
        // A song that's both is hidden while either kind is.
        assertTrue(LibraryHiding(christmas = true).hides(christmasHymn))
        assertTrue(LibraryHiding(worship = true).hides(christmasHymn))
        assertFalse(LibraryHiding(christmas = true, worship = true).hides(rock))
    }
}
