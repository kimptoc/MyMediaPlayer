package com.example.mymediaplayer.shared

import android.content.Context

/**
 * Which set of files the app keeps its state in. Release builds have only the real one; the
 * debug build's version of this file adds demo mode (#564).
 */
object StorageProfile {
    const val isDemo: Boolean = false

    fun name(base: String): String = base

    @Suppress("UNUSED_PARAMETER")
    internal fun demoLibrary(context: Context): PersistedCache? = null
}
