package com.acgurl.cucbell.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 校园卡 & 校园网加解密原语（对齐引擎 crypto.js）：
 * - 校园卡接口：AES-128-ECB/PKCS5Padding + RSA/ECB/PKCS1Padding（仅包裹随机 16 字节会话密钥）；
 * - 校园网登录：RSA/ECB/PKCS1Padding 加密登录密码；
 * - 仅使用 JVM/Android 标准库，支持纯 JVM 单元测试。
 */
object CampusCrypto {

    private const val AES_KEY_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
    private val secureRandom = SecureRandom()
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val PEM_BEGIN_REGEX = Regex("-----BEGIN [^-]+-----")
    private val PEM_END_REGEX = Regex("-----END [^-]+-----")
    private val WHITESPACE_REGEX = Regex("\\s+")

    data class SealedIdserial(
        val data: String,
        val aesKey: String,
    )

    fun randomAesKey(length: Int = 16): String {
        val sb = StringBuilder(length)
        repeat(length) {
            sb.append(AES_KEY_ALPHABET[secureRandom.nextInt(AES_KEY_ALPHABET.length)])
        }
        return sb.toString()
    }

    fun aesEcbEncryptBase64(plaintext: String, key: String): String {
        val keyBytes = key.toByteArray(StandardCharsets.UTF_8)
        require(keyBytes.size == 16) { "AES key 必须是 16 字节" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    fun aesEcbDecryptBase64(ciphertextBase64: String, key: String): String {
        val keyBytes = key.toByteArray(StandardCharsets.UTF_8)
        require(keyBytes.size == 16) { "AES key 必须是 16 字节" }
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"))
        val decoded = Base64.getMimeDecoder().decode(ciphertextBase64.trim())
        val decrypted = cipher.doFinal(decoded)
        return String(decrypted, StandardCharsets.UTF_8)
    }

    /**
     * 解析 PEM（SPKI `BEGIN PUBLIC KEY` 或 PKCS#1 `BEGIN RSA PUBLIC KEY`）或裸 Base64 公钥。
     */
    fun parseRsaPublicKey(rawKey: String): PublicKey {
        val normalized = rawKey
            .replace("\\/", "/")
            .replace("\\n", "\n")
            .trim()
        require(normalized.isNotEmpty()) { "RSA 公钥为空" }

        val isPkcs1Pem = normalized.contains("BEGIN RSA PUBLIC KEY", ignoreCase = true)
        val base64Body = normalized
            .replace(PEM_BEGIN_REGEX, "")
            .replace(PEM_END_REGEX, "")
            .replace(WHITESPACE_REGEX, "")

        require(base64Body.isNotEmpty()) { "RSA 公钥格式无效" }
        val der = Base64.getDecoder().decode(base64Body)
        val factory = KeyFactory.getInstance("RSA")

        if (!isPkcs1Pem) {
            runCatching {
                return factory.generatePublic(X509EncodedKeySpec(der))
            }
        }
        val spkiDer = wrapPkcs1PublicKeyToSpki(der)
        return factory.generatePublic(X509EncodedKeySpec(spkiDer))
    }

    fun rsaPkcs1EncryptBase64(message: String, publicKey: String): String {
        val key = parseRsaPublicKey(publicKey)
        val cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val encrypted = cipher.doFinal(message.toByteArray(StandardCharsets.UTF_8))
        return Base64.getEncoder().encodeToString(encrypted)
    }

    fun sealIdserial(idserial: String, publicKey: String): SealedIdserial {
        val aesKey = randomAesKey(16)
        val payload = buildJsonObject { put("idserial", idserial) }.toString()
        val data = aesEcbEncryptBase64(payload, aesKey)
        val encryptedKey = rsaPkcs1EncryptBase64(aesKey, publicKey)
        return SealedIdserial(data = data, aesKey = encryptedKey)
    }

    /**
     * 校园卡加密响应拆封（对齐 crypto.js unwrapCardEnvelope）：
     * 若外层 `data` 为长度大于 16 的字符串，前 16 位为 AES-ECB 密钥，后续为 Base64 密文。
     */
    fun unwrapCardEnvelope(root: JsonObject): JsonObject {
        val dataPrim = root["data"] as? JsonPrimitive ?: return root
        if (!dataPrim.isString) return root
        val raw = dataPrim.content
        if (raw.length <= 16) return root

        val plaintext = runCatching {
            aesEcbDecryptBase64(raw.substring(16), raw.substring(0, 16))
        }.getOrElse { err ->
            throw UpstreamException.UpstreamFailure("校园卡接口响应解密失败：${err.message ?: ""}".trim())
        }

        return runCatching {
            json.parseToJsonElement(plaintext).jsonObject
        }.getOrElse {
            throw UpstreamException.UpstreamFailure("校园卡接口解密后不是有效 JSON")
        }
    }

    /**
     * 将 PKCS#1 (`RSAPublicKey`) DER 包装为 X.509 `SubjectPublicKeyInfo` DER：
     * SEQUENCE { SEQUENCE { OID 1.2.840.113549.1.1.1, NULL }, BIT STRING(0x00 || pkcs1Der) }
     */
    private fun wrapPkcs1PublicKeyToSpki(pkcs1Der: ByteArray): ByteArray {
        val rsaOidWithNull = byteArrayOf(
            0x30, 0x0D,
            0x06, 0x09, 0x2A, 0x86.toByte(), 0x48, 0x86.toByte(), 0xF7.toByte(), 0x0D, 0x01, 0x01, 0x01,
            0x05, 0x00,
        )
        val bitStringBody = ByteArray(1 + pkcs1Der.size).apply {
            this[0] = 0x00
            System.arraycopy(pkcs1Der, 0, this, 1, pkcs1Der.size)
        }
        val bitString = derTlv(0x03, bitStringBody)
        val inner = ByteArrayOutputStream().apply {
            write(rsaOidWithNull)
            write(bitString)
        }.toByteArray()
        return derTlv(0x30, inner)
    }

    private fun derTlv(tag: Int, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(tag)
        val len = content.size
        if (len < 128) {
            out.write(len)
        } else {
            val lenBytes = mutableListOf<Byte>()
            var rem = len
            while (rem > 0) {
                lenBytes.add(0, (rem and 0xFF).toByte())
                rem = rem ushr 8
            }
            out.write(0x80 or lenBytes.size)
            out.write(lenBytes.toByteArray())
        }
        out.write(content)
        return out.toByteArray()
    }
}
