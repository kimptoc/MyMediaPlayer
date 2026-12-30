package com.example.mymediaplayer.shared

import android.support.v4.media.MediaBrowserCompat.MediaItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class OpenedListsTest {
    private val lists = OpenedLists()
    private val letters = buildCategoryListItems(('A'..'Z').map { it.toString() }, "album_letter:")
    private val albums = buildCategoryListItems((0 until 30).map { "K$it" }, "album:")

    private fun load(listId: String, items: List<MediaItem>) = lists.shouldStartWithFirstRow(listId, items)

    @Test
    fun openingAListFromTheOneShowing_startsWithItsFirstRow() {
        assertFalse(load("albums", letters))
        assertTrue(load("album_letter:K", albums))
    }

    @Test
    fun loadingTheSameListAgain_sendsAllOfIt() {
        load("albums", letters)
        load("album_letter:K", albums)

        assertFalse(load("album_letter:K", albums))
        assertFalse(load("album_letter:K", albums))
    }

    @Test
    fun goingBack_sendsAllOfIt_andOpeningAgainStartsWithTheFirstRow() {
        load("albums", letters)
        load("album_letter:K", albums)

        assertFalse(load("albums", letters))
        assertTrue(load("album_letter:K", albums))
    }

    @Test
    fun listTooShortToScroll_isSentWhole() {
        load("albums", letters)

        assertFalse(load("album_letter:K", albums.take(3)))
    }

    @Test
    fun tabs_areSentWhole() {
        load(MyMusicService.ROOT_ID, buildCategoryListItems(listOf("home"), ""))

        assertFalse(load("home", letters))
    }
}
