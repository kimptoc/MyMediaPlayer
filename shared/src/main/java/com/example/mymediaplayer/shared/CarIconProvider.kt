package com.example.mymediaplayer.shared

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

/** The coloured tiles shown in the car's browse lists; the phone app uses the same drawables. */
internal enum class CarIcon(val path: String, @DrawableRes val drawableResId: Int) {
    PLAYLISTS("playlists", R.drawable.ic_auto_playlists),
    GENRES("genres", R.drawable.ic_auto_genres),
    DECADES("decades", R.drawable.ic_auto_decades),
    ALBUMS("albums", R.drawable.ic_auto_albums),
    ARTISTS("artists", R.drawable.ic_auto_artists),
    SONGS("songs", R.drawable.ic_auto_song),
    TRACK("track", R.drawable.ic_song_tile),
    FAVORITES("favorites", R.drawable.ic_auto_favorites),
    FLAGGED("flagged", R.drawable.ic_auto_flagged),
    RECENTLY_ADDED("recently_added", R.drawable.ic_auto_recently_added),
    MOST_PLAYED("most_played", R.drawable.ic_auto_most_played),
    NOT_HEARD_RECENTLY("not_heard_recently", R.drawable.ic_auto_not_heard_recently),
    CHRISTMAS("christmas", R.drawable.ic_auto_christmas),
    WORSHIP("worship", R.drawable.ic_auto_worship),
    ENERGY("energy", R.drawable.ic_auto_energy),
    CALM("calm", R.drawable.ic_auto_calm),
    HAPPY("happy", R.drawable.ic_auto_happy),
    MELLOW("mellow", R.drawable.ic_auto_mellow);

    fun uri(context: Context): Uri = Uri.Builder()
        .scheme("content")
        .authority(context.packageName + ".caricons")
        .appendPath(path)
        // Android Auto keeps a copy of each picture by its address, even after an app update.
        .appendQueryParameter("v", installedAt(context).toString())
        .build()

    private companion object {
        @Volatile
        private var installedAtMs: Long? = null

        /** When this version of the app was installed. An update restarts the app, so it's read once. */
        fun installedAt(context: Context): Long = installedAtMs
            ?: context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
                .also { installedAtMs = it }
    }
}

/** The tile for an auto playlist, given its ID without the phone's or the car's prefix. */
internal fun smartPlaylistIcon(smartId: String): CarIcon = when (smartId) {
    MyMusicService.SMART_PLAYLIST_FAVORITES -> CarIcon.FAVORITES
    MyMusicService.SMART_PLAYLIST_FLAGGED -> CarIcon.FLAGGED
    MyMusicService.SMART_PLAYLIST_RECENTLY_ADDED -> CarIcon.RECENTLY_ADDED
    MyMusicService.SMART_PLAYLIST_MOST_PLAYED -> CarIcon.MOST_PLAYED
    MyMusicService.SMART_PLAYLIST_NOT_HEARD_RECENTLY -> CarIcon.NOT_HEARD_RECENTLY
    MyMusicService.SMART_PLAYLIST_CHRISTMAS -> CarIcon.CHRISTMAS
    MyMusicService.SMART_PLAYLIST_WORSHIP -> CarIcon.WORSHIP
    Mood.ENERGY.smartId -> CarIcon.ENERGY
    Mood.CALM.smartId -> CarIcon.CALM
    Mood.HAPPY.smartId -> CarIcon.HAPPY
    Mood.MELLOW.smartId -> CarIcon.MELLOW
    else -> CarIcon.PLAYLISTS
}

/** [smartPlaylistIcon] for the phone app, so that both show the same tile. */
@DrawableRes
fun smartPlaylistTileRes(smartId: String): Int = smartPlaylistIcon(smartId).drawableResId

/**
 * Serves the [CarIcon] tiles as large PNGs, the way album art is supplied, so that Android Auto
 * shows them as pictures. Given the drawables themselves, it paints them one flat colour.
 *
 * Exported because Android Auto reads the icons from its own process. It is read-only and only
 * knows the fixed names in [CarIcon].
 */
class CarIconProvider : ContentProvider() {

    /** Tiles drawn since the process started, so an app update never leaves an old picture behind. */
    private val drawn = mutableSetOf<CarIcon>()

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? = iconFor(uri)?.let { "image/png" }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read-only: $uri")
        val icon = iconFor(uri) ?: throw FileNotFoundException("Unknown icon: $uri")
        return ParcelFileDescriptor.open(pngFor(icon), ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun iconFor(uri: Uri): CarIcon? {
        val path = uri.pathSegments.singleOrNull() ?: return null
        return CarIcon.entries.find { it.path == path }
    }

    @Synchronized
    private fun pngFor(icon: CarIcon): File {
        val context = context ?: throw FileNotFoundException("Provider not attached")
        val dir = File(context.cacheDir, "car_icons")
        val file = File(dir, "${icon.path}.png")
        // The system may clear the cache folder while the app is running.
        if (icon in drawn && file.exists()) return file

        val drawable = ContextCompat.getDrawable(context, icon.drawableResId)
            ?: throw FileNotFoundException("No drawable for ${icon.path}")
        val bitmap = Bitmap.createBitmap(ICON_SIZE_PX, ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, ICON_SIZE_PX, ICON_SIZE_PX)
        drawable.draw(Canvas(bitmap))
        try {
            dir.mkdirs()
            // Written aside and renamed, so a reader never sees half a picture.
            val partial = File(dir, "${icon.path}.tmp")
            val encoded = partial.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (!encoded) throw IOException("Could not encode $partial")
            if (!partial.renameTo(file)) throw IOException("Could not rename $partial")
        } catch (e: IOException) {
            throw FileNotFoundException("Could not write ${icon.path}: ${e.message}")
        } finally {
            bitmap.recycle()
        }
        drawn += icon
        return file
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?
    ): Cursor? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?
    ): Int = 0

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    companion object {
        internal const val ICON_SIZE_PX = 512
    }
}
