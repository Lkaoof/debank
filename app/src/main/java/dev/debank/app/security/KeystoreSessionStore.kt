package dev.debank.app.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import dev.debank.core.auth.SessionState
import dev.debank.core.auth.SessionStore
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Stores the session as AES-256-GCM ciphertext in `filesDir/session.bin`.
 * The key lives in the Android Keystore and never leaves it.
 */
class KeystoreSessionStore(private val context: Context) : SessionStore {
    private val dir: File = context.applicationContext.filesDir
    private val file: File = File(dir, FILE_NAME)
    private val tempFile: File = File(dir, "$FILE_NAME.tmp")
    private val mutex = Mutex()

    @Volatile
    private var cachedKey: SecretKey? = null

    override suspend fun load(): SessionState? = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                if (!file.exists()) {
                    deleteQuietly(tempFile)
                    return@withContext freshDeviceState()
                }
                val encrypted = file.readBytes()
                val plaintext = decrypt(encrypted)
                SessionState.fromStorageJson(String(plaintext, Charsets.UTF_8))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!isInvalidStoredSession(e)) {
                    // Transient Keystore/provider/file errors must not destroy the device
                    // identity or force a fresh login on the next launch.
                    throw e
                }
                deleteQuietly(file)
                deleteQuietly(tempFile)
                deleteAliasQuietly()
                freshDeviceState()
            }
        }
    }

    private fun isInvalidStoredSession(error: Exception): Boolean =
        error is IllegalArgumentException ||
            error is AEADBadTagException ||
            error is BadPaddingException ||
            error is KeyPermanentlyInvalidatedException ||
            error is MissingSessionKeyException

    override suspend fun save(state: SessionState) {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val plaintext = state.toStorageJson().toByteArray(Charsets.UTF_8)
                val encrypted = encrypt(plaintext)
                writeAtomically(encrypted)
            }
        }
    }

    override suspend fun clear() {
        mutex.withLock {
            withContext(Dispatchers.IO) {
                deleteQuietly(file)
                deleteQuietly(tempFile)
                deleteAliasQuietly()
            }
        }
    }

    /**
     * A fresh install (or a session cleared by logout) gets one stable device
     * identity persisted before login, so failed login attempts do not rotate it.
     */
    private fun freshDeviceState(): SessionState {
        val state = SessionState.newDevice()
        try {
            val plaintext = state.toStorageJson().toByteArray(Charsets.UTF_8)
            writeAtomically(encrypt(plaintext))
        } catch (_: Exception) {
        }
        return state
    }

    private fun encrypt(plaintext: ByteArray): ByteArray {
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        check(iv.size == IV_SIZE) { "unexpected GCM IV length" }
        cipher.updateAAD(AAD)
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(MAGIC.size + iv.size + ciphertext.size).also { out ->
            MAGIC.copyInto(out, 0)
            iv.copyInto(out, MAGIC.size)
            ciphertext.copyInto(out, MAGIC.size + iv.size)
        }
    }

    private fun decrypt(bytes: ByteArray): ByteArray {
        if (bytes.size < MAGIC.size + IV_SIZE + TAG_SIZE) {
            throw IllegalArgumentException("encrypted session is truncated")
        }
        for (i in MAGIC.indices) {
            if (bytes[i] != MAGIC[i]) {
                throw IllegalArgumentException("encrypted session has bad magic")
            }
        }
        val iv = bytes.copyOfRange(MAGIC.size, MAGIC.size + IV_SIZE)
        val ciphertext = bytes.copyOfRange(MAGIC.size + IV_SIZE, bytes.size)
        val key = getKeyForDecrypt()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        cipher.updateAAD(AAD)
        return cipher.doFinal(ciphertext)
    }

    private fun getKeyForDecrypt(): SecretKey {
        cachedKey?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = keyStore.getKey(ALIAS, null) as? SecretKey
            ?: throw MissingSessionKeyException()
        cachedKey = key
        return key
    }

    private fun getOrCreateKey(): SecretKey {
        cachedKey?.let { return it }
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(ALIAS, null) as? SecretKey
        if (existing != null) {
            cachedKey = existing
            return existing
        }
        // Prefer StrongBox when the device has it (API 28+); EMUI/TEE-only devices
        // reject the request, so fall back to the normal Android Keystore.
        val created = try {
            generateKey(strongBox = true)
        } catch (_: Exception) {
            generateKey(strongBox = false)
        }
        cachedKey = created
        return created
    }

    private fun generateKey(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_SIZE_BITS)
            .setRandomizedEncryptionRequired(true)
            .setUnlockedDeviceRequired(true)
        if (strongBox) {
            builder.setIsStrongBoxBacked(true)
        }
        generator.init(builder.build())
        return generator.generateKey()
    }

    private fun writeAtomically(bytes: ByteArray) {
        if (!dir.exists()) {
            dir.mkdirs()
        }
        try {
            FileOutputStream(tempFile).use { out ->
                out.write(bytes)
                out.flush()
                out.fd.sync()
            }
            try {
                Files.move(
                    tempFile.toPath(),
                    file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tempFile.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            deleteQuietly(tempFile)
            throw e
        }
    }

    private fun deleteAliasQuietly() {
        cachedKey = null
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (keyStore.containsAlias(ALIAS)) {
                keyStore.deleteEntry(ALIAS)
            }
        } catch (_: Exception) {
        }
    }

    private fun deleteQuietly(target: File) {
        try {
            if (target.exists()) {
                target.delete()
            }
        } catch (_: Exception) {
        }
    }

    private companion object {
        const val FILE_NAME = "session.bin"
        const val ALIAS = "debank.session.v1"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val IV_SIZE = 12
        const val TAG_BITS = 128
        const val TAG_SIZE = TAG_BITS / 8
        val MAGIC = byteArrayOf('D'.code.toByte(), 'B'.code.toByte(), 'K'.code.toByte(), '1'.code.toByte())
        val AAD = "debank.session.v1".toByteArray(Charsets.UTF_8)
    }

    private class MissingSessionKeyException : Exception("session key is missing")
}
