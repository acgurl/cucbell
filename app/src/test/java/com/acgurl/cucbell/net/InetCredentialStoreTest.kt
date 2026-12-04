package com.acgurl.cucbell.net

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets

class InetCredentialStoreTest {

    private class MemoryPersistence(var stored: String? = null) : InetCredentialStore.Persistence {
        override suspend fun load(): String? = stored
        override suspend fun save(value: String?) {
            stored = value
        }
    }

    private class XorCipherProvider(private val secret: Byte = 0x5A) : InetCredentialStore.CipherProvider {
        override fun encrypt(plaintext: ByteArray): ByteArray =
            ByteArray(plaintext.size) { i -> (plaintext[i].toInt() xor secret.toInt()).toByte() }

        override fun decrypt(ciphertext: ByteArray): ByteArray =
            ByteArray(ciphertext.size) { i -> (ciphertext[i].toInt() xor secret.toInt()).toByte() }
    }

    @Test
    fun `save persists ciphertext rather than plaintext and reloads across instances`() = runTest {
        val persistence = MemoryPersistence()
        val cipher = XorCipherProvider()
        val store1 = InetCredentialStore(persistence, cipher)

        store1.save(" 202600000001 ", "MySecretPass!123")
        val rawPersisted = persistence.stored
        assertNotNull(rawPersisted)
        assertFalse(rawPersisted!!.contains("202600000001"))
        assertFalse(rawPersisted.contains("MySecretPass!123"))
        assertTrue(store1.savedState.value.hasCredentials)
        assertEquals("202600000001", store1.savedState.value.username)

        val store2 = InetCredentialStore(persistence, cipher)
        val loaded = store2.load()
        assertEquals(InetCredentialStore.InetCredentials("202600000001", "MySecretPass!123"), loaded)
        assertTrue(store2.savedState.value.hasCredentials)
        assertEquals("202600000001", store2.savedState.value.username)
    }

    @Test
    fun `corrupted ciphertext or decryption failure clears storage gracefully`() = runTest {
        val persistence = MemoryPersistence(stored = "not-valid-base64!!!")
        val throwingCipher = object : InetCredentialStore.CipherProvider {
            override fun encrypt(plaintext: ByteArray): ByteArray = plaintext
            override fun decrypt(ciphertext: ByteArray): ByteArray {
                error("Key invalidated")
            }
        }
        val store = InetCredentialStore(persistence, throwingCipher)

        assertNull(store.load())
        assertFalse(store.hasSavedCredentials())
        assertFalse(store.savedState.value.hasCredentials)
        assertNull(store.savedState.value.username)
        assertNull(persistence.stored)
    }

    @Test
    fun `invalid json payload after decryption is also cleared`() = runTest {
        val cipher = XorCipherProvider()
        val garbageEncoded = java.util.Base64.getEncoder().encodeToString(
            cipher.encrypt("{broken json".toByteArray(StandardCharsets.UTF_8)),
        )
        val persistence = MemoryPersistence(stored = garbageEncoded)
        val store = InetCredentialStore(persistence, cipher)

        assertNull(store.load())
        assertNull(persistence.stored)
        assertFalse(store.savedState.value.hasCredentials)
    }

    @Test
    fun `clear removes cached and persisted credentials`() = runTest {
        val persistence = MemoryPersistence()
        val store = InetCredentialStore(persistence, XorCipherProvider())

        store.save("202600000001", "secret")
        assertTrue(store.hasSavedCredentials())

        store.clear()
        assertFalse(store.hasSavedCredentials())
        assertNull(store.load())
        assertNull(persistence.stored)
        assertFalse(store.savedState.value.hasCredentials)
        assertNull(store.savedState.value.username)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `save rejects blank username`() = runTest {
        val store = InetCredentialStore(MemoryPersistence(), XorCipherProvider())
        store.save("   ", "secret")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `save rejects empty password`() = runTest {
        val store = InetCredentialStore(MemoryPersistence(), XorCipherProvider())
        store.save("202600000001", "")
    }
}
