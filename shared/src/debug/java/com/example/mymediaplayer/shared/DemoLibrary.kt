package com.example.mymediaplayer.shared

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.TimeUnit

/** The made-up music for demo mode (#564). Every artist, album and song here is invented. */
internal object DemoLibrary {

    private class Album(
        val artist: String,
        val title: String,
        val year: Int,
        val genre: String,
        val topColour: String,
        val bottomColour: String,
        val songs: List<String>
    )

    private class Song(val album: Album, val title: String, val number: Int) {
        // Two to four minutes, in no obvious pattern.
        val durationMs: Long = 120_000L + (number * 37 % 120) * 1000L
        val fileName: String = title.replace(Regex("[^A-Za-z0-9]+"), "_") + ".mp3"
        // Spread over three months, and not in album order.
        val addedDaysAgo: Long = number * 17L % 90
    }

    private val albums = listOf(
        Album("Velvet Barometer", "Weather for Two", 1978, "Classic Rock", "#F4A259", "#BC4B51",
            listOf("Northbound Umbrella", "Seven Shades of Drizzle", "Ticket to Nowhere Much", "Velour Horizon")),
        Album("Velvet Barometer", "Glass Falling", 1983, "Rock", "#5B8E7D", "#1D3B3A",
            listOf("Cabin on Platform Nine", "Mercury Climbs Slowly", "Thunder on Loan")),
        Album("Juniper Static", "Attic Frequencies", 1994, "Alternative Rock", "#7A9E9F", "#2B2D42",
            listOf("Cassette Weather", "Low Battery Love Song", "Paper Round Hero", "Rust on the Dial")),
        Album("Brass Otter Revue", "Riverbank Stomp", 1967, "Soul", "#FFC857", "#E9724C",
            listOf("Otter Get Moving", "Shake That Teacup", "Slow Boat to Tuesday", "Sugar on the Ferry")),
        Album("Pocket Lighthouse", "Small Bright Things", 2019, "Pop", "#FF8FA3", "#7B2CBF",
            listOf("Blink Twice, Sailor", "Keys in the Fridge", "Postcard Season", "The Tiniest Parade")),
        Album("Saltmarsh Radio", "Tide Tables", 2008, "Folk", "#CAD2C5", "#52796F",
            listOf("Lanterns on Low Water", "Marram Grass", "The Eel Counter's Waltz", "The Last Harbour Bus")),
        Album("Neon Orchard Unit", "Voltage Fruit", 2023, "Electronic", "#00F5D4", "#3A0CA3",
            listOf("Midnight Harvest Protocol", "Orchard After Dark", "Peach Circuit", "Soft Robot Choir")),
        Album("Fernhollow Chamber Players", "Pieces for a Rainy Library", 2011, "Classical", "#DDB892", "#7F5539",
            listOf("Nocturne for Dusty Shelves", "Quartet in Grey", "The Librarian's Minuet")),
        Album("Calle Naranjal", "Sol de Papel", 2015, "Latin", "#FFB703", "#D62828",
            listOf("El Cartero Dormido", "Noche de Mandarinas", "Patio Sin Reloj")),
        Album("Lantern Hill Singers", "Christmas at Lantern Hill", 1989, "Folk", "#2D6A4F", "#9D0208",
            listOf("A Robin for the Postmistress", "Mince Pies at Midnight", "Snow on the Signal Box")),
        Album("Lantern Hill Singers", "Hymns for a Quiet Morning", 2002, "Worship", "#A2D2FF", "#4361EE",
            listOf("Let the Lanterns Sing", "Quiet Water, Steady Light"))
    )

    private val songs: List<Song> =
        albums.flatMap { album -> album.songs.map { album to it } }
            .mapIndexed { index, (album, title) -> Song(album, title, index) }

    private val playlists = mapOf(
        "Kitchen Dancing" to listOf(
            "Shake That Teacup", "Peach Circuit", "Noche de Mandarinas", "Keys in the Fridge", "Otter Get Moving",
            "The Tiniest Parade"
        ),
        "Long Drive North" to listOf(
            "Northbound Umbrella", "Cassette Weather", "Orchard After Dark", "The Last Harbour Bus",
            "Mercury Climbs Slowly", "Rust on the Dial", "Postcard Season", "Velour Horizon"
        ),
        "Rainy Day Reading" to listOf(
            "Nocturne for Dusty Shelves", "Marram Grass", "Seven Shades of Drizzle", "The Librarian's Minuet",
            "Quiet Water, Steady Light"
        ),
        "Sunday Slow Start" to listOf(
            "Slow Boat to Tuesday", "Lanterns on Low Water", "Soft Robot Choir", "El Cartero Dormido"
        )
    )

