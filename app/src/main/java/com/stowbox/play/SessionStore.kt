// SPDX-License-Identifier: GPL-3.0-or-later
package com.stowbox.play

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.aurora.gplayapi.session.AuthenticatedSession
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The Play sessions (one per device profile), which hold the account's tokens. They are kept
 * only encrypted, with an AES-GCM key that never leaves the Android Keystore, in an app-private
 * file. Nothing here is logged.
 */
class SessionStore(context: Context) {
    private val file = File(context.filesDir, "play_sessions.bin")
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = MapSerializer(String.serializer(), AuthenticatedSession.serializer())

    /** Profile id → session; empty if none is stored. Throws [IOException] if the file can't be decrypted. */
    fun load(): Map<String, AuthenticatedSession> {
        if (!file.exists()) return emptyMap()
        val bytes = file.readBytes()
        if (bytes.size <= IV_SIZE) throw IOException("The stored Play sign-in is damaged; sign in again")
        val plain = try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, IV_SIZE))
            cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE)
        } catch (e: GeneralSecurityException) {
            throw IOException("The stored Play sign-in can't be decrypted (${e.javaClass.simpleName}); sign in again", e)
        }
        return try {
            json.decodeFromString(serializer, plain.decodeToString())
        } catch (e: SerializationException) {
            throw IOException("The stored Play sign-in is from an incompatible version; sign in again", e)
        }
    }

    fun save(sessions: Map<String, AuthenticatedSession>) {
        val cipher = Cipher.getInstance(TRANSFORM)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val out = cipher.iv + cipher.doFinal(json.encodeToString(serializer, sessions).encodeToByteArray())
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(file)) throw IOException("Couldn't store the Play sign-in")
    }

    /** Sign out: the file and the key go. */
    fun clear() {
        file.delete()
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (ks.containsAlias(ALIAS)) ks.deleteEntry(ALIAS)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "play_session"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
    }
}
