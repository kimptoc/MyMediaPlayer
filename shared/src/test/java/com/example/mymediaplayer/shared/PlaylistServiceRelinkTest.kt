package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows

@RunWith(RobolectricTestRunner::class)
class PlaylistServiceRelinkTest {

    private class FakePlaylistService(
        private val read: PlaylistRead,
        private val overwriteResult: Boolean = true,
        private val reRead: PlaylistRead = read
    ) : PlaylistService() {
        var written: List<MediaFileInfo>? = null
        private var reads = 0
        override fun readPlaylistWithStatus(context: Context, playlistUri: Uri) =
            if (reads++ == 0) read else reRead
        override fun overwritePlaylist(context: Context, playlistUri: Uri, files: List<MediaFileInfo>): Boolean {
            written = files
            return overwriteResult
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val playlistUri = Uri.parse("content://test/p.m3u")
    private fun ms(id: Int) = "content://media/external/audio/media/$id"

    private val entries = listOf(
        MediaFileInfo(ms(1), "keep.m4a", 0L),
        MediaFileInfo(ms(99), "moved.m4a", 0L),
        MediaFileInfo(ms(98), "gone.m4a", 0L)
    )
    private val library = listOf(MediaFileInfo(ms(1), "keep.m4a", 1L), MediaFileInfo(ms(200), "moved.m4a", 1L))

    @Test
    fun relinkedEntries_areReturnedAndSavedBack_keepingUnmatchedOnes() {
        val service = FakePlaylistService(PlaylistService.PlaylistRead(entries, complete = true, rewritable = true))

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertEquals(listOf(ms(1), ms(200), ms(98)), tracks.map { it.uriString })
        assertEquals(listOf(ms(1), ms(200), ms(98)), service.written?.map { it.uriString })
    }

    @Test
    fun nothingRelinked_doesNotRewritePlaylist() {
        val service = FakePlaylistService(
            PlaylistService.PlaylistRead(entries.take(1), complete = true, rewritable = true)
        )

        service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertNull(service.written)
    }

    @Test
    fun incompleteRead_relinksInMemoryButDoesNotRewrite() {
        val service = FakePlaylistService(PlaylistService.PlaylistRead(entries, complete = false, rewritable = true))

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertEquals(ms(200), tracks[1].uriString)
        assertNull(service.written)
    }

    @Test
    fun nonAppFormatPlaylist_relinksInMemoryButDoesNotRewrite() {
        val service = FakePlaylistService(PlaylistService.PlaylistRead(entries, complete = true, rewritable = false))

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertEquals(ms(200), tracks[1].uriString)
        assertNull(service.written)
    }

    @Test
    fun failedWrite_stillReturnsRelinkedTracks() {
        val service = FakePlaylistService(
            PlaylistService.PlaylistRead(entries, complete = true, rewritable = true),
            overwriteResult = false
        )

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertEquals(listOf(ms(1), ms(200), ms(98)), tracks.map { it.uriString })
    }

    @Test
    fun persistFalse_relinksInMemoryButDoesNotRewrite() {
        val service = FakePlaylistService(PlaylistService.PlaylistRead(entries, complete = true, rewritable = true))

        val tracks = service.readPlaylistRelinked(context, playlistUri, library, persist = false) { it.toSet() }

        assertEquals(ms(200), tracks[1].uriString)
        assertNull(service.written)
    }

    @Test
    fun playlistChangedSinceRead_isNotOverwritten() {
        val appended = entries + MediaFileInfo(ms(500), "new.m4a", 0L)
        val service = FakePlaylistService(
            PlaylistService.PlaylistRead(entries, complete = true, rewritable = true),
            reRead = PlaylistService.PlaylistRead(appended, complete = true, rewritable = true)
        )

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { it.toSet() }

        assertEquals(ms(200), tracks[1].uriString)
        assertNull(service.written)
    }

    private fun readStatus(content: String): PlaylistService.PlaylistRead {
        val uri = Uri.parse("content://test/status.m3u")
        Shadows.shadowOf(context.contentResolver).registerInputStream(uri, ByteArrayInputStream(content.toByteArray()))
        return PlaylistService().readPlaylistWithStatus(context, uri)
    }

    @Test
    fun appWrittenPlaylist_isRewritable() {
        val content = PlaylistService().generateM3uContent(library)
        val read = readStatus(content)
        assertTrue(read.complete)
        assertTrue(read.rewritable)
        assertEquals(library.map { it.uriString }, read.entries.map { it.uriString })
    }

    @Test
    fun playlistWithExtraTagsOrDurations_isNotRewritable() {
        assertFalse(readStatus("#EXTM3U\n#EXTINF:241,Artist - Song\n${ms(1)}\n").rewritable)
        assertFalse(readStatus("#EXTM3U\n#PLAYLIST:Mine\n#EXTINF:-1,a.m4a\n${ms(1)}\n").rewritable)
        assertFalse(readStatus("${ms(1)}\n").rewritable)
    }
}
