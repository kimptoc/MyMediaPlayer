package com.example.mymediaplayer.shared

import android.os.Looper
import android.support.v4.media.MediaBrowserCompat.MediaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration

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

    @Test
    fun goingBackBeforeTheRestIsLoaded_stillOpensTheNextListWithItsFirstRow() {
        load("albums", letters)
        load("album_letter:K", albums)
        load("albums", letters)
        lists.askingForFullList("album_letter:K")

        assertFalse(load("album_letter:K", albums))
        assertTrue(load("album_letter:L", albums))
    }

    @Test
    @Config(sdk = [33])
    fun service_sendsTheFirstRow_thenAsksAndroidAutoToLoadTheRest() {
        val service = service()
        assertEquals(26, service.rowsSent("albums", letters))
        assertEquals(1, service.rowsSent("album_letter:K", albums))
        assertFalse(service.logText().contains("first row sent"))

        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(OpenedLists.FULL_LIST_DELAY_MS))

        assertTrue(service.logText().contains("notifyChildrenChanged(album_letter:K) reason=first row sent"))
        assertEquals(30, service.rowsSent("album_letter:K", albums))
    }

    // Seen on the head unit: Android Auto doesn't reload a list that was left within 0.4 seconds.
    @Test
    @Config(sdk = [33])
    fun service_goingStraightBackThenOpeningTheSameList_sendsTheFirstRowAgain() {
        val service = service()
        service.rowsSent("albums", letters)
        service.rowsSent("album_letter:K", albums)
        service.rowsSent("albums", letters)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

        assertEquals(1, service.rowsSent("album_letter:K", albums))
    }

    @Test
    @Config(sdk = [33])
    fun service_sendsOtherAppsTheWholeList() {
        val service = service()
        service.rowsSent("albums", letters, isAndroidAuto = false)

        assertEquals(30, service.rowsSent("album_letter:K", albums, isAndroidAuto = false))
    }

    @Test
    @Config(sdk = [33])
    fun service_asksForNothingOnceDestroyed() {
        val service = service()
        service.rowsSent("albums", letters)
        service.rowsSent("album_letter:K", albums)

        service.onDestroy()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))

        assertFalse(service.logText().contains("first row sent"))
    }

    private fun service(): MyMusicService {
        BrowseLog.resetForTesting()
        return Robolectric.buildService(MyMusicService::class.java).create().get()
    }

    private fun MyMusicService.rowsSent(listId: String, items: List<MediaItem>, isAndroidAuto: Boolean = true): Int {
        var rows = -1
        sendOpenedList(listId, items, isAndroidAuto) { rows = it.size }
        return rows
    }

    private fun MyMusicService.logText(): String {
        val copy = File(cacheDir, "log.txt")
        assertTrue(BrowseLog.get(this).exportTo(copy))
        return copy.readText()
    }
}
