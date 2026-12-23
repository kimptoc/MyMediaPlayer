package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.provider.MediaStore
import org.robolectric.Robolectric

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaCacheServiceTest {

    @Test
    fun decades_whenEmpty_returnsEmptyList() {
        val service = MediaCacheService()
        service.buildAlbumArtistIndexesFromCache()
        assertTrue(service.decades().isEmpty())
    }

    @Test
    fun decades_whenOnlyUnknownDecade_returnsOnlyUnknownDecade() {
        val service = MediaCacheService()
        val file1 = MediaFileInfo(
            uriString = "content://test/1",
            displayName = "song1.mp3",
            sizeBytes = 100L,
            year = 0
        )
        val file2 = MediaFileInfo(
            uriString = "content://test/2",
            displayName = "song2.mp3",
            sizeBytes = 100L,
            year = null
        )
        val file3 = MediaFileInfo(
            uriString = "content://test/3",
            displayName = "song3.mp3",
            sizeBytes = 100L,
            year = -5
        )
        service.addAllFiles(listOf(file1, file2, file3))
        service.buildAlbumArtistIndexesFromCache()

        assertEquals(listOf("Unknown Decade"), service.decades())
    }

    @Test
    fun decades_whenMultipleDecades_returnsSortedDecadesChronologically() {
        val service = MediaCacheService()
        val file1 = MediaFileInfo(
            uriString = "content://test/1",
            displayName = "song1.mp3",
            sizeBytes = 100L,
            year = 2023
        )
        val file2 = MediaFileInfo(
            uriString = "content://test/2",
            displayName = "song2.mp3",
            sizeBytes = 100L,
            year = 1995
        )
        val file3 = MediaFileInfo(
            uriString = "content://test/3",
            displayName = "song3.mp3",
            sizeBytes = 100L,
            year = 1980
        )
        service.addAllFiles(listOf(file1, file2, file3))
        service.buildAlbumArtistIndexesFromCache()

        assertEquals(listOf("1980s", "1990s", "2020s"), service.decades())
    }

    @Test
    fun decades_whenUnknownAndKnownDecades_returnsSortedWithUnknownLast() {
        val service = MediaCacheService()
        val file1 = MediaFileInfo(
            uriString = "content://test/1",
            displayName = "song1.mp3",
            sizeBytes = 100L,
            year = 2011
        )
        val file2 = MediaFileInfo(
            uriString = "content://test/2",
            displayName = "song2.mp3",
            sizeBytes = 100L,
            year = 0
        )
        val file3 = MediaFileInfo(
            uriString = "content://test/3",
            displayName = "song3.mp3",
            sizeBytes = 100L,
            year = 1975
        )
        service.addAllFiles(listOf(file1, file2, file3))
        service.buildAlbumArtistIndexesFromCache()

        assertEquals(listOf("1970s", "2010s", "Unknown Decade"), service.decades())
    }

    @Test
    fun scanDirectory_reportsProgressEvenWhenEmpty() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treeUri = DocumentsContract.buildTreeDocumentUri("test", "root")
        val service = MediaCacheService()
        val progress = mutableListOf<Pair<Int, Int>>()

        service.scanDirectory(ScanContext(context, treeUri, maxFiles = 10, onProgress = { songsFound, foldersScanned ->
            progress += songsFound to foldersScanned
        }))

        assertTrue(service.cachedFiles.size <= 10)
        assertTrue(progress.isNotEmpty())
        val last = progress.last()
        assertEquals(service.cachedFiles.size, last.first)
        assertTrue(last.second >= 0)
    }

    @Test
    fun scanDirectory_canBeCancelled() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treeUri = DocumentsContract.buildTreeDocumentUri("test", "root")
        val service = MediaCacheService()

        val job: Job = launch {
            service.scanDirectory(ScanContext(context, treeUri, maxFiles = 10, onProgress = { _, _ -> }))
        }
        job.cancel()
        job.join()

        assertTrue(job.isCancelled)
    }

    @Test
    fun albumsByLatestAddedDesc_sortsByNewestTrackPerAlbum() {
        val service = MediaCacheService()
        service.addFile(
            MediaFileInfo(
                uriString = "content://test/a1",
                displayName = "a1.mp3",
                sizeBytes = 1L,
                album = "Album A",
                addedAtMs = 1_000L
            )
        )
        service.addFile(
            MediaFileInfo(
                uriString = "content://test/b1",
                displayName = "b1.mp3",
                sizeBytes = 1L,
                album = "Album B",
                addedAtMs = 3_000L
            )
        )
        service.addFile(
            MediaFileInfo(
                uriString = "content://test/a2",
                displayName = "a2.mp3",
                sizeBytes = 1L,
                album = "Album A",
                addedAtMs = 5_000L
            )
        )
        service.buildAlbumArtistIndexesFromCache()

        val albums = service.albumsByLatestAddedDesc()

        assertEquals(listOf("Album A", "Album B"), albums)
    }

    @Test
    fun isSupportedAudioFile_acceptsMoreExtensionsAndAudioMime() {
        val service = MediaCacheService()

        assertTrue(service.isSupportedAudioFile("track.wma", null))
        assertTrue(service.isSupportedAudioFile("track.alac", null))
        assertTrue(service.isSupportedAudioFile("track.ape", null))
        assertTrue(service.isSupportedAudioFile("track.m4a", "audio/mp4"))
        assertTrue(service.isSupportedAudioFile("track.bin", "audio/flac"))
        assertTrue(service.isSupportedAudioFile("track.unknown", "application/ogg"))
    }

    @Test
    fun isSupportedAudioFile_rejectsPlaylistMime() {
        val service = MediaCacheService()

        assertTrue(service.isSupportedPlaylistFile("playlist.m3u", null))
        assertTrue(service.isSupportedPlaylistFile("playlist.txt", "audio/x-mpegurl"))
        assertFalse(service.isSupportedAudioFile("playlist.m3u", "audio/x-mpegurl"))
    }

    @Test
    fun persistPlaylists_savesToDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()

        withContext(Dispatchers.IO) {
            dao.clearPlaylists()
        }

        val service = MediaCacheService()

        service.addPlaylist(PlaylistInfo("content://playlist1", "My Playlist"))
        service.addPlaylist(PlaylistInfo("content://playlist2", "Rock"))

        withContext(Dispatchers.IO) {
            service.persistPlaylists(context)
        }

        val saved = withContext(Dispatchers.IO) {
            dao.getAllPlaylists()
        }

        assertEquals(2, saved.size)
        val sortedSaved = saved.sortedBy { it.displayName }
        assertEquals("content://playlist1", sortedSaved[0].uriString)
        assertEquals("My Playlist", sortedSaved[0].displayName)
        assertEquals("content://playlist2", sortedSaved[1].uriString)
        assertEquals("Rock", sortedSaved[1].displayName)

        withContext(Dispatchers.IO) {
            dao.clearPlaylists()
        }
    }

    @Test
    fun loadPersistedCache_rebuildsCacheFromDatabase() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()
        val treeUri = Uri.parse("content://test/tree")
        val trackUri = "content://test/tree/primary%3AMusic%2Frap%2Ftrack.mp3"

        withContext(Dispatchers.IO) {
            dao.replaceCache(
                files = listOf(
                    MediaFileEntity(
                        uriString = trackUri,
                        displayName = "track.mp3",
                        sizeBytes = 1_000L,
                        title = "Track",
                        artist = "Artist",
                        album = "Album",
                        genre = null,
                        durationMs = 10_000L,
                        year = 1999,
                        addedAtMs = 1_234L
                    )
                ),
                playlists = listOf(PlaylistEntity("content://test/playlist", "Playlist")),
                state = ScanStateEntity(
                    treeUri = treeUri.toString(),
                    scanLimit = 10,
                    scannedAt = 42L
                )
            )
        }

        val service = MediaCacheService()
        val persisted = withContext(Dispatchers.IO) {
            service.loadPersistedCache(context, treeUri, maxFiles = 10)
        }

        assertNotNull(persisted)
        assertEquals(42L, persisted!!.scannedAt)
        assertEquals(1, persisted.files.size)
        assertEquals("Hip-Hop", persisted.files.single().genre)
        assertEquals(persisted.files.single(), service.getFileByUri(trackUri))
        assertEquals(listOf(PlaylistInfo("content://test/playlist", "Playlist")), service.discoveredPlaylists)

        withContext(Dispatchers.IO) {
            dao.clearFiles()
            dao.clearPlaylists()
            dao.clearScanState()
        }
    }

    // #568: saved as a song before the rule knew this genre, so no rescan is needed.
    @Test
    fun loadPersistedCache_keepsSavedLessonsOutOfTheMusic() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val treeUri = Uri.parse("content://test/lessons")
        fun song(id: Int, title: String, genre: String) = MediaFileInfo(
            "content://media/external/audio/media/$id", "$id.mp3", 1L, title = title, artist = "Someone",
            album = "Album $id", genre = genre
        )
        val service = MediaCacheService()
        withContext(Dispatchers.IO) {
            MediaCacheService().apply {
                addFile(song(1, "We Three Kings", "Books & Spoken"))
                addFile(song(2, "We Three Kings", "Jazz"))
            }.persistCache(context, treeUri, 10)
            service.loadPersistedCache(context, treeUri, 10)
            MediaCacheDatabase.getInstance(context).cacheDao().apply {
                clearFiles()
                clearPlaylists()
                clearScanState()
            }
        }

        assertEquals(2, service.cachedFiles.size)
        assertEquals(listOf("2.mp3"), service.allMusicFiles.map { it.displayName })
        assertEquals(listOf("2.mp3"), service.christmasFiles.map { it.displayName })
        assertEquals(PODCAST_GENRE, libraryGenreOf(service.cachedFiles.first { it.displayName == "1.mp3" }))
    }

    @Test
    fun loadPersistedCache_loadsAllFilesAcrossMultiplePages() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()
        val treeUri = Uri.parse("content://test/tree")

        // More than one page at the production page size (500) to exercise paging.
        val fileCount = 1200
        withContext(Dispatchers.IO) {
            dao.replaceCache(
                files = (0 until fileCount).map { i ->
                    MediaFileEntity(
                        uriString = "content://test/song$i",
                        displayName = "Song $i.mp3",
                        sizeBytes = 100L,
                        title = "Song $i",
                        artist = "Artist",
                        album = "Album",
                        genre = "Rock",
                        durationMs = 1000L,
                        year = 2000,
                        addedAtMs = 1L
                    )
                },
                playlists = emptyList(),
                state = ScanStateEntity(treeUri = treeUri.toString(), scanLimit = fileCount, scannedAt = 99L)
            )
        }

        val service = MediaCacheService()
        val persisted = withContext(Dispatchers.IO) {
            service.loadPersistedCache(context, treeUri, maxFiles = fileCount)
        }

        assertNotNull(persisted)
        assertEquals(fileCount, persisted!!.files.size)
        assertEquals(fileCount, service.cachedFilesCount)
        assertEquals(fileCount, persisted.files.map { it.uriString }.distinct().size)

        withContext(Dispatchers.IO) {
            dao.clearFiles()
            dao.clearPlaylists()
            dao.clearScanState()
        }
    }

    @Test
    fun mediaCacheDao_getFilesPage_returnsRequestedSlice() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = MediaCacheDatabase.getInstance(context)
        val dao = db.cacheDao()

        withContext(Dispatchers.IO) {
            dao.clearFiles()
            val entities = (0 until 5).map { i ->
                MediaFileEntity(
                    uriString = "content://test/song$i",
                    displayName = "Song $i",
                    sizeBytes = 100L,
                    title = "Song $i",
                    artist = null,
                    album = null,
                    genre = null,
                    durationMs = null,
                    year = null,
                    addedAtMs = null
                )
            }
            dao.insertFiles(entities)
        }

        val count = withContext(Dispatchers.IO) { dao.getFileCount() }
        assertEquals(5, count)

        val firstPage = withContext(Dispatchers.IO) { dao.getFilesPage(limit = 2, offset = 0) }
        val secondPage = withContext(Dispatchers.IO) { dao.getFilesPage(limit = 2, offset = 2) }
        val thirdPage = withContext(Dispatchers.IO) { dao.getFilesPage(limit = 2, offset = 4) }

        assertEquals(2, firstPage.size)
        assertEquals(2, secondPage.size)
        assertEquals(1, thirdPage.size)
        val allUris = (firstPage + secondPage + thirdPage).map { it.uriString }.toSet()
        assertEquals(5, allUris.size)

        withContext(Dispatchers.IO) { dao.clearFiles() }
    }

    @Test
    fun decades_leaveOutClassicalTracks_butGenresKeepThem() {
        val service = MediaCacheService()
        service.addFile(
            MediaFileInfo(uriString = "pop", displayName = "pop", sizeBytes = 1L, genre = "Pop", year = 2008)
        )
        service.addFile(
            MediaFileInfo(uriString = "bach", displayName = "bach", sizeBytes = 1L, genre = "Baroque", year = 2008)
        )
        service.addFile(
            MediaFileInfo(uriString = "opera", displayName = "opera", sizeBytes = 1L, genre = "Opera", year = 1965)
        )
        service.buildAlbumArtistIndexesFromCache()

        assertEquals(listOf("2000s"), service.decades())
        assertEquals(listOf("pop"), service.songsForDecade("2000s").map { it.uriString })
        assertTrue(service.songsForDecade("1960s").isEmpty())
        assertEquals(
            setOf("bach", "opera"),
            service.songsForGenre(CLASSICAL_GENRE).map { it.uriString }.toSet()
        )
    }

    @Test
    fun songsForDecade_returnsCorrectSongs() {
        val service = MediaCacheService()

        service.addFile(
            MediaFileInfo(
                uriString = "uri1",
                displayName = "file1",
                sizeBytes = 1000L,
                year = 1995
            )
        )
        service.addFile(
            MediaFileInfo(
                uriString = "uri2",
                displayName = "file2",
                sizeBytes = 1000L,
                year = 1998
            )
        )
        service.addFile(
            MediaFileInfo(
                uriString = "uri3",
                displayName = "file3",
                sizeBytes = 1000L,
                year = 2005
            )
        )
        service.buildAlbumArtistIndexesFromCache()

        val songs90s = service.songsForDecade("1990s")
        assertEquals(2, songs90s.size)
        assertEquals("uri1", songs90s[0].uriString)
        assertEquals("uri2", songs90s[1].uriString)

        val songs2000s = service.songsForDecade("2000s")
        assertEquals(1, songs2000s.size)
        assertEquals("uri3", songs2000s[0].uriString)

        val songsUnknown = service.songsForDecade("1980s")
        assertTrue(songsUnknown.isEmpty())
    }

    @Test
    fun addAllPlaylists_addsPlaylistsToCache() {
        val service = MediaCacheService()
        val playlists = listOf(
            PlaylistInfo("uri1", "Playlist 1"),
            PlaylistInfo("uri2", "Playlist 2")
        )
        service.addAllPlaylists(playlists)
        val discovered = service.discoveredPlaylists
        assertEquals(2, discovered.size)
        assertEquals("uri1", discovered[0].uriString)
        assertEquals("Playlist 1", discovered[0].displayName)
        assertEquals("uri2", discovered[1].uriString)
        assertEquals("Playlist 2", discovered[1].displayName)
    }

    @Test
    fun clearPlaylists_emptiesDiscoveredPlaylistsButKeepsCachedFiles() {
        val service = MediaCacheService()
        service.addFile(
            MediaFileInfo(
                uriString = "uri1",
                displayName = "file1",
                sizeBytes = 1000L,
                album = "Album",
                year = 1995
            )
        )
        val playlists = listOf(
            PlaylistInfo("uri1", "Playlist 1"),
            PlaylistInfo("uri2", "Playlist 2")
        )
        service.addAllPlaylists(playlists)
        assertEquals(2, service.discoveredPlaylists.size)
        assertEquals(1, service.cachedFiles.size)

        service.clearPlaylists()

        assertTrue(service.discoveredPlaylists.isEmpty())
        assertEquals(1, service.cachedFiles.size)
    }

    @Test
    fun clearCache_emptiesFilesAndPlaylists() {
        val service = MediaCacheService()

        service.addFile(
            MediaFileInfo(
                uriString = "uri1",
                displayName = "file1",
                sizeBytes = 1000L,
                album = "Album",
                year = 1995
            )
        )
        service.addPlaylist(PlaylistInfo("content://playlist1", "Playlist 1"))
        service.buildAlbumArtistIndexesFromCache()

        assertEquals(1, service.cachedFiles.size)
        assertEquals(1, service.discoveredPlaylists.size)
        assertTrue(service.hasAlbumArtistIndexes())
        assertEquals(1, service.albums().size)

        service.clearCache()

        assertTrue(service.cachedFiles.isEmpty())
        assertTrue(service.discoveredPlaylists.isEmpty())
        assertFalse(service.hasAlbumArtistIndexes())
        assertTrue(service.albums().isEmpty())
    }

    @Test
    fun trimMemory_clearsIndexesButKeepsCachedFiles() {
        val service = MediaCacheService()

        service.addFile(
            MediaFileInfo(
                uriString = "uri1",
                displayName = "file1",
                sizeBytes = 1000L,
                album = "Album",
                year = 1995
            )
        )
        service.buildAlbumArtistIndexesFromCache()
        service.cachedMusicFiles

        assertTrue(service.hasAlbumArtistIndexes())
        assertEquals(1, service.cachedFiles.size)

        service.trimMemory()

        assertFalse(service.hasAlbumArtistIndexes())
        assertEquals(1, service.cachedFiles.size)
        assertEquals(1, service.cachedMusicFiles.size)
    }

    @Test
    fun hasCachedFiles_reflectsCacheStateWithoutCopying() {
        val service = MediaCacheService()
        assertFalse(service.hasCachedFiles())

        service.addFile(MediaFileInfo(uriString = "content://test/song1", displayName = "Song 1", sizeBytes = 100L, title = "Song 1"))
        assertTrue(service.hasCachedFiles())

        service.clearCache()
        assertFalse(service.hasCachedFiles())
    }

    @Test
    fun cachedFilesCount_matchesCachedFilesSize() {
        val service = MediaCacheService()
        assertEquals(0, service.cachedFilesCount)

        service.addFile(MediaFileInfo(uriString = "content://test/song1", displayName = "Song 1", sizeBytes = 100L, title = "Song 1"))
        service.addFile(MediaFileInfo(uriString = "content://test/song2", displayName = "Song 2", sizeBytes = 100L, title = "Song 2"))

        assertEquals(2, service.cachedFilesCount)
        assertEquals(service.cachedFiles.size, service.cachedFilesCount)
    }

    // Regression tests for issue #382 (OOM crash loop persisting after #370). This
    // breadcrumb is the only diagnostic that survives a release build (Log.d/Timber
    // are no-ops there) *and* the only one that can survive an actual OOM, since it
    // writes before the risky allocation instead of from inside a catch block (which
    // would itself need to allocate while the heap is already exhausted).
    @Test
    fun recordLoadStarted_writesBreadcrumbBeforeAllocating() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(MediaCacheService.OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        val service = MediaCacheService()

        service.recordLoadStarted(context, totalFiles = 14209)

        val prefs = context.getSharedPreferences(MediaCacheService.OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue(prefs.getBoolean("load_in_progress", false))
        assertEquals(14209, prefs.getInt("load_total_files", -1))
        assertEquals(1, prefs.getInt("load_concurrent_entries", -1))
        assertTrue(prefs.getLong("load_started_at_ms", -1L) > 0L)
        assertTrue(prefs.getLong("load_started_max_heap_kb", -1L) > 0L)
    }

    @Test
    fun recordLoadFinished_clearsInProgressFlag() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()
        service.recordLoadStarted(context, totalFiles = 100)

        service.recordLoadFinished(context)

        val prefs = context.getSharedPreferences(MediaCacheService.OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)
        assertFalse(prefs.getBoolean("load_in_progress", true))
    }

    @Test
    fun recordLoadStarted_countsConcurrentEntriesAcrossInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val phoneInstance = MediaCacheService()
        val serviceInstance = MediaCacheService()
        val prefs = context.getSharedPreferences(MediaCacheService.OOM_DIAGNOSTIC_PREFS_NAME, Context.MODE_PRIVATE)

        try {
            phoneInstance.recordLoadStarted(context, totalFiles = 14209)
            assertEquals(1, prefs.getInt("load_concurrent_entries", -1))

            serviceInstance.recordLoadStarted(context, totalFiles = 14209)
            assertEquals(
                "A second concurrent load (e.g. phone + service both loading at once) " +
                    "must be visible in the breadcrumb regardless of which instance started it",
                2,
                prefs.getInt("load_concurrent_entries", -1)
            )
        } finally {
            phoneInstance.recordLoadFinished(context)
            serviceInstance.recordLoadFinished(context)
        }
    }

    @Test
    fun loadWholeDriveGenres_withEmptyAudioIds_returnsEmptyMap() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()

        val result = service.loadWholeDriveGenres(context, emptySet())

        assertTrue("Result should be empty when audioIds is empty", result.isEmpty())
    }

    class MockMediaStoreProvider : android.content.ContentProvider() {
        var genres = emptyList<Pair<Long, String>>()
        var members = emptyMap<Long, List<Long>>()
        var simulateFailure = false

        override fun onCreate() = true

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): android.database.Cursor? {
            if (simulateFailure && uri.toString() == "content://media/external/audio/genres/all/members") {
                throw RuntimeException("Simulated content provider failure")
            }
            if (uri.toString() == "content://media/external/audio/genres/all/members") {
                val cursor = android.database.MatrixCursor(arrayOf(
                    android.provider.MediaStore.Audio.Genres.Members.AUDIO_ID,
                    android.provider.MediaStore.Audio.Genres.Members.GENRE_ID
                ))
                members.forEach { (genreId, audioIdsList) ->
                    audioIdsList.forEach { audioId ->
                        cursor.addRow(arrayOf<Any>(audioId, genreId))
                    }
                }
                return cursor
            } else if (uri == android.provider.MediaStore.Audio.Genres.EXTERNAL_CONTENT_URI) {
                val cursor = android.database.MatrixCursor(arrayOf(android.provider.MediaStore.Audio.Genres._ID, android.provider.MediaStore.Audio.Genres.NAME))
                genres.forEach { (id, name) -> cursor.addRow(arrayOf<Any>(id, name)) }
                return cursor
            } else if (uri.toString().contains("members")) {
                val pathSegments = uri.pathSegments
                val genreId = pathSegments[pathSegments.size - 2].toLongOrNull() ?: return null
                val cursor = android.database.MatrixCursor(arrayOf(android.provider.MediaStore.Audio.Genres.Members.AUDIO_ID))
                members[genreId]?.forEach { audioId -> cursor.addRow(arrayOf<Any>(audioId)) }
                return cursor
            }
            return null
        }

        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: android.content.ContentValues?) = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: android.content.ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }

    private fun setupProvider(genres: List<Pair<Long, String>>, members: Map<Long, List<Long>>): MockMediaStoreProvider {
        val providerInfo = android.content.pm.ProviderInfo().apply { authority = android.provider.MediaStore.AUTHORITY }
        val controller = org.robolectric.Robolectric.buildContentProvider(MockMediaStoreProvider::class.java).create(providerInfo)
        val provider = controller.get() as MockMediaStoreProvider
        provider.genres = genres
        provider.members = members
        return provider
    }

    @Test
    fun loadWholeDriveGenres_withValidAudioIds_returnsMappedGenres() {
        setupProvider(
            genres = listOf(1L to "Rock", 2L to "Pop"),
            members = mapOf(1L to listOf(100L), 2L to listOf(200L))
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()
        val result = service.loadWholeDriveGenres(context, setOf(100L, 200L))

        assertEquals(2, result.size)
        assertEquals("Rock", result[100L])
        assertEquals("Pop", result[200L])
    }

    @Test
    fun loadWholeDriveGenres_withConflictingBuckets_returnsNoGenreForAudioId() {
        setupProvider(
            genres = listOf(1L to "Rock", 2L to "Jazz"),
            members = mapOf(1L to listOf(100L), 2L to listOf(100L))
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()
        val result = service.loadWholeDriveGenres(context, setOf(100L))

        assertTrue("Conflicting genres should cause fallback to empty map", result.isEmpty())
    }

    @Test
    fun loadWholeDriveGenres_withEmptyGenreName_ignoresGenre() {
        setupProvider(
            genres = listOf(1L to "   "),
            members = mapOf(1L to listOf(100L))
        )

        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()
        val result = service.loadWholeDriveGenres(context, setOf(100L))

        assertTrue(result.isEmpty())
    }

    @Test
    fun loadWholeDriveGenres_fallbackOnFailure_stillResolvesGenres() {
        // Setup provider but configure it to simulate query failure on the optimized path
        val provider = setupProvider(
            genres = listOf(1L to "Jazz", 2L to "Blues"),
            members = mapOf(1L to listOf(300L), 2L to listOf(400L))
        )
        provider.simulateFailure = true

        val context = ApplicationProvider.getApplicationContext<Context>()
        val service = MediaCacheService()
        val result = service.loadWholeDriveGenres(context, setOf(300L, 400L))

        assertEquals(2, result.size)
        assertEquals("Jazz", result[300L])
        assertEquals("Blues", result[400L])
    }

    @Test
    fun removePlaylistByUri_removesPlaylistFromDiscoveredPlaylists() {
        val service = MediaCacheService()
        val playlist1 = PlaylistInfo("content://playlist1", "Playlist 1")
        val playlist2 = PlaylistInfo("content://playlist2", "Playlist 2")

        service.addPlaylist(playlist1)
        service.addPlaylist(playlist2)

        assertEquals(2, service.discoveredPlaylists.size)

        service.removePlaylistByUri("content://playlist1")

        assertEquals(1, service.discoveredPlaylists.size)
        assertEquals("content://playlist2", service.discoveredPlaylists[0].uriString)

        service.removePlaylistByUri("content://playlist2")

        assertTrue(service.discoveredPlaylists.isEmpty())
    }

    @Test
    fun removePlaylistByUri_withUnknownUri_doesNothing() {
        val service = MediaCacheService()
        service.addPlaylist(PlaylistInfo("content://playlist1", "Playlist 1"))

        service.removePlaylistByUri("content://does-not-exist")

        assertEquals(1, service.discoveredPlaylists.size)
        assertEquals("content://playlist1", service.discoveredPlaylists[0].uriString)
    }

    @Test
    fun clearFiles_clearsCachedFilesAndMetadataIndexes() {
        val service = MediaCacheService()
        val file = MediaFileInfo(
            uriString = "content://test/song1",
            displayName = "song1.mp3",
            sizeBytes = 100L,
            title = "Song One",
            artist = "Artist One",
            album = "Album One",
            genre = "Rock",
            durationMs = 2000L,
            year = 2020,
            addedAtMs = 123456L
        )
        service.addFile(file)
        service.addPlaylist(PlaylistInfo("content://test/playlist1", "Playlist 1"))
        service.buildAlbumArtistIndexesFromCache()

        // Verify initial state is populated
        assertTrue(service.hasCachedFiles())
        assertEquals(1, service.cachedFilesCount)
        assertEquals(1, service.cachedMusicFiles.size)
        assertTrue(service.hasAlbumArtistIndexes())
        assertEquals(listOf("Album One"), service.albums())
        assertEquals(listOf("Artist One"), service.artists())
        assertEquals(1, service.genres().size)
        assertEquals(1, service.discoveredPlaylists.size)
        assertNotNull(service.getFileByUri("content://test/song1"))

        // Clear files
        service.clearFiles()

        // Verify files and metadata are cleared, but playlists remain
        assertFalse(service.hasCachedFiles())
        assertEquals(0, service.cachedFilesCount)
        assertTrue(service.cachedMusicFiles.isEmpty())
        assertFalse(service.hasAlbumArtistIndexes())
        assertTrue(service.albums().isEmpty())
        assertTrue(service.artists().isEmpty())
        assertTrue(service.genres().isEmpty())
        assertNull(service.getFileByUri("content://test/song1"))
        // Playlists should not be affected by clearFiles
        assertEquals(1, service.discoveredPlaylists.size)
    }

    @Test
    fun extractCandidateMetadata_whenRetrieverThrowsException_andRequiresProbe_returnsNull() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uriString = "content://something/error_probe"
        val uri = Uri.parse(uriString)

        val dataSource = org.robolectric.shadows.util.DataSource.toDataSource(context, uri)
        org.robolectric.shadows.ShadowMediaMetadataRetriever.addException(
            dataSource,
            IllegalArgumentException("Simulated failure")
        )

        val service = MediaCacheService()
        val candidateClass = MediaCacheService::class.java.declaredClasses.find { it.simpleName == "FileCandidate" }!!
        val constructor = candidateClass.declaredConstructors[0]
        constructor.isAccessible = true
        val candidate = constructor.newInstance(uri, "test_probe.mp3", 100L, 1000L, "testFolder", true)

        val extractMethod = MediaCacheService::class.java.getDeclaredMethod(
            "extractCandidateMetadata",
            Context::class.java,
            candidateClass,
            kotlin.coroutines.Continuation::class.java
        )
        extractMethod.isAccessible = true

        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
             kotlin.coroutines.suspendCoroutine<Any?> { cont ->
                 val direct = extractMethod.invoke(service, context, candidate, cont)
                 if (direct != kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
                     cont.resumeWith(Result.success(direct))
                 }
             }
        } as MediaFileInfo?

        assertNull("Expected null when requiresProbe is true and metadata extraction fails", result)
    }

    @Test
    fun extractCandidateMetadata_whenRetrieverThrowsException_andDoesNotRequireProbe_returnsFallback() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val uriString = "content://something/error_no_probe"
        val uri = Uri.parse(uriString)

        val dataSource = org.robolectric.shadows.util.DataSource.toDataSource(context, uri)
        org.robolectric.shadows.ShadowMediaMetadataRetriever.addException(
            dataSource,
            IllegalArgumentException("Simulated failure")
        )

        val service = MediaCacheService()
        val candidateClass = MediaCacheService::class.java.declaredClasses.find { it.simpleName == "FileCandidate" }!!
        val constructor = candidateClass.declaredConstructors[0]
        constructor.isAccessible = true
        val candidate = constructor.newInstance(uri, "test_fallback.mp3", 100L, 1000L, "testFolder", false)

        val extractMethod = MediaCacheService::class.java.getDeclaredMethod(
            "extractCandidateMetadata",
            Context::class.java,
            candidateClass,
            kotlin.coroutines.Continuation::class.java
        )
        extractMethod.isAccessible = true

        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
             kotlin.coroutines.suspendCoroutine<Any?> { cont ->
                 val direct = extractMethod.invoke(service, context, candidate, cont)
                 if (direct != kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
                     cont.resumeWith(Result.success(direct))
                 }
             }
        } as MediaFileInfo?

        assertNotNull("Expected fallback metadata when requiresProbe is false", result)
        assertEquals("test_fallback", result?.title)
        assertEquals("testFolder", result?.album)
    }

    @Test
    fun addFile_addsFileSuccessfully() {
        val service = MediaCacheService()

        // Populate and index to ensure _cachedMusicFiles is cached and albumArtistIndexed is true
        service.addFile(
            MediaFileInfo(
                uriString = "content://test/song0",
                displayName = "Song 0.mp3",
                sizeBytes = 100L,
                title = "Song 0"
            )
        )
        service.buildAlbumArtistIndexesFromCache()

        // Verify initial state before adding the target file
        assertTrue(service.hasAlbumArtistIndexes())
        assertEquals(1, service.cachedMusicFiles.size)

        val newFile = MediaFileInfo(
            uriString = "content://test/song1",
            displayName = "Song 1.mp3",
            sizeBytes = 100L,
            title = "Song 1"
        )

        service.addFile(newFile)

        // Assertions
        assertEquals(2, service.cachedFiles.size)
        assertEquals(newFile, service.getFileByUri("content://test/song1"))

        // Verify internal states are reset
        assertFalse(service.hasAlbumArtistIndexes())

        // Checking private properties to verify caching has been cleared
        val cachedMusicFilesField = MediaCacheService::class.java.getDeclaredField("_cachedMusicFiles")
        cachedMusicFilesField.isAccessible = true
        assertNull("Expected _cachedMusicFiles to be reset to null", cachedMusicFilesField.get(service))
    }

    @Test
    fun addFile_enforcesMaxCacheSize() {
        val service = MediaCacheService()

        // Access private _cachedFiles list to simulate having filled the cache to just
        // below MAX_CACHE_SIZE, leaving the final slot to be filled via the real addFile
        // path so the boundary-crossing admission itself is exercised.
        val cachedFilesField = MediaCacheService::class.java.getDeclaredField("_cachedFiles")
        cachedFilesField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        val cachedFiles = cachedFilesField.get(service) as MutableList<MediaFileInfo>

        for (i in 0 until MediaCacheService.MAX_CACHE_SIZE - 1) {
            cachedFiles.add(
                MediaFileInfo(
                    uriString = "content://test/song$i",
                    displayName = "Song $i.mp3",
                    sizeBytes = 100L
                )
            )
        }

        assertEquals(MediaCacheService.MAX_CACHE_SIZE - 1, service.cachedFiles.size)

        // The last file that fits should be admitted through the real addFile path.
        val boundaryFile = MediaFileInfo(
            uriString = "content://test/boundary",
            displayName = "Boundary.mp3",
            sizeBytes = 100L
        )
        service.addFile(boundaryFile)

        assertEquals(MediaCacheService.MAX_CACHE_SIZE, service.cachedFiles.size)
        assertNotNull(service.getFileByUri("content://test/boundary"))

        val extraFile = MediaFileInfo(
            uriString = "content://test/extra",
            displayName = "Extra.mp3",
            sizeBytes = 100L
        )

        service.addFile(extraFile)

        // Verify capacity is strictly enforced and extra file was not added
        assertEquals(MediaCacheService.MAX_CACHE_SIZE, service.cachedFiles.size)
        assertNull(service.getFileByUri("content://test/extra"))
    }

    @Test
    fun buildAlbumArtistIndexesFromCache_parallelPath_preservesAllFilesAndOrder() {
        val service = MediaCacheService()
        // buildAlbumArtistIndexesFromCache only takes the parallel chunked-merge path
        // once totalFiles >= 1000; below that it indexes sequentially.
        val totalFiles = 1500
        val files = (0 until totalFiles).map { i ->
            MediaFileInfo(
                uriString = "content://test/song$i",
                displayName = "Song $i.mp3",
                sizeBytes = 100L,
                artist = "Artist ${i % 23}",
                album = "Album ${i % 41}",
                genre = "Genre ${i % 7}",
                year = 1960 + (i % 60)
            )
        }
        service.addAllFiles(files)

        service.buildAlbumArtistIndexesFromCache()

        // No file should be lost or duplicated across the parallel chunk merge.
        val allArtistFiles = service.artists().flatMap { service.songsForArtist(it) }
        assertEquals(totalFiles, allArtistFiles.size)
        assertEquals(
            files.map { it.uriString }.toSet(),
            allArtistFiles.map { it.uriString }.toSet()
        )

        // Files sharing an artist must retain their original relative order after the merge.
        for (artistNum in 0 until 23) {
            val artist = "Artist $artistNum"
            val expected = files.filter { it.artist == artist }.map { it.uriString }
            val actual = service.songsForArtist(artist).map { it.uriString }
            assertEquals(expected, actual)
        }
    }
}
