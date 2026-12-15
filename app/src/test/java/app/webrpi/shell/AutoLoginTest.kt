package app.webrpi.shell

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The shell's own reading of a site's `/api/v1/auth` answer. */
class AutoLoginTest {
    @Test
    fun a_missing_cookie_is_a_login_wait() {
        assertTrue(AutoLogin.needsLogin(AutoLogin.Status(required = true, authenticated = false)))
    }

    @Test
    fun a_live_cookie_is_no_login_wait() {
        assertFalse(AutoLogin.needsLogin(AutoLogin.Status(required = true, authenticated = true)))
        assertFalse(AutoLogin.needsLogin(AutoLogin.Status(required = false, authenticated = false)))
    }

    @Test
    fun a_site_without_password_never_waits() {
        assertFalse(AutoLogin.needsLogin(AutoLogin.Status(required = false, authenticated = false)))
        assertFalse(AutoLogin.needsLogin(null))
    }

    @Test
    fun the_password_body_escapes_json() {
        assertEquals("""{"password":"a\"b\\c"}""", AutoLogin.body("""a"b\c"""))
        assertEquals("""{"password":"line1\nline2"}""", AutoLogin.body("line1\nline2"))
    }
}
