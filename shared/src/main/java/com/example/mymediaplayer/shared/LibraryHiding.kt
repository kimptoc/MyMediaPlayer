package com.example.mymediaplayer.shared

import java.net.URLDecoder

/**
 * Which kinds of song are left out of the main lists (Songs, Albums, Artists, Genres, Decades,
 * shuffle and the smart playlists). Hidden songs stay in their own playlist (Christmas or
 * Worship) and in search (#546, #548).
 */
data class LibraryHiding(val christmas: Boolean = false, val worship: Boolean = false) {
    val hidesAnything: Boolean get() = christmas || worship

    /** Whether [file] is left out of the main lists. */
    fun hides(file: MediaFileInfo): Boolean =
        (christmas && isChristmasMusic(file)) || (worship && isWorshipMusic(file))

    companion object {
        val NONE: LibraryHiding = LibraryHiding()
    }
}

// Whole words only. Lookarounds rather than \b, which treats "ë" as a word break.
internal fun wordsRegex(vararg words: String): Regex =
    Regex("(?<![\\p{L}\\p{N}])(${words.joinToString("|")})(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

/** The folders in a file or document URI, decoded; empty when there are none to read. */
internal fun folderPathOf(uriString: String): String {
    val decoded = runCatching {
        URLDecoder.decode(uriString.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(uriString)
    val lastSlash = decoded.lastIndexOf('/')
    return if (lastSlash > 0) decoded.substring(0, lastSlash) else ""
}
