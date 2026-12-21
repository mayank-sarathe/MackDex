package io.github.mackdex.privileged

import android.content.Context
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * MackDex's sudo password, the way Linux keeps one: chosen by the person, never stored as typed (a
 * random salt and 150,000 rounds of PBKDF2-SHA256 are stored), checked in constant time, and guarded
 * against guessing: a wrong answer costs 1.5 seconds, every third wrong answer locks it for a while
 * (30 s, then doubling up to 15 min), and the count survives a restart of the app.
 */
object SudoAuth {
    sealed class Result {
        object Ok : Result()
        class Bad(val left: Int) : Result()
        class Locked(val seconds: Int) : Result()
        object NotSet : Result()
    }

    const val MIN_LENGTH = 6
    private const val ROUNDS = 150_000
    private const val PREFS = "mdx_auth"

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun hash(password: String, salt: ByteArray): ByteArray =
        SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(PBEKeySpec(password.toCharArray(), salt, ROUNDS, 256)).encoded

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    fun isSet(c: Context) = prefs(c).getString("hash", null) != null

    /** Sets the first password. Refuses when one exists (use [change]) or when it is too short. */
    @Synchronized fun setFirst(c: Context, password: String): Boolean {
        if (isSet(c) || password.length < MIN_LENGTH || password.contains('\n')) return false
        store(c, password); return true
    }

    private fun store(c: Context, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(c).edit().putString("salt", hex(salt)).putString("hash", hex(hash(password, salt)))
            .putInt("fails", 0).putLong("lockUntil", 0).apply()
    }

    @Synchronized fun verify(c: Context, password: String): Result {
        val p = prefs(c)
        val stored = p.getString("hash", null) ?: return Result.NotSet
        val now = System.currentTimeMillis()
        val until = p.getLong("lockUntil", 0)
        if (now < until) return Result.Locked(((until - now) / 1000).toInt() + 1)
        val ok = MessageDigest.isEqual(hash(password, unhex(p.getString("salt", "")!!)), unhex(stored))
        if (ok) { p.edit().putInt("fails", 0).putLong("lockUntil", 0).apply(); return Result.Ok }
        Thread.sleep(1_500)
        val fails = p.getInt("fails", 0) + 1
        val e = p.edit().putInt("fails", fails)
        if (fails % 3 == 0) {
            val seconds = minOf(900L, 30L shl ((fails / 3 - 1).coerceAtMost(5)))
            e.putLong("lockUntil", System.currentTimeMillis() + seconds * 1000)
            e.apply(); return Result.Locked(seconds.toInt())
        }
        e.apply()
        return Result.Bad(3 - fails % 3)
    }

    /** Changes the password; needs the old one. */
    @Synchronized fun change(c: Context, old: String, new: String): Result {
        if (new.length < MIN_LENGTH || new.contains('\n')) return Result.Bad(0)
        val r = verify(c, old)
        if (r is Result.Ok) store(c, new)
        return r
    }
}
