package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

open class PlaylistService {

    companion object {
        private const val TAG = "PlaylistService"
        private const val MAX_TREE_FOLDERS_TO_LIST = 50
        private val SANITIZE_REGEX = Regex("[^a-zA-Z0-9]")
        // Caps concurrent listFiles() calls during tree traversal so a large/wide
        // media tree doesn't fan out into thousands of simultaneous ContentProvider
        // requests, which would defeat the point of parallelizing them.
        private const val PLAYLIST_TRAVERSAL_PARALLELISM = 8
        // SQLite's default host-parameter limit is 999; stay well under it.
        private const val MISSING_QUERY_CHUNK = 500
    }

    private fun StringBuilder.appendWithoutNewlines(str: String) {
        append(str.filter { it != '\n' && it != '\r' })
    }

    fun generateM3uContent(files: List<MediaFileInfo>): String {
        val builder = StringBuilder()
        builder.append("#EXTM3U\n")
        for (file in files) {
            builder.append("#EXTINF:-1,")
            builder.appendWithoutNewlines(file.displayName)
            builder.append("\n")
            builder.appendWithoutNewlines(file.uriString)
            builder.append("\n")
        }
        return builder.toString()
    }

    fun writePlaylist(context: Context, treeUri: Uri, files: List<MediaFileInfo>): PlaylistInfo? {
        val timestamp = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss", Locale.US)
            .format(LocalDateTime.now())
        return writePlaylistWithName(context, treeUri, files, "playlist_$timestamp")
    }

    open fun writePlaylistWithName(
        context: Context,
        treeUri: Uri,
        files: List<MediaFileInfo>,
        name: String
    ): PlaylistInfo? {
        if (files.isEmpty()) return null
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null

        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val rawBase = if (trimmed.endsWith(".m3u", ignoreCase = true)) trimmed.dropLast(4) else trimmed
        val safeBase = rawBase.replace(SANITIZE_REGEX, "_")
        val fileName = "$safeBase.m3u"
        val target = root.createFile("audio/x-mpegurl", fileName) ?: run {
            Log.e(TAG, "Failed to create playlist file: $fileName")
            return null
        }
        val content = generateM3uContent(files)

        try {
            context.contentResolver.openOutputStream(target.uri)?.use { outputStream ->
                outputStream.write(content.toByteArray())
                outputStream.flush()
            } ?: run {
                Log.e(TAG, "Could not open output stream for playlist: $fileName")
                return null
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied writing playlist: $fileName", e)
            return null
        } catch (e: IOException) {
            Log.e(TAG, "I/O error writing playlist: $fileName", e)
            return null
        }

        return PlaylistInfo(
            uriString = target.uri.toString(),
            displayName = fileName
        )
    }

    suspend fun listPlaylistsInTree(context: Context, treeUri: Uri): List<PlaylistInfo> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()

        val results = kotlinx.coroutines.withContext(
            Dispatchers.IO.limitedParallelism(PLAYLIST_TRAVERSAL_PARALLELISM)
        ) {
            suspend fun traverse(node: DocumentFile): List<PlaylistInfo> {
                val children = runCatching { node.listFiles() }.getOrNull() ?: return emptyList()
                val dirs = mutableListOf<DocumentFile>()
                val playlists = mutableListOf<PlaylistInfo>()

                for (child in children) {
                    if (child.isDirectory) {
                        dirs.add(child)
                    } else {
                        val name = child.name ?: continue
                        val lower = name.lowercase(Locale.US)
                        if (lower.endsWith(".m3u") || lower.endsWith(".m3u8") || lower.endsWith(".pls")) {
                            playlists.add(
                                PlaylistInfo(
                                    uriString = child.uri.toString(),
                                    displayName = name
                                )
                            )
                        }
                    }
                }

                if (dirs.isNotEmpty()) {
                    coroutineScope {
                        playlists += dirs.map { dir ->
                            async {
                                traverse(dir)
                            }
                        }.awaitAll().flatten()
                    }
                }

                return playlists
            }
            traverse(root)
        }

        return results.sortedBy { it.displayName.lowercase(Locale.US) }
    }

    fun appendToPlaylist(
        context: Context,
        playlistUri: Uri,
        files: List<MediaFileInfo>
    ): Boolean {
        if (files.isEmpty()) return false
        val content = generateM3uContent(files).removePrefix("#EXTM3U\n")
        try {
            val output = context.contentResolver.openOutputStream(playlistUri, "wa") ?: run {
                Log.e(TAG, "Could not open output stream for append: $playlistUri")
                return false
            }
            output.use { stream ->
                stream.write("\n".toByteArray())
                stream.write(content.toByteArray())
                stream.flush()
            }
            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied appending to playlist: $playlistUri", e)
            return false
        } catch (e: IOException) {
            Log.e(TAG, "I/O error appending to playlist: $playlistUri", e)
            return false
        }
    }

