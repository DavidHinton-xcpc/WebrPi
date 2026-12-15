package app.webrpi.shell

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Signs a site in from the shell without the keyboard.
 *
 * The page signs in by posting its password to `/api/v1/auth`; the shell can
 * do the same when it holds a remembered one, which keeps the OS's secure
 * keyboard — the one the system password vault cannot fill — out of the way
 * after the first sign-in.
 */
object AutoLogin {
    private const val PATH = "/api/v1/auth"
    private const val TIMEOUT_MS = 8_000

    /** Where the sign-in stands, as the site's own `/api/v1/auth` says. */
    data class Status(val required: Boolean, val authenticated: Boolean) {
        companion object {
            val NONE = Status(false, false)
        }
    }

    /**
     * Signs in without asking anyone. Returns the session cookie the site
     * hands out, or null when the site refuses the password.
     */
    fun login(origin: String, password: String): String? {
        val target = origin.trimEnd('/')
        val connection = try {
            (URL(target + PATH).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                doOutput = true
                requestMethod = "POST"
                setRequestProperty("accept", "application/json")
                setRequestProperty("content-type", "application/json")
                setRequestProperty("x-rpi-web", "1")
            }
        } catch (_: IOException) {
            return null
        } catch (_: Exception) {
            return null
        }
        val result = try {
            connection.outputStream.use { it.write(body(password).toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode !in 200..299) {
                null
            } else {
                val signed = parse(connection.inputStream.bufferedReader().use { it.readText() })
                if (signed?.authenticated != true) null else cookie(connection)
            }
        } catch (_: IOException) {
            null
        } catch (_: Exception) {
            null
        }
        connection.disconnect()
        return result
    }

    /** The `rpi_web_session` value a successful sign-in hands out, if any. */
    private fun cookie(connection: HttpURLConnection): String? =
        connection.headerFields["Set-Cookie"]
            ?.firstOrNull { it.startsWith("rpi_web_session=") }
            ?.substringAfter("rpi_web_session=")
            ?.substringBefore(';')

    /**
     * Where the sign-in stands on [origin], or null when it cannot be asked.
     * The WebView's cookie must be passed in: a check without it always says
     * "not authenticated", even when the site has already signed us in.
     */
    fun status(origin: String, cookie: String? = null): Status? {
        val target = origin.trimEnd('/')
        val connection = try {
            (URL(target + PATH).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("accept", "application/json")
                setRequestProperty("x-rpi-web", "1")
                if (!cookie.isNullOrBlank()) setRequestProperty("cookie", cookie)
                requestMethod = "GET"
            }
        } catch (_: IOException) {
            return null
        } catch (_: Exception) {
            return null
        }
        val result = try {
            if (connection.responseCode !in 200..299) null
            else parse(connection.inputStream.bufferedReader().use { it.readText() })
        } catch (_: IOException) {
            null
        } catch (_: Exception) {
            null
        }
        connection.disconnect()
        return result
    }

    /** True when the site asks for a password and the cookie is gone. */
    fun needsLogin(status: Status?): Boolean =
        status != null && status.required && !status.authenticated

    internal fun body(password: String): String = """{"password":"${escaped(password)}"}"""

    internal fun escaped(value: String): String = buildString {
        for (char in value) when (char) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
        }
    }

    private fun parse(text: String): Status? {
        val json = Json.parse(text) ?: return null
        return Status(
            required = json.bool("required") == true,
            authenticated = json.bool("authenticated") == true,
        )
    }
}
