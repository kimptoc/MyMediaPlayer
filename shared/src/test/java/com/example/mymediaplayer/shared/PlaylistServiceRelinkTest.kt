package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaylistServiceRelinkTest {

    private class FakePlaylistService(private val entries: List<MediaFileInfo>) : PlaylistService() {
        var written: List<MediaFileInfo>? = null
        override fun readPlaylist(context: Context, playlistUri: Uri) = entries
        override fun overwritePlaylist(context: Context, playlistUri: Uri, files: List<MediaFileInfo>): Boolean {
            written = files
            return true
        }
    }

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val playlistUri = Uri.parse("content://test/p.m3u")
    private fun ms(id: Int) = "content://media/external/audio/media/$id"

    @Test
    fun relinkedEntries_areReturnedAndSavedBack() {
        val service = FakePlaylistService(
            listOf(MediaFileInfo(ms(1), "keep.m4a", 0L), MediaFileInfo(ms(99), "moved.m4a", 0L))
        )
        val library = listOf(MediaFileInfo(ms(1), "keep.m4a", 1L), MediaFileInfo(ms(200), "moved.m4a", 1L))

        val tracks = service.readPlaylistRelinked(context, playlistUri, library) { true }

        assertEquals(listOf(ms(1), ms(200)), tracks.map { it.uriString })
        assertEquals(listOf(ms(1), ms(200)), service.written?.map { it.uriString })
    }

    @Test
    fun nothingRelinked_doesNotRewritePlaylist() {
        val service = FakePlaylistService(listOf(MediaFileInfo(ms(1), "keep.m4a", 0L)))
        val library = listOf(MediaFileInfo(ms(1), "keep.m4a", 1L))

        service.readPlaylistRelinked(context, playlistUri, library) { true }

        assertNull(service.written)
    }
}