    open fun overwritePlaylist(
        context: Context,
        playlistUri: Uri,
        files: List<MediaFileInfo>
    ): Boolean {
        if (files.isEmpty()) return false
        val content = generateM3uContent(files)
        try {
            val output = context.contentResolver.openOutputStream(playlistUri, "wt")
                ?: context.contentResolver.openOutputStream(playlistUri, "w")
                ?: run {
                    Log.e(TAG, "Could not open output stream for overwrite: $playlistUri")
                    return false
                }
            output.use { stream ->
                stream.write(content.toByteArray())
                stream.flush()
            }
            return true
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied overwriting playlist: $playlistUri", e)
            return false
        } catch (e: IOException) {
            Log.e(TAG, "I/O error overwriting playlist: $playlistUri", e)
            return false
        }
    }

    open fun renamePlaylist(
        context: Context,
        playlistUri: Uri,
        newName: String
    ): PlaylistInfo? {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return null
        val rawBase = if (trimmed.endsWith(".m3u", ignoreCase = true)) trimmed.dropLast(4) else trimmed
        val safeBase = rawBase.replace(SANITIZE_REGEX, "_")
        val finalName = "$safeBase.m3u"

        return try {
            val doc = DocumentFile.fromSingleUri(context, playlistUri)
                ?: DocumentFile.fromTreeUri(context, playlistUri)
                ?: return null
            if (!doc.renameTo(finalName)) return null
            PlaylistInfo(
                uriString = doc.uri.toString(),
                // Some providers return stale DocumentFile.name immediately after rename.
                // Use the requested final name so UI updates deterministically.
                displayName = finalName
            )
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied renaming playlist: $playlistUri", e)
            null
        } catch (e: Exception) {
            Log.e(TAG, "Failed to rename playlist: $playlistUri", e)
            null
        }
    }

    open fun deletePlaylist(
        context: Context,
        playlistUri: Uri,
        displayName: String? = null,
        treeUri: Uri? = null
    ): Boolean {
        try {
            val doc = DocumentFile.fromSingleUri(context, playlistUri)
                ?: DocumentFile.fromTreeUri(context, playlistUri)

            if (doc != null && doc.delete()) return true
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission denied deleting via DocumentFile: $playlistUri", e)
        } catch (e: Exception) {
            Log.w(TAG, "DocumentFile delete failed: $playlistUri", e)
        }

        try {
            if (DocumentsContract.deleteDocument(context.contentResolver, playlistUri)) return true
        } catch (e: SecurityException) {
            Log.w(TAG, "Permission denied deleting via DocumentsContract: $playlistUri", e)
        } catch (e: Exception) {
            Log.w(TAG, "DocumentsContract delete failed: $playlistUri", e)
        }

        // Already gone (deleted outside the app while it was listed): the provider refuses to
        // delete a missing file, but the playlist is no more, so the delete has done its job.
        // Checked before the name lookup below, so a same-named file elsewhere isn't deleted.
        if (isDocumentGone(context, playlistUri)) {
            Log.w(TAG, "Playlist file already gone, treating as deleted: $playlistUri")
            return true
        }

        if (treeUri != null && !displayName.isNullOrBlank()) {
            try {
                val root = DocumentFile.fromTreeUri(context, treeUri)
                if (deleteFromTreeRoot(root, displayName, playlistUri)) return true
            } catch (e: Exception) {
                Log.w(TAG, "Fallback delete failed for $displayName", e)
            }
        }

        Log.e(TAG, "All delete strategies failed for playlist: $playlistUri")
        return false
    }

    /**
     * True only when [uri] is known to have no document. For a document inside a granted tree
     * (as the app's playlists are), two signals are needed (see [isMissingFromTree]): querying
     * the document fails the way a missing file does, and a listing of its folder works and
     * doesn't contain it. A failed listing, or any other kind of query failure, means not known
     * to be gone. Otherwise only a query that fails with a FileNotFoundException (or an
     * IllegalArgumentException caused by one) means gone; an empty result proves nothing.
     */
    internal open fun isDocumentGone(context: Context, uri: Uri): Boolean {
        val treeId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        val documentId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()
        if (treeId != null && documentId != null) {
            return isMissingFromTree(context, uri, treeId, documentId)
        }
        return try {
            context.contentResolver.query(
                uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null
            )?.close()
            false
        } catch (e: java.io.FileNotFoundException) {
            true
        } catch (e: IllegalArgumentException) {
            e.cause is java.io.FileNotFoundException
        } catch (e: Exception) {
            false
        }
    }

