package app.webrpi.shell

import java.net.URI
import java.util.Locale

/**
 * Pure policy for WebChromeClient.onPermissionRequest audio requests. Kept
 * free of Android types so the security rules are covered by JVM unit tests.
 *
 * A request is allowed only when:
 *  - it asks for microphone capture only (camera or mixed camera+mic is denied);
 *  - the requesting origin (request.origin) is the exact scheme/host/port of
 *    the page currently loaded in the shell's WebView, and that page belongs
 *    to the trusted site (OriginPolicy.isInternal, honoring `/local`);
 *  - the app holds Android's RECORD_AUDIO runtime permission.
 */
object MicrophonePermission {
    // Value of android.webkit.PermissionRequest.RESOURCE_AUDIO_CAPTURE.
    const val RESOURCE_AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"

    enum class Action { DENY, GRANT_AUDIO, REQUEST_RUNTIME_PERMISSION }

    private fun authority(raw: String?): Triple<String, String, Int>? = try {
        val uri = URI(raw)
        val scheme = uri.scheme?.lowercase(Locale.ROOT)
        val host = uri.host?.lowercase(Locale.ROOT)
        if (scheme != "https" || host.isNullOrEmpty() || uri.rawUserInfo != null) null
        else {
            val port = if (uri.port == -1 || uri.port == 443) 443 else uri.port
            Triple(scheme, host, port)
        }
    } catch (_: Exception) { null }

    /**
     * True when `requestOrigin` names the exact origin of `pageUrl`. Chromium
     * reports `PermissionRequest.getOrigin()` without a path even on `/local/`.
     */
    fun sameOrigin(requestOrigin: String?, pageUrl: String?): Boolean {
        val request = authority(requestOrigin) ?: return false
        val page = authority(pageUrl) ?: return false
        return request == page
    }

    fun evaluate(
        trustedSite: String?,
        pageUrl: String?,
        requestOrigin: String?,
        resources: List<String>,
        hasRuntimeAudioPermission: Boolean,
    ): Action {
        if (trustedSite.isNullOrBlank() || pageUrl.isNullOrBlank()) return Action.DENY
        if (!OriginPolicy.isInternal(pageUrl, trustedSite)) return Action.DENY
        if (!sameOrigin(requestOrigin, pageUrl)) return Action.DENY
        if (resources.isEmpty() || resources.any { it != RESOURCE_AUDIO_CAPTURE }) return Action.DENY
        return if (hasRuntimeAudioPermission) Action.GRANT_AUDIO else Action.REQUEST_RUNTIME_PERMISSION
    }
}
