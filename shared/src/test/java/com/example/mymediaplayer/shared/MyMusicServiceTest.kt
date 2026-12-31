package com.example.mymediaplayer.shared

import android.graphics.BitmapFactory
import android.net.Uri
import android.support.v4.media.session.PlaybackStateCompat
import androidx.media.utils.MediaConstants
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class MyMusicServiceTest {

    @org.junit.After
    fun forgetMoods() = MoodRatings.resetForTesting()

    @Before
    fun setup() {
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()
        EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences.throwGeneralSecurityException = false
        EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences.throwIOException = false
        EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences.throwException = false
        EncryptedPrefsManagerTest.ShadowMasterKeyBuilder.throwGeneralSecurityException = false
        EncryptedPrefsManagerTest.ShadowMasterKeyBuilder.throwIOException = false
        EncryptedPrefsManagerTest.ShadowMasterKeyBuilder.throwException = false
    }

    @Test
    fun buildSongListItems_withSongsAddsPlayAndShuffle() {
        val songs = listOf(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One",
                sizeBytes = 1L,
                title = "Song One"
            ),
            MediaFileInfo(
                uriString = "content://test/song2",
                displayName = "Song Two",
                sizeBytes = 1L,
                title = "Song Two"
            )
        )

        val items = buildSongListItems(songs, "album:Rock")

        assertEquals(4, items.size)
        assertEquals("action:play_all:album:Rock", items[0].description.mediaId)
        assertEquals("[Play All]", items[0].description.title)
        assertEquals("action:shuffle:album:Rock", items[1].description.mediaId)
        assertEquals("[Shuffle]", items[1].description.title)
        assertEquals(songs[0].uriString, items[2].description.mediaId)
        assertEquals(songs[1].uriString, items[3].description.mediaId)
    }

    @Test
    fun buildSongListItems_emptyHasNoActions() {
        val items = buildSongListItems(emptyList(), "album:Rock")

        assertTrue(items.isEmpty())
    }

    @Test
    fun buildSongItems_noActionsAdded() {
        val songs = listOf(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One",
                sizeBytes = 1L,
                title = "Song One"
            )
        )

        val items = buildSongItems(songs)

        assertEquals(1, items.size)
        assertEquals(songs[0].uriString, items[0].description.mediaId)
        assertEquals("Song One", items[0].description.title)
    }

    @Test
    fun buildCategoryListItems_appliesCountsAsSubtitle() {
        val categories = listOf("Rock", "Pop")
        val counts = mapOf("Rock" to 2)

        val items = buildCategoryListItems(categories, "genre:", counts)

        assertEquals(2, items.size)
        assertEquals("genre:Rock", items[0].description.mediaId)
        assertEquals("Rock", items[0].description.title)
        assertEquals("2 songs", items[0].description.subtitle)
        assertEquals("genre:Pop", items[1].description.mediaId)
        assertEquals("Pop", items[1].description.title)
        assertNull(items[1].description.subtitle)
    }

    @Test
    fun parseBucketParts_decodesValidPayload() {
        val service = MyMusicService()
        val genre = "Heavy Metal"
        val letter = "#"
        val encoded = "genre_song_letter:" +
            Uri.encode(genre) + ":" + Uri.encode(letter)

        val parts = service.parseBucketParts(encoded, "genre_song_letter:")

        assertEquals(genre, parts?.first)
        assertEquals(letter, parts?.second)
    }

    @Test
    fun parseBucketParts_returnsNullForInvalidPayload() {
        val service = MyMusicService()

        val parts = service.parseBucketParts("genre_song_letter:Rock", "genre_song_letter:")

        assertNull(parts)
    }

    @Test
    fun formatBucketTitle_formatsPairOrReturnsNull() {
        val service = MyMusicService()
        val encoded = "decade_song_letter:" + Uri.encode("1990s") + ":" + Uri.encode("C")

        assertEquals("1990s • C", service.formatBucketTitle(encoded, "decade_song_letter:"))
        assertNull(service.formatBucketTitle("decade_song_letter:1990s", "decade_song_letter:"))
    }

    @Test
    fun shouldBucketSongs_usesThreshold() {
        val service = MyMusicService()

        assertFalse(service.shouldBucketSongs(500))
        assertTrue(service.shouldBucketSongs(501))
    }

    @Test
    fun calculateAlbumArtInSampleSize_downsamplesLargeArtwork() {
        val service = MyMusicService()
        val options = BitmapFactory.Options().apply {
            outWidth = 4096
            outHeight = 4096
        }

        val sampleSize = service.calculateAlbumArtInSampleSize(options)

        assertEquals(8, sampleSize)
    }

    @Test
    fun calculateAlbumArtInSampleSize_keepsSmallArtworkAtFullSize() {
        val service = MyMusicService()
        val options = BitmapFactory.Options().apply {
            outWidth = 320
            outHeight = 320
        }

        val sampleSize = service.calculateAlbumArtInSampleSize(options)

        assertEquals(1, sampleSize)
    }

    @Test
    fun decodeSampledBitmapFromStream_decodesAndDownsamplesImage() {
        val service = MyMusicService()
        val source = android.graphics.Bitmap.createBitmap(2048, 2048, android.graphics.Bitmap.Config.ARGB_8888)
        val bytes = java.io.ByteArrayOutputStream().use { out ->
            source.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }

        val bitmap = service.decodeSampledBitmapFromStream { java.io.ByteArrayInputStream(bytes) }

        assertNotNull(bitmap)
        assertEquals(512, bitmap!!.width)
        assertEquals(512, bitmap.height)
    }

    @Test
    fun decodeSampledBitmapFromStream_returnsNullWhenStreamUnavailable() {
        val service = MyMusicService()

        val bitmap = service.decodeSampledBitmapFromStream { null }

        assertNull(bitmap)
    }

    @Test
    fun advanceQueueOnError_advancesQueueWhenPossible() {
        val songs = listOf(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One",
                sizeBytes = 1L,
                title = "Song One"
            ),
            MediaFileInfo(
                uriString = "content://test/song2",
                displayName = "Song Two",
                sizeBytes = 1L,
                title = "Song Two"
            )
        )

        val nextIndex = nextQueueIndexForError(currentIndex = 0, queueSize = songs.size)
        assertEquals(1, nextIndex)
    }

    @Test
    fun parentRequiresLoadedCache_falseForRootSearchHome_trueForDataIds() {
        val service = MyMusicService()

        // Cache-independent: must respond immediately even while scanning.
        assertFalse(service.parentRequiresLoadedCache(MyMusicService.ROOT_ID))
        assertFalse(service.parentRequiresLoadedCache(MyMusicService.SEARCH_ID))
        assertFalse(service.parentRequiresLoadedCache(MyMusicService.HOME_ID))

        // Cache-dependent top-level tabs.
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.SONGS_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.SONGS_ALL_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.PLAYLISTS_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.ALBUMS_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.GENRES_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.ARTISTS_ID))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.DECADES_ID))

        // Cache-dependent prefix-based children (conservative default).
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.ALBUM_PREFIX + "Rock"))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.ARTIST_PREFIX + "Beatles"))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.GENRE_PREFIX + "Jazz"))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.PLAYLIST_PREFIX + "abc"))
        assertTrue(service.parentRequiresLoadedCache(MyMusicService.SMART_PLAYLIST_PREFIX + "flagged"))

        // Unknown IDs default to true (safer to defer than to over-respond).
        assertTrue(service.parentRequiresLoadedCache("something_unexpected"))
    }

    @Test
    fun shouldLoadChildrenAsync_requiresIndexes() {
        val service = MyMusicService()

        assertTrue(service.shouldLoadChildrenAsync("albums", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("album:Rock", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("genres", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("artist_letter:A", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("genre_letter:R", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("decades", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("decade:1990s", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("genre_song_letter:Rock:C", hasIndexes = false))
        assertTrue(service.shouldLoadChildrenAsync("decade_song_letter:1990s:C", hasIndexes = false))

        assertFalse(service.shouldLoadChildrenAsync("songs", hasIndexes = false))
        assertFalse(service.shouldLoadChildrenAsync("search", hasIndexes = false))
        assertFalse(service.shouldLoadChildrenAsync("albums", hasIndexes = true))
    }

    @Test
    fun shouldLoadChildrenAsync_alwaysForSavedPlaylists() {
        val service = MyMusicService()

        // Saved playlists may re-link stale entries (MediaStore queries + file write).
        assertTrue(service.shouldLoadChildrenAsync("playlist:abc123", hasIndexes = true))
        assertTrue(service.shouldLoadChildrenAsync("playlist:abc123", hasIndexes = false))
        assertFalse(service.shouldLoadChildrenAsync("smart_playlist:favorites", hasIndexes = true))
    }

    @Test
    fun smartPlaylistIdFromQuery_mapsGenericVoiceQueries() {
        val service = MyMusicService()

        assertEquals("favorites", service.smartPlaylistIdFromQuery("play favorites"))
        assertEquals("recently_added", service.smartPlaylistIdFromQuery("play recently added"))
        assertEquals("most_played", service.smartPlaylistIdFromQuery("shuffle most played"))
        assertEquals(
            "not_heard_recently",
            service.smartPlaylistIdFromQuery("play havent heard in a while")
        )
        assertNull(service.smartPlaylistIdFromQuery("play coldplay"))
    }

    @Test
    fun resolvePlaybackActions_includesSeekWhenPlayerAvailable() {
        val service = MyMusicService()

        val actions = service.resolvePlaybackActions(
            state = PlaybackStateCompat.STATE_PLAYING,
            queueSize = 3,
            queueIndex = 1,
            canSeek = true
        )

        assertTrue(actions and PlaybackStateCompat.ACTION_SEEK_TO != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_SKIP_TO_NEXT != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS != 0L)
    }

    @Test
    fun resolvePlaybackActions_excludesSeekWhenNoPlayer() {
        val service = MyMusicService()

        val actions = service.resolvePlaybackActions(
            state = PlaybackStateCompat.STATE_STOPPED,
            queueSize = 0,
            queueIndex = -1,
            canSeek = false
        )

        assertTrue(actions and PlaybackStateCompat.ACTION_PLAY != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_SEEK_TO == 0L)
    }

    @Test
    fun playlistEntriesForBrowse_putsUserPlaylistsBeforeSmartPlaylists() {
        val service = MyMusicService()
        val discovered = listOf(
            PlaylistInfo(
                uriString = "content://playlists/user_one.m3u",
                displayName = "User One.m3u"
            ),
            PlaylistInfo(
                uriString = "content://playlists/user_two.m3u",
                displayName = "User Two.m3u"
            )
        )

        val entries = service.playlistEntriesForBrowse(discovered)

        assertEquals(9, entries.size)
        assertEquals("User One", entries[0].title)
        assertEquals("User Two", entries[1].title)
        assertTrue(entries[0].mediaId.startsWith("playlist:"))
        assertTrue(entries[1].mediaId.startsWith("playlist:"))
        assertEquals("Favorites", entries[2].title)
        assertEquals("Flagged", entries[3].title)
        assertTrue(entries[2].mediaId.startsWith("smart_playlist:"))
        assertTrue(entries[3].mediaId.startsWith("smart_playlist:"))
    }

    @Test
    fun playlistsList_givesEachAutoPlaylistItsOwnTile() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        // Named like an auto playlist, but still the user's own.
        service.mediaCacheService.addPlaylist(
            PlaylistInfo(uriString = "content://playlists/favorites.m3u", displayName = "Favorites.m3u")
        )

        val items = service.buildMediaItems(MyMusicService.PLAYLISTS_ID)

        assertTrue(items.first().mediaId!!.startsWith(MyMusicService.PLAYLIST_PREFIX))
        assertEquals(CarIcon.PLAYLISTS.uri(service), items.first().description.iconUri)
        assertEquals(
            mapOf(
                "smart_playlist:favorites" to CarIcon.FAVORITES,
                "smart_playlist:flagged" to CarIcon.FLAGGED,
                "smart_playlist:recently_added" to CarIcon.RECENTLY_ADDED,
                "smart_playlist:most_played" to CarIcon.MOST_PLAYED,
                "smart_playlist:not_heard_recently" to CarIcon.NOT_HEARD_RECENTLY,
                "smart_playlist:christmas" to CarIcon.CHRISTMAS,
                "smart_playlist:worship" to CarIcon.WORSHIP
            ).mapValues { it.value.uri(service) },
            items.drop(1).associate { it.mediaId to it.description.iconUri }
        )
    }

    /** Served as pictures: Android Auto paints drawable resources one flat colour. */
    @Test
    fun buildHomeItems_useTheColouredCarTiles() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One.mp3",
                sizeBytes = 1L,
                genre = "Rock",
                year = 1994
            )
        )

        val icons = service.buildHomeItems().map { it.description.iconUri }

        assertEquals(
            listOf(
                CarIcon.PLAYLISTS,
                CarIcon.GENRES,
                CarIcon.DECADES,
                CarIcon.ALBUMS,
                CarIcon.ARTISTS,
                CarIcon.SONGS
            ).map { it.uri(service) },
            icons
        )
    }

    @Test
    fun carIconAddress_carriesTheInstallTime() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val installed = service.packageManager.getPackageInfo(service.packageName, 0).lastUpdateTime
        CarIcon.entries.forEach { icon ->
            assertEquals(icon.path, installed.toString(), icon.uri(service).getQueryParameter("v"))
        }
    }

    /**
     * Opens every list reachable from the top level, including past searches and the user's own
     * playlist, so no list can lose its icons or go back to drawable resources.
     */
    @Test
    @Config(sdk = [33])
    fun everyBrowseList_usesTheColouredCarTiles() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        // Enough Rock songs to be split into letters, and a few Jazz ones that are listed directly.
        repeat(600) { n ->
            val isJazz = n < 5
            service.mediaCacheService.addFile(
                MediaFileInfo(
                    uriString = "content://test/song$n",
                    displayName = "Song $n.mp3",
                    sizeBytes = 1L,
                    title = "${'A' + n % 26} Song $n",
                    artist = "${'A' + n % 3} Artist",
                    album = "${'A' + n % 3} Album",
                    genre = if (isJazz) "Jazz" else "Rock",
                    year = if (isJazz) 1987 else 1994
                )
            )
        }
        // Enough rated songs for every mood playlist to be listed.
        MoodRatings.resetForTesting(
            service.mediaCacheService.cachedFiles.take(20).withIndex().associate { (i, song) ->
                moodKeyOf(song) to if (i % 2 == 0) MoodScore(energy = 90, positivity = 90) else MoodScore(energy = 20, positivity = 20)
            }
        )
        val playlistUri = Uri.parse("content://test/road-trip.m3u")
        shadowOf(service.contentResolver).registerInputStreamSupplier(playlistUri) {
            "#EXTM3U\n#EXTINF:-1,Song 1\ncontent://test/song1\n".byteInputStream()
        }
        service.mediaCacheService.addPlaylist(PlaylistInfo(playlistUri.toString(), "Road trip.m3u"))
        runBlocking { service.onLibraryLoaded() }
        // Both are then listed as past searches.
        assertTrue(service.searchForItems("Song").isNotEmpty())
        assertTrue(service.searchForItems("no such song").isEmpty())
        val carIcons = CarIcon.entries.map { it.uri(service) }.toSet()

        val opened = mutableSetOf<String>()
        val songsSeenIn = mutableSetOf<String>()
        val iconsSeen = mutableSetOf<Uri>()
        val withoutIcon = mutableSetOf<String>()
        val toOpen = ArrayDeque(listOf(MyMusicService.ROOT_ID))
        while (toOpen.isNotEmpty()) {
            val parentId = toOpen.removeFirst()
            if (!opened.add(parentId)) continue
            service.buildMediaItems(parentId).forEach { item ->
                val icon = item.description.iconUri
                if (isMeantToHaveNoIcon(item.mediaId!!)) {
                    assertNull("$parentId > ${item.mediaId}", icon)
                    withoutIcon += item.mediaId!!
                } else {
                    assertTrue("$parentId > ${item.mediaId} has icon $icon", icon in carIcons)
                    iconsSeen += icon!!
                    if (item.isPlayable) {
                        assertEquals("$parentId > ${item.mediaId}", CarIcon.TRACK.uri(service), icon)
                        songsSeenIn += parentId.substringBefore(':')
                    }
                }
                // Android Auto expects tintable drawables in the category styles.
                item.description.extras?.let { extras ->
                    listOf(
                        MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                        MediaConstants.DESCRIPTION_EXTRAS_KEY_CONTENT_STYLE_PLAYABLE
                    ).filter(extras::containsKey).forEach { key ->
                        assertTrue(
                            "$parentId > ${item.mediaId}",
                            extras.getInt(key) in setOf(
                                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                                MediaConstants.DESCRIPTION_EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                            )
                        )
                    }
                }
                if (item.isBrowsable) toOpen += item.mediaId!!
            }
        }
        // Guards against passing because the lists were empty.
        assertEquals(
            setOf(
                "search_query", "playlist", "smart_playlist", "album", "artist", "genre", "decade",
                "genre_song_letter", "decade_song_letter", "song_letter"
            ),
            songsSeenIn
        )
        assertEquals(carIcons, iconsSeen)
        assertTrue("$withoutIcon", withoutIcon.containsAll(listOf("home", "search", "search_empty")))
    }

    private fun serviceWith(songs: List<MediaFileInfo>): MyMusicService {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        songs.forEach(service.mediaCacheService::addFile)
        runBlocking { service.onLibraryLoaded() }
        return service
    }

    private fun song(n: Int, title: String, album: String = "Album") = MediaFileInfo(
        uriString = "content://test/song$n",
        displayName = "$n.mp3",
        sizeBytes = 1L,
        title = title,
        artist = "Artist",
        album = album
    )

    // #587: 2,155 albums in one list were too much to send, and Android Auto waited for ever.
    @Test
    @Config(sdk = [33])
    fun manyAlbums_areSplitByLetter() {
        val service = serviceWith((0 until 520).map { song(it, "Song", "${'A' + it % 2} Album $it") } + song(520, "Song", "99"))

        val letters = service.buildMediaItems(MyMusicService.ALBUMS_ID)
        assertEquals(listOf("A", "B", "#"), letters.map { it.description.title.toString() })
        assertTrue(letters.all { it.isBrowsable })

        val underB = service.buildMediaItems(letters[1].mediaId!!)
        assertEquals(260, underB.size)
        assertTrue(underB.all { it.mediaId!!.startsWith(MyMusicService.ALBUM_PREFIX + "B") })
        assertEquals(listOf("99"), service.buildMediaItems(letters[2].mediaId!!).map { it.description.title.toString() })
    }

    @Test
    @Config(sdk = [33])
    fun fewAlbums_areListedDirectly() {
        val service = serviceWith((0 until 5).map { song(it, "Song", "Album $it") })

        assertEquals(
            (0 until 5).map { MyMusicService.ALBUM_PREFIX + Uri.encode("Album $it") },
            service.buildMediaItems(MyMusicService.ALBUMS_ID).map { it.mediaId }
        )
    }

    @Test
    @Config(sdk = [33])
    fun letterWithTooManySongs_isSplitAgain_withoutLosingAny() {
        val service = serviceWith(
            (0 until 400).map { song(it, "The $it") } + (400 until 750).map { song(it, "Track $it") } + song(750, "T 1")
        )

        val underT = service.buildMediaItems("song_letter:T")
        assertEquals(
            listOf("action:play_all:song_letter:T", "action:shuffle:song_letter:T"),
            underT.take(2).map { it.mediaId }
        )
        val smaller = underT.drop(2)
        assertEquals(listOf("TH", "TR", "T…"), smaller.map { it.description.title.toString() })
        assertEquals("400 songs", smaller[0].description.subtitle)

        val songs = smaller.flatMap { service.buildMediaItems(it.mediaId!!).drop(2) }
        assertEquals(751, songs.map { it.mediaId }.toSet().size)
        assertTrue(songs.all { it.isPlayable })
    }

    /** The top-level tabs, [Play All] and [Shuffle], and the messages shown in place of search results. */
    private fun isMeantToHaveNoIcon(mediaId: String): Boolean =
        mediaId.startsWith("action:") ||
            mediaId in setOf(MyMusicService.HOME_ID, MyMusicService.SEARCH_ID, "search_hint", "search_empty")

    @Test
    @Config(sdk = [33])
    fun search_givesEverySongTheTrackTile() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        listOf("One", "Two").forEach { name ->
            service.mediaCacheService.addFile(
                MediaFileInfo(
                    uriString = "content://test/$name",
                    displayName = "Song $name.mp3",
                    sizeBytes = 1L,
                    title = "Song $name",
                    artist = "Artist $name"
                )
            )
        }

        val items = service.searchForItems(" song ")

        assertEquals(setOf("Song One", "Song Two"), items.map { it.description.title.toString() }.toSet())
        items.forEach { assertEquals(it.mediaId, CarIcon.TRACK.uri(service), it.description.iconUri) }
        assertTrue(service.searchForItems("  ").isEmpty())
    }

    @Test
    fun buildHomeItems_showsPlaylistsTileWhenOnlySmartPlaylistsAvailable() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One.mp3",
                sizeBytes = 1L,
                title = "Song One"
            )
        )
        // No discovered playlists — only smart playlists should be available

        val items = service.buildHomeItems()

        val playlistsTile = items.find { it.description.mediaId == "playlists" }
        assertNotNull("Playlists tile should show when songs exist (smart playlists available)", playlistsTile)
        assertEquals("Smart Playlists", playlistsTile!!.description.subtitle)
    }

    @Test
    fun buildHomeItems_showsPlaylistsTileWithCountWhenUserPlaylistsExist() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One.mp3",
                sizeBytes = 1L,
                title = "Song One"
            )
        )
        service.mediaCacheService.addPlaylist(
            PlaylistInfo(uriString = "content://test/playlist.m3u", displayName = "My Playlist.m3u")
        )

        val items = service.buildHomeItems()

        val playlistsTile = items.find { it.description.mediaId == "playlists" }
        assertNotNull(playlistsTile)
        assertEquals("1 playlist", playlistsTile!!.description.subtitle)
    }

    @Test
    fun buildHomeItems_hidesDecadesTileWhenLibraryIsOnlyClassical() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/bach",
                displayName = "Bach.mp3",
                sizeBytes = 1L,
                title = "Brandenburg Concerto",
                genre = "Classical",
                year = 2008
            )
        )

        val ids = service.buildHomeItems().map { it.description.mediaId }

        assertFalse(MyMusicService.DECADES_ID in ids)
        assertTrue(MyMusicService.GENRES_ID in ids)
    }

    @Test
    fun buildHomeItems_showsDecadesTileWhenNonClassicalSongsExist() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/pop",
                displayName = "Pop.mp3",
                sizeBytes = 1L,
                title = "Pop Song",
                genre = "Pop",
                year = 2008
            )
        )

        val decades = service.buildHomeItems().find { it.description.mediaId == MyMusicService.DECADES_ID }

        assertNotNull(decades)
        assertEquals("1 decade", decades!!.description.subtitle)
    }

    @Test
    fun buildHomeItems_hidesAllCategoriesWhenCacheEmpty() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        // No files added

        val items = service.buildHomeItems()

        assertTrue("Home should be empty when no songs loaded", items.isEmpty())
    }

    @Test
    fun loadCachedTreeIfAvailable_indexesStayLazyUntilFirstBrowse() {
        // Regression guard for issue #370. This test passes both before and after
        // removing the eager buildAlbumArtistIndexesFromCache() calls in
        // loadCachedTreeIfAvailable() — it is not a red/green TDD test, since that
        // removal is non-behavioral (every read path already calls
        // ensureMetadataIndexes() lazily, per benchmarkBuildHomeItemsWithUnindexedCache).
        // Its job is to lock in the lazy-build contract this PR relies on.
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val cache = service.mediaCacheService

        cache.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song 1.mp3",
                sizeBytes = 100L,
                title = "Song 1",
                artist = "Artist",
                album = "Album",
                genre = "Rock",
                year = 1999
            )
        )

        assertFalse(cache.hasAlbumArtistIndexes())

        val items = service.buildHomeItems()

        assertTrue(cache.hasAlbumArtistIndexes())
        assertTrue(items.isNotEmpty())
    }

    @Test
    fun onTrimMemory_atRunningCriticalClearsIndexesButKeepsCachedFiles() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val cache = service.mediaCacheService

        cache.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song 1.mp3",
                sizeBytes = 100L,
                title = "Song 1",
                artist = "Artist",
                album = "Album",
                genre = "Rock",
                year = 1999
            )
        )
        service.buildHomeItems()
        assertTrue(cache.hasAlbumArtistIndexes())

        service.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)

        assertFalse(cache.hasAlbumArtistIndexes())
        assertTrue(cache.hasCachedFiles())
    }

    @Test
    fun onTrimMemory_belowRunningCriticalLeavesIndexesIntact() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val cache = service.mediaCacheService

        cache.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song 1.mp3",
                sizeBytes = 100L,
                title = "Song 1",
                artist = "Artist",
                album = "Album",
                genre = "Rock",
                year = 1999
            )
        )
        service.buildHomeItems()
        assertTrue(cache.hasAlbumArtistIndexes())

        service.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE)

        assertTrue(cache.hasAlbumArtistIndexes())
    }

    @Test
    fun buildMediaItems_searchRootShowsPreviousSearches() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.getSharedPreferences("mymediaplayer_prefs", android.content.Context.MODE_PRIVATE)
            .edit()
            .clear()
            .putString("search_history", "hello\nworld")
            .commit()

        val items = service.buildMediaItems(MyMusicService.SEARCH_ID)

        assertEquals(2, items.size)
        assertEquals("hello", items[0].description.title.toString())
        assertEquals("world", items[1].description.title.toString())
        assertTrue(items[0].description.mediaId.orEmpty().startsWith("search_query:"))
    }

    @Test
    fun buildMediaItems_previousSearchShowsMatchingSongs() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song One",
                sizeBytes = 1L,
                title = "hello song"
            )
        )
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song2",
                displayName = "Song Two",
                sizeBytes = 1L,
                title = "other song"
            )
        )

        val items = service.buildMediaItems("search_query:hello")

        assertEquals("[Play All]", items[0].description.title.toString())
        assertEquals("[Shuffle]", items[1].description.title.toString())
        assertEquals("hello song", items[2].description.title.toString())
    }

    @Test
    fun playlistEntriesForBrowse_includesSmartPlaylistsWhenNoUserPlaylists() {
        val service = MyMusicService()

        val entries = service.playlistEntriesForBrowse(emptyList())

        assertEquals(7, entries.size)
        assertEquals("Favorites", entries[0].title)
        assertEquals("Flagged", entries[1].title)
        assertEquals("Recently Added", entries[2].title)
        assertEquals("Most Played", entries[3].title)
        assertEquals("Haven't Heard In A While", entries[4].title)
        assertEquals(CHRISTMAS_PLAYLIST_TITLE, entries[5].title)
        assertEquals(WORSHIP_PLAYLIST_TITLE, entries[6].title)
        assertNotNull(entries.firstOrNull { it.mediaId.endsWith("favorites") })
    }

    @Test
    fun playlistShortId_isShortAndDistinct() {
        val uri1 = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fplaylist.m3u"
        val uri2 = "content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fother.m3u"
        val id1 = playlistShortId(uri1)
        val id2 = playlistShortId(uri2)
        assertTrue("Short ID '$id1' should be under 10 chars", id1.length < 10)
        assertTrue("Short ID '$id2' should be under 10 chars", id2.length < 10)
        // Determinism: same URI always produces same short ID
        assertEquals("Short ID must be deterministic", id1, playlistShortId(uri1))
        // Distinctness: different URIs must not collide
        assertNotEquals("Different URIs should produce different short IDs", id1, id2)
    }

    @Test
    fun buildMediaItems_playlistsRoot_hasNoPlayAllOrShuffleEntries() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        service.mediaCacheService.addPlaylist(
            PlaylistInfo(uriString = "content://playlists/mix1.m3u", displayName = "Mix 1")
        )
        service.mediaCacheService.addPlaylist(
            PlaylistInfo(uriString = "content://playlists/mix2.m3u", displayName = "Mix 2")
        )

        val items = service.buildMediaItems("playlists")

        val actionItems = items.filter { item ->
            val id = item.description.mediaId.orEmpty()
            id.startsWith("action:play_all:") || id.startsWith("action:shuffle:")
        }
        assertTrue(
            "Expected no [Play All] / [Shuffle] entries at playlists root, found titles: " +
                actionItems.map { it.description.title.toString() },
            actionItems.isEmpty()
        )
    }

    @Test
    fun buildMediaItems_playlistsRoot_hasNoPlayAllOrShuffleEntries_whenNoDiscoveredPlaylists() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        // Deliberately do not addPlaylist or addFile — only smart playlists should appear.

        val items = service.buildMediaItems("playlists")

        val actionItems = items.filter { item ->
            val id = item.description.mediaId.orEmpty()
            id.startsWith("action:play_all:") || id.startsWith("action:shuffle:")
        }
        assertTrue(
            "Expected no [Play All] / [Shuffle] entries at playlists root with no discovered playlists, " +
                "found titles: " + actionItems.map { it.description.title.toString() },
            actionItems.isEmpty()
        )
    }

    // Regression tests for issue #382 (OOM crash loop persisting after #370).

    @Test
    fun tryBeginScan_onlyAllowsOneCallerAtATime() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()

        assertTrue(service.tryBeginScan())
        assertFalse(service.tryBeginScan())

        service.endScan()

        assertTrue(service.tryBeginScan())
    }

    @Test
    fun resolvePendingQueueIfNeeded_noopWhenNothingPending() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()

        assertFalse(service.hasPendingQueueRestore())
        service.resolvePendingQueueIfNeeded()

        assertTrue(service.currentPlaylistQueue().isEmpty())
    }

    @Test
    @Config(sdk = [33])
    fun resolvePendingQueueIfNeeded_resolvesRealDataOnceCacheIsLoaded() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.seedPendingQueueRestoreForTesting(
            listOf("content://test/song1", "content://test/song2"),
            index = 1
        )
        assertTrue(service.hasPendingQueueRestore())
        assertTrue(service.currentPlaylistQueue().isEmpty())

        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song1.mp3",
                sizeBytes = 1L,
                title = "Song One"
            )
        )
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song2",
                displayName = "Song2.mp3",
                sizeBytes = 1L,
                title = "Song Two"
            )
        )

        service.resolvePendingQueueIfNeeded()

        assertFalse(service.hasPendingQueueRestore())
        val queue = service.currentPlaylistQueue()
        assertEquals(2, queue.size)
        assertEquals("Song One", queue[0].title)
        assertEquals("Song Two", queue[1].title)
    }

    @Test
    @Config(sdk = [33])
    fun restorePlaybackSnapshot_defersQueueRestoreWhenCacheNotLoaded() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        writeSavedQueue(service, "content://test/song1\ncontent://test/song2")
        MyMusicService.getPrefs(service)
            .edit()
            .putInt("resume_queue_index", 1)
            .putString("resume_queue_title", "All Songs")
            .apply()
        // Cache is deliberately empty here — this is the cold-start case.

        service.restorePlaybackSnapshot()

        assertTrue(
            "Expected no placeholder queue to be built before the cache loads",
            service.currentPlaylistQueue().isEmpty()
        )
        assertTrue(service.hasPendingQueueRestore())

        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song1.mp3",
                sizeBytes = 1L,
                title = "Song One"
            )
        )
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song2",
                displayName = "Song2.mp3",
                sizeBytes = 1L,
                title = "Song Two"
            )
        )
        service.resolvePendingQueueIfNeeded()

        val queue = service.currentPlaylistQueue()
        assertEquals(2, queue.size)
        assertEquals("Song One", queue[0].title)
        assertEquals("Song Two", queue[1].title)
    }

    @Test
    @Config(sdk = [33])
    fun savePlaybackSnapshot_doesNotWipeSavedQueueWhileRestoreIsPending() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        writeSavedQueue(service, "content://test/song1\ncontent://test/song2")
        MyMusicService.getPrefs(service)
            .edit()
            .putInt("resume_queue_index", 1)
            .putString("resume_queue_title", "All Songs")
            .apply()
        // Cache is deliberately empty — restorePlaybackSnapshot() will defer.
        service.restorePlaybackSnapshot()
        assertTrue(service.hasPendingQueueRestore())

        // Something (e.g. onDestroy(), onPlay()'s resume path) triggers a
        // snapshot save before the real cache load finishes.
        service.savePlaybackSnapshot()

        service.flushQueueWritesForTesting()
        val prefs = MyMusicService.getPrefs(service)
        assertEquals(
            "The original saved queue must survive a snapshot save taken " +
                "before resolvePendingQueueIfNeeded() runs",
            "content://test/song1\ncontent://test/song2",
            savedQueueFile(service).readText()
        )
        assertEquals(1, prefs.getInt("resume_queue_index", -1))
        assertEquals("All Songs", prefs.getString("resume_queue_title", null))
    }

    @Test
    @Config(sdk = [33])
    fun restorePlaybackSnapshot_resolvesImmediatelyWhenCacheAlreadyLoaded() {
        val service = Robolectric.buildService(MyMusicService::class.java).create().get()
        service.mediaCacheService.addFile(
            MediaFileInfo(
                uriString = "content://test/song1",
                displayName = "Song1.mp3",
                sizeBytes = 1L,
                title = "Song One"
            )
        )
        writeSavedQueue(service, "content://test/song1")
        MyMusicService.getPrefs(service)
            .edit()
            .putInt("resume_queue_index", 0)
            .apply()

        service.restorePlaybackSnapshot()

        assertFalse(service.hasPendingQueueRestore())
        val queue = service.currentPlaylistQueue()
        assertEquals(1, queue.size)
        assertEquals("Song One", queue[0].title)
    }

    @Test
    @Config(sdk = [34], shadows = [EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences::class, EncryptedPrefsManagerTest.ShadowMasterKeyBuilder::class])
    fun testPrefsMigration_whenPopulated_correctlyMigratesAndClearsStandardPrefs() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val context = service.applicationContext
        val standardPrefs = context.getSharedPreferences("mymediaplayer_prefs", android.content.Context.MODE_PRIVATE)

        // Seed some standard SharedPreferences values
        standardPrefs.edit()
            .putString("test_string", "hello")
            .putInt("test_int", 42)
            .putBoolean("test_boolean", true)
            .putLong("test_long", 123L)
            .putFloat("test_float", 3.14f)
            .putStringSet("test_set", setOf("a", "b"))
            .commit()

        // Create standard prefs file in filesystem to simulate standard file existing
        val standardPrefsFile = java.io.File(context.applicationInfo.dataDir, "shared_prefs/mymediaplayer_prefs.xml")
        standardPrefsFile.parentFile?.mkdirs()
        standardPrefsFile.createNewFile()
        assertTrue(standardPrefsFile.exists())

        // Clear cache and cache reference so getPrefs triggers migration
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()

        // Execute getPrefs to run migration
        val encryptedPrefs = MyMusicService.getPrefs(context)

        // Verify values migrated successfully
        assertEquals("hello", encryptedPrefs.getString("test_string", null))
        assertEquals(42, encryptedPrefs.getInt("test_int", -1))
        assertEquals(true, encryptedPrefs.getBoolean("test_boolean", false))
        assertEquals(123L, encryptedPrefs.getLong("test_long", -1L))
        assertEquals(3.14f, encryptedPrefs.getFloat("test_float", -1f))
        assertEquals(setOf("a", "b"), encryptedPrefs.getStringSet("test_set", null))
        assertEquals(true, encryptedPrefs.getBoolean("migration_completed", false))

        // Verify standard SharedPreferences is cleared
        assertTrue(standardPrefs.all.isEmpty())

        // Verify standardPrefsFile is deleted
        assertFalse(standardPrefsFile.exists())
    }

    @Test
    @Config(sdk = [34], shadows = [EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences::class, EncryptedPrefsManagerTest.ShadowMasterKeyBuilder::class])
    fun testPrefsMigration_whenEmpty_marksCompletedAndDeletesFile() {
        val service = Robolectric.buildService(MyMusicService::class.java).get()
        val context = service.applicationContext
        val standardPrefs = context.getSharedPreferences("mymediaplayer_prefs", android.content.Context.MODE_PRIVATE)

        // Ensure standard SharedPreferences is empty
        standardPrefs.edit().clear().commit()

        // Create standard prefs file in filesystem
        val standardPrefsFile = java.io.File(context.applicationInfo.dataDir, "shared_prefs/mymediaplayer_prefs.xml")
        standardPrefsFile.parentFile?.mkdirs()
        standardPrefsFile.createNewFile()
        assertTrue(standardPrefsFile.exists())

        // Clear cache and cache reference so getPrefs triggers migration
        EncryptedPrefsManager.clearCacheForTesting()
        MyMusicService.clearPrefsCacheForTesting()

        // Execute getPrefs to run empty migration
        val encryptedPrefs = MyMusicService.getPrefs(context)

        // Verify migration_completed is marked as true and file is deleted
        assertEquals(true, encryptedPrefs.getBoolean("migration_completed", false))
        assertFalse(standardPrefsFile.exists())
    }

    private fun savedQueueFile(service: MyMusicService) = java.io.File(service.filesDir, MyMusicService.QUEUE_FILE_NAME)

    private fun writeSavedQueue(service: MyMusicService, uris: String) {
        service.flushQueueWritesForTesting()
        savedQueueFile(service).writeText(uris)
    }
}
