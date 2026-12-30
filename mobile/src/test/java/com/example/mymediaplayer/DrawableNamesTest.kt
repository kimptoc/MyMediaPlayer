package com.example.mymediaplayer

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A picture in the phone app replaces one with the same name in the shared module, without any
 * warning: Android Auto's empty heart came out filled that way (#541).
 */
class DrawableNamesTest {
    @Test
    fun phoneAndSharedDrawables_haveDifferentNames() {
        val phone = drawables("src/main/res")
        val shared = drawables("../shared/src/main/res")
        assertTrue("found none", phone.isNotEmpty() && shared.isNotEmpty())
        assertEquals(emptySet<String>(), phone intersect shared)
    }

    private fun drawables(res: String): Set<String> = File(res).listFiles().orEmpty()
        .filter { it.name.startsWith("drawable") }
        .flatMap { it.listFiles().orEmpty().toList() }
        .map { it.nameWithoutExtension }
        .toSet()
}
