package com.tablotoolbox.signal

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores Tablo access tokens encrypted with an AES key held by Android Keystore.
 * The Tablo password is never written to disk.
 */
object CredentialStore {
    private const val KEY_ALIAS = "tablo.signal.toolbox.tokens"
    private const val FILE_NAME = "tablo_session.bin"

    fun save(context: Context, session: TabloSession) {
        val json = JSONObject().apply {
            put("email", session.email)
            put("accountToken", session.accountToken)
            put("tokenType", session.tokenType)
            put("lighthouseToken", session.lighthouseToken)
            put("localUrl", session.localUrl)
            put("serverId", session.serverId)
            put("deviceName", session.deviceName)
            put("profileId", session.profileId)
            put("clientId", session.clientId)
        }.toString().toByteArray(Charsets.UTF_8)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(json)
        val iv = cipher.iv
        val out = ByteArray(1 + iv.size + encrypted.size)
        out[0] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(encrypted, 0, out, 1 + iv.size, encrypted.size)
        File(context.filesDir, FILE_NAME).writeBytes(out)
    }

    fun load(context: Context): TabloSession? {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return null
        return try {
            val bytes = file.readBytes()
            if (bytes.isEmpty()) return null
            val ivLength = bytes[0].toInt() and 0xff
            if (ivLength !in 12..16 || bytes.size <= 1 + ivLength) return null
            val iv = bytes.copyOfRange(1, 1 + ivLength)
            val encrypted = bytes.copyOfRange(1 + ivLength, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val json = JSONObject(String(cipher.doFinal(encrypted), Charsets.UTF_8))
            TabloSession(
                email = json.optString("email"),
                accountToken = json.getString("accountToken"),
                tokenType = json.optString("tokenType", "Bearer"),
                lighthouseToken = json.getString("lighthouseToken"),
                localUrl = json.getString("localUrl"),
                serverId = json.getString("serverId"),
                deviceName = json.optString("deviceName", "Tablo"),
                profileId = json.optString("profileId"),
                clientId = json.getString("clientId")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clear(context: Context) {
        File(context.filesDir, FILE_NAME).delete()
        try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            keyStore.deleteEntry(KEY_ALIAS)
        } catch (_: Exception) {
            // Nothing to clear.
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
