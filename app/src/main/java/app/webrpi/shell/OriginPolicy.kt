package app.webrpi.shell

import java.net.URI
import java.util.Locale

/** No browser/Android dependency: all trust comparisons use scheme/host/port, not prefixes. */
object OriginPolicy {
    private fun uri(raw: String, allowHttp: Boolean = false): URI? = try {
        if (raw.isBlank() || raw.any { it <= ' ' || it == '\\' || it.code > 127 }) null
        else URI(raw).takeIf {
            (it.scheme.equals("https", ignoreCase = true) ||
                (allowHttp && it.scheme.equals("http", ignoreCase = true))) &&
                it.rawUserInfo == null && it.host != null &&
                !it.host.endsWith('.') && !it.host.contains('%') &&
                (it.port == -1 || it.port in 1..65535) &&
                !it.rawAuthority.endsWith(':')
        }
    } catch (_: Exception) { null }

    private fun origin(uri: URI): String = "https://${uri.host.lowercase(Locale.ROOT)}" +
        if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"

    /**
     * Settings accept origins only: no silently ignored path, credentials, query
     * or fragment. The local node may also be reached through the cloud host
     * forwarder at a fixed `/local` prefix (OriginPolicy keeps that firewall
     * strict: only `/local`, never an arbitrary path).
     */
    fun normalize(raw: String): String? {
        val parsed = uri(raw.trim()) ?: return null
        if (parsed.rawPath !in listOf("", "/", "/local", "/local/")) return null
        if (parsed.rawQuery != null || parsed.rawFragment != null) return null
        val base = origin(parsed)
        return if (parsed.rawPath in listOf("/local", "/local/")) "$base/local" else base
    }

    fun isHttps(raw: String): Boolean = uri(raw) != null

    /** Browser handoff only: HTTP is never a trusted connection origin. */
    fun isBrowserLink(raw: String): Boolean = uri(raw, allowHttp = true) != null

    /**
     * The cloud-forwarded local node uses a strict `/local` prefix; all other
     * origins keep comparing scheme+host+port only (path is irrelevant for a
     * site served at its origin root).
     *
     * The trusted value must itself be an origin (or an origin plus `/local`):
     * a path, query, fragment or credentials in it would make the prefix check
     * mean something other than what it says, so it trusts nothing.
     */
    fun isInternal(raw: String, trustedOrigin: String): Boolean {
        val parsed = uri(raw) ?: return false
        val trusted = try {
            URI(trustedOrigin)
        } catch (_: Exception) {
            return false
        }
        if (trusted.host == null || trusted.rawUserInfo != null || trusted.rawQuery != null || trusted.rawFragment != null) return false
        if (!trusted.scheme.equals("https", ignoreCase = true)) return false
        val local = trusted.rawPath == "/local" || trusted.rawPath == "/local/"
        if (trusted.rawPath !in listOf("", "/", "/local", "/local/")) return false
        if (origin(parsed) != origin(trusted)) return false
        if (!local) return true
        return parsed.rawPath == "/local" || parsed.rawPath == "/local/" || parsed.rawPath.startsWith("/local/")
    }
}
