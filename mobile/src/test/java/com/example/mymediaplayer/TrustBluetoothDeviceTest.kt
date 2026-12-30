package com.example.mymediaplayer

import android.Manifest
import android.app.Application
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowToast

/** #581: adding the connected Bluetooth device as a trusted one used to crash the app. */
@RunWith(RobolectricTestRunner::class)
class TrustBluetoothDeviceTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val adapter = (app.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter
    private val a2dp = Shadow.newInstanceOf(BluetoothA2dp::class.java)
    private val headset = Shadow.newInstanceOf(BluetoothHeadset::class.java)

    @Before
    fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.BLUETOOTH_CONNECT)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, a2dp)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET, headset)
    }

    private fun device(address: String): BluetoothDevice = adapter.getRemoteDevice(address)

    private fun tapAddCurrentDevice() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).get()
        MainActivity::class.java.getDeclaredMethod("addCurrentBluetoothDeviceToAllowlist")
            .apply { isAccessible = true }.invoke(activity)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun trusted(): Set<String> = app.getSharedPreferences("mymediaplayer_prefs", Context.MODE_PRIVATE)
        .getStringSet("bt_autoplay_addresses", emptySet()).orEmpty()

    @Test
    fun trustsDevicesConnectedForMusicOrCalls() {
        shadowOf(a2dp).addDevice(device("00:11:22:33:44:55"), BluetoothProfile.STATE_CONNECTED)
        shadowOf(headset).addConnectedDevice(device("00:11:22:33:44:55"))
        shadowOf(headset).addConnectedDevice(device("00:11:22:33:44:66"))

        tapAddCurrentDevice()

        assertEquals(setOf("00:11:22:33:44:55", "00:11:22:33:44:66"), trusted())
    }

    @Test
    fun saysSoWhenNothingIsConnected() {
        tapAddCurrentDevice()

        assertEquals(emptySet<String>(), trusted())
        assertEquals("No connected Bluetooth audio device", ShadowToast.getTextOfLatestToast())
    }

    @Test
    fun goesOnWithoutAProfileThatNeverAnswers() {
        val connected = device("00:11:22:33:44:55")
        shadowOf(a2dp).addDevice(connected, BluetoothProfile.STATE_CONNECTED)
        val results = mutableListOf<List<BluetoothDevice>>()

        findConnectedAudioDevices(app, adapter, askForProxy = { listener, profile ->
            if (profile == BluetoothProfile.A2DP) listener.onServiceConnected(profile, a2dp)
            true
        }) { results += it }
        assertEquals(emptyList<List<BluetoothDevice>>(), results)
        shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(BLUETOOTH_ANSWER_TIMEOUT_MS))

        assertEquals(listOf(listOf(connected)), results)
    }

    @Test
    fun saysSoWhenBluetoothCannotBeAsked() {
        shadowOf(adapter).setProfileProxy(BluetoothProfile.A2DP, null)
        shadowOf(adapter).setProfileProxy(BluetoothProfile.HEADSET, null)

        tapAddCurrentDevice()

        assertEquals("No connected Bluetooth audio device", ShadowToast.getTextOfLatestToast())
    }
}
