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
        private val SANITIZE_REGEX = Regex("[^a-zA-Z0-9]")
        // Caps concurrent listFiles() calls during tree traversal so a large/wide
        // media tree doesn't fan out into thousands of simultaneous ContentProvider
        // requests, which would defeat the point of parallelizing them.
        private const val PLAYLIST_TRAVERSAL_PARALLELISM = 8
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

        if (treeUri != null && !displayName.isNullOrBlank()) {
            try {
                val root = DocumentFile.fromTreeUri(context, treeUri)
                if (deleteFromTreeRoot(root, displayName)) return true
            } catch (e: Exception) {
                Log.w(TAG, "Fallback delete failed for $displayName", e)
            }
        }

        Log.e(TAG, "All delete strategies failed for playlist: $playlistUri")
        return false
    }

    internal fun deleteFromTreeRoot(root: DocumentFile?, displayName: String?): Boolean {
        if (root == null || displayName.isNullOrBlank()) return false
        val match = root.findFile(displayName) ?: return false
        return match.delete()
    }

    /**
     * Reads a playlist and re-links entries whose MediaStore IDs changed (see [PlaylistRelinker]).
     * If any entry was re-linked, the corrected playlist is written back so the fix sticks.
     */
    open fun readPlaylistRelinked(
        context: Context,
        playlistUri: Uri,
        library: List<MediaFileInfo>,
        isMissing: (String) -> Boolean = { mediaStoreUriMissing(context, it) }
    ): List<MediaFileInfo> {
        val entries = readPlaylist(context, playlistUri)
        val result = PlaylistRelinker.relink(entries, library, isMissing)
        if (result.relinkedCount > 0) {
            val saved = overwritePlaylist(context, playlistUri, result.tracks)
            Log.i(
                TAG,
                "Re-linked ${result.relinkedCount} of ${entries.size} playlist entries " +
                    "(saved=$saved): $playlistUri"
            )
        }
        return result.tracks
    }

    /** True when a MediaStore URI no longer resolves to a row. Errors count as "not missing". */
    internal fun mediaStoreUriMissing(context: Context, uriString: String): Boolean {
        return try {
            context.contentResolver.query(
                Uri.parse(uriString),
                arrayOf(android.provider.BaseColumns._ID),
                null,
                null,
                null
            )?.use { it.count == 0 } ?: false
        } catch (e: SecurityException) {
            false
        } catch (e: IllegalArgumentException) {
            false
        }
    }

    open fun readPlaylist(context: Context, playlistUri: Uri): List<MediaFileInfo> {
        val results = mutableListOf<MediaFileInfo>()
        val inputStream = try {
            context.contentResolver.openInputStream(playlistUri)
        } catch (e: SecurityException) {
            Log.e(TAG, "Permission denied reading playlist: $playlistUri", e)
            return results
        } catch (e: java.io.FileNotFoundException) {
            Log.e(TAG, "Playlist file not found: $playlistUri", e)
            return results
        } catch (e: IOException) {
            Log.e(TAG, "I/O error opening playlist: $playlistUri", e)
            return results
        }
        if (inputStream == null) {
            Log.w(TAG, "Could not open input stream for playlist: $playlistUri")
            return results
        }
        try {
            BufferedReader(InputStreamReader(inputStream)).use { reader ->
                var pendingTitle: String? = null
                reader.lineSequence().forEach { line ->
                    pendingTitle = processPlaylistLine(line, pendingTitle, results)
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "I/O error reading playlist content: $playlistUri", e)
        }
        return results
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
