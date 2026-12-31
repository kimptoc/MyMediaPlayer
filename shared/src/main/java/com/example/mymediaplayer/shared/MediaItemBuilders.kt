package com.example.mymediaplayer.shared

import android.net.Uri
import android.os.Parcel
import android.support.v4.media.MediaBrowserCompat.MediaItem
import android.support.v4.media.MediaDescriptionCompat

internal fun buildSongListItems(
    songs: List<MediaFileInfo>,
    listKey: String,
    defaultIconUri: Uri? = null
): List<MediaItem> {
    val items = mutableListOf<MediaItem>()
    if (songs.isNotEmpty()) {
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId("action:play_all:" + listKey)
                    .setTitle("[Play All]")
                    .build(),
                MediaItem.FLAG_PLAYABLE
            )
        )
        items.add(
            MediaItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId("action:shuffle:" + listKey)
                    .setTitle("[Shuffle]")
                    .build(),
                MediaItem.FLAG_PLAYABLE
            )
        )
    }
    items += buildSongItems(songs, defaultIconUri)
    return items
}

internal fun buildSongItems(
    songs: List<MediaFileInfo>,
    defaultIconUri: Uri? = null
): List<MediaItem> {
    return songs.map { fileInfo ->
        val builder = MediaDescriptionCompat.Builder()
            .setMediaId(fileInfo.uriString)
            .setTitle(fileInfo.cleanTitle)
            .setSubtitle(fileInfo.artist)
        if (defaultIconUri != null) {
            builder.setIconUri(defaultIconUri)
        }
        MediaItem(builder.build(), MediaItem.FLAG_PLAYABLE)
    }
}

/** Symbols for marked songs. U+FE0E asks for plain text rather than a coloured emoji. */
internal const val FAVORITE_SYMBOL = "\u2665\uFE0E"
internal const val FLAG_SYMBOL = "\u2691\uFE0E"

/**
 * Puts a heart or a flag before the artist of the songs in [items] that are marked. Android Auto 18.3
 * can't show icons for this: it doesn't know KEY_TINTABLE_INDICATOR_ICON_URI_LIST (#541).
 */
internal fun withMarkSymbols(items: List<MediaItem>, favorites: Set<String>, flagged: Set<String>): List<MediaItem> {
    if (favorites.isEmpty() && flagged.isEmpty()) return items
    return items.map { item ->
        val symbols = listOfNotNull(
            FAVORITE_SYMBOL.takeIf { item.mediaId in favorites },
            FLAG_SYMBOL.takeIf { item.mediaId in flagged }
        )
        if (symbols.isEmpty()) return@map item
        val song = item.description
        MediaItem(
            MediaDescriptionCompat.Builder()
                .setMediaId(song.mediaId)
                .setTitle(song.title)
                .setSubtitle((symbols + listOfNotNull(song.subtitle)).joinToString(" "))
                .setIconUri(song.iconUri)
                .setExtras(song.extras)
                .build(),
            item.flags
        )
    }
}

internal fun buildCategoryListItems(
    categories: List<String>,
    prefix: String,
    counts: Map<String, Int>? = null,
    iconUri: Uri? = null,
    titleOf: (String) -> String = { it }
): List<MediaItem> {
    return categories.map { category ->
        val builder = MediaDescriptionCompat.Builder()
            .setMediaId(prefix + Uri.encode(category))
            .setTitle(titleOf(category))
        val count = counts?.get(category)
        if (count != null) {
            builder.setSubtitle("$count song${if (count != 1) "s" else ""}")
        }
        if (iconUri != null) {
            builder.setIconUri(iconUri)
        }
        MediaItem(builder.build(), MediaItem.FLAG_BROWSABLE)
    }
}

/**
 * The most that one list may take up when sent to Android Auto. Android fails to send somewhere above
 * 500 KB, and then Android Auto waits for the list for ever (#587).
 */
internal const val MAX_LIST_BYTES = 350_000

/** As many of [items] as can be sent at once, and the size they take up. */
internal fun fitToSend(items: List<MediaItem>, maxBytes: Int = MAX_LIST_BYTES): Pair<List<MediaItem>, Int> {
    val parcel = Parcel.obtain()
    try {
        var bytes = 0
        items.forEachIndexed { index, item ->
            parcel.writeParcelable(item, 0)
            if (parcel.dataSize() > maxBytes) return items.take(index) to bytes
            bytes = parcel.dataSize()
        }
        return items to bytes
    } finally {
        parcel.recycle()
    }
}

/** The last row of a list that was cut short, saying how much of [all] is [shown]. */
internal fun shortenedListNote(shown: List<MediaItem>, all: List<MediaItem>): MediaItem {
    fun entries(items: List<MediaItem>) = items.count { it.mediaId?.startsWith("action:") != true }
    return MediaItem(
        MediaDescriptionCompat.Builder()
            .setMediaId("list_shortened")
            .setTitle("Showing the first %,d of %,d".format(entries(shown), entries(all)))
            .build(),
        0 // Only a message. Android Auto 18.3 still opens it, as an empty list.
    )
}
