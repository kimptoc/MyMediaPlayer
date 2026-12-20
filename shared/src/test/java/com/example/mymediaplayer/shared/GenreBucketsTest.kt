package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class GenreBucketsTest {

    @Test
    fun bucketGenre_groupsCommonSubgenres() {
        assertEquals("Rock/Metal", bucketGenre("Alternative Rock"))
        assertEquals("Hip-Hop/Rap", bucketGenre("Hip-Hop"))
        assertEquals("R&B/Soul", bucketGenre("Soul"))
        assertEquals("Jazz/Blues", bucketGenre("Smooth Jazz"))
        assertEquals("Jazz/Blues", bucketGenre("Delta Blues"))
        assertEquals("Electronic/Dance", bucketGenre("Drum and Bass"))
        assertEquals("Other", bucketGenre("Original Soundtrack"))
        assertEquals("Country/Folk", bucketGenre("Bluegrass"))
        assertEquals("Latin", bucketGenre("Reggaeton"))
        assertEquals("Reggae", bucketGenre("Reggae"))
        assertEquals("Reggae", bucketGenre("Dancehall"))
        assertEquals("Reggae", bucketGenre("Ska"))
        assertEquals("Reggae", bucketGenre("Dub"))
        assertEquals("Electronic/Dance", bucketGenre("Dub Techno"))
        assertEquals("Other", bucketGenre("Post-Blackgaze-Experimental"))
        assertEquals("Other", bucketGenre(null))
    }

    @Test
    fun inDecadeLists_excludesClassicalAndNonMusic() {
        fun file(genre: String?, podcast: Boolean = false) = MediaFileInfo(
            uriString = "u", displayName = "d", sizeBytes = 1L, genre = genre, year = 2001,
            isPodcast = podcast
        )
        org.junit.Assert.assertTrue(inDecadeLists(file("Rock")))
        org.junit.Assert.assertTrue(inDecadeLists(file(null)))
        org.junit.Assert.assertFalse(inDecadeLists(file("Classical")))
        org.junit.Assert.assertFalse(inDecadeLists(file("Symphony Orchestra")))
        org.junit.Assert.assertFalse(inDecadeLists(file("Rock", podcast = true)))
    }

    @Test
    fun bucketGenre_recognisesCommonClassicalTags() {
        for (tag in listOf("Concerto", "Symphony", "Symphonic", "Chamber Music", "Sonata",
                "String Quartet", "Philharmonic", "Choral", "Requiem", "Early Music")) {
            assertEquals(tag, CLASSICAL_GENRE, bucketGenre(tag))
        }
        // Earlier rules still win for crossover tags.
        assertEquals("Rock/Metal", bucketGenre("Symphonic Metal"))
        assertEquals("Pop", bucketGenre("Chamber Pop"))
    }
}
