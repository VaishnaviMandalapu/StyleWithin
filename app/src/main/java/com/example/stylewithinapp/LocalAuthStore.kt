package com.example.stylewithinapp

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Small offline demonstration account store.
 *
 * Passwords are never saved as plain text. A unique random salt and a
 * PBKDF2-derived verifier are stored in private app preferences. This is
 * suitable only for a single-device teaching prototype, not a replacement
 * for a production identity provider or server-side authentication.
 */
class LocalAuthStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(
        "stylewithin_local_auth",
        Context.MODE_PRIVATE
    )

    fun register(email: String, password: CharArray): Boolean {
        val normalizedEmail = email.trim().lowercase()
        if (normalizedEmail.isBlank() || preferences.contains("account_email")) return false

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val verifier = derive(password, salt)
        preferences.edit()
            .putString("account_email", normalizedEmail)
            .putString("account_salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("account_verifier", Base64.encodeToString(verifier, Base64.NO_WRAP))
            .apply()
        password.fill('\u0000')
        return true
    }

    fun authenticate(email: String, password: CharArray): Boolean {
        val storedEmail = preferences.getString("account_email", null)
        val saltText = preferences.getString("account_salt", null)
        val verifierText = preferences.getString("account_verifier", null)
        if (storedEmail == null || saltText == null || verifierText == null) {
            password.fill('\u0000')
            return false
        }

        return try {
            val salt = Base64.decode(saltText, Base64.NO_WRAP)
            val expected = Base64.decode(verifierText, Base64.NO_WRAP)
            val actual = derive(password, salt)
            storedEmail == email.trim().lowercase() &&
                    MessageDigest.isEqual(expected, actual)
        } finally {
            password.fill('\u0000')
        }
    }

    private fun derive(password: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, 120_000, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
                .generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
