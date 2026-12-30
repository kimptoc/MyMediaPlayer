package com.example.mymediaplayer.shared

import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class BrowseLogTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val time = LocalDateTime.of(2026, 12, 30, 11, 32, 5)

    private fun log(maxBytes: Long = 10_000) = BrowseLog(maxBytes, { time }) { folder.root }

    private fun exported(log: BrowseLog): List<String> {
        val target = File(folder.root, "share/log.txt")
        assertTrue(log.exportTo(target))
        return target.readLines()
    }

    @Test
    fun nothingToExportBeforeAnythingIsLogged() {
        assertFalse(log().exportTo(File(folder.root, "share/log.txt")))
    }

    @Test
    fun exportsLinesInOrderWithTheirTimes() {
        val log = log()
        log.add("first")
        log.add("second\nline")

        assertEquals(
            listOf("2026-12-30 11:32:05.000 first", "2026-12-30 11:32:05.000 second line"),
            exported(log)
        )
    }

    @Test
    fun linesSurviveTheAppRestarting() {
        log().run { add("before"); exported(this) }
        val restarted = log()
        restarted.add("after")

        assertEquals(listOf("before", "after"), exported(restarted).map { it.substringAfterLast(' ') })
    }

    @Test
    fun dropsTheOldestLinesOnceFull() {
        val log = log(maxBytes = 300)
        repeat(100) { log.add("line$it") }

        val kept = exported(log).map { it.substringAfterLast(' ') }

        assertEquals("the newest lines are kept, with none missing", (100 - kept.size until 100).map { "line$it" }, kept)
        assertTrue("kept ${kept.size}", kept.size in 10..30)
    }

    @Test
    fun stopsGrowingWhenItCannotMoveTheFullFile() {
        val older = File(folder.root, StorageProfile.name("android-auto-log.old.txt"))
        File(older, "in the way").apply { parentFile!!.mkdirs() }.writeText("x")
        val log = log(maxBytes = 300)

        repeat(100) { log.add("line$it") }
        exported(log)

        assertTrue(File(folder.root, StorageProfile.name("android-auto-log.txt")).length() < 400)
    }

    @Test
    fun searchTextIsLeftOutOfListIds() {
        assertEquals("search_query:(hidden)", MyMusicService.listIdForLog("search_query:pat%20benatar"))
        assertEquals("album:Best%20Shots", MyMusicService.listIdForLog("album:Best%20Shots"))
    }
}
