package com.example.mymediaplayer.shared

import java.net.URLDecoder
import java.time.LocalDate

/** Title of the smart playlist that holds every Christmas song, hidden or not (#546). */
const val CHRISTMAS_PLAYLIST_TITLE: String = "Christmas"

/**
 * Whether Christmas songs appear in the main lists (Songs, Albums, Artists, Genres, Decades,
 * shuffle and the other smart playlists). They are always in the Christmas playlist and in
 * search, whichever is chosen (#546).
 */
enum class ChristmasVisibility(val storageValue: String, val displayName: String) {
    ALWAYS_SHOW("always_show", "Always show"),
    HIDE_OUT_OF_SEASON("hide_out_of_season", "Hide outside the season (1 Nov to 6 Jan)"),
    ALWAYS_HIDE("always_hide", "Always hide");

    companion object {
        val DEFAULT: ChristmasVisibility = ALWAYS_SHOW

        fun fromStorage(value: String?): ChristmasVisibility =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

/** The Christmas season: 1 November to 6 January (Twelfth Night), both days included. */
fun isChristmasSeason(date: LocalDate): Boolean =
    date.monthValue >= 11 || (date.monthValue == 1 && date.dayOfMonth <= 6)

/** Whether Christmas songs are left out of the main lists on [date]. */
fun shouldHideChristmas(visibility: ChristmasVisibility, date: LocalDate = LocalDate.now()): Boolean =
    when (visibility) {
        ChristmasVisibility.ALWAYS_SHOW -> false
        ChristmasVisibility.ALWAYS_HIDE -> true
        ChristmasVisibility.HIDE_OUT_OF_SEASON -> !isChristmasSeason(date)
    }

// Whole words only, so an album called "Noelle" doesn't count. "Holiday" counts only as a genre,
// not in a title. Lookarounds rather than \b, which treats "ë" as a word break.
private fun wordsRegex(vararg words: String): Regex =
    Regex("(?<![\\p{L}\\p{N}])(${words.joinToString("|")})(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)

private val CHRISTMAS_GENRE_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas", "holiday", "holidays", "noel", "noël")
private val CHRISTMAS_ALBUM_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas", "noel", "noël")
private val CHRISTMAS_TITLE_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas")

/**
 * Whether [file] is a Christmas song: its genre tag says Christmas or Holiday, its album or
 * title says Christmas or Xmas, or it sits in a folder named that way. Podcasts and
 * recordings never count.
 *
 * Only the first genre in a multi-genre tag is kept by the scan, so "Pop; Christmas" is read
 * as Pop. Folders are seen only in a folder scan: a whole-device scan's MediaStore URIs carry
 * no folder path.
 */
fun isChristmasMusic(file: MediaFileInfo): Boolean {
    if (!file.isMusic) return false
    if (file.genre?.let(CHRISTMAS_GENRE_REGEX::containsMatchIn) == true) return true
    if (file.album?.let(CHRISTMAS_ALBUM_REGEX::containsMatchIn) == true) return true
    if (CHRISTMAS_TITLE_REGEX.containsMatchIn(file.cleanTitle)) return true
    return CHRISTMAS_TITLE_REGEX.containsMatchIn(folderPathOf(file.uriString))
}

/** The folders in a file or document URI, decoded; empty when there are none to read. */
private fun folderPathOf(uriString: String): String {
    val decoded = runCatching {
        URLDecoder.decode(uriString.replace("+", "%2B"), "UTF-8")
    }.getOrDefault(uriString)
    val lastSlash = decoded.lastIndexOf('/')
    return if (lastSlash > 0) decoded.substring(0, lastSlash) else ""
}
