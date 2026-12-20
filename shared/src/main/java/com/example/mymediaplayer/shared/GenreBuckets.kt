package com.example.mymediaplayer.shared

import java.util.Locale

const val PODCAST_GENRE: String = "Podcasts"
const val RECORDINGS_GENRE: String = "Recordings"
const val CLASSICAL_GENRE: String = "Classical"

/**
 * Whether [file] is listed under Decades. Classical tracks are left out: their year tag is the
 * recording's release year, not when the piece was written, so a 2008 Bach recording would
 * otherwise sit in "2000s" (#544). They stay reachable via Genres, Albums and Artists.
 */
fun inDecadeLists(file: MediaFileInfo): Boolean =
    file.isMusic && bucketGenre(file.genre) != CLASSICAL_GENRE

/**
 * Whether a voice or typed genre request matches [file]. Songs match their own tag ("punk") or
 * the library genre it's listed under ("Rock/Metal"). Podcasts and recordings match only their
 * own genre ("play podcasts"), so a podcast tagged "Rock" isn't played as rock.
 */
fun matchesGenreQuery(file: MediaFileInfo, query: String): Boolean {
    val q = query.trim()
    if (libraryGenreOf(file).contains(q, ignoreCase = true)) return true
    return file.isMusic && file.genre?.contains(q, ignoreCase = true) == true
}

/** The library genre a file is listed under: its own genre for podcasts and recordings. */
fun libraryGenreOf(file: MediaFileInfo): String = when {
    file.isPodcast -> PODCAST_GENRE
    file.isRecording -> RECORDINGS_GENRE
    else -> bucketGenre(file.genre)
}

private val WHITESPACE_REGEX = Regex("\\s+")

private data class GenreRule(
    val name: String,
    val contains: List<String> = emptyList(),
    val startsWith: List<String> = emptyList(),
    val exact: List<String> = emptyList()
) {
    fun matches(s: String): Boolean {
        for (i in exact.indices) {
            if (s == exact[i]) return true
        }
        for (i in startsWith.indices) {
            if (s.startsWith(startsWith[i])) return true
        }
        for (i in contains.indices) {
            if (s.contains(contains[i])) return true
        }
        return false
    }
}

private val GENRE_RULES = arrayOf(
    GenreRule("Pop", contains = listOf("j-pop", "jpop", "k-pop", "kpop", "synthpop", "electropop", "pop", "dance pop")),
    GenreRule("Rock/Metal", contains = listOf("metalcore", "hardcore", "nu metal", "progressive metal", "death metal", "black metal", "metal", "alternative rock", "alt rock", "indie rock", "hard rock", "classic rock", "punk", "grunge", "rock")),
    GenreRule("Hip-Hop/Rap", contains = listOf("hip hop", "hip-hop", " rap", "trap"), startsWith = listOf("rap")),
    GenreRule("R&B/Soul", contains = listOf("r&b", "rnb", "rhythm and blues", "soul", "motown", "neo soul", "funk", "gospel", "christian", "worship")),
    GenreRule("Electronic/Dance", contains = listOf("electronic", "edm", "house", "techno", "trance", "dubstep", "dnb", "drum and bass", "electro", "ambient", "breakbeat", "garage")),
    GenreRule("Country/Folk", contains = listOf("country", "bluegrass", "folk", "americana", "singer-songwriter", "acoustic")),
    GenreRule("Jazz/Blues", contains = listOf("jazz", "blues", "swing", "big band", "bebop", "fusion")),
    GenreRule(
        CLASSICAL_GENRE,
        contains = listOf(
            "classical", "orchestra", "baroque", "opera", "symphon", "concerto", "sonata",
            "chamber music", "string quartet", "philharmonic", "choral", "oratorio", "cantata",
            "requiem", "early music"
        )
    ),
    GenreRule("Latin", contains = listOf("latin", "reggaeton", "salsa", "bachata", "afrobeat")),
    GenreRule("Reggae", contains = listOf("reggae", "dancehall", "ska"), exact = listOf("dub")),
    GenreRule("Other", contains = listOf("soundtrack", "score", "ost", "musical", "spoken", "podcast", "audiobook"))
)

// Real-world genre tag vocabularies are small (dozens to low hundreds of distinct
// strings, even across large libraries), so this cap is generous headroom while still
// guaranteeing the cache can never grow unbounded from arbitrary/malformed ID3 tag text.
private const val MAX_GENRE_CACHE_SIZE = 2000
private val genreBucketCache = java.util.concurrent.ConcurrentHashMap<String, String>()

fun bucketGenre(raw: String?): String {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isBlank()) return "Other"

    genreBucketCache[trimmed]?.let { return it }

    val primary = trimmed
        .split(';', '/', '|', ',')
        .firstOrNull { it.isNotBlank() }
        ?.trim()
        .orEmpty()

    val bucket = if (primary.isBlank()) {
        "Other"
    } else {
        val normalized = primary
            .replace(WHITESPACE_REGEX, " ")
            .trim()
            .lowercase(Locale.US)

        GENRE_RULES.firstOrNull { it.matches(normalized) }?.name ?: "Other"
    }

    if (genreBucketCache.size >= MAX_GENRE_CACHE_SIZE) {
        genreBucketCache.clear()
    }
    genreBucketCache[trimmed] = bucket
    return bucket
}
