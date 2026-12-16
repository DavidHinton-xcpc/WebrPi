package app.webrpi.shell

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * A site's sign-in password, kept on the device so the shell can sign in
 * again without asking the keyboard.
 *
 * The password is sealed with AES-256/GCM under a key that lives in the
 * Android Keystore, so it never sits in SharedPreferences as plain text and
 * is gone with the key when the app's data is removed. Remembering is
 * opt-in and per site: nothing is stored until the user agrees to it.
 */
class PasswordStore(context: Context) {
    private val preferences =
        context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private val keyStore: KeyStore? = try {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    } catch (_: Exception) {
        null
    }

    /** The one key for every site: a per-site key would be a per-site entry. */
    private fun key(): SecretKey? {
        val store = keyStore ?: return null
        return try {
            (store.getKey(KEY_ALIAS, null) as? SecretKey) ?: generate()
        } catch (_: Exception) {
            // A Keystore that cannot answer (locked, corrupted, or a provider
            // that refuses to create the key) reads as "no key", never a crash.
            null
        }
    }

    private fun generate(): SecretKey? {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return try { generator.generateKey() } catch (_: Exception) { null }
    }

    fun has(origin: String): Boolean = remember(origin) && preferences.getString(blobKey(origin), null) != null

    /** Saves [password] for [origin] and turns remembering on. */
    fun save(origin: String, password: String): Boolean {
        if (password.isEmpty()) return false
        val secretKey = key() ?: return false
        val sealed = try { seal(secretKey, password) } catch (_: Exception) { return false }
        return preferences.edit()
            .putString(blobKey(origin), sealed)
            .putBoolean(rememberKey(origin), true)
            .commit()
    }

    /** The stored password for [origin], or null when not remembered. */
    fun password(origin: String): String? {
        if (!remember(origin)) return null
        val sealed = preferences.getString(blobKey(origin), null) ?: return null
        val secretKey = key() ?: return null
        return try { unseal(secretKey, sealed) } catch (_: Exception) { null }
    }

    /** Turns remembering on or off; off forgets the password itself. */
    fun remember(origin: String, enabled: Boolean): Boolean {
        val editor = preferences.edit().putBoolean(rememberKey(origin), enabled)
        if (!enabled) editor.remove(blobKey(origin))
        return editor.commit()
    }

    fun remember(origin: String): Boolean = preferences.getBoolean(rememberKey(origin), false)

    /** Drops the stored password of [origin] without touching other sites. */
    fun remove(origin: String) {
        preferences.edit()
            .remove(blobKey(origin))
            .putBoolean(rememberKey(origin), false)
            .apply()
    }

    companion object {
        const val PREFERENCES = "connection"
        private const val KEY_ALIAS = "rpi_web_password_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val KEY_PREFIX = "remember:"
        private const val BLOB_PREFIX = "password:"

        /**
         * Seals [plaintext] under [key] and returns the storable form: the
         * cipher's IV (12 bytes) followed by the GCM ciphertext, in one base64
         * string.
         *
         * The IV is the cipher's own, not one chosen here: an AndroidKeyStore key
         * is created with randomized encryption required, so passing a caller IV
         * to `init(ENCRYPT_MODE, …)` throws `InvalidAlgorithmParameterException:
         * Caller-provided IV not permitted` — which is what a plain `save()`
         * surfaced as a crash. A software key in the unit tests accepts either.
         */
        fun seal(key: SecretKey, plaintext: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val sealed = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
            val blob = ByteArray(iv.size + sealed.size)
            System.arraycopy(iv, 0, blob, 0, iv.size)
            System.arraycopy(sealed, 0, blob, iv.size, sealed.size)
            return Base64.getEncoder().encodeToString(blob)
        }

        /** Opens the sealed value under [key]. Null on tampering or a lost key. */
        fun unseal(key: SecretKey, sealed: String): String? = try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, ivOf(sealed)))
            String(cipher.doFinal(payloadOf(sealed)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }

        private fun rememberKey(origin: String) = KEY_PREFIX + origin
        private fun blobKey(origin: String) = BLOB_PREFIX + origin

        /**
         * The sealed value is IV (12 bytes) || ciphertext, in one base64
         * string. Splitting here keeps the cipher details out of every
         * caller and testable at both ends.
         */
        internal fun ivOf(sealed: String): ByteArray =
            Base64.getDecoder().decode(sealed.substring(0, IV_CHARS))

        internal fun payloadOf(sealed: String): ByteArray =
            Base64.getDecoder().decode(sealed.substring(IV_CHARS))

        internal const val IV_BYTES = 12
        internal const val IV_CHARS = 16
    }
}
