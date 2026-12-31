package com.example.mymediaplayer.shared

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileNotFoundException
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Lives in the app module, whose tests see the merged manifest and drawables, so the real provider is checked. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CarIconProviderTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private val tileColours = mapOf(
        "playlists" to "#00897B",
        "genres" to "#7B1FA2",
        "decades" to "#F57C00",
        "albums" to "#E91E63",
        "artists" to "#1976D2",
        "songs" to "#388E3C",
        "track" to "#2D2D3A",
        "favorites" to "#D32F2F",
        "flagged" to "#E65100",
        "recently_added" to "#0277BD",
        "most_played" to "#5E35B1",
        "not_heard_recently" to "#546E7A",
        "christmas" to "#1B5E20",
        "worship" to "#6D4C41",
        "energy" to "#C62828",
        "calm" to "#3949AB",
        "happy" to "#C77700",
        "mellow" to "#00838F"
    )

    // With the version that the browse lists add, so Android Auto fetches new artwork after an update.
    private fun uri(icon: String): Uri = Uri.parse("content://${context.packageName}.caricons/$icon?v=1")

    // Through the resolver, so the authority in the manifest is checked too.
    private fun load(icon: String): Bitmap =
        context.contentResolver.openInputStream(uri(icon))!!.use { BitmapFactory.decodeStream(it) }

    @Test
    fun everyIcon_isALargePng() {
        tileColours.keys.forEach { icon ->
            val bitmap = load(icon)
            assertEquals(icon, 512, bitmap.width)
            assertEquals(icon, 512, bitmap.height)
            assertEquals("image/png", context.contentResolver.getType(uri(icon)))
        }
    }

    // The category tiles darken slightly from their colour at the top edge, hence the small tolerance there.
    @Test
    fun tiles_keepTheirBackgroundColour() {
        tileColours.forEach { (icon, colour) ->
            val expected = Color.parseColor(colour)
            val actual = load(icon).getPixel(256, 16)
            val tolerance = if (icon == "track") 0 else 4
            val message = "$icon: expected $colour but was #${Integer.toHexString(actual)}"
            assertEquals(message, 255, Color.alpha(actual))
            assertTrue(message, abs(Color.red(expected) - Color.red(actual)) <= tolerance)
            assertTrue(message, abs(Color.green(expected) - Color.green(actual)) <= tolerance)
            assertTrue(message, abs(Color.blue(expected) - Color.blue(actual)) <= tolerance)
        }
    }

    @Test
    fun categoryTiles_getDarkerTowardsTheBottom() {
        (tileColours.keys - "track").forEach { icon ->
            val bitmap = load(icon)
            assertTrue(icon, Color.luminance(bitmap.getPixel(256, 496)) < Color.luminance(bitmap.getPixel(256, 16)))
        }
    }

    @Test
    fun icon_isDrawnAgainAfterTheCacheIsCleared() {
        load("albums")
        assertTrue(File(context.cacheDir, "car_icons").deleteRecursively())
        assertNotNull(load("albums"))
    }

    // Straight to the provider: Robolectric's resolver hands out fake streams of its own.
    @Test
    fun unknownNamesAndWrites_areRefused() {
        val provider = Robolectric.buildContentProvider(CarIconProvider::class.java).create().get()
        val known = uri("albums")
        val base = known.buildUpon().path("").build()
        listOf("nope", "../albums", "albums/extra").forEach { path ->
            val uri = Uri.withAppendedPath(base, path)
            assertNull(path, provider.getType(uri))
            assertThrows(FileNotFoundException::class.java) { provider.openFile(uri, "r") }
        }
        assertThrows(FileNotFoundException::class.java) { provider.openFile(known, "rw") }
        provider.openFile(known, "r").close()
    }
}
