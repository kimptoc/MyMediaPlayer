package com.example.mymediaplayer.shared

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Robolectric
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.content.pm.ProviderInfo
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import androidx.documentfile.provider.DocumentFile

@Implements(className = "androidx.documentfile.provider.SingleDocumentFile")
class ShadowSingleDocumentFileException {
    @Implementation
    fun delete(): Boolean {
        throw SecurityException("Mocked SecurityException")
    }
}

@Implements(className = "androidx.documentfile.provider.TreeDocumentFile")
class ShadowTreeDocumentFileFallback {
    @Implementation
    fun findFile(displayName: String): DocumentFile? {
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        return DocumentFile.fromSingleUri(context, Uri.parse("content://mock/playlist.m3u"))
    }
}

@Implements(className = "androidx.documentfile.provider.SingleDocumentFile")
class ShadowSingleDocumentFileSuccess {
    @Implementation
    fun delete(): Boolean {
        return true
    }
}

class MockDocumentProviderException : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        throw SecurityException("Mocked SecurityException")
    }
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

class MockDocumentsProviderSecurityException : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        throw SecurityException("Mocked SecurityException in call")
    }
}

class MockDocumentsProviderGenericException : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        throw RuntimeException("Mocked RuntimeException in call")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowSingleDocumentFileException::class])
class PlaylistServiceDeleteTest {

    @Test
    fun deletePlaylist_returnsFalseOnAllExceptions() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "test"
        }
        Robolectric.buildContentProvider(MockDocumentProviderException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://test/playlist.m3u")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri
        )

        assertFalse(result)
    }

    @Test
    fun deletePlaylist_returnsFalseOnFallbackException() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "test"
        }
        Robolectric.buildContentProvider(MockDocumentProviderException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://test/playlist.m3u")
        val treeUri = Uri.parse("content://test/tree")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri,
            "test_playlist",
            treeUri
        )

        assertFalse(result)
    }

    @Test
    fun deletePlaylist_catchesDocumentsContractSecurityException() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "documents_security_exception"
        }
        Robolectric.buildContentProvider(MockDocumentsProviderSecurityException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://documents_security_exception/playlist.m3u")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri
        )

        assertFalse(result)
    }

    @Test
    fun deletePlaylist_catchesDocumentsContractGenericException() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "documents_generic_exception"
        }
        Robolectric.buildContentProvider(MockDocumentsProviderGenericException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://documents_generic_exception/playlist.m3u")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri
        )

        assertFalse(result)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowTreeDocumentFileFallback::class, ShadowSingleDocumentFileSuccess::class])
class PlaylistServiceDeleteFallbackTest {

    @Test
    fun deletePlaylist_returnsTrueOnFallbackSuccess() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "test"
        }
        Robolectric.buildContentProvider(MockDocumentProviderException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://test/playlist.m3u")
        val treeUri = Uri.parse("content://mock/tree")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri,
            "test_playlist",
            treeUri
        )

        assertTrue(result)
    }
}

@Implements(className = "androidx.documentfile.provider.SingleDocumentFile")
class ShadowSingleDocumentFileFallbackException {
    companion object {
        var deleteCalled = false
    }

    @Implementation
    fun delete(): Boolean {
        deleteCalled = true
        throw RuntimeException("Mocked fallback exception")
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(shadows = [ShadowTreeDocumentFileFallback::class, ShadowSingleDocumentFileFallbackException::class])
class PlaylistServiceDeleteFallbackExceptionTest {

    @Before
    fun setUp() {
        ShadowSingleDocumentFileFallbackException.deleteCalled = false
    }

    @Test
    fun deletePlaylist_handlesExceptionInFallbackDelete() {
        val baseContext = ApplicationProvider.getApplicationContext<Context>()

        val providerInfo = ProviderInfo().apply {
            authority = "test"
        }
        Robolectric.buildContentProvider(MockDocumentProviderException::class.java).create(providerInfo).get()

        val uri = Uri.parse("content://test/playlist.m3u")
        val treeUri = Uri.parse("content://mock/tree")
        val service = PlaylistService()

        val result = service.deletePlaylist(
            baseContext,
            uri,
            "test_playlist",
            treeUri
        )

        assertFalse(result)
        assertTrue(ShadowSingleDocumentFileFallbackException.deleteCalled)
    }
}

/** Refuses deletes, and reports the document missing the way ExternalStorageProvider does. */
class MockDocumentsProviderMissingFile : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
        throw IllegalArgumentException(
            "Failed to determine if child of parent",
            java.io.FileNotFoundException("Missing file for primary:MMP-playlists/gone.m3u")
        )
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? =
        throw IllegalArgumentException(
            "Failed to determine if child of parent",
            java.io.FileNotFoundException("Missing file for primary:MMP-playlists/gone.m3u")
        )
}

/** Refuses deletes and queries with a permission error: the file may well still be there. */
class MockDocumentsProviderNoPermission : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
        throw SecurityException("No permission")
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? =
        throw SecurityException("No permission")
}

/** #539: deleting a playlist whose file was already removed outside the app. */
@RunWith(RobolectricTestRunner::class)
class PlaylistServiceDeleteMissingFileTest {

