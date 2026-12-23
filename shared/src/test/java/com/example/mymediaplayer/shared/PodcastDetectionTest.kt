package com.example.mymediaplayer.shared

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastDetectionTest {

    @Test
    fun genreTagsDetectPodcasts() {
        assertTrue(isPodcastMedia("Podcast", "/Music/Show/ep1.mp3"))
        assertTrue(isPodcastMedia("podcast", null))
        assertTrue(isPodcastMedia("Audiobook", null))
        assertTrue(isPodcastMedia("Spoken Word", null))
        assertTrue(isPodcastMedia("News;Podcast", null))
    }

    @Test
    fun bookGenresDetectLessonsAndAudiobooks() {
        // #568: piano lessons tagged this way were listed as songs.
        listOf("Books & Spoken", "books and spoken", "Book & Spoken", "Audio Book", "Audio Books", "audio-book")
            .forEach { assertTrue(it, isPodcastMedia(it, null)) }
        listOf("Songbook", "Spoken Soul", "Audio Bookends").forEach { assertFalse(it, isPodcastMedia(it, null)) }
    }

    @Test
    fun spokenSubstringDoesNotMatchUnrelatedWords() {
        assertFalse(isPodcastMedia("Unspoken", null))
        assertFalse(isPodcastMedia("Outspoken", null))
    }

    @Test
    fun pathDetectsPodcasts() {
        assertTrue(isPodcastMedia(null, "/storage/Podcasts/show.mp3"))
        assertTrue(isPodcastMedia("Rock", "/storage/Podcasts/show.mp3"))
        assertTrue(isPodcastMedia(null, "content://.../podcast-feeds/ep.mp3"))
        assertTrue(isPodcastMedia(null, "Audiobooks/Some Novel/ch1.mp3"))
    }

    @Test
    fun musicFilesAreNotPodcasts() {
        assertFalse(isPodcastMedia("Rock", "/Music/AC-DC/Highway.mp3"))
        assertFalse(isPodcastMedia("Jazz", null))
        assertFalse(isPodcastMedia(null, "/Music/Artist/Album/song.mp3"))
    }

    @Test
    fun emptyAndNullInputsAreNotPodcasts() {
        assertFalse(isPodcastMedia(null, null))
        assertFalse(isPodcastMedia("", ""))
        assertFalse(isPodcastMedia("", null))
        assertFalse(isPodcastMedia(null, ""))
    }
}
