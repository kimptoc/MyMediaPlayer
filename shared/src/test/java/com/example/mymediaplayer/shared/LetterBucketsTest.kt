package com.example.mymediaplayer.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LetterBucketsTest {

    @Test
    fun of_ignoresCaseAndLeadingSpaces() {
        assertEquals("B", LetterBuckets.of("  beta"))
        assertEquals("BE", LetterBuckets.of("beta", 2))
    }

    @Test
    fun of_putsEverythingWithoutALetterFirstTogether() {
        listOf("99 Red Balloons", "", "   ", "Élan", "(Intro)").forEach {
            assertEquals(it, "#", LetterBuckets.of(it))
            assertEquals(it, "#", LetterBuckets.of(it, 3))
        }
    }

    @Test
    fun of_marksLaterCharactersThatArentLetters() {
        assertEquals("I#", LetterBuckets.of("I Am", 2))
        assertEquals("I#", LetterBuckets.of("I", 2))
    }

    @Test
    fun count_isInOrderWithOthersLast() {
        val counts = LetterBuckets.count(listOf("123", "beta", "Alpha", "another"))

        assertEquals(listOf("A" to 2, "B" to 1, "#" to 1), counts.toList())
    }

    @Test
    fun contains_matchesTheWholeBucket() {
        assertTrue(LetterBuckets.contains("TH", "The End"))
        assertFalse(LetterBuckets.contains("TH", "Tracks"))
        assertTrue(LetterBuckets.contains("T", "Tracks"))
    }

    @Test
    fun split_isOnlyForTooManyNames() {
        assertNull(LetterBuckets.split(List(LetterBuckets.MAX_SONGS) { "Ta $it" }, "T"))
        assertNull(LetterBuckets.split(List(LetterBuckets.MAX_SONGS + 1) { "$it" }, "#"))
    }

    @Test
    fun split_skipsStepsWithOneChoice() {
        val names = List(400) { "The A$it" } + List(400) { "The B$it" }

        assertEquals(mapOf("THE#A" to 400, "THE#B" to 400), LetterBuckets.split(names, "T"))
    }

    @Test
    fun split_givesUpWhenNamesAllStartTheSame() {
        assertNull(LetterBuckets.split(List(LetterBuckets.MAX_SONGS + 1) { "Track $it" }, "T"))
    }

    @Test
    fun title_showsOtherCharactersAsDots() {
        assertEquals("T", LetterBuckets.title("T"))
        assertEquals("#", LetterBuckets.title("#"))
        assertEquals("I…", LetterBuckets.title("I#"))
    }
}
