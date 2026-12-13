package app.webrpi.shell

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Asks a site whether it is up.
 *
 * `GET {origin}/api/v1/health` needs no sign-in and is answered by every
 * rpi-web node, whichever path prefix it is served under, so the same request
 * works for every site in the list. Only the status line is read: the probe
 * must be cheap, since it runs for each site whenever a sheet opens.
 */
object SiteProbe {
    private const val PATH = "/api/v1/health"
    private const val TIMEOUT_MS = 6_000

    fun reachable(origin: String): Boolean {
        val target = origin.trimEnd('/')
        if (!OriginPolicy.isHttps(target)) return false
        return try {
            (URL(target + PATH).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = false
                setRequestProperty("accept", "application/json")
                setRequestProperty("x-rpi-web", "1")
                requestMethod = "GET"
            }.use { it.responseCode in 200..299 }
        } catch (_: IOException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun HttpURLConnection.use(block: (HttpURLConnection) -> Boolean): Boolean =
        try { block(this) } finally { disconnect() }
}