    private val favourites = listOf(
        "Postcard Season", "Cassette Weather", "Shake That Teacup", "Marram Grass", "Peach Circuit",
        "Northbound Umbrella", "Noche de Mandarinas"
    )

    private val flagged = listOf("Rust on the Dial", "Quartet in Grey")

    // Most played first.
    private val played = listOf(
        "Peach Circuit", "Shake That Teacup", "Postcard Season", "Low Battery Love Song", "Northbound Umbrella",
        "Marram Grass", "Keys in the Fridge", "Noche de Mandarinas", "Orchard After Dark", "Thunder on Loan",
        "Sugar on the Ferry", "The Librarian's Minuet"
    )

    /**
     * Writes a fresh demo library and its settings, replacing any earlier demo. Only touches
     * demo mode's own files, and only from a process that isn't using them.
     */
    fun install(context: Context, nowMs: Long = System.currentTimeMillis()) {
        check(!StorageProfile.isDemo) { "demo files are in use" }
        val prefsName = StorageProfile.demoName("mymediaplayer_prefs")
        context.deleteSharedPreferences(prefsName)
        context.deleteSharedPreferences(StorageProfile.demoName("mymediaplayer_diag"))
        context.deleteDatabase(StorageProfile.demoName("media_cache.db"))
        File(context.filesDir, StorageProfile.demoName("playback_queue.txt")).delete()
        root(context).deleteRecursively()

        check(songsDir(context).mkdirs() && playlistsDir(context).mkdirs()) { "couldn't create demo folders" }
        songs.groupBy { it.album }.forEach { (album, albumSongs) ->
            val cover = drawCover(album, albums.indexOf(album))
            albumSongs.forEach { song ->
                songFile(context, song).outputStream().buffered().use { writeSong(it, song, cover) }
            }
        }
        val filesByTitle = musicFiles(context, nowMs).associateBy { it.title }
        fun uriOf(title: String) = filesByTitle.getValue(title).uriString
        playlists.forEach { (name, titles) ->
            File(playlistsDir(context), "$name.m3u")
                .writeText(PlaylistService().generateM3uContent(titles.map(filesByTitle::getValue)))
        }

        val saved = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE).edit()
            .putLong(KEY_INSTALLED_AT, nowMs)
            .putBoolean("scan_whole_drive", true)
            .putInt("scan_limit", MediaCacheService.MAX_CACHE_SIZE)
            .putStringSet("favorite_uris", favourites.map(::uriOf).toSet())
            .putStringSet("flagged_uris", flagged.map(::uriOf).toSet())
            .putString("play_counts", played.withIndex().joinToString("\n") { (i, title) ->
                "${uriOf(title)}\t${41 - 3 * i}"
            })
            .putString("last_played_at", played.withIndex().joinToString("\n") { (i, title) ->
                "${uriOf(title)}\t${nowMs - TimeUnit.HOURS.toMillis(5L + 31 * i)}"
            })
            .putString("search_history", "harbour\nlantern\nrainy")
            .commit()
        check(saved) { "couldn't save demo settings" }
    }

    /** The library as a scan would find it. */
    fun load(context: Context): PersistedCache {
        val installedAt = context
            .getSharedPreferences(StorageProfile.demoName("mymediaplayer_prefs"), Context.MODE_PRIVATE)
            .getLong(KEY_INSTALLED_AT, 0L)
        return PersistedCache(
            files = musicFiles(context, installedAt),
            playlists = playlists.keys.map { name ->
                PlaylistInfo(Uri.fromFile(File(playlistsDir(context), "$name.m3u")).toString(), "$name.m3u")
            },
            scannedAt = installedAt
        )
    }

    private fun musicFiles(context: Context, installedAt: Long): List<MediaFileInfo> = songs.map { song ->
        val file = songFile(context, song)
        MediaFileInfo(
            uriString = Uri.fromFile(file).toString(),
            displayName = file.name,
            sizeBytes = file.length(),
            title = song.title,
            artist = song.album.artist,
            album = song.album.title,
            genre = song.album.genre,
            durationMs = song.durationMs,
            year = song.album.year,
            addedAtMs = installedAt - TimeUnit.DAYS.toMillis(song.addedDaysAgo)
        )
    }.sortedByDescending { it.addedAtMs }

    private fun root(context: Context) = File(context.filesDir, "demo")
    private fun songsDir(context: Context) = File(root(context), "songs")
    private fun playlistsDir(context: Context) = File(root(context), "playlists")
    private fun songFile(context: Context, song: Song) = File(songsDir(context), song.fileName)

    /** A silent MP3 with tags and a cover: about 200KB for three minutes, and quick to write. */
    private fun writeSong(out: OutputStream, song: Song, cover: ByteArray) {
        val tag = ByteArrayOutputStream().apply {
            fun frame(id: String, body: ByteArray) {
                write(id.toByteArray(Charsets.ISO_8859_1))
                for (shift in intArrayOf(24, 16, 8, 0)) write(body.size shr shift)
                write(ByteArray(2))
                write(body)
            }
            fun text(id: String, value: String) = frame(id, byteArrayOf(0) + value.toByteArray(Charsets.ISO_8859_1))
            text("TIT2", song.title)
            text("TPE1", song.album.artist)
            text("TALB", song.album.title)
            text("TCON", song.album.genre)
            text("TYER", song.album.year.toString())
            // Latin-1, JPEG, front cover, no description.
            frame("APIC", byteArrayOf(0) + "image/jpeg".toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0, 3, 0) + cover)
        }.toByteArray()
        out.write("ID3".toByteArray(Charsets.ISO_8859_1))
        out.write(byteArrayOf(3, 0, 0))
        for (shift in intArrayOf(21, 14, 7, 0)) out.write((tag.size shr shift) and 0x7F)
        out.write(tag)

        // MPEG-2 Layer III, 8kbps, 24kHz, mono: a header, then zeros, which decode to 24ms of silence.
        val silence = ByteArray(24)
        byteArrayOf(0xFF.toByte(), 0xF3.toByte(), 0x14, 0xC0.toByte()).copyInto(silence)
        repeat((song.durationMs / 24).toInt()) { out.write(silence) }
    }

    private fun drawCover(album: Album, index: Int): ByteArray {
        val size = 600f
        val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, 0f, size, Color.parseColor(album.topColour), Color.parseColor(album.bottomColour),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        paint.color = Color.argb(70, 255, 255, 255)
        when (index % 4) {
            0 -> { // A sun over hills.
                canvas.drawCircle(420f, 210f, 110f, paint)
                for (i in 0..2) {
                    val hill = Path().apply {
                        moveTo(0f, 380f + 60 * i)
                        cubicTo(150f, 260f + 80 * i, 330f, 520f, 600f, 340f + 70 * i)
                        lineTo(600f, 600f)
                        lineTo(0f, 600f)
                        close()
                    }
                    canvas.drawPath(hill, paint)
                }
            }
            1 -> { // Rings.
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 26f
                for (i in 1..6) canvas.drawCircle(300f, 230f, 45f * i, paint)
            }
            2 -> for (i in 0..5) { // Bars, like an equaliser.
                val height = 110f + (i * 97 + index * 53) % 230
                canvas.drawRoundRect(65f + 82 * i, 420f - height, 125f + 82 * i, 420f, 18f, 18f, paint)
            }
            else -> for (i in 0..15) { // A grid of dots.
                canvas.drawCircle(120f + 120 * (i % 4), 80f + 105 * (i / 4), 22f + (i * 7 + index) % 26, paint)
            }
        }
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.isFakeBoldText = true
        fun line(text: String, textSize: Float, y: Float) {
            paint.textSize = textSize
            val width = paint.measureText(text)
            if (width > 520f) paint.textSize = textSize * 520f / width
            canvas.drawText(text, 40f, y, paint)
        }
        line(album.title, 58f, 505f)
        paint.isFakeBoldText = false
        line(album.artist, 34f, 555f)
        return ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
    }

    private const val KEY_INSTALLED_AT = "demo_installed_at"
}
