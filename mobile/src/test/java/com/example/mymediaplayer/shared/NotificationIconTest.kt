package com.example.mymediaplayer.shared

import android.app.Notification
import android.graphics.BitmapFactory
import android.graphics.Color
import android.support.v4.media.session.PlaybackStateCompat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import org.robolectric.util.ReflectionHelpers.ClassParameter

/**
 * Android draws a notification's small icon from its transparency alone, so an icon with an
 * opaque background shows as a plain square.
 * Lives in the app module, whose tests can load drawables.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NotificationIconTest {

    @Test
    fun `now playing icon is a shape on a transparent background`() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        val notification = ReflectionHelpers.callInstanceMethod<Notification>(
            service,
            "buildNowPlayingNotification",
            ClassParameter.from(
                Int::class.javaPrimitiveType,
                PlaybackStateCompat.STATE_PLAYING
            )
        )

        val sizes = mutableListOf<Int>()
        for (density in listOf("mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi")) {
            RuntimeEnvironment.setQualifiers(density)
            // Unscaled, so the size shows which density's file was read.
            val options = BitmapFactory.Options().apply { inScaled = false }
            val icon = BitmapFactory.decodeResource(service.resources, notification.smallIcon.resId, options)
            val alphas = (0 until icon.width).flatMap { x ->
                (0 until icon.height).map { y -> Color.alpha(icon.getPixel(x, y)) }
            }

            sizes += icon.width
            assertEquals("$density corner should be transparent", 0, alphas.first())
            assertTrue("$density icon should have a visible shape", alphas.any { it == 255 })
            assertTrue("$density icon should not be mostly solid", alphas.count { it > 127 } < alphas.size / 2)
        }
        assertEquals(listOf(24, 36, 48, 72, 96), sizes)
    }
}
