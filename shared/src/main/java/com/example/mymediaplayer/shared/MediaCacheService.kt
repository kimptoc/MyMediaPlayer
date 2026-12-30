package com.example.mymediaplayer.shared

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.annotation.VisibleForTesting
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.coroutineContext
import timber.log.Timber

data class PersistedCache(
    val files: List<MediaFileInfo>,
    val playlists: List<PlaylistInfo>,
    val scannedAt: Long
)

data class ScanContext(
    val context: Context,
    val treeUri: Uri,
    val maxFiles: Int = MediaCacheService.MAX_CACHE_SIZE,
    val deepScan: Boolean = false,
    val onProgress: ((songsFound: Int, foldersScanned: Int) -> Unit)? = null
)

class MediaCacheService {

    companion object {
        const val MAX_CACHE_SIZE = 50000
        const val MAX_PLAYLIST_CACHE_SIZE = 20
        private const val UNKNOWN_DECADE = "Unknown Decade"
        private const val METADATA_BATCH_SIZE = 50
        private const val METADATA_PARALLELISM = 4
        // MediaMetadataRetriever.setDataSource can block indefinitely when MediaPlayer holds
        // the hardware codec. This timeout lets the batch continue with filename fallback.
        private const val METADATA_EXTRACT_TIMEOUT_MS = 2000L
        // Keeps the Room entity page and the converted MediaFileInfo page small and
        // short-lived, so the full raw entity list and the full converted list are
        // never both resident in memory at once (see issue #370).
        private const val PERSISTED_CACHE_PAGE_SIZE = 500
        @VisibleForTesting
        internal val OOM_DIAGNOSTIC_PREFS_NAME get() = StorageProfile.name("mymediaplayer_diag")
        // Process-wide (not per-instance) so it counts concurrent loadPersistedCache
        // calls across both the phone's and the service's separate MediaCacheService
        // instances — directly confirms or rules out concurrency as the OOM cause.
        private val activeLoadCount = java.util.concurrent.atomic.AtomicInteger(0)
        private val SUPPORTED_AUDIO_EXTENSIONS = setOf(
            ".mp3", ".m4a", ".aac", ".flac", ".ogg", ".opus", ".wav", ".m4b",
            ".aiff", ".aif", ".wma", ".alac", ".ape", ".amr", ".awb",
            ".3gp", ".3gpp", ".3g2", ".3gp2",
            ".mp2", ".mp1", ".mpa", ".mpga",
            ".ac3", ".eac3", ".dts",
            ".mid", ".midi", ".mka", ".weba", ".webm", ".tta", ".wv"
        )
    }

