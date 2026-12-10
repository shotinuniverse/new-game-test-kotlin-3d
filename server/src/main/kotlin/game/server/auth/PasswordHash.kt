package game.server.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Пароли в базе: PBKDF2-HMAC-SHA256 с случайной солью. Строка хэша —
 * `pbkdf2_sha256$<итерации>$<соль>$<ключ>`, соль и ключ в Base64.
 */
object PasswordHash {
    // Медленная функция — подбор пароля по украденной базе стоит дорого
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 210_000
    private const val KEY_BITS = 256
    private const val FORMAT = "pbkdf2_sha256"
    private const val SEPARATOR = "$"

    private val random = SecureRandom()

    fun hash(password: String): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val key = derive(password, salt, ITERATIONS)
        return FORMAT + SEPARATOR + ITERATIONS + SEPARATOR + encode(salt) + SEPARATOR + encode(key)
    }

    /** Пароль подходит к сохранённому хэшу. Строка другого формата (старые записи, гости) не подходит никогда. */
    fun verify(password: String, stored: String): Boolean {
        val parts = stored.split(SEPARATOR)
        if (parts.size != 4 || parts[0] != FORMAT) return false
        val iterations = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
        val salt = decode(parts[2]) ?: return false
        val expected = decode(parts[3]) ?: return false
        val actual = runCatching { derive(password, salt, iterations) }.getOrNull() ?: return false
        return MessageDigest.isEqual(expected, actual)
    }

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, KEY_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)

    private fun decode(text: String): ByteArray? = runCatching { Base64.getDecoder().decode(text) }.getOrNull()
}
