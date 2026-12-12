package com.example.mymediaplayer.shared

/**
 * Re-points playlist entries whose MediaStore IDs no longer exist.
 *
 * When files are deleted and restored (e.g. by a folder re-sync), MediaStore gives them
 * new IDs, so playlists that saved `content://media/...` URIs stop finding them. An entry
 * is re-linked only when its URI is gone from the device and exactly one library file has
 * the same display name; anything ambiguous is left for the player to skip.
 *
 * The display name comes from the playlist's `#EXTINF` line. Playlists this app writes use
 * the file name there, so they match; hand-written playlists usually won't, and are left as is.
 */
object PlaylistRelinker {

    private const val MEDIA_STORE_PREFIX = "content://media/"

    data class Result(val tracks: List<MediaFileInfo>, val relinkedCount: Int)

    fun isMediaStoreUri(uriString: String): Boolean = uriString.startsWith(MEDIA_STORE_PREFIX)

    /**
     * @param findMissing given candidate URIs, returns the ones that no longer resolve on the
     *   device. Called at most once, and only with MediaStore URIs that are not in [library]
     *   and have exactly one same-named library file.
     */
    fun relink(
        entries: List<MediaFileInfo>,
        library: List<MediaFileInfo>,
        findMissing: (List<String>) -> Set<String>
    ): Result {
        if (entries.isEmpty() || library.isEmpty()) return Result(entries, 0)
        val libraryUris = library.mapTo(HashSet(library.size)) { it.uriString }
        val byName = library.groupBy { it.displayName }

        val matches = HashMap<String, MediaFileInfo>()
        for (entry in entries) {
            if (entry.uriString in libraryUris || !isMediaStoreUri(entry.uriString)) continue
            byName[entry.displayName]?.singleOrNull()?.let { matches[entry.uriString] = it }
        }
        if (matches.isEmpty()) return Result(entries, 0)

        val missing = findMissing(matches.keys.toList())
        var relinked = 0
        val tracks = entries.map { entry ->
            val match = matches[entry.uriString]
            if (match != null && entry.uriString in missing) {
                relinked++
                match
            } else {
                entry
            }
        }
        return Result(tracks, relinked)
    }
}
