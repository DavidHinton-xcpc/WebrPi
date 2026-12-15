package app.webrpi.shell

import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Sealing a password under a software key stands in for the Keystore. */
class PasswordStoreTest {
    private fun key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun a_password_survives_its_round_trip() {
        val secretKey = key()
        val sealed = PasswordStore.seal(secretKey, "correct horse battery staple")
        assertNotEquals("correct horse battery staple", sealed)
        assertEquals("correct horse battery staple", PasswordStore.unseal(secretKey, sealed))
    }

    @Test
    fun every_seal_is_its_own_ciphertext() {
        val secretKey = key()
        val password = "hunter2"
        assertNotEquals(PasswordStore.seal(secretKey, password), PasswordStore.seal(secretKey, password))
    }

    @Test
    fun tampering_is_refused() {
        val secretKey = key()
        val sealed = PasswordStore.seal(secretKey, "s3cret")
        // The payload starts after the IV, so flipping its first character
        // changes ciphertext, not IV — whichever character it happens to be.
        val first = sealed[PasswordStore.IV_CHARS]
        val flipped = sealed.substring(0, PasswordStore.IV_CHARS) +
            if (first == 'A') 'B' else 'A' + sealed.substring(PasswordStore.IV_CHARS + 1)
        assertNull(PasswordStore.unseal(secretKey, flipped))
    }

    @Test
    fun a_different_key_cannot_open_it() {
        val sealed = PasswordStore.seal(key(), "s3cret")
        assertNull(PasswordStore.unseal(key(), sealed))
    }
}
