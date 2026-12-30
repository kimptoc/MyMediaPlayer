package com.example.mymediaplayer.shared

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [EncryptedPrefsManagerTest.ShadowEncryptedSharedPreferences::class, EncryptedPrefsManagerTest.ShadowMasterKeyBuilder::class])
class EncryptedPrefsManagerTest {

    @Implements(androidx.security.crypto.EncryptedSharedPreferences::class)
    class ShadowEncryptedSharedPreferences {
        companion object {
            var throwGeneralSecurityException = false
            var throwIOException = false
            var throwException = false

            @Implementation
            @JvmStatic
            fun create(
                context: Context,
                fileName: String,
                masterKey: androidx.security.crypto.MasterKey,
                prefKeyEncryptionScheme: androidx.security.crypto.EncryptedSharedPreferences.PrefKeyEncryptionScheme,
                prefValueEncryptionScheme: androidx.security.crypto.EncryptedSharedPreferences.PrefValueEncryptionScheme
            ): SharedPreferences {
                if (throwGeneralSecurityException) {
                    throw java.security.GeneralSecurityException("Mocked GeneralSecurityException")
                }
                if (throwIOException) {
                    throw java.io.IOException("Mocked IOException")
                }
                if (throwException) {
                    throw java.lang.Exception("Mocked Exception")
                }
                return context.getSharedPreferences(fileName + java.util.UUID.randomUUID().toString(), Context.MODE_PRIVATE)
            }
        }
    }

    @Implements(androidx.security.crypto.MasterKey.Builder::class)
    class ShadowMasterKeyBuilder {
        companion object {
            var throwGeneralSecurityException = false
            var throwIOException = false
            var throwException = false
        }

        @org.robolectric.annotation.RealObject
        lateinit var realObject: androidx.security.crypto.MasterKey.Builder

        @Implementation
        fun setKeyScheme(keyScheme: androidx.security.crypto.MasterKey.KeyScheme): androidx.security.crypto.MasterKey.Builder {
             return realObject
        }

        @Implementation
        fun build(): androidx.security.crypto.MasterKey {
            if (throwGeneralSecurityException) {
                throw java.security.GeneralSecurityException("Mocked GeneralSecurityException")
            }
            if (throwIOException) {
                throw java.io.IOException("Mocked IOException")
            }
            if (throwException) {
                throw java.lang.Exception("Mocked Exception")
            }

            val cls = androidx.security.crypto.MasterKey::class.java
            val constructor = cls.declaredConstructors.firstOrNull { it.parameterTypes.size == 2 }
                 ?: error("Expected 2-param MasterKey constructor, found: ${cls.declaredConstructors.map { it.parameterTypes.size }}")
            constructor.isAccessible = true

            val params = constructor.parameterTypes
            val constructorArgs = params.map { type ->
                when (type) {
                    String::class.java -> "test_alias"
                    Context::class.java -> ApplicationProvider.getApplicationContext<Context>()
                    else -> KeyGenParameterSpec.Builder("test_alias", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).build()
                }
            }.toTypedArray()

            return constructor.newInstance(*constructorArgs) as androidx.security.crypto.MasterKey
        }
    }

    // Afterwards too: other test classes use these shadows, and would fail with the last test's error.
    @Before
    @After
    fun reset() {
        EncryptedPrefsManager.clearCacheForTesting()
        ShadowEncryptedSharedPreferences.throwGeneralSecurityException = false
        ShadowEncryptedSharedPreferences.throwIOException = false
        ShadowEncryptedSharedPreferences.throwException = false
        ShadowMasterKeyBuilder.throwGeneralSecurityException = false
        ShadowMasterKeyBuilder.throwIOException = false
        ShadowMasterKeyBuilder.throwException = false
    }

