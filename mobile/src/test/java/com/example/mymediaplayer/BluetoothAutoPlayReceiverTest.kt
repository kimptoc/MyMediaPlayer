package com.example.mymediaplayer

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import com.example.mymediaplayer.shared.BrowseLog
import com.example.mymediaplayer.shared.MyMusicService
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class BluetoothAutoPlayReceiverTest {

    private lateinit var context: Application
    private lateinit var receiver: BluetoothAutoPlayReceiver
    private lateinit var prefs: android.content.SharedPreferences

    private val testAddress = "00:11:22:33:44:55"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BrowseLog.resetForTesting()
        receiver = BluetoothAutoPlayReceiver()
        prefs = context.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE)

        // Grant BLUETOOTH_CONNECT permission for Android 12+
        shadowOf(context).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)

        // Set up base preconditions for autoplay to proceed past early returns
        prefs.edit()
            .putBoolean("bt_autoplay_enabled", true)
            .putStringSet("bt_autoplay_addresses", setOf(testAddress))
            .apply()

        // The service keeps the song to resume in its own settings, not the phone app's.
        val servicePrefs = context.getSharedPreferences("service_prefs", Context.MODE_PRIVATE)
        servicePrefs.edit().putString("resume_media_uri", "content://media/test").apply()
        setServicePrefs(servicePrefs)
    }

    @After
    fun tearDown() = setServicePrefs(null)

    private fun setServicePrefs(value: android.content.SharedPreferences?) {
        MyMusicService::class.java.getDeclaredField("prefsInstance").apply { isAccessible = true }.set(null, value)
    }

    private fun createConnectedIntent(isBonded: Boolean = true): Intent {
        @Suppress("DEPRECATION")
        val adapter = BluetoothAdapter.getDefaultAdapter()
        val bluetoothDevice = adapter.getRemoteDevice(testAddress)

        if (isBonded) {
            shadowOf(adapter).setBondedDevices(setOf(bluetoothDevice))
            // Robolectric BluetoothDevice shadow doesn't automatically update bond state when set in adapter
            shadowOf(bluetoothDevice).setBondState(BluetoothDevice.BOND_BONDED)
        } else {
            shadowOf(bluetoothDevice).setBondState(BluetoothDevice.BOND_NONE)
        }

        return Intent(BluetoothDevice.ACTION_ACL_CONNECTED).apply {
            putExtra(BluetoothDevice.EXTRA_DEVICE, bluetoothDevice)
        }
    }

    @Test
    fun `when connection happens with unbonded device, it is rejected`() {
        val intent = createConnectedIntent(isBonded = false)
        receiver.onReceive(context, intent)

        assertEquals("unbonded_device", prefs.getString("bt_last_reason", null))
    }

    @Test
    fun `the log says why an untrusted device did not start playback, without naming it`() {
        prefs.edit().remove("bt_autoplay_addresses").apply()

        receiver.onReceive(context, createConnectedIntent())

        val file = java.io.File(context.cacheDir, "log.txt")
        assertTrue(BrowseLog.get(context).exportTo(file))
        val log = file.readText()
        assertTrue(log, log.contains("Bluetooth device connected, auto-play: untrusted_device"))
        assertTrue(log, !log.contains(testAddress))
    }

    @Test
    fun `when connection happens within 3 seconds of last autoplay, it is throttled`() {
        // Set last autoplay to "now" minus 1000ms
        val now = SystemClock.elapsedRealtime()
        prefs.edit().putLong("bt_last_autoplay_ms", now - 1000L).apply()

        val intent = createConnectedIntent()
        receiver.onReceive(context, intent)

        // Verify reason is 'throttled'
        assertEquals("throttled", prefs.getString("bt_last_reason", null))

        // Verify service was not started
        val shadowContext = shadowOf(context)
        val nextStartedService = shadowContext.nextStartedService
        assertEquals(null, nextStartedService)
    }

    @Test
    fun `the receiver is exported, so that Bluetooth can reach it`() {
        val connected = Intent(BluetoothDevice.ACTION_ACL_CONNECTED).setPackage(context.packageName)
        val found = context.packageManager.queryBroadcastReceivers(connected, 0).map { it.activityInfo }

        assertEquals(listOf(BluetoothAutoPlayReceiver::class.java.name), found.map { it.name })
        assertTrue(found.single().exported)
    }

    @Test
    fun `an autoplay from before the phone restarted does not throttle`() {
        prefs.edit().putLong("bt_last_autoplay_ms", SystemClock.elapsedRealtime() + 60_000L).apply()

        receiver.onReceive(context, createConnectedIntent())

        assertEquals("triggered", prefs.getString("bt_last_reason", null))
    }

    @Test
    fun `music that is already playing is left alone`() {
        shadowOf(context.getSystemService(AudioManager::class.java)).setIsMusicActive(true)

        receiver.onReceive(context, createConnectedIntent())

        assertEquals("music_already_playing", prefs.getString("bt_last_reason", null))
        assertEquals(null, shadowOf(context).nextStartedService)
    }

    @Test
    fun `an app that took over is left alone, even while it is paused`() {
        MyMusicService.getPrefs(context).edit().putBoolean(MyMusicService.KEY_OTHER_APP_TOOK_OVER, true).apply()

        receiver.onReceive(context, createConnectedIntent())

        assertEquals("another_app_took_over", prefs.getString("bt_last_reason", null))
        assertEquals(null, shadowOf(context).nextStartedService)
    }

    @Test
    fun `when connection happens after 3 seconds of last autoplay, it triggers`() {
        // Set last autoplay to "now" minus 4000ms
        val now = SystemClock.elapsedRealtime()
        prefs.edit().putLong("bt_last_autoplay_ms", now - 4000L).apply()

        val intent = createConnectedIntent()
        receiver.onReceive(context, intent)

        // Verify reason is 'triggered'
        assertEquals("triggered", prefs.getString("bt_last_reason", null))

        // Verify last_autoplay_ms was updated
        val updatedLastMs = prefs.getLong("bt_last_autoplay_ms", 0L)
        assertTrue(updatedLastMs >= now)

        // Verify service was started
        val shadowContext = shadowOf(context)
        val nextStartedService = shadowContext.nextStartedService
        assertNotNull(nextStartedService)
        assertEquals(MyMusicService.ACTION_BT_AUTOPLAY, nextStartedService?.action)
    }
}
