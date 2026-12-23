package com.example.mymediaplayer

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.DemoModeReceiver
import com.example.mymediaplayer.shared.MediaCacheDatabase
import com.example.mymediaplayer.shared.MyMusicService
import com.example.mymediaplayer.shared.StorageProfile
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** #564: the phone app in demo mode. The service's side is in the shared module's DemoModeTest. */
@RunWith(RobolectricTestRunner::class)
class DemoModeAppTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    @After
    fun leaveDemoMode() {
        DemoModeReceiver.set(app, on = false)
        restartProcess()
    }

    @Test
    fun phoneApp_showsTheDemoLibrary_andKeepsItsChangesOutOfTheRealSettings() {
        val real = app.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE)
        real.edit().putString("tree_uri", "content://docs/tree/real").putString("playlist_tree_uri", "content://docs/tree/save")
            .putStringSet("favorite_uris", setOf("real")).putString("search_history", "real search").commit()
        val before = realFiles()

        DemoModeReceiver.set(app, on = true)
        restartProcess()
        assertTrue(StorageProfile.isDemo)
        // Robolectric can't bind a media browser service.
        shadowOf(app).declareComponentUnbindable(ComponentName(app, MyMusicService::class.java))
        val activity = Robolectric.buildActivity(MainActivity::class.java).create().get()
        val viewModel = androidx.lifecycle.ViewModelProvider(activity)[MainViewModel::class.java]
        await { viewModel.uiState.value.let { !it.scan.isScanning && it.scan.scannedFiles.isNotEmpty() && !it.isPreferencesLoading } }

        val state = viewModel.uiState.value
        assertTrue(state.scan.scannedFiles.all { it.uriString.startsWith("file:") && "/demo/" in it.uriString })
        assertEquals(4, state.scan.discoveredPlaylists.size)
        assertEquals(7, state.favoriteUris.size)
        assertTrue(state.playCounts.isNotEmpty())
        val prompt = MainActivity::class.java.getDeclaredField("showPlaylistSaveFolderPrompt").apply { isAccessible = true }
        assertEquals(false, (prompt.get(activity) as androidx.compose.runtime.State<*>).value)

        val song = state.scan.scannedFiles.first()
        viewModel.toggleFavorite(song.uriString)
        viewModel.toggleFlaggedUri(song.uriString)
        viewModel.updateSearchQuery("rain")
        viewModel.clearSearch()
        viewModel.updatePlaybackState(
            PlaybackStateCompat.STATE_PLAYING, song.uriString, song.title, song.artist,
            positionMs = 0, positionUpdatedAtElapsedMs = 0, playbackSpeed = 1f, durationMs = 1000
        )
        val playlist = state.scan.discoveredPlaylists.first()
        viewModel.addManyToExistingPlaylist(playlist, listOf(song))
        assertTrue(viewModel.uiState.value.playlist.playlistMessage.orEmpty().startsWith("Added 1 song"))
        viewModel.renamePlaylist(playlist, "New name")
        viewModel.deletePlaylist(playlist)
        viewModel.createPlaylistFromSongs("Another", listOf(song))
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(before, realFiles())

        DemoModeReceiver.set(app, on = false)
        restartProcess()
        assertEquals(before, realFiles())
        assertEquals(setOf("real"), MainViewModel(app).uiState.value.favoriteUris)
    }

    @Test
    fun onlyAdb_canReachTheSwitch() {
        val pm = app.packageManager
        val receiver = pm.getReceiverInfo(ComponentName(app, DemoModeReceiver::class.java), 0)
        assertTrue(receiver.exported)
        assertEquals("android.permission.DUMP", receiver.permission)
        val provider = pm.getPackageInfo(app.packageName, PackageManager.GET_PROVIDERS).providers!!
            .single { it.name.endsWith("DemoModeProvider") }
        assertFalse(provider.exported)
    }

    private fun restartProcess() {
        val instance = MediaCacheDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (instance.get(null) as MediaCacheDatabase?)?.close()
        instance.set(null, null)
        StorageProfile.chooseAtProcessStart(app)
    }

    private fun realFiles(): Map<String, List<Byte>> = File(app.applicationInfo.dataDir).walk()
        .filter { it.isFile && "/demo" !in it.path && "/code_cache/" !in it.path }
        .associate { it.path to it.readBytes().toList() }

    private fun await(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
}
