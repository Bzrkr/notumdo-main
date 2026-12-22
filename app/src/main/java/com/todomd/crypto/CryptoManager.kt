package com.todomd.crypto

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

object CryptoManager {
    private const val MAGIC = 0x544D4431 // "TMD1"
    private const val ITERATIONS = 65536
    private const val KEY_LEN = 256
    private const val SALT_LEN = 16
    private const val IV_LEN = 12
    private const val TAG_LEN_BITS = 128

    private val secureRandom = SecureRandom()

    private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(passphrase, salt, ITERATIONS, KEY_LEN)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            val keyBytes = factory.generateSecret(spec).encoded
            SecretKeySpec(keyBytes, "AES")
        } finally {
            spec.clearPassword()
            passphrase.fill('\u0000')
        }
    }

    fun encrypt(plaintext: ByteArray, passphrase: String): ByteArray {
        if (passphrase.isBlank()) throw IllegalArgumentException("Пароль не может быть пустым")
        val salt = ByteArray(SALT_LEN).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LEN).also { secureRandom.nextBytes(it) }
        val key = deriveKey(passphrase.toCharArray(), salt)

        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_LEN_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext)

        val out = ByteArray(4 + SALT_LEN + IV_LEN + ciphertext.size)
        out[0] = (MAGIC ushr 24).toByte()
        out[1] = (MAGIC ushr 16).toByte()
        out[2] = (MAGIC ushr 8).toByte()
        out[3] = MAGIC.toByte()

        System.arraycopy(salt, 0, out, 4, SALT_LEN)
        System.arraycopy(iv, 0, out, 4 + SALT_LEN, IV_LEN)
        System.arraycopy(ciphertext, 0, out, 4 + SALT_LEN + IV_LEN, ciphertext.size)
        return out
    }

    fun decrypt(encrypted: ByteArray, passphrase: String): ByteArray {
        if (passphrase.isBlank()) throw IllegalArgumentException("Пароль не может быть пустым")
        val headerLen = 4 + SALT_LEN + IV_LEN
        if (encrypted.size < headerLen) {
            throw IllegalArgumentException("Данные повреждены или имеют неверный формат")
        }

        val magic = ((encrypted[0].toInt() and 0xFF) shl 24) or
            ((encrypted[1].toInt() and 0xFF) shl 16) or
            ((encrypted[2].toInt() and 0xFF) shl 8) or
            (encrypted[3].toInt() and 0xFF)

        if (magic != MAGIC) {
            throw IllegalArgumentException("Неверный заголовок зашифрованного файла")
        }

        val salt = ByteArray(SALT_LEN)
        val iv = ByteArray(IV_LEN)
        System.arraycopy(encrypted, 4, salt, 0, SALT_LEN)
        System.arraycopy(encrypted, 4 + SALT_LEN, iv, 0, IV_LEN)

        val cipherLen = encrypted.size - headerLen
        val key = deriveKey(passphrase.toCharArray(), salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_LEN_BITS, iv))
        return cipher.doFinal(encrypted, headerLen, cipherLen)
    }
}