    @Test
    fun deletePlaylist_fileAlreadyGone_countsAsDeleted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.buildContentProvider(MockDocumentsProviderMissingFile::class.java)
            .create(ProviderInfo().apply { authority = "missing_file" }).get()

        val result = PlaylistService().deletePlaylist(context, Uri.parse("content://missing_file/gone.m3u"))

        assertTrue(result)
    }

    @Test
    fun deletePlaylist_permissionError_stillFails() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Robolectric.buildContentProvider(MockDocumentsProviderNoPermission::class.java)
            .create(ProviderInfo().apply { authority = "no_permission" }).get()

        val result = PlaylistService().deletePlaylist(context, Uri.parse("content://no_permission/kept.m3u"))

        assertFalse(result)
    }
}

/**
 * A tree provider like ExternalStorageProvider: deleting or querying a missing document fails
 * with a bare IllegalArgumentException (its cause lost across processes), and [children] is
 * what listing the tree root returns.
 */
class MockTreeProvider : ContentProvider() {
    companion object {
        var children: List<Pair<String, String>> = emptyList()
        var listingFails = false
        // When set, every document answers a query, whatever the listing says.
        var documentsAnswer = false
        // When set, every document query fails as a missing file does, so only the listing decides.
        var documentsFail = false
        // Parents of IDs that aren't path-style (no '/' to derive the parent from).
        var parents: Map<String, String> = emptyMap()
        val deleteCalls = mutableListOf<String?>()
    }
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (uri.lastPathSegment != "children") {
            // A listed document answers with its name; any other is missing.
            val id = android.provider.DocumentsContract.getDocumentId(uri)
            if (documentsFail || (!documentsAnswer && children.none { it.first == id })) {
                throw IllegalArgumentException("Failed to determine if $id is child of root")
            }
            return android.database.MatrixCursor(
                arrayOf(android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            ).apply { addRow(arrayOf(id.substringAfterLast('/'))) }
        }
        if (listingFails) throw SecurityException("No permission")
        val cursor = android.database.MatrixCursor(
            arrayOf(
                android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                android.provider.DocumentsContract.Document.COLUMN_MIME_TYPE
            )
        )
        val parent = android.provider.DocumentsContract.getDocumentId(uri)
        children.filter { (parents[it.first] ?: it.first.substringBeforeLast('/')) == parent }
            .forEach { cursor.addRow(arrayOf(it.first, it.second)) }
        return cursor
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? {
        deleteCalls += extras?.getParcelable<Uri>("uri")?.toString()
        throw IllegalArgumentException("Failed to determine if root/gone.m3u is child of root")
    }
}

/** #539 on a device: the playlist is a document inside the granted playlist folder tree. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaylistServiceDeleteMissingTreeFileTest {

    private val playlistUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
        android.provider.DocumentsContract.buildTreeDocumentUri("tree_test", "root"),
        "root/gone.m3u"
    )

    @Before
    fun setUp() {
        MockTreeProvider.listingFails = false
        MockTreeProvider.documentsAnswer = false
        MockTreeProvider.documentsFail = false
        MockTreeProvider.parents = emptyMap()
        Robolectric.buildContentProvider(MockTreeProvider::class.java)
            .create(ProviderInfo().apply { authority = "tree_test" }).get()
    }

    @Test
    fun deletePlaylist_absentFromItsFolder_countsAsDeleted() {
        MockTreeProvider.children = listOf(
            "root/other.m3u" to "audio/x-mpegurl",
            "root/sub" to android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
            "root/sub/more.m3u" to "audio/x-mpegurl"
        )

        assertTrue(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), playlistUri))
    }

    @Test
    fun deletePlaylist_stillListedInItsFolder_fails() {
        MockTreeProvider.children = listOf("root/gone.m3u" to "audio/x-mpegurl")

        assertFalse(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), playlistUri))
    }

    // Some providers answer a listing they can't really do with nothing; the document still
    // answering a query shows it is there.
    @Test
    fun deletePlaylist_emptyListingButDocumentAnswers_fails() {
        MockTreeProvider.children = emptyList()
        MockTreeProvider.documentsAnswer = true

        assertFalse(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), playlistUri))
    }

    private fun uriFor(id: String) = android.provider.DocumentsContract.buildDocumentUriUsingTree(
        android.provider.DocumentsContract.buildTreeDocumentUri("tree_test", "root"), id
    )

    // A playlist deeper in the tree: only its own folder decides, not the rest of the tree.
    @Test
    fun deletePlaylist_nested_absentFromItsFolder_countsAsDeleted() {
        MockTreeProvider.documentsFail = true
        MockTreeProvider.children = listOf(
            "root/other/more.m3u" to "audio/x-mpegurl",
            "root/sub/kept.m3u" to "audio/x-mpegurl"
        )

        assertTrue(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), uriFor("root/sub/more.m3u")))
    }

    @Test
    fun deletePlaylist_nested_stillListedInItsFolder_fails() {
        MockTreeProvider.documentsFail = true
        MockTreeProvider.children = listOf("root/sub/more.m3u" to "audio/x-mpegurl")

        assertFalse(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), uriFor("root/sub/more.m3u")))
    }

    // IDs that aren't paths: the tree is walked, into sub-folders.
    @Test
    fun deletePlaylist_opaqueId_foundInSubfolderByWalk_fails() {
        MockTreeProvider.documentsFail = true
        MockTreeProvider.children = listOf(
            "folder7" to android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
            "doc42" to "audio/x-mpegurl"
        )
        MockTreeProvider.parents = mapOf("folder7" to "root", "doc42" to "folder7")

        assertFalse(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), uriFor("doc42")))
    }

    @Test
    fun deletePlaylist_opaqueId_absentFromWholeTree_countsAsDeleted() {
        MockTreeProvider.documentsFail = true
        MockTreeProvider.children = listOf(
            "folder7" to android.provider.DocumentsContract.Document.MIME_TYPE_DIR,
            "doc9" to "audio/x-mpegurl"
        )
        MockTreeProvider.parents = mapOf("folder7" to "root", "doc9" to "folder7")

        assertTrue(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), uriFor("doc42")))
    }

    @Test
    fun deletePlaylist_folderCannotBeListed_fails() {
        MockTreeProvider.children = emptyList()
        MockTreeProvider.listingFails = true

        assertFalse(PlaylistService().deletePlaylist(ApplicationProvider.getApplicationContext(), playlistUri))
    }
}

/** Refuses deletes, and answers a query for the document with an empty result. */
class MockDocumentsProviderEmptyQuery : ContentProvider() {
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? =
        android.database.MatrixCursor(arrayOf(android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID))
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun call(method: String, arg: String?, extras: android.os.Bundle?): android.os.Bundle? =
        throw RuntimeException("Refused")
}

@RunWith(RobolectricTestRunner::class)
class PlaylistServiceDeleteEmptyQueryTest {