    suspend fun scanWholeDevice(
        context: Context,
        maxFiles: Int = MAX_CACHE_SIZE,
        onProgress: ((songsFound: Int, foldersScanned: Int) -> Unit)? = null
    ): ScanStats = kotlinx.coroutines.withContext(Dispatchers.IO) {
        clearCache()
        StorageProfile.demoLibrary(context)?.let { demo ->
            addAllFiles(demo.files)
            addAllPlaylists(demo.playlists)
            return@withContext ScanStats(durationMs = 0, foldersScanned = 0, songsFound = demo.files.size)
        }
        maxFileLimit = maxFiles.coerceAtLeast(1)
        foldersScanned = 0
        songsFound = 0
        val startTime = android.os.SystemClock.elapsedRealtime()
        val extensionCounts = mutableMapOf<String, Int>()
        val out = mutableListOf<MediaFileInfo>()
        val outIds = mutableListOf<Long>()

        queryWholeDeviceAudioFiles(context, out, outIds, extensionCounts, onProgress)

        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R) {
            applyLegacyGenres(context, out, outIds)
        }
        synchronized(cacheLock) {
            _cachedFiles.clear()
            _cachedFiles.addAll(out)
            invalidateMusicLists()
            _cachedFilesByUri.clear()
            putFilesByUri(out)
            _discoveredPlaylists.clear()
            albumArtistIndexed = false
        }
        onProgress?.invoke(out.size, 0)
        val durationMs = android.os.SystemClock.elapsedRealtime() - startTime
        ScanStats(
            durationMs = durationMs,
            foldersScanned = 0,
            songsFound = out.size,
            extensionCounts = extensionCounts.toMap(),
            skippedReasons = emptyMap(),
            deepScan = false,
            probedCandidates = 0
        )
    }

    private fun queryWholeDeviceAudioFiles(
        context: Context,
        out: MutableList<MediaFileInfo>,
        outIds: MutableList<Long>,
        extensionCounts: MutableMap<String, Int>,
        onProgress: ((songsFound: Int, foldersScanned: Int) -> Unit)?
    ) {
        val projectionList = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.IS_PODCAST
        )
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            projectionList.add(MediaStore.Audio.Media.IS_AUDIOBOOK)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            projectionList.add(MediaStore.Audio.Media.GENRE)
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            projectionList.add(MediaStore.Audio.Media.IS_RECORDING)
        }
        val projection = projectionList.toTypedArray()
        val sortOrder = "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        val selection = wholeDeviceAudioSelection()

        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            null,
            sortOrder
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
            val titleIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val relativePathIndex = cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
            val durationIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val yearIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val addedIndex = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val genreIndex = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
            } else {
                -1
            }
            val isPodcastIndex = cursor.getColumnIndex(MediaStore.Audio.Media.IS_PODCAST)
            val isAudiobookIndex = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                cursor.getColumnIndex(MediaStore.Audio.Media.IS_AUDIOBOOK)
            } else {
                -1
            }
            val isRecordingIndex = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                cursor.getColumnIndex(MediaStore.Audio.Media.IS_RECORDING)
            } else {
                -1
            }
            while (cursor.moveToNext() && out.size < maxFileLimit) {
                val id = cursor.getLong(idIndex)
                val uri = ContentUris.withAppendedId(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    id
                )
                val displayName = cursor.getString(nameIndex) ?: uri.toString()
                val sizeBytes = if (cursor.isNull(sizeIndex)) 0L else cursor.getLong(sizeIndex)
                val title = cursor.getString(titleIndex)
                val artist = cursor.getString(artistIndex)
                val album = cursor.getString(albumIndex)
                val relativePath = if (relativePathIndex >= 0 && !cursor.isNull(relativePathIndex)) {
                    cursor.getString(relativePathIndex)
                } else {
                    null
                }
                val durationMs = if (cursor.isNull(durationIndex)) null else cursor.getLong(durationIndex)
                val year = if (cursor.isNull(yearIndex)) null else cursor.getInt(yearIndex)
                val addedAtMs = if (cursor.isNull(addedIndex)) {
                    null
                } else {
                    cursor.getLong(addedIndex) * 1000L
                }
                val osGenre = if (genreIndex >= 0 && !cursor.isNull(genreIndex)) {
                    cursor.getString(genreIndex)
                } else null
                out.add(
                    MediaFileInfo(
                        uriString = uri.toString(),
                        displayName = displayName,
                        sizeBytes = sizeBytes,
                        title = title,
                        artist = artist,
                        album = album,
                        genre = normalizeGenre(osGenre ?: inferGenreFromPath(relativePath)),
                        durationMs = durationMs,
                        year = year,
                        addedAtMs = addedAtMs,
                        // Audiobooks are spoken word, listed with podcasts.
                        isPodcast = isPodcastMedia(osGenre, relativePath) ||
                            (isPodcastIndex >= 0 && cursor.getInt(isPodcastIndex) != 0) ||
                            (isAudiobookIndex >= 0 && cursor.getInt(isAudiobookIndex) != 0),
                        isRecording = isRecordingMedia(relativePath) ||
                            (isRecordingIndex >= 0 && cursor.getInt(isRecordingIndex) != 0)
                    )
                )
                outIds.add(id)
                songsFound = out.size
                val ext = displayName.fileExtension()
                extensionCounts[ext] = (extensionCounts[ext] ?: 0) + 1
                if (songsFound % 200 == 0 || songsFound == 1) {
                    onProgress?.invoke(songsFound, 0)
                }
            }
        }
    }

    private fun applyLegacyGenres(
        context: Context,
        out: MutableList<MediaFileInfo>,
        outIds: MutableList<Long>
    ) {
        val genresByAudioId = loadWholeDriveGenres(context, outIds.toSet())
        if (genresByAudioId.isNotEmpty()) {
            val genreCache = mutableMapOf<String, String>()
            val iterator = out.listIterator()
            var index = 0
            while (iterator.hasNext()) {
                val existing = iterator.next()
                val audioId = outIds[index++]
                val mappedGenre = genresByAudioId[audioId] ?: continue
                val normalized = genreCache.getOrPut(mappedGenre) { normalizeGenre(mappedGenre) }
                iterator.set(existing.copy(
                    genre = normalized,
                    isPodcast = existing.isPodcast ||
                        isPodcastMedia(mappedGenre, existing.uriString)
                ))
            }
        }
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PRIVATE)
    internal fun loadWholeDriveGenres(context: Context, audioIds: Set<Long>): Map<Long, String> {
        if (audioIds.isEmpty()) return emptyMap()
        val resolver = context.contentResolver
        // Collect ALL genre assignments per audio ID, then pick the best one
        val allGenresByAudioId = mutableMapOf<Long, MutableList<String>>()
        val genreProjection = arrayOf(
            MediaStore.Audio.Genres._ID,
            MediaStore.Audio.Genres.NAME
        )

        var querySuccessful = false
        try {
            // First attempt to query all members in one efficient query
            val allMembersUri = Uri.parse("content://media/external/audio/genres/all/members")
            val membersProjection = arrayOf(
                MediaStore.Audio.Genres.Members.AUDIO_ID,
                MediaStore.Audio.Genres.Members.GENRE_ID
            )
            // Query only relevant audioIds if possible using standard IN clause
            val selection = "${MediaStore.Audio.Genres.Members.AUDIO_ID} IN (${audioIds.joinToString(",")})"
            val genresMap = mutableMapOf<Long, String>()

            resolver.query(
                MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                genreProjection,
                null,
                null,
                null
            )?.use { genreCursor ->
                val genreIdIndex = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
                val genreNameIndex = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
                while (genreCursor.moveToNext()) {
                    val genreId = genreCursor.getLong(genreIdIndex)
                    val genreName = genreCursor.getString(genreNameIndex)?.trim().orEmpty()
                    if (genreName.isNotBlank()) {
                        genresMap[genreId] = genreName
                    }
                }
            }

            if (genresMap.isNotEmpty()) {
                resolver.query(
                    allMembersUri,
                    membersProjection,
                    selection,
                    null,
                    null
                )?.use { membersCursor ->
                    val audioIdIndex = membersCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.AUDIO_ID)
                    val genreIdIndex = membersCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.GENRE_ID)
                    while (membersCursor.moveToNext()) {
                        val audioId = membersCursor.getLong(audioIdIndex)
                        val genreId = membersCursor.getLong(genreIdIndex)
                        val genreName = genresMap[genreId]
                        if (genreName != null) {
                            allGenresByAudioId.getOrPut(audioId) { mutableListOf() }.add(genreName)
                        }
                    }
                    querySuccessful = true
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Failed to query all genres efficiently; falling back to N+1 query pattern.")
        }

        if (!querySuccessful) {
            allGenresByAudioId.clear()
            resolver.query(
                MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI,
                genreProjection,
                null,
                null,
                null
            )?.use { genreCursor ->
                val genreIdIndex = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres._ID)
                val genreNameIndex = genreCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.NAME)
                while (genreCursor.moveToNext()) {
                    val genreId = genreCursor.getLong(genreIdIndex)
                    val genreName = genreCursor.getString(genreNameIndex)?.trim().orEmpty()
                    if (genreName.isBlank()) continue
                    collectGenreMembers(resolver, genreId, genreName, audioIds, allGenresByAudioId)
                }
            }
        }
        // Pick genre per audio ID: only use MediaStore genre if all assignments
        // bucket to the same category. When they conflict (e.g. "Country" + "Urban
        // Crossover"), MediaStore data is unreliable — skip and fall back to path inference.
        return allGenresByAudioId.mapNotNull { (audioId, genres) ->
            val buckets = genres.map { bucketGenre(it) }.distinct()
            if (buckets.size == 1) {
                // All genres agree on bucket — use the first raw genre name
                audioId to genres.first()
            } else {
                // Conflicting buckets — don't trust MediaStore for this track
                null
            }
        }.toMap()
    }

    private fun collectGenreMembers(
        resolver: android.content.ContentResolver,
        genreId: Long,
        genreName: String,
        audioIds: Set<Long>,
        allGenresByAudioId: MutableMap<Long, MutableList<String>>
    ) {
        if (audioIds.isEmpty()) return
        val membersUri = MediaStore.Audio.Genres.Members.getContentUri("external", genreId)
        val selection = "${MediaStore.Audio.Genres.Members.AUDIO_ID} IN (${audioIds.joinToString(",")})"
        resolver.query(
            membersUri,
            arrayOf(MediaStore.Audio.Genres.Members.AUDIO_ID),
            selection,
            null,
            null
        )?.use { membersCursor ->
            val audioIdIndex = membersCursor.getColumnIndexOrThrow(MediaStore.Audio.Genres.Members.AUDIO_ID)
            while (membersCursor.moveToNext()) {
                val audioId = membersCursor.getLong(audioIdIndex)
                allGenresByAudioId.getOrPut(audioId) { mutableListOf() }.add(genreName)
            }
        }
    }

    fun enrichGenresFromMediaStore(context: Context) {
        val resolver = context.contentResolver
        // Build audioId → displayName map from MediaStore
        val audioIdByName = mutableMapOf<String, Long>()
        resolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME),
            // Music only: files are matched by name, and a podcast sharing a song's file name
            // would hand the song its genre.
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            null
        )?.use { cursor ->
            val idIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val nameIdx = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameIdx) ?: continue
                audioIdByName[name] = cursor.getLong(idIdx)
            }
        }
        if (audioIdByName.isEmpty()) return

        val genresByAudioId = loadWholeDriveGenres(context, audioIdByName.values.toSet())
        if (genresByAudioId.isEmpty()) return

        // Pre-compute the displayName -> (normalizedGenre, rawGenre) mapping outside the lock.
        // Raw genre is retained so podcast detection can still see "Podcast" / "Audiobook" /
        // "Spoken Word" before normalization collapses it.
        val genreUpdates = mutableMapOf<String, Pair<String, String>>()
        for ((name, audioId) in audioIdByName) {
            val genre = genresByAudioId[audioId] ?: continue
            genreUpdates[name] = normalizeGenre(genre) to genre
        }

        if (genreUpdates.isEmpty()) return

        synchronized(cacheLock) {
            var updated = false
            for (i in _cachedFiles.indices) {
                val file = _cachedFiles[i]
                if (!file.genre.isNullOrBlank()) continue // prefer ID3 tag genre
                val update = genreUpdates[file.displayName] ?: continue
                val (newGenre, rawGenre) = update
                _cachedFiles[i] = file.copy(
                    genre = newGenre,
                    isPodcast = file.isPodcast ||
                        isPodcastMedia(rawGenre, file.uriString)
                )
                _cachedFilesByUri[file.uriString] = _cachedFiles[i]
                updated = true
            }
            if (updated) {
                invalidateMusicLists()
            }
        }
    }

    private val _cachedFiles = mutableListOf<MediaFileInfo>()
    private var _cachedMusicFiles: List<MediaFileInfo>? = null
    private var _allMusicFiles: List<MediaFileInfo>? = null
    private var _christmasFiles: List<MediaFileInfo>? = null
    private var _worshipFiles: List<MediaFileInfo>? = null
    private var _moodCandidates: List<MoodCandidate>? = null

    /** Drops the lists derived from [_cachedFiles], so they're rebuilt when next read. */
    private fun invalidateMusicLists() {
        _cachedMusicFiles = null
        _allMusicFiles = null
        _christmasFiles = null
        _worshipFiles = null
        _moodCandidates = null
    }
    val cachedFiles: List<MediaFileInfo>
        get() = synchronized(cacheLock) { _cachedFiles.toList() }

    val cachedFilesCount: Int
        get() = synchronized(cacheLock) { _cachedFiles.size }

    /** The cached files called [displayName], found without copying the whole library. */
    fun filesNamed(displayName: String): List<MediaFileInfo> =
        synchronized(cacheLock) { _cachedFiles.filter { it.displayName == displayName } }

    fun hasCachedFiles(): Boolean = synchronized(cacheLock) { _cachedFiles.isNotEmpty() }

    /**
     * The songs in the main lists: no podcasts or recordings, and none of the kinds [hiding]
     * leaves out (Christmas #546, worship #548).
     */
    val cachedMusicFiles: List<MediaFileInfo>
        get() = synchronized(cacheLock) {
            var result = _cachedMusicFiles
            if (result == null) {
                result = _cachedFiles.filter { it.isMusic && !isHiddenFromLibrary(it) }
                _cachedMusicFiles = result
            }
            result
        }

    /** Every song, hidden or not. */
    val allMusicFiles: List<MediaFileInfo>
        get() = synchronized(cacheLock) {
            _allMusicFiles ?: _cachedFiles.filter { it.isMusic }.also { _allMusicFiles = it }
        }

    /** The songs in the Christmas playlist, shown whatever [hideChristmas] says. */
    val christmasFiles: List<MediaFileInfo>
        get() = synchronized(cacheLock) {
            _christmasFiles ?: _cachedFiles.filter(::isChristmasMusic).also { _christmasFiles = it }
        }

    /** The songs in the Worship playlist, shown whatever [hiding] says (#548). */
    val worshipFiles: List<MediaFileInfo>
        get() = synchronized(cacheLock) {
            _worshipFiles ?: _cachedFiles.filter(::isWorshipMusic).also { _worshipFiles = it }
        }

    /** The songs the mood playlists choose from, whatever [hiding] says (#578). */
    val moodCandidates: List<MoodCandidate>
        get() = synchronized(cacheLock) {
            _moodCandidates ?: moodCandidatesOf(_cachedFiles).also { _moodCandidates = it }
        }

    /**
     * The kinds of song left out of [cachedMusicFiles] and the album, artist, genre and decade
     * indexes (#546, #548). Changing it drops both, so they're rebuilt with or without them.
     */
    @Volatile
    var hiding: LibraryHiding = LibraryHiding.NONE
        set(value) {
            synchronized(cacheLock) {
                if (field == value) return
                field = value
                // Only the visible list changes; allMusicFiles and the category lists stay valid.
                _cachedMusicFiles = null
                clearMetadataIndexes()
            }
        }

    /** Whether Christmas songs are hidden: a shortcut for [hiding]. */
    var hideChristmas: Boolean
        get() = hiding.christmas
        set(value) { synchronized(cacheLock) { hiding = hiding.copy(christmas = value) } }

    /** Whether hymns and worship songs are hidden: a shortcut for [hiding]. */
    var hideWorship: Boolean
        get() = hiding.worship
        set(value) { synchronized(cacheLock) { hiding = hiding.copy(worship = value) } }

    /** Whether [file] is left out of the main lists. */
    fun isHiddenFromLibrary(file: MediaFileInfo): Boolean = hiding.hides(file)

    private val _cachedFilesByUri = mutableMapOf<String, MediaFileInfo>()
    fun getFileIndexByUri(): Map<String, MediaFileInfo> = synchronized(cacheLock) { _cachedFilesByUri.toMap() }

    fun getFileByUri(uri: String): MediaFileInfo? = synchronized(cacheLock) { _cachedFilesByUri[uri] }

    private val _discoveredPlaylists = mutableListOf<PlaylistInfo>()
    val discoveredPlaylists: List<PlaylistInfo>
        get() = synchronized(cacheLock) { _discoveredPlaylists.toList() }

    private val cacheLock = Any()

    private val albumIndex = mutableMapOf<String, MutableList<MediaFileInfo>>()
    private val genreIndex = mutableMapOf<String, MutableList<MediaFileInfo>>()
    private val artistIndex = mutableMapOf<String, MutableList<MediaFileInfo>>()
    private val decadeIndex = mutableMapOf<String, MutableList<MediaFileInfo>>()
    @Volatile
    private var albumArtistIndexed: Boolean = false
    private var maxFileLimit: Int = MAX_CACHE_SIZE
    private var foldersScanned: Int = 0
    private var songsFound: Int = 0

    suspend fun scanDirectory(scanContext: ScanContext): ScanStats {
        clearCache()
        maxFileLimit = scanContext.maxFiles.coerceAtLeast(1)
        foldersScanned = 0
        songsFound = 0
        val startTime = android.os.SystemClock.elapsedRealtime()
        val rootDocumentId = DocumentsContract.getTreeDocumentId(scanContext.treeUri)
        val extensionCounts = mutableMapOf<String, Int>()
        val skippedReasons = mutableMapOf<String, Int>()
        var probedCandidates = 0

        // Phase 1: Walk tree to collect file candidates (fast - content provider queries only)
        val candidates = mutableListOf<FileCandidate>()
        val parentContext = coroutineContext
        val shouldContinue: () -> Boolean = { parentContext.isActive }
        walkTree(
            context = scanContext.context,
            treeUri = scanContext.treeUri,
            rootDocumentId = rootDocumentId,
            candidates = candidates,
            shouldContinue = shouldContinue,
            deepScan = scanContext.deepScan,
            skippedReasons = skippedReasons
        )
        scanContext.onProgress?.invoke(candidates.size, foldersScanned)

        // Phase 2: Extract metadata in parallel batches
        probedCandidates = processMetadataBatches(
            scanContext = scanContext,
            candidates = candidates,
            extensionCounts = extensionCounts,
            skippedReasons = skippedReasons,
            initialProbedCandidates = probedCandidates
        )

        val durationMs = android.os.SystemClock.elapsedRealtime() - startTime
        return ScanStats(
            durationMs = durationMs,
            foldersScanned = foldersScanned,
            songsFound = songsFound,
            extensionCounts = extensionCounts.toMap(),
            skippedReasons = skippedReasons.toMap(),
            deepScan = scanContext.deepScan,
            probedCandidates = probedCandidates
        )
    }

    private suspend fun processMetadataBatches(
        scanContext: ScanContext,
        candidates: List<FileCandidate>,
        extensionCounts: MutableMap<String, Int>,
        skippedReasons: MutableMap<String, Int>,
        initialProbedCandidates: Int
    ): Int {
        val metadataDispatcher = Dispatchers.IO.limitedParallelism(METADATA_PARALLELISM)
        var processed = 0
        var probedCandidates = initialProbedCandidates
        for (batch in candidates.chunked(METADATA_BATCH_SIZE)) {
            val results = coroutineScope {
                batch.map { candidate ->
                    async(metadataDispatcher) {
                        extractCandidateMetadata(scanContext.context, candidate)
                    }
                }.awaitAll()
            }
            probedCandidates += batch.count { it.requiresProbe }
            val accepted = results.filterNotNull()
            val rejected = results.size - accepted.size
            if (rejected > 0) {
                skippedReasons["probe_not_audio"] = (skippedReasons["probe_not_audio"] ?: 0) + rejected
            }
            synchronized(cacheLock) {
                _cachedFiles.addAll(accepted)
                if (accepted.isNotEmpty()) {
                    invalidateMusicLists()
                }
                putFilesByUri(accepted)
                albumArtistIndexed = false
            }
            for (result in accepted) {
                processed += 1
                songsFound = processed
                val ext = result.displayName.fileExtension()
                extensionCounts[ext] = (extensionCounts[ext] ?: 0) + 1
                scanContext.onProgress?.invoke(songsFound, foldersScanned)
            }
            if (songsFound >= maxFileLimit) break
        }
        return probedCandidates
    }

    private suspend fun extractCandidateMetadata(context: Context, candidate: FileCandidate): MediaFileInfo? {
        val metadata = withTimeoutOrNull(METADATA_EXTRACT_TIMEOUT_MS) {
            runInterruptible(Dispatchers.IO) {
                MediaMetadataHelper.extractMetadata(context, candidate.uri.toString())
            }
        }
        if (candidate.requiresProbe) {
            if (!looksLikeAudioMetadata(metadata)) {
                return null
            }
        }
        val fallbackYear = candidate.lastModified?.let { millis ->
            Instant.ofEpochMilli(millis)
                .atZone(ZoneId.systemDefault())
                .year
        }
        val yearValue = metadata?.year?.toIntOrNull() ?: fallbackYear
        val durationMs = metadata?.durationMs?.toLongOrNull()
        val resolvedTitle = metadata?.title ?: candidate.name.substringBeforeLast('.')
        if (metadata?.title == null) {
            Timber.w("No metadata title for ${candidate.name} (uri=${candidate.uri}), using fallback: $resolvedTitle")
        }
        return MediaFileInfo(
            uriString = candidate.uri.toString(),
            displayName = candidate.name,
            sizeBytes = candidate.size,
            title = resolvedTitle,
            artist = metadata?.artist,
            album = metadata?.album?.ifBlank { null } ?: candidate.parentFolderName,
            genre = normalizeGenre(
                metadata?.genre ?: inferGenreFromPath(candidate.parentFolderName)
            ),
            durationMs = durationMs,
            year = yearValue,
            addedAtMs = candidate.lastModified,
            // The whole path, as the whole-device scan uses, so a show's own folder below
            // PodcastRepublic/ still counts.
            isPodcast = isPodcastMedia(metadata?.genre, Uri.decode(candidate.uri.toString())),
            isRecording = isRecordingMedia(candidate.uri.toString())
        )
    }

    @VisibleForTesting
    internal fun recordLoadStarted(context: Context, totalFiles: Int) {
        val concurrentEntries = activeLoadCount.incrementAndGet()
        runCatching {
            val runtime = Runtime.getRuntime()
            @Suppress("ApplySharedPref")
            context.getSharedPreferences(OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("load_in_progress", true)
                .putInt("load_total_files", totalFiles)
                .putInt("load_concurrent_entries", concurrentEntries)
                .putLong("load_started_at_ms", System.currentTimeMillis())
                .putLong("load_started_free_heap_kb", runtime.freeMemory() / 1024)
                .putLong("load_started_max_heap_kb", runtime.maxMemory() / 1024)
                .commit()
        }
    }

    @VisibleForTesting
    internal fun recordLoadFinished(context: Context) {
        activeLoadCount.decrementAndGet()
        runCatching {
            @Suppress("ApplySharedPref")
            context.getSharedPreferences(OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean("load_in_progress", false)
                .commit()
        }
    }

    fun loadPersistedCache(
        context: Context,
        treeUri: Uri,
        maxFiles: Int
    ): PersistedCache? {
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()
        val state = dao.getScanState() ?: return null
        if (state.treeUri != treeUri.toString() || state.scanLimit != maxFiles) {
            return null
        }
        if (treeUri == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI && isCacheStaleForWholeDevice(context, state.scannedAt)) {
            return null
        }
        val totalFiles = dao.getFileCount()
        // Written *before* the allocation below, while the heap is still healthy —
        // Log.d/Timber are no-ops in release builds, so if the OOM crash loop from
        // #382 recurs, this breadcrumb survives on disk even though the process
        // dies before it could write anything from inside a catch block (which
        // would itself need to allocate while the heap is already exhausted).
        // load_concurrent_entries directly confirms or rules out concurrent loads
        // as the cause: it should never exceed 1 now that loadCachedTreeIfAvailable()
        // claims an atomic guard before calling in (see #382).
        recordLoadStarted(context, totalFiles)
        val files = ArrayList<MediaFileInfo>(totalFiles)
        var offset = 0
        try {
            while (offset < totalFiles) {
                val page = dao.getFilesPage(limit = PERSISTED_CACHE_PAGE_SIZE, offset = offset)
                if (page.isEmpty()) break
                page.mapTo(files) { mediaFileFromEntity(it) }
                offset += page.size
            }
        } finally {
            recordLoadFinished(context)
        }

        val playlists = dao.getAllPlaylists().let { playlistEntities ->
            playlistEntities.mapTo(ArrayList(playlistEntities.size)) { entity ->
                PlaylistInfo(
                    uriString = entity.uriString,
                    displayName = entity.displayName
                )
            }
        }
        synchronized(cacheLock) {
            _cachedFiles.clear()
            _cachedFiles.addAll(files)
            invalidateMusicLists()
            _cachedFilesByUri.clear()
            putFilesByUri(files)
            _discoveredPlaylists.clear()
            _discoveredPlaylists.addAll(playlists)
            albumArtistIndexed = false
        }
        return PersistedCache(files, playlists, state.scannedAt)
    }

    fun persistPlaylists(context: Context) {
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()
        val playlists = synchronized(cacheLock) { _discoveredPlaylists.toList() }.map {
            PlaylistEntity(uriString = it.uriString, displayName = it.displayName)
        }
        dao.replacePlaylists(playlists)
    }

    /** Saves the library and returns the scannedAt it was saved with. */
    fun persistCache(context: Context, treeUri: Uri, maxFiles: Int, scannedAt: Long = System.currentTimeMillis()): Long {
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()
        val files = synchronized(cacheLock) { _cachedFiles.toList() }.map {
            MediaFileEntity(
                uriString = it.uriString,
                displayName = it.displayName,
                sizeBytes = it.sizeBytes,
                title = it.title,
                artist = it.artist,
                album = it.album,
                genre = it.genre,
                durationMs = it.durationMs,
                year = it.year,
                addedAtMs = it.addedAtMs,
                isPodcast = it.isPodcast,
                isRecording = it.isRecording
            )
        }
        val playlists = synchronized(cacheLock) { _discoveredPlaylists.toList() }.map {
            PlaylistEntity(
                uriString = it.uriString,
                displayName = it.displayName
            )
        }
        val state = ScanStateEntity(
            treeUri = treeUri.toString(),
            scanLimit = maxFiles,
            scannedAt = scannedAt
        )
        dao.replaceCache(files, playlists, state)
        return scannedAt
    }

    /** When the saved library was scanned, or null when nothing is saved. */
    fun persistedScannedAt(context: Context): Long? =
        MediaCacheDatabase.getInstance(context).cacheDao().getScanState()?.scannedAt

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    fun addFile(fileInfo: MediaFileInfo) {
        synchronized(cacheLock) {
            if (_cachedFiles.size < MAX_CACHE_SIZE) {
                _cachedFiles.add(fileInfo)
                invalidateMusicLists()
                _cachedFilesByUri[fileInfo.uriString] = fileInfo
                albumArtistIndexed = false
            }
        }
    }

    fun addAllFiles(files: List<MediaFileInfo>) {
        if (files.isEmpty()) return
        synchronized(cacheLock) {
            val spaceLeft = MAX_CACHE_SIZE - _cachedFiles.size
            if (spaceLeft <= 0) return
            val toAdd = if (files.size > spaceLeft) files.take(spaceLeft) else files
            _cachedFiles.addAll(toAdd)
            if (toAdd.isNotEmpty()) {
                invalidateMusicLists()
            }
            putFilesByUri(toAdd)
            albumArtistIndexed = false
        }
    }

    fun addPlaylist(playlistInfo: PlaylistInfo) {
        synchronized(cacheLock) {
            _discoveredPlaylists.add(playlistInfo)
        }
    }

    fun addAllPlaylists(playlists: List<PlaylistInfo>) {
        if (playlists.isEmpty()) return
        synchronized(cacheLock) {
            _discoveredPlaylists.addAll(playlists)
        }
    }

    fun removePlaylistByUri(uriString: String) {
        synchronized(cacheLock) {
            _discoveredPlaylists.removeAll { it.uriString == uriString }
        }
    }

    private data class FileCandidate(
        val uri: Uri,
        val name: String,
        val size: Long,
        val lastModified: Long?,
        val parentFolderName: String?,
        val requiresProbe: Boolean
    )

    private fun walkTree(
        context: Context,
        treeUri: Uri,
        rootDocumentId: String,
        candidates: MutableList<FileCandidate>,
        shouldContinue: () -> Boolean,
        deepScan: Boolean,
        skippedReasons: MutableMap<String, Int>
    ) {
        val contentResolver = context.contentResolver
        val toVisit = ArrayDeque<Pair<String, String?>>()
        toVisit.add(rootDocumentId to null)
        foldersScanned = 1

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        while (toVisit.isNotEmpty()) {
            if (!shouldContinue()) return
            if (candidates.size >= effectiveCandidateLimit(deepScan)) return

            val (documentId, parentFolderName) = toVisit.removeFirst()
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, documentId)
            val cursor = contentResolver.query(childrenUri, projection, null, null, null) ?: continue

            cursor.use {
                val idIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIndex = it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_SIZE)
                val modifiedIndex =
                    it.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

            while (it.moveToNext()) {
                if (!shouldContinue()) return
                if (candidates.size >= effectiveCandidateLimit(deepScan)) return

                val childId = it.getString(idIndex)
                val name = it.getString(nameIndex) ?: "Unknown"
                val mimeType = it.getString(mimeIndex)
                val size = if (it.isNull(sizeIndex)) 0L else it.getLong(sizeIndex)
                val lastModified =
                    if (it.isNull(modifiedIndex)) null else it.getLong(modifiedIndex)

                if (mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                    if (isNonLibraryFolder(childId)) {
                        skippedReasons["non_library_folder"] = (skippedReasons["non_library_folder"] ?: 0) + 1
                        continue
                    }
                    toVisit.add(childId to name)
                    foldersScanned += 1
                    continue
                }

                val lowerName = name.lowercase(Locale.US)
                val isPlaylist = isSupportedPlaylistFile(lowerName, mimeType)
                if (isPlaylist &&
                    synchronized(cacheLock) { _discoveredPlaylists.size < MAX_PLAYLIST_CACHE_SIZE }
                ) {
                    val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    synchronized(cacheLock) {
                        if (_discoveredPlaylists.size < MAX_PLAYLIST_CACHE_SIZE) {
                            _discoveredPlaylists.add(
                                PlaylistInfo(
                                    uriString = uri.toString(),
                                    displayName = name
                                )
                            )
                        }
                    }
                    continue
                }

                val isAudio = isSupportedAudioFile(lowerName, mimeType)
                addFileCandidateIfNeeded(
                    isAudio = isAudio,
                    deepScan = deepScan,
                    treeUri = treeUri,
                    childId = childId,
                    name = name,
                    size = size,
                    lastModified = lastModified,
                    parentFolderName = parentFolderName,
                    candidates = candidates,
                    skippedReasons = skippedReasons
                )
            }
            }
        }
    }

    private fun addFileCandidateIfNeeded(
        isAudio: Boolean,
        deepScan: Boolean,
        treeUri: Uri,
        childId: String,
        name: String,
        size: Long,
        lastModified: Long?,
        parentFolderName: String?,
        candidates: MutableList<FileCandidate>,
        skippedReasons: MutableMap<String, Int>
    ) {
        if (isAudio) {
            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
            candidates.add(
                FileCandidate(
                    uri = uri,
                    name = name,
                    size = size,
                    lastModified = lastModified,
                    parentFolderName = parentFolderName,
                    requiresProbe = false
                )
            )
        } else if (deepScan) {
            val uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
            candidates.add(
                FileCandidate(
                    uri = uri,
                    name = name,
                    size = size,
                    lastModified = lastModified,
                    parentFolderName = parentFolderName,
                    requiresProbe = true
                )
            )
        } else {
            skippedReasons["unsupported_type"] = (skippedReasons["unsupported_type"] ?: 0) + 1
        }
    }

    internal fun isSupportedAudioFile(nameLowercase: String, mimeType: String?): Boolean {
        val mime = mimeType?.lowercase(Locale.US).orEmpty()
        if (mime.startsWith("audio/")) {
            return !mime.contains("mpegurl") && !mime.contains("x-mpegurl")
        }
        if (mime == "application/ogg" || mime == "application/x-ogg") return true

        return SUPPORTED_AUDIO_EXTENSIONS.contains(nameLowercase.fileExtension())
    }

    internal fun isSupportedPlaylistFile(nameLowercase: String, mimeType: String?): Boolean {
        val mime = mimeType?.lowercase(Locale.US).orEmpty()
        if (nameLowercase.endsWith(".m3u") || nameLowercase.endsWith(".m3u8") || nameLowercase.endsWith(".pls")) {
            return true
        }
        return mime.contains("mpegurl") || mime.contains("x-mpegurl") || mime == "audio/x-scpls"
    }

    private fun effectiveCandidateLimit(deepScan: Boolean): Int {
        return if (deepScan) maxFileLimit * 4 else maxFileLimit
    }

    private fun looksLikeAudioMetadata(metadata: MediaMetadataInfo?): Boolean {
        if (metadata == null) return false
        val duration = metadata.durationMs?.toLongOrNull() ?: 0L
        if (duration > 0L) return true
        return !metadata.title.isNullOrBlank() ||
            !metadata.artist.isNullOrBlank() ||
            !metadata.album.isNullOrBlank() ||
            !metadata.genre.isNullOrBlank()
    }

    @VisibleForTesting(otherwise = VisibleForTesting.PACKAGE_PRIVATE)
    fun clearFiles() {
        synchronized(cacheLock) {
            _cachedFiles.clear()
            invalidateMusicLists()
            _cachedFilesByUri.clear()
            clearMetadataIndexes()
        }
    }

    fun clearPlaylists() {
        synchronized(cacheLock) {
            _discoveredPlaylists.clear()
        }
    }

    fun clearCache() {
        synchronized(cacheLock) {
            _cachedFiles.clear()
            invalidateMusicLists()
            _cachedFilesByUri.clear()
            _discoveredPlaylists.clear()
            clearMetadataIndexes()
        }
    }

    // Drops rebuildable derived caches under memory pressure; _cachedFiles itself stays loaded.
    fun trimMemory() {
        synchronized(cacheLock) {
            invalidateMusicLists()
            clearMetadataIndexes()
        }
    }

    fun hasAlbumArtistIndexes(): Boolean = albumArtistIndexed

    fun buildAlbumArtistIndexesFromCache() {
        synchronized(cacheLock) {
            clearMetadataIndexes()
            val list = _cachedFiles
            val totalFiles = list.size
            if (totalFiles == 0) {
                albumArtistIndexed = true
                return
            }

            if (totalFiles < 1000) {
                for (file in list) {
                    indexMetadataFile(file)
                }
            } else {
                val numCores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
                val numChunks = numCores.coerceAtMost(totalFiles)
                val chunkSize = (totalFiles + numChunks - 1) / numChunks

                class PartialIndex {
                    val albumIdx = mutableMapOf<String, MutableList<MediaFileInfo>>()
                    val artistIdx = mutableMapOf<String, MutableList<MediaFileInfo>>()
                    val genreIdx = mutableMapOf<String, MutableList<MediaFileInfo>>()
                    val decadeIdx = mutableMapOf<String, MutableList<MediaFileInfo>>()

                    fun index(file: MediaFileInfo) {
                        indexFileInto(file, albumIdx, artistIdx, genreIdx, decadeIdx)
                    }
                }

                val partials = kotlinx.coroutines.runBlocking(Dispatchers.Default) {
                    (0 until numChunks).map { chunkIdx ->
                        val start = chunkIdx * chunkSize
                        val end = (start + chunkSize).coerceAtMost(totalFiles)
                        async {
                            val partial = PartialIndex()
                            for (i in start until end) {
                                partial.index(list[i])
                            }
                            partial
                        }
                    }.awaitAll()
                }

                for (partial in partials) {
                    for ((key, subList) in partial.albumIdx) {
                        albumIndex.getOrPut(key) { mutableListOf() }.addAll(subList)
                    }
                    for ((key, subList) in partial.artistIdx) {
                        artistIndex.getOrPut(key) { mutableListOf() }.addAll(subList)
                    }
                    for ((key, subList) in partial.genreIdx) {
                        genreIndex.getOrPut(key) { mutableListOf() }.addAll(subList)
                    }
                    for ((key, subList) in partial.decadeIdx) {
                        decadeIndex.getOrPut(key) { mutableListOf() }.addAll(subList)
                    }
                }
            }
            albumArtistIndexed = true
        }
    }

    fun albums(): List<String> = synchronized(cacheLock) { albumIndex.keys.sorted() }

    fun albumsByLatestAddedDesc(): List<String> = synchronized(cacheLock) {
        albumIndex.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, MutableList<MediaFileInfo>>> { entry ->
                    val latestAddedMs = entry.value.maxOfOrNull { file ->
                        val timestamp = file.addedAtMs ?: Long.MIN_VALUE
                        if (timestamp > 0L) timestamp else Long.MIN_VALUE
                    } ?: Long.MIN_VALUE
                    if (latestAddedMs != Long.MIN_VALUE) {
                        latestAddedMs
                    } else {
                        // Fallback when provider does not expose reliable modified/added timestamps.
                        // Use latest release year as a coarse "newness" proxy to avoid always
                        // collapsing to pure name order.
                        entry.value.maxOfOrNull { (it.year ?: Int.MIN_VALUE).toLong() } ?: Long.MIN_VALUE
                    }
                }.thenBy { it.key.lowercase(Locale.US) }
            )
            .map { it.key }
    }

    fun genres(): List<String> = synchronized(cacheLock) { genreIndex.keys.sorted() }

    fun artists(): List<String> = synchronized(cacheLock) { artistIndex.keys.sorted() }

    fun decades(): List<String> = synchronized(cacheLock) {
        val labels = decadeIndex.keys.toMutableList()
        labels.remove(UNKNOWN_DECADE)
        labels.sortBy { it.removeSuffix("s").toIntOrNull() ?: Int.MAX_VALUE }
        if (decadeIndex.containsKey(UNKNOWN_DECADE)) {
            labels.add(UNKNOWN_DECADE)
        }
        labels
    }

    fun songsForAlbum(album: String): List<MediaFileInfo> =
        synchronized(cacheLock) { albumIndex[album]?.toList() ?: emptyList() }

    fun songsForGenre(genre: String): List<MediaFileInfo> =
        synchronized(cacheLock) { genreIndex[genre]?.toList() ?: emptyList() }

    fun songsForArtist(artist: String): List<MediaFileInfo> =
        synchronized(cacheLock) { artistIndex[artist]?.toList() ?: emptyList() }

    fun songsForDecade(decade: String): List<MediaFileInfo> =
        synchronized(cacheLock) { decadeIndex[decade]?.toList() ?: emptyList() }

    /**
     * Songs only: podcasts and recordings are reached through their own genres (#530).
     * Hidden Christmas and worship songs are still found: searching for one is asking for it.
     */
    fun searchFiles(query: String): List<MediaFileInfo> {
        val needle = query.trim()
        if (needle.isBlank()) return emptyList()
        return allMusicFiles.filter { file ->
            val haystack = buildString {
                append(file.cleanTitle)
                file.artist?.let { append(' ').append(it) }
                file.album?.let { append(' ').append(it) }
                file.genre?.let { append(' ').append(it) }
            }
            haystack.contains(needle, ignoreCase = true)
        }
    }

    private fun clearMetadataIndexes() {
        albumIndex.clear()
        genreIndex.clear()
        artistIndex.clear()
        decadeIndex.clear()
        albumArtistIndexed = false
    }

    private fun putFilesByUri(files: Iterable<MediaFileInfo>) {
        for (file in files) {
            _cachedFilesByUri[file.uriString] = file
        }
    }

    private fun mediaFileFromEntity(entity: MediaFileEntity): MediaFileInfo {
        var decodedUri: String? = null
        fun decodedUriValue(): String {
            val current = decodedUri
            if (current != null) return current
            return Uri.decode(entity.uriString).also { decodedUri = it }
        }

        val genre = entity.genre ?: normalizeGenre(
            inferGenreFromPath(entity.uriString) ?: inferGenreFromPath(decodedUriValue())
        )
        val decodedPath = decodedUri
        // The stored flags keep what the scan saw (a MediaStore URI has no folder path to re-check).
        val isPodcast = entity.isPodcast || isPodcastMedia(entity.genre, entity.uriString) ||
            (decodedPath != null && isPodcastMedia(entity.genre, decodedPath))
        val isRecording = entity.isRecording || isRecordingMedia(entity.uriString)

        return MediaFileInfo(
            uriString = entity.uriString,
            displayName = entity.displayName,
            sizeBytes = entity.sizeBytes,
            title = entity.title,
            artist = entity.artist,
            album = entity.album,
            genre = genre,
            durationMs = entity.durationMs,
            year = entity.year,
            addedAtMs = entity.addedAtMs,
            isPodcast = isPodcast,
            isRecording = isRecording
        )
    }

    private fun indexMetadataFile(file: MediaFileInfo) {
        indexFileInto(file, albumIndex, artistIndex, genreIndex, decadeIndex)
    }

    // Single source of truth for the album/artist/genre/decade indexing contract, shared
    // by the sequential path (indexMetadataFile) and the parallel chunked path
    // (PartialIndex.index in buildAlbumArtistIndexesFromCache) so they can't drift apart.
    private fun indexFileInto(
        file: MediaFileInfo,
        albumIdx: MutableMap<String, MutableList<MediaFileInfo>>,
        artistIdx: MutableMap<String, MutableList<MediaFileInfo>>,
        genreIdx: MutableMap<String, MutableList<MediaFileInfo>>,
        decadeIdx: MutableMap<String, MutableList<MediaFileInfo>>
    ) {
        if (!file.isMusic) {
            genreIdx.getOrPut(libraryGenreOf(file)) { mutableListOf() }.add(file)
            return
        }
        if (isHiddenFromLibrary(file)) return
        val album = file.album?.ifBlank { null } ?: "Unknown Album"
        val artist = file.artist?.ifBlank { null } ?: "Unknown Artist"
        val genre = bucketGenre(file.genre)
        albumIdx.getOrPut(album) { mutableListOf() }.add(file)
        artistIdx.getOrPut(artist) { mutableListOf() }.add(file)
        genreIdx.getOrPut(genre) { mutableListOf() }.add(file)
        if (inDecadeLists(file)) {
            decadeIdx.getOrPut(decadeLabel(file.year)) { mutableListOf() }.add(file)
        }
    }

    private fun normalizeGenre(raw: String?): String {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isBlank()) return "Other"
        val primary = trimmed
            .split(';', '/', '|', ',')
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            .orEmpty()
        return if (primary.isBlank()) "Other" else primary
    }

    @VisibleForTesting
    internal fun inferGenreFromPath(pathLike: String?): String? {
        if (pathLike == null || pathLike.isBlank()) return null
        val lower = pathLike.lowercase(Locale.US)
        return when {
            lower.contains("hip hop") || lower.contains("hip-hop") ||
                lower.contains("/rap") || lower.contains("\\rap") ||
                lower.contains("trap") -> "Hip-Hop"
            lower.contains("r&b") || lower.contains("rnb") ||
                lower.contains("soul") || lower.contains("motown") -> "R&B"
            lower.contains("electronic") || lower.contains("edm") ||
                lower.contains("house") || lower.contains("techno") ||
                lower.contains("trance") || lower.contains("dubstep") -> "Electronic"
            lower.contains("rock") || lower.contains("metal") ||
                lower.contains("punk") || lower.contains("grunge") -> "Rock"
            lower.contains("country") || lower.contains("bluegrass") -> "Country"
            lower.contains("folk") || lower.contains("americana") -> "Folk"
            lower.contains("classical") || lower.contains("orchestra") ||
                lower.contains("opera") || lower.contains("baroque") -> "Classical"
            lower.contains("jazz") -> "Jazz"
            lower.contains("blues") -> "Blues"
            lower.contains("latin") || lower.contains("reggaeton") ||
                lower.contains("salsa") || lower.contains("bachata") -> "Latin"
            lower.contains("pop") -> "Pop"
            else -> null
        }
    }

    private fun decadeLabel(year: Int?): String {
        if (year == null || year <= 0) return UNKNOWN_DECADE
        val decade = (year / 10) * 10
        return "${decade}s"
    }

    private fun isCacheStaleForWholeDevice(context: Context, scannedAt: Long): Boolean {
        if (StorageProfile.isDemo) return false
        val projection = arrayOf(MediaStore.Audio.Media.DATE_ADDED)
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            wholeDeviceAudioSelection(),
            null,
            "${MediaStore.Audio.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            val col = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            if (cursor.moveToFirst() && !cursor.isNull(col)) {
                val latestSeconds = cursor.getLong(col)
                if (latestSeconds > 0) {
                    val latestMs = latestSeconds * 1000L
                    if (latestMs > scannedAt) return true
                }
            }
        }
        return false
    }

}

data class ScanStats(
    val durationMs: Long,
    val foldersScanned: Int,
    val songsFound: Int,
    val extensionCounts: Map<String, Int> = emptyMap(),
    val skippedReasons: Map<String, Int> = emptyMap(),
    val deepScan: Boolean = false,
    val probedCandidates: Int = 0
)