    @Test
    fun testCreateOrGet_masterKeyThrowsException() {
        ShadowMasterKeyBuilder.throwException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_master_exception_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_masterKeyThrowsGeneralSecurityException() {
        ShadowMasterKeyBuilder.throwGeneralSecurityException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_master_sec_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_masterKeyThrowsIOException() {
        ShadowMasterKeyBuilder.throwIOException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_master_io_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_throwsException() {
        ShadowEncryptedSharedPreferences.throwException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_exception_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_throwsGeneralSecurityException() {
        ShadowEncryptedSharedPreferences.throwGeneralSecurityException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_sec_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_throwsIOException() {
        ShadowEncryptedSharedPreferences.throwIOException = true
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_io_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet_cachesFailures() {
        ShadowEncryptedSharedPreferences.throwIOException = true
        val context = ApplicationProvider.getApplicationContext<Context>()

        // First attempt fails and caches the failure
        var prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_cache_fail")
        org.junit.Assert.assertNull(prefs)

        // Reset the flag so create() would succeed if called
        ShadowEncryptedSharedPreferences.throwIOException = false

        // Second attempt should return null immediately without calling create()
        prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs_cache_fail")
        org.junit.Assert.assertNull(prefs)
    }

    @Test
    fun testCreateOrGet() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = EncryptedPrefsManager.createOrGet(context, "test_prefs")
        assertNotNull(prefs)

        val prefs2 = EncryptedPrefsManager.createOrGet(context, "test_prefs")
        assertSame(prefs, prefs2)
    }

    @Test
    fun testDifferentFilesYieldDifferentInstances() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs1 = EncryptedPrefsManager.createOrGet(context, "test_prefs_1")
        val prefs2 = EncryptedPrefsManager.createOrGet(context, "test_prefs_2")

        assertNotSame(prefs1, prefs2)
    }

    @Test
    fun testClearCache() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        EncryptedPrefsManager.createOrGet(context, "test_prefs")

        EncryptedPrefsManager.clearCacheForTesting()

        // Verify the internal prefsInstances map is actually cleared
        val field = EncryptedPrefsManager::class.java.getDeclaredField("prefsInstances")
        field.isAccessible = true
        val map = field.get(EncryptedPrefsManager) as Map<*, *>

        // Verify the internal failedFileNames set is actually cleared
        val failedField = EncryptedPrefsManager::class.java.getDeclaredField("failedFileNames")
        failedField.isAccessible = true
        val failedSet = failedField.get(EncryptedPrefsManager) as Set<*>

        assertTrue(map.isEmpty())
        assertTrue(failedSet.isEmpty())
    }

    @Test
    fun testCreateOrGet_failedFileNames_populated() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fileName = "test_failed_prefs_file"

        // Trigger IOException on creation
        ShadowEncryptedSharedPreferences.throwIOException = true

        // Attempting to create should return null
        val result1 = EncryptedPrefsManager.createOrGet(context, fileName)
        org.junit.Assert.assertNull(result1)

        // Retrieve failedFileNames field via reflection
        val failedField = EncryptedPrefsManager::class.java.getDeclaredField("failedFileNames")
        failedField.isAccessible = true
        val failedSet = failedField.get(EncryptedPrefsManager) as Set<*>

        // Verify it contains our fileName
        assertTrue(failedSet.contains(fileName))

        // Reset the IOException flag so creation would normally succeed
        ShadowEncryptedSharedPreferences.throwIOException = false

        // Attempting to create again should still return null because the filename is cached as failed
        val result2 = EncryptedPrefsManager.createOrGet(context, fileName)
        org.junit.Assert.assertNull(result2)

        // Clear cache and verify it is removed
        EncryptedPrefsManager.clearCacheForTesting()
        assertTrue(failedSet.isEmpty())
    }

    @Test
    fun testPutAndGet() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = requireNotNull(EncryptedPrefsManager.createOrGet(context, "test_prefs"))

        prefs.edit().putString("key", "value").commit()
        assertEquals("value", prefs.getString("key", null))
    }
}
