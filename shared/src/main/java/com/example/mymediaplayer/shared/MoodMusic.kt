package com.example.mymediaplayer.shared

import java.time.LocalDate
import java.util.Locale

/** The playlists filled by how a song feels (#578). */
enum class Mood(val smartId: String, val title: String) {
    ENERGY("mood_energy", "Energy"),
    CALM("mood_calm", "Calm"),
    HAPPY("mood_happy", "Happy"),
    MELLOW("mood_mellow", "Mellow");

    companion object {
        fun fromSmartId(smartId: String): Mood? = entries.firstOrNull { it.smartId == smartId }
    }
}

/**
 * How a song feels, each from 0 to 100. [energy] runs from calm to intense, [positivity] from sad
 * to happy. Playlists are rules on these, so a new mood doesn't mean rating every song again.
 */
data class MoodScore(val energy: Int, val positivity: Int)

/** Fewer songs than this isn't worth a playlist, so it isn't listed. */
const val MIN_MOOD_SONGS: Int = 5

// Interludes and skits are shorter, and long mixes and live jams are longer.
private const val MIN_SONG_MS = 90_000L
private const val MAX_SONG_MS = 360_000L

// The cut-offs tried on real songs in #578.
private const val ENERGY_MIN = 75
private const val CALM_MAX = 45
private const val HAPPY_MIN = 75
// Sad or wistful. Dark but intense songs, such as most metal, aren't mellow.
private const val MELLOW_MAX = 45
private const val MELLOW_ENERGY_MAX = 60

/** A song the mood playlists can hold, with what's needed to place it. */
data class MoodCandidate(val key: String, val file: MediaFileInfo, val genreMood: Mood?)

private val SPACES_REGEX = Regex("\\s+")

private fun normalized(text: String): String =
    text.trim().replace(SPACES_REGEX, " ").lowercase(Locale.ROOT)

/**
 * What a song's score is saved under: artist and title, as its URI can change (#536) and every
 * copy of a song feels the same. With no artist, the album tells apart songs that share a title.
 */
fun moodKeyOf(file: MediaFileInfo): String {
    val artist = file.artist?.let(::normalized)?.takeIf { it.isNotEmpty() && it != "<unknown>" }
    val owner = artist ?: "album:" + normalized(file.album.orEmpty())
    return owner + "|" + normalized(file.cleanTitle)
}

/**
 * Whether the mood playlists can hold [file]. Spoken word, recordings, classical, worship and
 * Christmas songs are always left out, whatever the settings for the main lists say, and so are
 * very short and very long tracks. A song whose length isn't known stays in.
 */
fun isMoodCandidate(file: MediaFileInfo): Boolean {
    if (!file.isMusic) return false
    val length = file.durationMs ?: 0L
    if (length > 0L && length !in MIN_SONG_MS..MAX_SONG_MS) return false
    return bucketGenre(file.genre) != CLASSICAL_GENRE && !isWorshipMusic(file) && !isChristmasMusic(file)
}

// Only genres that are nearly always one or the other: "Rock" and "Pop" say too little.
private val ENERGY_GENRE_REGEX = wordsRegex(
    "metal", "punk", "hardcore", "hard rock", "dance", "eurodance", "edm", "house", "techno", "trance",
    "dubstep", "drum\\s*(?:and|&|n)\\s*bass", "dnb", "jungle", "disco", "soca", "dancehall", "rave"
)
private val CALM_GENRE_REGEX = wordsRegex(
    "ambient", "chill", "chillout", "chill[ -]out", "downtempo", "lounge", "easy listening", "new age",
    "acoustic", "singer[ -/]songwriter", "lullab(?:y|ies)", "meditation", "relaxation", "bossa nova", "soft rock"
)

/**
 * The mood a genre suggests, for songs with no score. Calm first, so "Ambient House" is calm.
 * Never happy or mellow: a genre says too little about those, so they hold only rated songs.
 */
internal fun moodFromGenre(genre: String?): Mood? = when {
    genre.isNullOrBlank() -> null
    CALM_GENRE_REGEX.containsMatchIn(genre) -> Mood.CALM
    ENERGY_GENRE_REGEX.containsMatchIn(genre) -> Mood.ENERGY
    else -> null
}

/** The songs in [files] that mood playlists can hold, one for each artist and title. */
fun moodCandidatesOf(files: List<MediaFileInfo>): List<MoodCandidate> {
    val byKey = LinkedHashMap<String, MoodCandidate>()
    for (file in files) {
        if (!isMoodCandidate(file)) continue
        val key = moodKeyOf(file)
        if (key !in byKey) byKey[key] = MoodCandidate(key, file, moodFromGenre(file.genre))
    }
    return byKey.values.toList()
}

private fun MoodCandidate.fits(mood: Mood, scores: Map<String, MoodScore>): Boolean {
    val score = scores[key] ?: return genreMood == mood
    return when (mood) {
        Mood.ENERGY -> score.energy >= ENERGY_MIN
        Mood.CALM -> score.energy <= CALM_MAX
        Mood.HAPPY -> score.positivity >= HAPPY_MIN
        Mood.MELLOW -> score.positivity <= MELLOW_MAX && score.energy <= MELLOW_ENERGY_MAX
    }
}

fun moodSongCount(candidates: List<MoodCandidate>, scores: Map<String, MoodScore>, mood: Mood): Int =
    candidates.count { it.fits(mood, scores) }

/**
 * The songs in the [mood] playlist. The order is mixed afresh each [day], so it doesn't always
 * start with the same songs, but holds still during the day: the phone and the car agree, and
 * a song tapped in a list is where the queue expects it.
 */
fun moodSongs(
    candidates: List<MoodCandidate>,
    scores: Map<String, MoodScore>,
    mood: Mood,
    day: LocalDate = LocalDate.now()
): List<MediaFileInfo> =
    candidates.filter { it.fits(mood, scores) }
        .map { it to dailyRank(it.key, day) }
        .sortedWith(compareBy({ it.second }, { it.first.key }))
        .map { it.first.file }

private fun dailyRank(key: String, day: LocalDate): Int {
    // String.hashCode alone keeps songs by one artist together, so its bits are mixed.
    var h = key.hashCode() xor (day.toEpochDay().toInt() * -0x61c88647)
    h = (h xor (h ushr 16)) * -0x7a143595
    h = (h xor (h ushr 13)) * -0x3d4d51cb
    return h xor (h ushr 16)
}
