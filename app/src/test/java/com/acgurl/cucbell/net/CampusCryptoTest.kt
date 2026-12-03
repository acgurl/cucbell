package com.acgurl.cucbell.net

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.KeyPairGenerator
import java.util.Base64
import javax.crypto.Cipher

class CampusCryptoTest {

    @Test
    fun `aesEcbEncryptBase64 and aesEcbDecryptBase64 round trip`() {
        val key = "A1b2C3d4E5f6G7h8"
        val plaintext = """{"idserial":"202600000001","hello":"中传"}"""
        val encrypted = CampusCrypto.aesEcbEncryptBase64(plaintext, key)
        val decrypted = CampusCrypto.aesEcbDecryptBase64(encrypted, key)
        assertEquals(plaintext, decrypted)
    }

    @Test
    fun `rsaPkcs1EncryptBase64 works with SPKI PEM and decrypts with private key`() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val spkiBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)
        val pem = "-----BEGIN PUBLIC KEY-----\n$spkiBase64\n-----END PUBLIC KEY-----"

        val secret = "TestPassword#123"
        val cipherBase64 = CampusCrypto.rsaPkcs1EncryptBase64(secret, pem)

        val decryptCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.DECRYPT_MODE, keyPair.private)
        }
        val plain = String(decryptCipher.doFinal(Base64.getDecoder().decode(cipherBase64)), StandardCharsets.UTF_8)
        assertEquals(secret, plain)
    }

    @Test
    fun `rsaPkcs1EncryptBase64 works with PKCS1 BEGIN RSA PUBLIC KEY format`() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val spki = keyPair.public.encoded
        // Strip SPKI header (24 bytes for 1024-bit RSA when ASN.1 BIT STRING length fits cleanly, parse via inner BIT STRING)
        val pkcs1 = extractPkcs1FromSpki(spki)
        val pkcs1Pem = "-----BEGIN RSA PUBLIC KEY-----\n" +
            Base64.getEncoder().encodeToString(pkcs1) +
            "\n-----END RSA PUBLIC KEY-----"

        val cipherBase64 = CampusCrypto.rsaPkcs1EncryptBase64("NetPass999", pkcs1Pem)
        val decryptCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.DECRYPT_MODE, keyPair.private)
        }
        val plain = String(decryptCipher.doFinal(Base64.getDecoder().decode(cipherBase64)), StandardCharsets.UTF_8)
        assertEquals("NetPass999", plain)
    }

    @Test
    fun `sealIdserial encrypts idserial with random 16-byte AES key wrapped by RSA`() {
        val keyPair = KeyPairGenerator.getInstance("RSA").apply { initialize(1024) }.generateKeyPair()
        val pubBase64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        val sealed = CampusCrypto.sealIdserial("202600000001", pubBase64)

        val decryptCipher = Cipher.getInstance("RSA/ECB/PKCS1Padding").apply {
            init(Cipher.DECRYPT_MODE, keyPair.private)
        }
        val recoveredAesKey = String(
            decryptCipher.doFinal(Base64.getDecoder().decode(sealed.aesKey)),
            StandardCharsets.UTF_8,
        )
        assertEquals(16, recoveredAesKey.length)

        val payloadJson = CampusCrypto.aesEcbDecryptBase64(sealed.data, recoveredAesKey)
        val obj = Json.parseToJsonElement(payloadJson).jsonObject
        assertEquals("202600000001", obj["idserial"]?.jsonPrimitive?.content)
    }

    @Test
    fun `unwrapCardEnvelope decrypts AES prefixed data string and passes plain JSON through`() {
        val plainObj = buildJsonObject {
            put("success", true)
            put("message", "ok")
        }
        assertEquals(plainObj, CampusCrypto.unwrapCardEnvelope(plainObj))

        val aesKey = "1234567890abcdef"
        val innerJson = """{"success":true,"resultData":{"balance":2550}}"""
        val encrypted = CampusCrypto.aesEcbEncryptBase64(innerJson, aesKey)
        val envelope = buildJsonObject {
            put("data", JsonPrimitive("$aesKey$encrypted"))
        }
        val unwrapped = CampusCrypto.unwrapCardEnvelope(envelope)
        assertTrue(unwrapped["success"]?.jsonPrimitive?.content == "true")
        assertEquals(
            "2550",
            unwrapped["resultData"]?.jsonObject?.get("balance")?.jsonPrimitive?.content,
        )
    }

    private fun extractPkcs1FromSpki(spki: ByteArray): ByteArray {
        // Locate BIT STRING (tag 0x03) after outer SEQUENCE and AlgorithmIdentifier SEQUENCE
        var idx = 0
        require(spki[idx++] == 0x30.toByte())
        idx += lengthFieldSize(spki, idx)
        require(spki[idx++] == 0x30.toByte())
        val algLen = readLength(spki, idx)
        idx += lengthFieldSize(spki, idx) + algLen
        require(spki[idx++] == 0x03.toByte())
        val bitLen = readLength(spki, idx)
        idx += lengthFieldSize(spki, idx)
        require(spki[idx++] == 0x00.toByte()) // unused bits = 0
        return spki.copyOfRange(idx, idx + bitLen - 1)
    }

    private fun readLength(bytes: ByteArray, offset: Int): Int {
        val first = bytes[offset].toInt() and 0xFF
        if (first < 0x80) return first
        val count = first and 0x7F
        var len = 0
        for (i in 1..count) {
            len = (len shl 8) or (bytes[offset + i].toInt() and 0xFF)
        }
        return len
    }

    private fun lengthFieldSize(bytes: ByteArray, offset: Int): Int {
        val first = bytes[offset].toInt() and 0xFF
        return if (first < 0x80) 1 else 1 + (first and 0x7F)
    }
}
