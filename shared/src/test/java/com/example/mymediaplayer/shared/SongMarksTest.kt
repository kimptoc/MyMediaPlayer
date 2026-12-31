package com.example.mymediaplayer.shared

import android.content.Context
import android.os.Looper
import android.support.v4.media.session.MediaControllerCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import java.io.File

/** #541: favorites and flags shared by the phone and Android Auto, and errors for empty lists. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SongMarksTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val controllers = mutableListOf<ServiceController<MyMusicService>>()
    private val song = MediaFileInfo(uriString = "content://test/1", displayName = "a.mp3", sizeBytes = 1L, title = "A")

    @Before
    fun setup() {
        MyMusicService.metadataDispatcher = Dispatchers.Unconfined
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
    }

    @After
    fun reset() {
        MyMusicService.metadataDispatcher = Dispatchers.IO
        controllers.forEach { it.destroy() }
        idle()
    }

    @Test
    fun favoriteButton_marksTheSong_andChangesToRemove() {
        val service = serviceShowing(song)
        assertEquals(listOf("Flag", "Add to favorites"), service.buttons())

        press(service, "FAVORITE_TRACK")

        assertEquals(setOf(song.uriString), SongMarks.read(context, SongMark.FAVORITE))
        assertEquals(emptySet<String>(), SongMarks.read(context, SongMark.FLAG))
        assertEquals(listOf("Flag", "Remove from favorites"), service.buttons())

        press(service, "FAVORITE_TRACK")

        assertEquals(emptySet<String>(), SongMarks.read(context, SongMark.FAVORITE))
        assertEquals(listOf("Flag", "Add to favorites"), service.buttons())
    }

    @Test
    fun flagButton_stillFlagsTheSong() {
        val service = serviceShowing(song)

        press(service, "FLAG_TRACK")

        assertEquals(setOf(song.uriString), SongMarks.read(context, SongMark.FLAG))
        assertEquals(listOf("Unflag", "Add to favorites"), service.buttons())
    }

    @Test
    fun markingOnThePhone_redrawsTheButtons_andKeepsTheRestOfTheState() {
        val service = serviceShowing(song)
        service.updatePlaybackState(
            PlaybackStateCompat.STATE_ERROR, errorMessage = "Broken", positionMsOverride = 42_000L
        )

        SongMarks.toggle(context, SongMark.FAVORITE, song.uriString)
        idle()

        assertEquals(listOf("Flag", "Remove from favorites"), service.buttons())
        assertEquals(PlaybackStateCompat.STATE_ERROR, service.state().state)
        assertEquals("Broken", service.state().errorMessage.toString())
        assertEquals(42_000L, service.state().position)
    }

    @Test
    fun carLists_showWhichSongsAreMarked_exceptInTheListOfThatMark() {
        val service = serviceShowing(song)
        SongMark.entries.forEach { SongMarks.toggle(context, it, song.uriString) }

        fun shownIn(list: String) = service.buildMarkedItems(MyMusicService.SMART_PLAYLIST_PREFIX + list)
            .single { it.mediaId == song.uriString }.description.subtitle.toString()

        assertEquals("$FAVORITE_SYMBOL $FLAG_SYMBOL", shownIn(MyMusicService.SMART_PLAYLIST_RECENTLY_ADDED))
        assertEquals(FLAG_SYMBOL, shownIn(MyMusicService.SMART_PLAYLIST_FAVORITES))
        assertEquals(FAVORITE_SYMBOL, shownIn(MyMusicService.SMART_PLAYLIST_FLAGGED))
    }

    @Test
    fun marksInTheOldServiceSettings_joinThePhones_once() {
        val old = context.getSharedPreferences("old_service_settings", Context.MODE_PRIVATE)
        old.edit().putStringSet("flagged_uris", setOf("car", "both")).putString("other", "kept").commit()
        listOf("phone", "both").forEach { SongMarks.toggle(context, SongMark.FLAG, it) }

        SongMarks.moveFrom(old, context)

        assertEquals(setOf("car", "phone", "both"), SongMarks.read(context, SongMark.FLAG))
        assertFalse(old.contains("flagged_uris"))
        assertEquals("kept", old.getString("other", null))

        // Unflagging afterwards sticks.
        SongMarks.toggle(context, SongMark.FLAG, "car")
        SongMarks.moveFrom(old, context)
        assertEquals(setOf("phone", "both"), SongMarks.read(context, SongMark.FLAG))
    }

    // The service's settings may already hold car marks when the phone's are first copied in.
    @Test
    @Config(
        sdk = [34],
        shadows = [
            EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences::class,
            EncryptedPrefsManagerTest.ShadowMasterKeyBuilder::class
        ]
    )
    fun startingTheService_keepsCarAndPhoneMarks_whenThePhonesSettingsWereNeverCopied() {
        EncryptedPrefsManager.createOrGet(context, "mymediaplayer_prefs_encrypted")!!
            .edit().putStringSet("flagged_uris", setOf("car")).commit()
        context.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE)
            .edit().putStringSet("flagged_uris", setOf("phone")).commit()
        File(context.applicationInfo.dataDir, "shared_prefs/mymediaplayer_prefs.xml").apply {
            parentFile?.mkdirs()
            createNewFile()
        }

        serviceShowing(song)

        assertEquals(setOf("car", "phone"), SongMarks.read(context, SongMark.FLAG))
        assertTrue(MyMusicService.getPrefs(context).getBoolean("migration_completed", false))
        assertFalse(MyMusicService.getPrefs(context).contains("flagged_uris"))
    }

    @Test
    fun movingMarksFromTheSameSettings_keepsThem() {
        SongMarks.toggle(context, SongMark.FAVORITE, "a")
        SongMarks.moveFrom(context.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE), context)
        assertEquals(setOf("a"), SongMarks.read(context, SongMark.FAVORITE))
    }

    @Test
    fun playingAnEmptyList_saysItHasNoSongs() {
        val service = serviceShowing(song)
        listOf(
            "smart_playlist:favorites" to "Favorites",
            "action:play_all:smart_playlist:flagged" to "Flagged",
            "action:shuffle:album:Nothing%20Here" to "Nothing Here"
        ).forEach { (mediaId, name) ->
            service.callback().onPlayFromMediaId(mediaId, null)
            assertErrorShown(service, "There are no songs to play in \"$name\"")
        }
    }

    @Test
    fun askingForFavoritesByVoice_withNone_saysThereAreNone() {
        val service = serviceShowing(song)
        service.callback().onPlayFromSearch("play my favorites", null)
        assertErrorShown(service, "There are no songs to play in \"Favorites\"")
    }

    // Playing a list looks it up on a background thread first.
    private fun assertErrorShown(service: MyMusicService, message: String) {
        val deadline = System.currentTimeMillis() + 5_000
        while (service.state().errorMessage?.toString() != message && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
            idle()
        }
        assertEquals(message, service.state().errorMessage?.toString())
        assertEquals(PlaybackStateCompat.STATE_ERROR, service.state().state)
    }

    private fun serviceShowing(current: MediaFileInfo): MyMusicService {
        val controller = Robolectric.buildService(MyMusicService::class.java).create()
        controllers += controller
        val service = controller.get()
        idle()
        service.mediaCacheService.addFile(current)
        MyMusicService::class.java.getDeclaredField("currentFileInfo").apply { isAccessible = true }.set(service, current)
        service.updatePlaybackState(PlaybackStateCompat.STATE_PAUSED)
        return service
    }

    private fun press(service: MyMusicService, action: String) {
        val button = service.state().customActions.single { it.action == action }
        assertTrue(button.icon != 0)
        // Not onCustomAction: it checks who's calling, and Robolectric's session has no caller.
        val handler = mapOf(
            "FLAG_TRACK" to "handleCustomActionFlag",
            "FAVORITE_TRACK" to "handleCustomActionFavorite"
        ).getValue(action)
        val callback = service.callback()
        callback.javaClass.getDeclaredMethod(handler).apply { isAccessible = true }.invoke(callback)
        idle()
    }

    // Robolectric's session doesn't pass a controller's commands on to its callback.
    private fun MyMusicService.callback() = MyMusicService::class.java.getDeclaredField("callback")
        .apply { isAccessible = true }.get(this) as MediaSessionCompat.Callback

    private fun MyMusicService.state() = MediaControllerCompat(this, sessionToken!!).playbackState

    private fun MyMusicService.buttons() = state().customActions.map { it.name.toString() }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()
}
