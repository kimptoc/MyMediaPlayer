package com.example.mymediaplayer.shared

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// #578: which songs the mood playlists hold.
class MoodMusicTest {

    private fun song(
        title: String, artist: String? = "Band", album: String? = "Album", genre: String? = "Pop",
        durationMs: Long? = 200_000L, isPodcast: Boolean = false, isRecording: Boolean = false
    ) = MediaFileInfo(
        uriString = "content://test/$artist/$album/$title", displayName = "$title.mp3", sizeBytes = 1L,
        title = title, artist = artist, album = album, genre = genre, durationMs = durationMs,
        isPodcast = isPodcast, isRecording = isRecording
    )

    @Test
    fun leavesOutSpokenWordClassicalWorshipAndChristmas() {
        assertTrue(isMoodCandidate(song("Song")))
        assertFalse(isMoodCandidate(song("Episode", isPodcast = true)))
        assertFalse(isMoodCandidate(song("Memo", isRecording = true)))
        assertFalse(isMoodCandidate(song("Suite", genre = "Classical")))
        assertFalse(isMoodCandidate(song("Stand", genre = "Gospel")))
        assertFalse(isMoodCandidate(song("Silent Night", genre = "Christmas")))
    }

    @Test
    fun keepsSongsFrom90SecondsTo6Minutes() {
        assertFalse(isMoodCandidate(song("Interlude", durationMs = 89_999L)))
        assertTrue(isMoodCandidate(song("Short", durationMs = 90_000L)))
        assertTrue(isMoodCandidate(song("Long", durationMs = 360_000L)))
        assertFalse(isMoodCandidate(song("Epic", durationMs = 360_001L)))
        // Not known.
        assertTrue(isMoodCandidate(song("Untimed", durationMs = null)))
        assertTrue(isMoodCandidate(song("Untimed", durationMs = 0L)))
    }

    @Test
    fun copiesOfASongCountOnce() {
        val songs = listOf(
            song("Night Song", "Nina Simone", "Broadway Blues Ballads"),
            song("night  song ", "NINA SIMONE", "Broadway Blues Ballads (1964)"),
            song("Night Song", "Someone Else")
        )
        assertEquals(listOf(songs[0], songs[2]), moodCandidatesOf(songs).map { it.file })
    }

    @Test
    fun songsWithNoArtistAreToldApartByAlbum() {
        val songs = listOf(song("Angel", null, "One"), song("Angel", "<unknown>", "Two"), song("Angel", " <Unknown> ", "One"))
        assertEquals(2, moodCandidatesOf(songs).size)
    }

    @Test
    fun genreDecidesOnlyWithoutAScore() {
        val dance = song("Floor", genre = "Dance")
        val ambient = song("Drift", genre = "Ambient")
        val rock = song("Road", genre = "Rock")
        val candidates = moodCandidatesOf(listOf(dance, ambient, rock))
        assertEquals(listOf(dance), moodSongs(candidates, emptyMap(), Mood.ENERGY))
        assertEquals(listOf(ambient), moodSongs(candidates, emptyMap(), Mood.CALM))

        val scores = mapOf(
            moodKeyOf(dance) to MoodScore(energy = 45, positivity = 50),
            moodKeyOf(rock) to MoodScore(energy = 75, positivity = 50),
            moodKeyOf(ambient) to MoodScore(energy = 46, positivity = 50)
        )
        assertEquals(listOf(rock), moodSongs(candidates, scores, Mood.ENERGY))
        assertEquals(listOf(dance), moodSongs(candidates, scores, Mood.CALM))
        assertEquals(1, moodSongCount(candidates, scores, Mood.CALM))
    }

    @Test
    fun happyAndMellowGoByPositivity() {
        val songs = (1..5).map { song("Song $it") }
        val scores = songs.map(::moodKeyOf).zip(
            listOf(
                MoodScore(energy = 20, positivity = 75), MoodScore(energy = 60, positivity = 45),
                MoodScore(energy = 61, positivity = 45), MoodScore(energy = 50, positivity = 46),
                MoodScore(energy = 50, positivity = 74)
            )
        ).toMap()
        val candidates = moodCandidatesOf(songs)
        assertEquals(listOf(songs[0]), moodSongs(candidates, scores, Mood.HAPPY))
        assertEquals(listOf(songs[1]), moodSongs(candidates, scores, Mood.MELLOW))
        // A song can have more than one mood.
        assertEquals(listOf(songs[0]), moodSongs(candidates, scores, Mood.CALM))
    }

    @Test
    fun happyAndMellowHoldOnlyRatedSongs() {
        val candidates = moodCandidatesOf(listOf("Dance", "Ambient", "Blues", "Pop").map { song(it, genre = it) })
        assertEquals(0, moodSongCount(candidates, emptyMap(), Mood.HAPPY))
        assertEquals(0, moodSongCount(candidates, emptyMap(), Mood.MELLOW))
    }

    @Test
    fun genreWordsMatchWhole() {
        assertEquals(Mood.CALM, moodFromGenre("Ambient House"))
        assertEquals(Mood.ENERGY, moodFromGenre("Drum & Bass"))
        assertEquals(null, moodFromGenre("Metallic Folk"))
        assertEquals(null, moodFromGenre("Other"))
        assertEquals(null, moodFromGenre(null))
    }

    @Test
    fun orderHoldsForADayThenChanges() {
        val candidates = moodCandidatesOf((1..30).map { song("Song $it", genre = "Dance") })
        val day = LocalDate.of(2026, 12, 30)
        val today = moodSongs(candidates, emptyMap(), Mood.ENERGY, day)
        assertEquals(today, moodSongs(candidates.reversed(), emptyMap(), Mood.ENERGY, day))
        val tomorrow = moodSongs(candidates, emptyMap(), Mood.ENERGY, day.plusDays(1))
        assertNotEquals(today, tomorrow)
        assertEquals(today.toSet(), tomorrow.toSet())
    }
}
