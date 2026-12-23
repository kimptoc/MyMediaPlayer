package com.example.mymediaplayer.shared

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.provider.MediaStore
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/** #564: demo mode must leave the user's own library, settings and playlists exactly as they were. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class DemoModeTest {

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val realSong = MediaFileInfo(
        "content://media/external/audio/media/1", "real.mp3", 9L, title = "Real Song", artist = "Real Artist",
        album = "Real Album", genre = "Rock", year = 1999
    )
    private val realPlaylist = PlaylistInfo("content://docs/tree/real/document/real.m3u", "real.m3u")
    private val device = Robolectric.buildContentProvider(DeviceMusic::class.java).create(MediaStore.AUTHORITY).get()

    /** The phone's own music, counting how often it's read. */
    class DeviceMusic : ContentProvider() {
        var queries = 0
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor {
            queries++
            return MatrixCursor(p ?: arrayOf("_id"))
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }

    @Before
    fun setup() {
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        restartProcess()
        saveRealState()
    }

    @After
    fun reset() {
        DemoModeReceiver.set(context, on = false)
        restartProcess()
        MyMusicService.metadataDispatcher = Dispatchers.IO
    }

    @Test
    fun usingDemoMode_changesNoneOfTheRealFiles_andLeavingBringsTheLibraryBack() {
        // Robolectric has no keystore, so stand in for the real encrypted settings and API keys.
        val encryptedNames = listOf("mymediaplayer_prefs_encrypted", "mymediaplayer_api_keys")
        encryptedNames.forEach { name ->
            context.getSharedPreferences(name, Context.MODE_PRIVATE).edit().putString("secret", name).commit()
        }
        val before = hashOfRealFiles()
        assertTrue(before.keys.toString(), before.keys.any { it.endsWith("databases/media_cache.db") })
        assertTrue(before.keys.toString(), before.keys.any { it.endsWith("mymediaplayer_prefs.xml") })
        assertTrue(before.keys.toString(), before.keys.any { it.endsWith("files/playback_queue.txt") })

        DemoModeReceiver.set(context, on = true)
        assertEquals("turning it on", before, hashOfRealFiles())
        restartProcess()
        encryptedNames.forEach { useEncryptedPrefs(it) }
        assertNull(ApiKeyStore.getPrefs(context))

        val (controller, service) = startService()
        val songs = service.mediaCacheService.cachedFiles
        songs.forEach { markPlayable(service, it) }
        service.playProvidedUriListForTesting(songs.map { it.uriString }, shuffle = true, queueTitle = "All Songs")
        idle()
        assertEquals(PlaybackStateCompat.STATE_PLAYING, service.playbackState())
        service.handleSkipToNextForTesting()
        idle()
        val prefs = MyMusicService.getPrefs(service)
        val flagged = prefs.getStringSet("flagged_uris", emptySet())!!.toSet()
        callOnSession(service, "handleCustomActionFlag")
        assertFalse("the flag was saved", flagged == prefs.getStringSet("flagged_uris", emptySet()))
        // As the phone app sends them.
        callOnSession(service, "handleSetPlaylists", Bundle().apply {
            putStringArrayList("playlist_uris", ArrayList(service.mediaCacheService.discoveredPlaylists.map { it.uriString }))
            putStringArrayList("playlist_names", ArrayList(service.mediaCacheService.discoveredPlaylists.map { it.displayName }))
        })
        service.setRepeatModeForTesting(PlaybackStateCompat.REPEAT_MODE_ALL)
        service.handlePlaybackErrorForTesting("Playback error")
        prefs.edit().putStringSet("favorite_uris", emptySet()).putString("play_counts", "").commit()
        val playlist = service.mediaCacheService.discoveredPlaylists.first()
        assertTrue(PlaylistService().overwritePlaylist(service, Uri.parse(playlist.uriString), songs.take(2)))
        // Saving and reloading the library, which also writes the load diagnostics.
        offMain {
            service.mediaCacheService.persistCache(service, Uri.parse("content://elsewhere"), 5)
            assertNotNull(service.mediaCacheService.loadPersistedCache(service, Uri.parse("content://elsewhere"), 5))
        }
        idle()
        controller.destroy()

        assertEquals("while in demo mode", before, hashOfRealFiles())

        DemoModeReceiver.set(context, on = false)
        restartProcess()
        assertEquals("after leaving", before, hashOfRealFiles())

        val real = offMain {
            MediaCacheService().loadPersistedCache(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, 77)!!
        }
        assertEquals(listOf(realSong), real.files)
        assertEquals(listOf(realPlaylist), real.playlists)
        val realPrefs = MyMusicService.getPrefs(context)
        assertEquals(setOf(realSong.uriString), realPrefs.getStringSet("favorite_uris", null))
        assertEquals(realSong.uriString, realPrefs.getString("resume_media_uri", null))
        assertEquals(listOf(realSong.uriString), QueueStore(File(context.filesDir, MyMusicService.QUEUE_FILE_NAME)).read())
    }

    @Test
    fun serviceStartedOnItsOwn_servesOnlyTheDemoLibrary_inEveryList() {
        enterDemoMode()
        val queriesBefore = device.queries
        val (controller, service) = startService()

        val titles = service.mediaCacheService.cachedFiles.map { it.title }.toSet()
        assertTrue(titles.size in 25..40)
        assertFalse(realSong.title in titles)
        val lists = listOf(
            MyMusicService.ROOT_ID, MyMusicService.HOME_ID, MyMusicService.SONGS_ID, MyMusicService.SONGS_ALL_ID,
            MyMusicService.PLAYLISTS_ID, MyMusicService.ALBUMS_ID, MyMusicService.GENRES_ID,
            MyMusicService.ARTISTS_ID, MyMusicService.DECADES_ID, MyMusicService.SEARCH_ID
        )
        service.mediaCacheService.buildAlbumArtistIndexesFromCache()
        lists.forEach { list ->
            val items = service.buildMediaItems(list)
            assertTrue("$list is empty", items.isNotEmpty())
            assertFalse(list, items.any { it.description.title.toString().contains("real", ignoreCase = true) })
        }
        listOf("favorites", "flagged", "recently_added", "most_played", "not_heard_recently", "christmas", "worship")
            .forEach { id ->
                val items = service.buildMediaItems("smart_playlist:$id")
                assertTrue("$id is empty", items.any { it.description.title.toString() in titles })
            }
        service.mediaCacheService.discoveredPlaylists.forEach { playlist ->
            val songs = PlaylistService().readPlaylist(service, Uri.parse(playlist.uriString))
            assertTrue(playlist.displayName, songs.size >= 4)
            assertTrue(songs.all { service.mediaCacheService.getFileByUri(it.uriString) != null })
        }
        assertEquals("the phone's own music was read", queriesBefore, device.queries)
        controller.destroy()
    }

    @Test
    fun rescanning_givesTheDemoLibraryAgain() = runBlocking {
        enterDemoMode()
        val phone = MediaCacheService()
        phone.scanWholeDevice(context)
        val (controller, service) = startService()
        assertEquals(phone.cachedFiles.toSet(), service.mediaCacheService.cachedFiles.toSet())
        assertEquals(phone.discoveredPlaylists.toSet(), service.mediaCacheService.discoveredPlaylists.toSet())
        controller.destroy()
        Unit
    }

    @Test
    fun demoMode_andItsChanges_surviveARestart() {
        enterDemoMode()
        MyMusicService.getPrefs(context).edit().putStringSet("favorite_uris", setOf("x")).commit()

        restartProcess()

        assertTrue(StorageProfile.isDemo)
        assertEquals(setOf("x"), MyMusicService.getPrefs(context).getStringSet("favorite_uris", null))
        val (controller, service) = startService()
        assertTrue(service.mediaCacheService.cachedFiles.size in 25..40)
        controller.destroy()
    }

    @Test
    fun demoPlaylists_cannotBeRenamedOrDeleted() {
        enterDemoMode()
        val (controller, service) = startService()
        val playlists = service.mediaCacheService.discoveredPlaylists
        assertEquals(4, playlists.size)
        playlists.forEach { playlist ->
            val uri = Uri.parse(playlist.uriString)
            val file = File(uri.path!!)
            val before = file.readText()
            assertNull(playlist.displayName, PlaylistService().renamePlaylist(service, uri, "Renamed"))
            assertFalse(playlist.displayName, PlaylistService().deletePlaylist(service, uri, playlist.displayName))
            assertEquals(playlist.displayName, before, file.readText())
        }
        controller.destroy()
    }

    @Test
    fun turningItOnOrOff_waitsForTheNextProcess() {
        DemoModeReceiver.set(context, on = true)
        assertFalse(StorageProfile.isDemo)
        assertEquals("mymediaplayer_prefs", StorageProfile.name("mymediaplayer_prefs"))
        restartProcess()
        DemoModeReceiver.set(context, on = false)
        assertTrue(StorageProfile.isDemo)
        restartProcess()
        assertFalse(StorageProfile.isDemo)
    }

    @Test
    fun announcements_stayOff_evenWhenTurnedOnInTheSettings() {
        enterDemoMode()
        MyMusicService.getPrefs(context).edit()
            .putBoolean("track_voice_intro_enabled", true).putBoolean("track_voice_outro_enabled", true).commit()
        val (controller, service) = startService()
        listOf("trackVoiceIntroEnabled", "trackVoiceOutroEnabled").forEach { assertEquals(it, false, field(service, it)) }
        MyMusicService::class.java.getDeclaredMethod("ensureTextToSpeechInitialized").apply { isAccessible = true }
            .invoke(service)
        assertNull(field(service, "textToSpeech"))
        controller.destroy()
    }

    private fun saveRealState() {
        context.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE).edit()
            .putBoolean("scan_whole_drive", true)
            .putInt("scan_limit", 77)
            .putStringSet("favorite_uris", setOf(realSong.uriString))
            .putStringSet("flagged_uris", setOf(realSong.uriString))
            .putString("play_counts", "${realSong.uriString}\t5")
            .putString("last_played_at", "${realSong.uriString}\t123456")
            .putString("search_history", "real search")
            .putString("resume_media_uri", realSong.uriString)
            .commit()
        MediaCacheService().apply {
            addFile(realSong)
            addPlaylist(realPlaylist)
            offMain { persistCache(context, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, 77) }
            recordLoadStarted(context, 1)
            recordLoadFinished(context)
        }
        QueueStore(File(context.filesDir, MyMusicService.QUEUE_FILE_NAME)).apply {
            saveIfChanged(listOf(realSong))
            flush()
        }
        File(context.filesDir, "anything_else.txt").writeText("real")
        closeDatabase()
    }

    private fun enterDemoMode() {
        DemoModeReceiver.set(context, on = true)
        restartProcess()
        assertTrue(StorageProfile.isDemo)
    }

    /** Drops everything the app holds in memory, as a new process would, and picks its files again. */
    private fun restartProcess() {
        closeDatabase()
        MyMusicService.clearPrefsCacheForTesting()
        EncryptedPrefsManager.clearCacheForTesting()
        StorageProfile.chooseAtProcessStart(context)
    }

    // Room refuses to run on the main thread.
    private fun <T> offMain(block: () -> T): T = runBlocking(Dispatchers.IO) { block() }

    private fun closeDatabase() {
        val instance = MediaCacheDatabase::class.java.getDeclaredField("instance").apply { isAccessible = true }
        (instance.get(null) as MediaCacheDatabase?)?.close()
        instance.set(null, null)
    }

    private fun useEncryptedPrefs(name: String) {
        val instances = EncryptedPrefsManager::class.java.getDeclaredField("prefsInstances").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        (instances.get(EncryptedPrefsManager) as MutableMap<String, SharedPreferences>)[name] =
            context.getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    /** Every file the app has, except demo mode's own. */
    private fun hashOfRealFiles(): Map<String, String> = File(context.applicationInfo.dataDir).walk()
        .filter { it.isFile && "/demo" !in it.path }
        .associate { file ->
            file.path to MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
        }

    private fun startService(): Pair<ServiceController<MyMusicService>, MyMusicService> {
        val controller = Robolectric.buildService(MyMusicService::class.java).create()
        val service = controller.get()
        val deadline = System.currentTimeMillis() + 10_000
        while ((field(service, "scanGuard") as java.util.concurrent.atomic.AtomicBoolean).get()) {
            check(System.currentTimeMillis() < deadline) { "library didn't load" }
            Thread.sleep(10)
        }
        idle()
        assertNotNull(service.mediaCacheService.cachedFiles.firstOrNull())
        return controller to service
    }

    private fun markPlayable(service: MyMusicService, file: MediaFileInfo) = ShadowMediaPlayer.addMediaInfo(
        DataSource.toDataSource(service, Uri.parse(file.uriString)), ShadowMediaPlayer.MediaInfo(120_000, 0)
    )

    // Called directly: Robolectric's sessions don't say who the caller is, so the service refuses them.
    private fun callOnSession(service: MyMusicService, method: String, vararg args: Any) {
        val callback = field(service, "callback")!!
        callback.javaClass.declaredMethods.single { it.name == method }.apply { isAccessible = true }.invoke(callback, *args)
    }

    private fun MyMusicService.playbackState() =
        MediaControllerCompat(this, sessionToken!!).playbackState?.state

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun field(service: MyMusicService, name: String): Any? =
        MyMusicService::class.java.getDeclaredField(name).apply { isAccessible = true }.get(service)
}
