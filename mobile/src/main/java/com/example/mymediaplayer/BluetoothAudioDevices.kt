package com.example.mymediaplayer

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context

/**
 * Finds the Bluetooth devices connected for music or calls, and passes them to [onResult] on the
 * main thread. BluetoothManager.getConnectedDevices can't be used: it throws for both of these
 * profiles, which can only be asked through their own proxies (#581).
 *
 * The caller must hold BLUETOOTH_CONNECT. Call on the main thread.
 */
@SuppressLint("MissingPermission")
internal fun findConnectedAudioDevices(
    context: Context,
    adapter: BluetoothAdapter?,
    onResult: (List<BluetoothDevice>) -> Unit
) {
    val profiles = listOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
    val found = mutableListOf<BluetoothDevice>()
    val waitingFor = profiles.toMutableSet()

    fun finish(profile: Int) {
        if (waitingFor.remove(profile) && waitingFor.isEmpty()) onResult(found.distinctBy { it.address })
    }

    for (profile in profiles) {
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(connected: Int, proxy: BluetoothProfile) {
                found += runCatching { proxy.connectedDevices }.getOrDefault(emptyList())
                adapter?.closeProfileProxy(connected, proxy)
                finish(profile)
            }

            override fun onServiceDisconnected(disconnected: Int) = finish(profile)
        }
        val asked = runCatching { adapter?.getProfileProxy(context, listener, profile) == true }.getOrDefault(false)
        if (!asked) finish(profile)
    }
}
