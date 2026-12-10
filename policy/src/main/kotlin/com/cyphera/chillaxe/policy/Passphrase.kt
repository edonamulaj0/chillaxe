package com.cyphera.chillaxe.policy

import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Passphrase storage: PBKDF2WithHmacSHA256, a random 16-byte salt, and at least
 * 210,000 iterations. Only the salt and hash are stored, as
 * `pbkdf2-sha256:<iterations>:<salt hex>:<hash hex>`.
 */
class PassphraseHasher(
    private val iterations: Int = DEFAULT_ITERATIONS,
    private val random: SecureRandom = SecureRandom(),
) {
    init {
        require(iterations >= MIN_ITERATIONS) { "Too few iterations" }
    }

    fun hash(passphrase: String): String {
        val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
        val dk = derive(normalize(passphrase), salt, iterations)
        return listOf(PREFIX, iterations.toString(), salt.toHex(), dk.toHex()).joinToString(SEP)
    }

    /** Constant-time comparison. Malformed stored values never verify. */
    fun verify(passphrase: String, stored: String): Boolean {
        val parts = stored.split(SEP)
        if (parts.size != 4 || parts[0] != PREFIX) return false
        val iters = parts[1].toIntOrNull() ?: return false
        if (iters < MIN_ITERATIONS) return false
        val salt = parts[2].fromHex() ?: return false
        val expected = parts[3].fromHex() ?: return false
        if (salt.size != SALT_BYTES || expected.size != KEY_BYTES) return false
        val actual = derive(normalize(passphrase), salt, iters)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun derive(pass: String, salt: ByteArray, iters: Int): ByteArray {
        val chars = pass.toCharArray()
        val spec = PBEKeySpec(chars, salt, iters, KEY_BYTES * 8)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            chars.fill(' ')
        }
    }

    companion object {
        const val DEFAULT_ITERATIONS = 210_000
        const val MIN_ITERATIONS = 210_000
        const val SALT_BYTES = 16
        const val KEY_BYTES = 32
        private const val PREFIX = "pbkdf2-sha256"
        private const val SEP = ":"
        private val WHITESPACE = Regex("\\s+")

        /** Surrounding whitespace is ignored and runs of spaces count as one. Case matters. */
        fun normalize(passphrase: String): String = passphrase.trim().split(WHITESPACE).joinToString(" ")

        private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

        private fun String.fromHex(): ByteArray? {
            if (length % 2 != 0) return null
            return try {
                ByteArray(length / 2) { i -> substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            } catch (_: NumberFormatException) {
                null
            }
        }
    }
}

/** Generates and checks passphrases during onboarding. */
class PassphraseGenerator(
    private val words: List<String>,
    private val random: SecureRandom = SecureRandom(),
) {
    init {
        require(words.size >= 1024) { "Wordlist too small" }
    }

    fun generate(count: Int = WORDS): List<String> = List(count) { words[random.nextInt(words.size)] }

    /** Distinct word positions (0-based, sorted) for the "type these words back" check. */
    fun confirmationPositions(count: Int = WORDS, pick: Int = 3): List<Int> {
        val all = (0 until count).toMutableList()
        val chosen = ArrayList<Int>()
        repeat(pick) { chosen.add(all.removeAt(random.nextInt(all.size))) }
        return chosen.sorted()
    }

    companion object {
        const val WORDS = 8
        const val MIN_CUSTOM_CHARS = 24

        fun isCustomLongEnough(passphrase: String): Boolean =
            PassphraseHasher.normalize(passphrase).length >= MIN_CUSTOM_CHARS

        /** Parses the EFF long wordlist format: "11111<tab>abacus" per line. */
        fun parseEffList(text: String): List<String> = text.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { line -> line.split('\t', ' ').last() }
            .toList()
    }
}

/**
 * Wrong-passphrase backoff: the first mistake locks for 30 seconds, and each further
 * mistake doubles the wait. The caller stores it so a restart doesn't reset it.
 * A correct entry resets it. The wait is capped at 24 hours.
 */
data class BackoffState(val failures: Int = 0, val lockedUntilMs: Long = 0L)

object Backoff {
    const val BASE_MS = 30_000L
    const val MAX_MS = 24L * 60 * 60 * 1000

    fun waitFor(failures: Int): Long {
        if (failures <= 0) return 0L
        val shift = (failures - 1).coerceAtMost(30)
        return (BASE_MS shl shift).coerceAtMost(MAX_MS)
    }

    fun onFailure(state: BackoffState, nowMs: Long): BackoffState {
        val failures = state.failures + 1
        return BackoffState(failures, nowMs + waitFor(failures))
    }

    fun onSuccess(): BackoffState = BackoffState()

    fun remainingMs(state: BackoffState, nowMs: Long): Long = (state.lockedUntilMs - nowMs).coerceAtLeast(0L)
}
