package com.example.mymediaplayer.shared

/**
 * Splits a long list by how each name starts, for Android Auto's letter lists.
 *
 * A bucket is one or more characters, each A to Z or [OTHER] for anything else: "T", then "TH" and "TI"
 * when there are too many names under T. Names that don't start with a letter all share "#".
 */
internal object LetterBuckets {
    const val OTHER = '#'

    /** More songs than this are split again. Android can't send Android Auto many more at once (#587). */
    const val MAX_SONGS = 700

    /** The bucket of [length] characters that [name] belongs to. */
    fun of(name: String, length: Int = 1): String {
        val start = name.trimStart()
        val first = start.firstOrNull().bucketChar()
        if (first == OTHER) return OTHER.toString()
        return buildString {
            append(first)
            for (i in 1 until length) append(start.getOrNull(i).bucketChar())
        }
    }

    fun contains(bucket: String, name: String): Boolean = of(name, bucket.length) == bucket

    /** The buckets that [names] fall into and how many are in each, in order, with [OTHER] last. */
    fun count(names: List<String>, length: Int = 1): Map<String, Int> =
        names.groupingBy { of(it, length) }.eachCount().toSortedMap(compareBy { it.replace(OTHER, '~') })

    /**
     * The smaller buckets inside [bucket], or null if its [names] fit in one list. Skips steps that
     * wouldn't split anything, so nobody has to tap through a screen with one choice.
     */
    fun split(names: List<String>, bucket: String): Map<String, Int>? {
        if (names.size <= MAX_SONGS || bucket == OTHER.toString()) return null
        for (length in bucket.length + 1..MAX_LENGTH) {
            val buckets = count(names, length)
            if (buckets.size > 1) return buckets
        }
        return null
    }

    /** How [bucket] is shown: "T", "TH", or "I…" for names such as "I Am" and "I'm". */
    fun title(bucket: String): String =
        if (bucket.length == 1) bucket else bucket.replace(OTHER, '…')

    private fun Char?.bucketChar(): Char = this?.uppercaseChar()?.takeIf { it in 'A'..'Z' } ?: OTHER

    private const val MAX_LENGTH = 6
}
