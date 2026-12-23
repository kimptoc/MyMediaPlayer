package com.example.mymediaplayer.shared

import java.util.Locale

// Audiobook and lesson tags: "Books & Spoken" (iTunes) and "Audio Book" (#568).
private val BOOK_GENRE_REGEX = Regex("\\bbooks? (&|and) spoken\\b|\\baudio[ -]books?\\b")

/** Whether a file is spoken audio, listed under Podcasts: a podcast, audiobook or lesson. */
fun isPodcastMedia(rawGenre: String?, pathOrUri: String?): Boolean {
    val genre = rawGenre.orEmpty().lowercase(Locale.US)
    if (genre.contains("podcast") || genre.contains("audiobook") || genre.contains("spoken word") ||
        BOOK_GENRE_REGEX.containsMatchIn(genre)
    ) {
        return true
    }
    val path = pathOrUri.orEmpty().lowercase(Locale.US)
    return path.contains("podcast") || path.contains("audiobook")
}