    // An empty answer may just be a provider that doesn't know the URI: not proof it's gone.
    @Test
    fun deletePlaylist_emptyQueryResult_stillFails() {
        Robolectric.buildContentProvider(MockDocumentsProviderEmptyQuery::class.java)
            .create(ProviderInfo().apply { authority = "empty_query" }).get()

        val result = PlaylistService().deletePlaylist(
            ApplicationProvider.getApplicationContext(),
            Uri.parse("content://empty_query/kept.m3u")
        )

        assertFalse(result)
    }
}

/** The name lookup must not delete a same-named file that isn't the playlist asked for. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaylistServiceDeleteFromTreeRootTest {

    private val treeUri = android.provider.DocumentsContract.buildTreeDocumentUri("tree_test", "root")

    @Before
    fun setUp() {
        MockTreeProvider.listingFails = false
        MockTreeProvider.documentsAnswer = false
        MockTreeProvider.documentsFail = false
        MockTreeProvider.parents = emptyMap()
        MockTreeProvider.deleteCalls.clear()
        MockTreeProvider.children = listOf("root/Rock.m3u" to "audio/x-mpegurl")
        Robolectric.buildContentProvider(MockTreeProvider::class.java)
            .create(ProviderInfo().apply { authority = "tree_test" }).get()
    }

    private fun root() = DocumentFile.fromTreeUri(ApplicationProvider.getApplicationContext(), treeUri)

    private fun docUri(id: String) = android.provider.DocumentsContract.buildDocumentUriUsingTree(treeUri, id)

    @Test
    fun deleteFromTreeRoot_differentDocument_isNotDeleted() {
        val result = PlaylistService().deleteFromTreeRoot(root(), "Rock.m3u", docUri("music/Rock.m3u"))

        assertFalse(result)
        assertTrue(MockTreeProvider.deleteCalls.isEmpty())
    }

    @Test
    fun deleteFromTreeRoot_sameDocument_isAttempted() {
        PlaylistService().deleteFromTreeRoot(root(), "Rock.m3u", docUri("root/Rock.m3u"))

        assertTrue(MockTreeProvider.deleteCalls.isNotEmpty())
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PlaylistServiceDeleteFromTreeRootPlainUriTest {

    // A plain (non-document) URI can't be confirmed as the file the name lookup found.
    @Test
    fun deleteFromTreeRoot_plainUri_isNotDeleted() {
        MockTreeProvider.listingFails = false
        MockTreeProvider.documentsAnswer = false
        MockTreeProvider.documentsFail = false
        MockTreeProvider.parents = emptyMap()
        MockTreeProvider.deleteCalls.clear()
        MockTreeProvider.children = listOf("root/Rock.m3u" to "audio/x-mpegurl")
        Robolectric.buildContentProvider(MockTreeProvider::class.java)
            .create(ProviderInfo().apply { authority = "tree_test" }).get()
        val root = DocumentFile.fromTreeUri(
            ApplicationProvider.getApplicationContext(),
            android.provider.DocumentsContract.buildTreeDocumentUri("tree_test", "root")
        )

        val result = PlaylistService().deleteFromTreeRoot(root, "Rock.m3u", Uri.parse("content://tree_test/Rock.m3u"))

        assertFalse(result)
        assertTrue(MockTreeProvider.deleteCalls.isEmpty())
    }
}
