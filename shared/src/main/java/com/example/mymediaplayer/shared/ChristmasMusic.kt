package com.example.mymediaplayer.shared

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

// Whole words only, so an album called "Noelle" doesn't count. "Holiday" and "carol" count in a
// genre or album, not in a title: Madonna's "Holiday" isn't a Christmas song (#551).
private val CHRISTMAS_GENRE_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas", "holiday", "holidays", "carol", "carols", "noel", "noël")
private val CHRISTMAS_ALBUM_REGEX = wordsRegex(
    "christmas", "christmastime", "xmas", "x-mas", "noel", "noël", "holiday", "holidays", "carol", "carols"
)
private val CHRISTMAS_TITLE_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas", "noel", "noël")

// Folder and artist names: only the Christmas/Xmas words, so "Noel Richards" and "Billie Holiday"
// don't count.
private val CHRISTMAS_NAME_REGEX = wordsRegex("christmas", "christmastime", "xmas", "x-mas")

// Well-known Christmas song titles, matched as whole phrases so that "Boogie Wonderland" and
// "Santa Fe" don't count (#551). Spaces match any run of whitespace; apostrophes may be straight
// or curly.
private val CHRISTMAS_SONG_TITLE_REGEX = wordsRegex(
    *listOf(
        "silent night", "jingle bells?", "let it snow", "santa claus", "santa baby", "rudolph", "reindeer",
        "frosty the snowman", "little drummer boy", "winter wonderland", "sleigh ride", "silver bells",
        "mary'?s boy child", "away in a manger", "oh? little town of bethlehem", "oh? holy night",
        "oh? come,? all ye faithful", "adeste fideles?", "oh? come,? oh? come,? emmanuel", "hark!? the herald",
        "joy to the world" /* also Three Dog Night's hit; kept on purpose (#551) */, "god rest ye", "good king wenceslas", "we three kings", "carol of the bells",
        "deck the halls?", "do you hear what i hear", "what child is this", "the holly and the ivy",
        "in the bleak midwinter", "ding dong merrily", "once in royal david'?s city", "while shepherds watched",
        "it came upon a midnight clear", "angels from the realms of glory", "coventry carol", "twelve days of",
        "baby,? it'?s cold outside", "mistletoe", "chestnuts roasting", "nutcracker"
    ).map { it.replace(" ", "\\s+").replace("'?", "['’]?") }.toTypedArray()
)

/**
 * Whether [file] is a Christmas song: its genre tag says Christmas, Holiday, Carols or Noel, its album says
 * Christmas, Holiday or Carols, its title says Christmas or Noel or is a well-known Christmas
 * song, or its artist or folder is named Christmas or Xmas. Podcasts and recordings never count.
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
    if (CHRISTMAS_SONG_TITLE_REGEX.containsMatchIn(file.cleanTitle)) return true
    if (file.artist?.let(CHRISTMAS_NAME_REGEX::containsMatchIn) == true) return true
    return CHRISTMAS_NAME_REGEX.containsMatchIn(folderPathOf(file.uriString))
}
