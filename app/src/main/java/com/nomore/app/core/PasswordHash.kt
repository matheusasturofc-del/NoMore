package com.nomore.app.core

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** PBKDF2: a senha em si nunca é gravada. */
object PasswordHash {
    private const val ITERATIONS = 150_000

    fun create(password: String): String {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        return "$ITERATIONS:${hex(salt)}:${hex(derive(password, salt, ITERATIONS))}"
    }

    fun verify(password: String, stored: String): Boolean {
        val (iterations, salt, hash) = stored.split(':').takeIf { it.size == 3 } ?: return false
        return MessageDigest.isEqual(derive(password, unhex(salt), iterations.toInt()), unhex(hash))
    }

    /** Espera após erros seguidos: 4 tentativas livres, depois 30 s dobrando até 1 h. */
    fun lockoutMillis(failures: Int): Long =
        if (failures < 5) 0 else minOf(30_000L shl minOf(failures - 5, 10), 3_600_000L)

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
