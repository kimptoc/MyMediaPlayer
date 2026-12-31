package com.example.mymediaplayer

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.annotation.SuppressLint
import android.media.AudioManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.IntentCompat
import com.example.mymediaplayer.shared.BrowseLog
import com.example.mymediaplayer.shared.MyMusicService
import com.example.mymediaplayer.shared.StorageProfile

class BluetoothAutoPlayReceiver : BroadcastReceiver() {

    companion object {
        private val PREFS_NAME get() = StorageProfile.name("mymediaplayer_prefs")
        private const val KEY_BT_AUTOPLAY_ENABLED = "bt_autoplay_enabled"
        private const val KEY_BT_AUTOPLAY_ADDRESSES = "bt_autoplay_addresses"
        private const val KEY_BT_AUTOPLAY_DEVICES = "bt_autoplay_devices"
        private const val KEY_BT_LAST_AUTOPLAY_MS = "bt_last_autoplay_ms"
        private const val KEY_BT_LAST_EVENT_MS = "bt_last_event_ms"
        private const val KEY_BT_LAST_REASON = "bt_last_reason"
        private const val KEY_BT_LAST_DEVICE = "bt_last_device"
        private const val KEY_BT_LAST_DEVICE_NAME = "bt_last_device_name"
        private const val KEY_RESUME_MEDIA_URI = "resume_media_uri"
    }

    @SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != BluetoothDevice.ACTION_ACL_CONNECTED) return

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_BT_AUTOPLAY_ENABLED, false)) {
            record(context, prefs, "disabled")
            return
        }
        if (!hasBluetoothConnectPermission(context)) {
            record(context, prefs, "no_permission")
            return
        }

        val device = try {
            IntentCompat.getParcelableExtra(intent, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } catch (e: Exception) {
            null
        } ?: run {
            record(context, prefs, "no_device")
            return
        }

        val address = runCatching { device.address }.getOrNull() ?: run {
            record(context, prefs, "no_address")
            return
        }
        val allowlist = trustedAddresses(prefs)
        @Suppress("MissingPermission")
        val name = runCatching { device.name }.getOrNull()

        @Suppress("MissingPermission")
        if (runCatching { device.bondState }.getOrNull() != BluetoothDevice.BOND_BONDED) {
            record(context, prefs, "unbonded_device", address, name)
            return
        }

        if (address !in allowlist) {
            record(context, prefs, "untrusted_device", address, name)
            return
        }

        // Saved by the service, whose settings are kept apart from the phone app's.
        val servicePrefs = MyMusicService.getPrefs(context)
        val hasResumeTrack = !servicePrefs.getString(KEY_RESUME_MEDIA_URI, null).isNullOrBlank()
        if (!hasResumeTrack) {
            record(context, prefs, "no_resume_track", address, name)
            return
        }

        // A device can connect again mid-drive, so leave alone whatever is being listened to: music
        // playing now, or an app that took over from this one, even if it's paused at the moment.
        if (context.getSystemService(AudioManager::class.java)?.isMusicActive == true) {
            record(context, prefs, "music_already_playing", address, name)
            return
        }
        if (servicePrefs.getBoolean(MyMusicService.KEY_OTHER_APP_TOOK_OVER, false)) {
            record(context, prefs, "another_app_took_over", address, name)
            return
        }

        val now = SystemClock.elapsedRealtime()
        val last = prefs.getLong(KEY_BT_LAST_AUTOPLAY_MS, 0L)
        // The clock restarts with the phone, so a time from before a restart can be ahead of it.
        if (now - last in 0L until 3000L) {
            record(context, prefs, "throttled", address, name)
            return
        }
        prefs.edit { putLong(KEY_BT_LAST_AUTOPLAY_MS, now) }

        val serviceIntent = Intent(context, MyMusicService::class.java).apply {
            action = MyMusicService.ACTION_BT_AUTOPLAY
        }
        runCatching { context.startService(serviceIntent) }
            .onFailure {
                runCatching { ContextCompat.startForegroundService(context, serviceIntent) }
            }
        record(context, prefs, "triggered", address, name)
    }

    private fun hasBluetoothConnectPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.BLUETOOTH_CONNECT
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    private fun record(
        context: Context,
        prefs: android.content.SharedPreferences,
        reason: String,
        device: String? = null,
        deviceName: String? = null
    ) {
        // The log can be shared, so it leaves out which device it was.
        BrowseLog.get(context).add("Bluetooth device connected, auto-play: $reason")
        prefs.edit {
            putLong(KEY_BT_LAST_EVENT_MS, SystemClock.elapsedRealtime())
            putString(KEY_BT_LAST_REASON, reason)
            putString(KEY_BT_LAST_DEVICE, device)
            putString(KEY_BT_LAST_DEVICE_NAME, deviceName)
        }
    }

    private fun trustedAddresses(prefs: android.content.SharedPreferences): Set<String> {
        val out = mutableSetOf<String>()
        val raw = prefs.getString(KEY_BT_AUTOPLAY_DEVICES, null).orEmpty()
        if (raw.isNotBlank()) {
            raw.lineSequence().forEach { line ->
                if (line.isBlank()) return@forEach
                val address = line.substringBefore('\t').trim()
                if (address.isNotBlank()) out.add(address)
            }
        }
        out.addAll(prefs.getStringSet(KEY_BT_AUTOPLAY_ADDRESSES, emptySet()) ?: emptySet())
        return out
    }
}