    /**
     * True when [documentId] is missing from the tree [treeId]: querying the document fails with
     * a FileNotFoundException or IllegalArgumentException (ExternalStorageProvider reports a
     * missing file as a bare IllegalArgumentException across processes, its cause lost), and a
     * listing of its folder works and doesn't contain it. Both are needed, as some
     * providers answer a listing they can't really do with an empty result. For path-style IDs
     * (ExternalStorageProvider's "primary:Music/sub/p.m3u") only the parent folder is listed;
     * otherwise the tree is walked, up to [MAX_TREE_FOLDERS_TO_LIST] folders.
     */
    private fun isMissingFromTree(context: Context, uri: Uri, treeId: String, documentId: String): Boolean {
        val documentQueryFails = try {
            context.contentResolver.query(
                uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null
            )?.close()
            false
        } catch (e: java.io.FileNotFoundException) {
            true
        } catch (e: IllegalArgumentException) {
            // How ExternalStorageProvider reports a missing file across processes.
            true
        } catch (e: Exception) {
            // Couldn't ask (permission, unsupported, provider died): not known to be gone.
            false
        }
        if (!documentQueryFails) return false

        val treeUri = DocumentsContract.buildTreeDocumentUri(uri.authority, treeId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        val parentId = documentId.substringBeforeLast('/', missingDelimiterValue = "")
            .takeIf { it.isNotEmpty() && (it == treeId || it.startsWith("$treeId/")) }
        val pending = ArrayDeque<String>().apply { add(parentId ?: treeId) }
        val walk = parentId == null
        var listed = 0
        try {
            while (pending.isNotEmpty()) {
                if (++listed > MAX_TREE_FOLDERS_TO_LIST) {
                    Log.w(TAG, "Stopped after $MAX_TREE_FOLDERS_TO_LIST folders looking for $documentId in $treeId")
                    return false
                }
                val parent = pending.removeFirst()
                val children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parent)
                val cursor = context.contentResolver.query(children, projection, null, null, null)
                    ?: return false
                cursor.use {
                    while (it.moveToNext()) {
                        val id = it.getString(0) ?: continue
                        if (id == documentId) return false
                        if (walk && it.getString(1) == DocumentsContract.Document.MIME_TYPE_DIR) pending.add(id)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Couldn't list $treeId to check for $documentId", e)
            return false
        }
        return true
    }

    /**
     * Deletes the file called [displayName] at the top of [root], only if it is the playlist
     * [playlistUri] names: same authority and document ID (the tree may differ, as a playlist
     * found under the music folder can be reached from the save folder too). When [playlistUri]
     * has no readable document ID nothing is deleted, so a same-named playlist in another folder
     * is never deleted in its place.
     */
    internal fun deleteFromTreeRoot(
        root: DocumentFile?,
        displayName: String?,
        playlistUri: Uri? = null
    ): Boolean {
        if (root == null || displayName.isNullOrBlank()) return false
        val match = root.findFile(displayName) ?: return false
        if (playlistUri != null) {
            val wantedId = runCatching { DocumentsContract.getDocumentId(playlistUri) }.getOrNull()
            val matchId = runCatching { DocumentsContract.getDocumentId(match.uri) }.getOrNull()
            if (wantedId == null || wantedId != matchId || playlistUri.authority != match.uri.authority) {
                Log.w(TAG, "Not deleting ${match.uri}: can't confirm it is $playlistUri")
                return false
            }
        }
        return match.delete()
    }

    /**
     * Result of reading a playlist file.
     * @property complete the whole file was read without an error.
     * @property rewritable the file is in the format [generateM3uContent] writes, so rewriting
     *   it loses nothing but blank lines and whitespace around names.
     */
    data class PlaylistRead(
        val entries: List<MediaFileInfo>,
        val complete: Boolean,
        val rewritable: Boolean
    )

    /**
     * Reads a playlist and re-links entries whose MediaStore IDs changed (see [PlaylistRelinker]).
     * If any entry was re-linked and [persist] is true, the corrected playlist is written back so
     * the fix sticks, but only when the file was read completely, rewriting it is lossless, and
     * the file has not changed since it was read.
     */
    open fun readPlaylistRelinked(
        context: Context,
        playlistUri: Uri,
        library: List<MediaFileInfo>,
        persist: Boolean = true,
        findMissing: (List<String>) -> Set<String> = { findMissingMediaStoreUris(context, it) }
    ): List<MediaFileInfo> {
        val read = readPlaylistWithStatus(context, playlistUri)
        val result = PlaylistRelinker.relink(read.entries, library, findMissing)
        if (result.relinkedCount > 0) {
            // Re-read just before writing and skip saving if the playlist changed in the
            // meantime (e.g. songs appended), so a concurrent edit is never overwritten.
            // No lock: playlist edits in the phone UI run on the main thread.
            val saved = persist && read.complete && read.rewritable &&
                readPlaylistWithStatus(context, playlistUri).let { current ->
                    current.complete && current.rewritable && current.entries == read.entries
                } &&
                overwritePlaylist(context, playlistUri, result.tracks)
            Log.i(
                TAG,
                "Re-linked ${result.relinkedCount} of ${read.entries.size} playlist entries " +
                    "(saved=$saved, complete=${read.complete}, rewritable=${read.rewritable}): " +
                    playlistUri
            )
        }
        return result.tracks
    }

    /**
     * Returns the MediaStore URIs in [uriStrings] that no longer resolve to a row, using one
     * query per collection (chunked). Best effort: on any error, nothing counts as missing.
     */
    internal fun findMissingMediaStoreUris(context: Context, uriStrings: List<String>): Set<String> {
        val missing = HashSet<String>()
        val byCollection = uriStrings.groupBy { it.substringBeforeLast('/') }
        for ((collection, uris) in byCollection) {
            val idToUri = uris.mapNotNull { uri ->
                uri.substringAfterLast('/').toLongOrNull()?.let { it to uri }
            }.toMap()
            for (chunk in idToUri.keys.chunked(MISSING_QUERY_CHUNK)) {
                val present = HashSet<Long>()
                try {
                    context.contentResolver.query(
                        Uri.parse(collection),
                        arrayOf(android.provider.BaseColumns._ID),
                        "${android.provider.BaseColumns._ID} IN (${chunk.joinToString(",") { "?" }})",
                        chunk.map { it.toString() }.toTypedArray(),
                        null
                    )?.use { cursor ->
                        while (cursor.moveToNext()) present.add(cursor.getLong(0))
                    } ?: continue
                } catch (e: Exception) {
                    Log.w(TAG, "Could not check MediaStore IDs in $collection", e)
                    continue
                }
                chunk.filterNot { it in present }.forEach { id -> idToUri[id]?.let(missing::add) }
            }
        }
        return missing
    }

    open fun readPlaylist(context: Context, playlistUri: Uri): List<MediaFileInfo> =
        readPlaylistWithStatus(context, playlistUri).entries

    open fun readPlaylistWithStatus(context: Context, playlistUri: Uri): PlaylistRead {
        val results = mutableListOf<MediaFileInfo>()
        val inputStream = try {
            context.contentResolver.openInputStream(playlistUri)
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied reading playlist: $playlistUri", e)
            return PlaylistRead(results, complete = false, rewritable = false)
        } catch (e: java.io.FileNotFoundException) {
            Log.e(TAG, "Playlist file not found: $playlistUri", e)
            return PlaylistRead(results, complete = false, rewritable = false)
        } catch (e: IOException) {
            Log.e(TAG, "I/O error opening playlist: $playlistUri", e)
            return PlaylistRead(results, complete = false, rewritable = false)
        }
        if (inputStream == null) {
            Log.w(TAG, "Could not open input stream for playlist: $playlistUri")
            return PlaylistRead(results, complete = false, rewritable = false)
        }
        var complete = true
        var rewritable = true
        try {
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                var pendingTitle: String? = null
                reader.lineSequence().forEachIndexed { index, line ->
                    val trimmed = line.trim()
                    if (rewritable) {
                        rewritable = when {
                            trimmed.isEmpty() -> true
                            index == 0 && trimmed == "#EXTM3U" -> true
                            trimmed.startsWith("#EXTINF:-1,") -> pendingTitle == null
                            trimmed.startsWith("#") -> false
                            else -> pendingTitle != null
                        }
                    }
                    pendingTitle = processPlaylistLine(line, pendingTitle, results)
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "I/O error reading playlist content: $playlistUri", e)
            complete = false
        }
        return PlaylistRead(results, complete, rewritable)
    }

    private fun processPlaylistLine(
        line: String,
        pendingTitle: String?,
        results: MutableList<MediaFileInfo>
    ): String? {
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return pendingTitle

        if (trimmed.startsWith("#EXTINF:", ignoreCase = true)) {
            val commaIndex = trimmed.indexOf(',')
            return if (commaIndex >= 0 && commaIndex + 1 < trimmed.length) {
                trimmed.substring(commaIndex + 1).trim().ifEmpty { null }
            } else {
                null
            }
        }

        if (trimmed.startsWith("#")) return pendingTitle

        val uri = Uri.parse(trimmed)
        val name = pendingTitle ?: uri.lastPathSegment ?: "Unknown"
        results.add(
            MediaFileInfo(
                uriString = trimmed,
                displayName = name,
                sizeBytes = 0L,
                title = name
            )
        )
        return null
    }
}
