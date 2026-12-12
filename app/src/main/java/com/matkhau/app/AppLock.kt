package com.matkhau.app

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class AppLock(context: Context) {
    private val prefs = context.getSharedPreferences("applock", Context.MODE_PRIVATE)

    private fun derive(pw: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pw, salt, 200_000, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(spec).encoded
    }

    fun hasPassword(): Boolean = prefs.contains("hash")

    fun setPassword(pw: CharArray) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(pw, salt)
        prefs.edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .apply()
    }

    fun check(pw: CharArray): Boolean {
        val s = prefs.getString("salt", null) ?: return false
        val h = prefs.getString("hash", null) ?: return false
        val salt = Base64.decode(s, Base64.NO_WRAP)
        val expected = Base64.decode(h, Base64.NO_WRAP)
        return MessageDigest.isEqual(expected, derive(pw, salt))
    }

    fun fingerprintEnabled(): Boolean = prefs.getBoolean("fp", true)

    fun setFingerprintEnabled(v: Boolean) {
        prefs.edit().putBoolean("fp", v).apply()
    }

    // Thời gian tự khóa (mili giây). 0 = ngay khi thoát, -1 = không bao giờ
    fun lockTimeoutMs(): Long = prefs.getLong("timeout", 300_000L)

    fun setLockTimeoutMs(v: Long) {
        prefs.edit().putLong("timeout", v).apply()
    }
}
