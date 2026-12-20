package com.example.mymediaplayer.shared

import java.time.DayOfWeek
import java.time.LocalDate

/** Title of the smart playlist that holds every hymn and worship song, hidden or not (#548). */
const val WORSHIP_PLAYLIST_TITLE: String = "Worship"

/**
 * Whether hymns and worship songs appear in the main lists. They are always in the Worship
 * playlist and in search, whichever is chosen (#548).
 */
enum class WorshipVisibility(val storageValue: String, val displayName: String) {
    ALWAYS_SHOW("always_show", "Always show"),
    HIDE_EXCEPT_SUNDAY("hide_except_sunday", "Hide except on Sundays"),
    ALWAYS_HIDE("always_hide", "Always hide");

    companion object {
        val DEFAULT: WorshipVisibility = ALWAYS_SHOW

        fun fromStorage(value: String?): WorshipVisibility =
            entries.firstOrNull { it.storageValue == value } ?: DEFAULT
    }
}

/** Whether hymns and worship songs are left out of the main lists on [date]. */
fun shouldHideWorship(visibility: WorshipVisibility, date: LocalDate = LocalDate.now()): Boolean =
    when (visibility) {
        WorshipVisibility.ALWAYS_SHOW -> false
        WorshipVisibility.ALWAYS_HIDE -> true
        WorshipVisibility.HIDE_EXCEPT_SUNDAY -> date.dayOfWeek != DayOfWeek.SUNDAY
    }

// Genre tags: "Christian Rock", "Southern Gospel", "Praise & Worship", "Hymns", "CCM" and so on.
private val WORSHIP_GENRE_REGEX = wordsRegex(
    "hymns?", "hymnals?", "worship", "gospel", "christian", "ccm", "praise", "church", "sacred", "religious"
)

// Albums: "Hymns Ancient & Modern", "Worship Anthems". Not "gospel", which turns up in the
// names of albums that aren't worship music.
private val WORSHIP_ALBUM_REGEX = wordsRegex("hymns?", "hymnals?", "worship")

// Folders: "Hymns", "Worship", "Church Music". Not "church" alone, which could be a folder
// for the band The Church.
private val WORSHIP_FOLDER_REGEX = wordsRegex(
    "hymns?", "hymnals?", "worship", "gospel", "christian", "church\\s+(?:music|songs)"
)

/**
 * Whether [file] is a hymn or worship song: its genre tag says Hymn, Worship, Gospel, Christian,
 * Praise and so on, its album says Hymns or Worship, or it sits in a folder named that way.
 * Titles aren't checked: "Hymn for the Weekend" isn't a hymn. Podcasts and recordings never
 * count.
 *
 * As with Christmas songs, only the first genre in a multi-genre tag is kept by the scan, and
 * folders are seen only in a folder scan.
 */
fun isWorshipMusic(file: MediaFileInfo): Boolean {
    if (!file.isMusic) return false
    if (file.genre?.let(WORSHIP_GENRE_REGEX::containsMatchIn) == true) return true
    if (file.album?.let(WORSHIP_ALBUM_REGEX::containsMatchIn) == true) return true
    return WORSHIP_FOLDER_REGEX.containsMatchIn(folderPathOf(file.uriString))
}
