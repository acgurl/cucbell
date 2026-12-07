package com.acgurl.cucbell.net

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 深澜校园网账密硬件加密仓库：
 * - 生产环境通过 [AndroidKeystoreCipherProvider]（AES-256-GCM）加密后写入独立 DataStore；
 * - [savedState] 仅对外暴露是否存在凭据与脱敏/展示用账号，绝不在响应式流或日志中暴露明文密码；
 * - 解密或反序列化失败时自动清理损坏密文并恢复空态。
 */
class InetCredentialStore(
    private val persistence: Persistence,
    private val cipher: CipherProvider,
) {

    @Serializable
    data class InetCredentials(
        val username: String,
        val password: String,
    )

    data class SavedState(
        val hasCredentials: Boolean = false,
        val username: String? = null,
    )

    interface Persistence {
        suspend fun load(): String?
        suspend fun save(value: String?)
    }

    interface CipherProvider {
        fun encrypt(plaintext: ByteArray): ByteArray
        fun decrypt(ciphertext: ByteArray): ByteArray
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val mutex = Mutex()

    @Volatile
    private var loaded = false
    private var cached: InetCredentials? = null

    private val _savedState = MutableStateFlow(SavedState())
    val savedState: StateFlow<SavedState> = _savedState.asStateFlow()

    suspend fun ensureLoaded() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return@withLock
            val raw = runCatching { persistence.load() }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val parsed = runCatching {
                    val encryptedBytes = Base64.getDecoder().decode(raw)
                    val plainBytes = cipher.decrypt(encryptedBytes)
                    val decoded = json.decodeFromString<InetCredentials>(
                        String(plainBytes, StandardCharsets.UTF_8),
                    )
                    decoded.takeIf { it.username.isNotBlank() && it.password.isNotEmpty() }
                }.getOrNull()

                if (parsed != null) {
                    cached = parsed
                    _savedState.value = SavedState(hasCredentials = true, username = parsed.username)
                } else {
                    cached = null
                    _savedState.value = SavedState()
                    runCatching { persistence.save(null) }
                }
            } else {
                cached = null
                _savedState.value = SavedState()
            }
            loaded = true
        }
    }

    suspend fun load(): InetCredentials? {
        ensureLoaded()
        return mutex.withLock { cached }
    }

    suspend fun hasSavedCredentials(): Boolean = load() != null

    suspend fun save(username: String, password: String) {
        val cleanUser = username.trim()
        require(cleanUser.isNotEmpty()) { "校园网账号不能为空" }
        require(password.isNotEmpty()) { "校园网密码不能为空" }

        mutex.withLock {
            val creds = InetCredentials(username = cleanUser, password = password)
            val plainBytes = json.encodeToString(creds).toByteArray(StandardCharsets.UTF_8)
            val encryptedBytes = cipher.encrypt(plainBytes)
            val encoded = Base64.getEncoder().encodeToString(encryptedBytes)
            persistence.save(encoded)
            cached = creds
            _savedState.value = SavedState(hasCredentials = true, username = cleanUser)
            loaded = true
        }
    }

    suspend fun clear() {
        mutex.withLock {
            cached = null
            _savedState.value = SavedState()
            persistence.save(null)
            loaded = true
        }
    }
}

/**
 * Android Keystore AES-256-GCM 加解密提供器：
 * 密文编码格式为 `[1-byte ivLen][ivBytes][gcmCiphertextWithTag]`。
 */
class AndroidKeystoreCipherProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) : InetCredentialStore.CipherProvider, CookieStore.CipherProvider {

    override fun encrypt(plaintext: ByteArray): ByteArray {
        return try {
            encryptWithKey(getOrCreateKey(), plaintext)
        } catch (_: Exception) {
            deleteKeyQuietly()
            encryptWithKey(getOrCreateKey(), plaintext)
        }
    }

    override fun decrypt(ciphertext: ByteArray): ByteArray {
        require(ciphertext.size > 2) { "密文长度无效" }
        val ivLen = ciphertext[0].toInt() and 0xFF
        require(ivLen in 12..16) { "IV 长度无效" }
        require(ciphertext.size > 1 + ivLen + GCM_TAG_BYTES) { "密文数据不完整" }

        val iv = ciphertext.copyOfRange(1, 1 + ivLen)
        val payload = ciphertext.copyOfRange(1 + ivLen, ciphertext.size)
        val key = getExistingKey() ?: error("Keystore 密钥不存在")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(payload)
    }

    private fun encryptWithKey(key: SecretKey, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        require(iv != null && iv.size in 12..16) { "生成的 IV 无效" }
        val encrypted = cipher.doFinal(plaintext)
        return ByteArray(1 + iv.size + encrypted.size).apply {
            this[0] = iv.size.toByte()
            System.arraycopy(iv, 0, this, 1, iv.size)
            System.arraycopy(encrypted, 0, this, 1 + iv.size, encrypted.size)
        }
    }

    private fun getExistingKey(): SecretKey? {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return keyStore.getKey(keyAlias, null) as? SecretKey
    }

    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun deleteKeyQuietly() {
        runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(keyAlias)) {
                keyStore.deleteEntry(keyAlias)
            }
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEFAULT_KEY_ALIAS = "cucbell_inet_credentials_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val GCM_TAG_BYTES = 16
    }
}

private val Context.inetCredentialDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "cucbell_inet_credentials",
)

class DataStoreInetCredentialPersistence(context: Context) : InetCredentialStore.Persistence {
    private val dataStore = context.applicationContext.inetCredentialDataStore
    private val key = stringPreferencesKey("sealed_credentials_b64")

    override suspend fun load(): String? = dataStore.data.first()[key]

    override suspend fun save(value: String?) {
        dataStore.edit { prefs ->
            if (value.isNullOrBlank()) {
                prefs.remove(key)
            } else {
                prefs[key] = value
            }
        }
    }
}
