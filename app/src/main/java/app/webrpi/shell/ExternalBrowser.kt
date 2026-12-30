package app.webrpi.shell

import android.content.Intent
import android.content.pm.ResolveInfo

/**
 * Opening an external link in the user's default browser.
 *
 * HarmonyOS hands an implicit `ACTION_VIEW` intent for an http(s) URL to its
 * search app instead of the system default browser: the search handler wins
 * the resolver for an untargeted intent. Naming the package the resolver
 * ranks first — the default browser — bypasses the intercept, so the link
 * opens wherever the user actually set it as default.
 */
object ExternalBrowser {
    /**
     * The package of the handler the system ranks first for [intent], or null
     * when nothing can open the URL at all (leave the intent untargeted and
     * let the platform's own resolution fail with its "no browser" toast).
     *
     * Pure decision over [resolve]: no Android call, so it is unit-tested
     * without a device.
     */
    fun packageName(intent: Intent, resolve: () -> List<ResolveInfo>): String? =
        resolve().firstOrNull()?.activityInfo?.packageName
}
