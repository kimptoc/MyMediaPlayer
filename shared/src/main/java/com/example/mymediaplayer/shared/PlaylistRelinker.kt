package com.example.mymediaplayer.shared

/**
 * Re-points playlist entries whose MediaStore IDs no longer exist.
 *
 * When files are deleted and restored (e.g. by a folder re-sync), MediaStore gives them
 * new IDs, so playlists that saved `content://media/...` URIs stop finding them. An entry
 * is re-linked only when its URI is gone from the device and exactly one library file has
 * the same display name; anything ambiguous is left for the player to skip.
 */
object PlaylistRelinker {

    private const val MEDIA_STORE_PREFIX = "content://media/"

    data class Result(val tracks: List<MediaFileInfo>, val relinkedCount: Int)

    fun isMediaStoreUri(uriString: String): Boolean = uriString.startsWith(MEDIA_STORE_PREFIX)

    /**
     * @param isMissing returns true when the given URI no longer resolves on the device.
     *   Called only for MediaStore entries that are not in [library].
     */
    fun relink(
        entries: List<MediaFileInfo>,
        library: List<MediaFileInfo>,
        isMissing: (String) -> Boolean
    ): Result {
        if (entries.isEmpty() || library.isEmpty()) return Result(entries, 0)
        val libraryUris = library.mapTo(HashSet(library.size)) { it.uriString }
        val byName: Map<String, List<MediaFileInfo>> by lazy(LazyThreadSafetyMode.NONE) {
            library.groupBy { it.displayName }
        }
        var relinked = 0
        val tracks = entries.map { entry ->
            if (entry.uriString in libraryUris || !isMediaStoreUri(entry.uriString)) {
                return@map entry
            }
            val match = byName[entry.displayName]?.singleOrNull()
            if (match == null || match.uriString == entry.uriString || !isMissing(entry.uriString)) {
                entry
            } else {
                relinked++
                match
            }
        }
        return Result(tracks, relinked)
    }
}
