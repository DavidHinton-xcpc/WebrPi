package app.webrpi.shell

import android.content.Context
import android.content.SharedPreferences

/**
 * The sites and their labels, as stored on the device.
 *
 * A label is one preference per site (`site_name` + origin): no serialization
 * to get wrong, and removing a site removes its label with one call. The
 * saved origins keep the key and the format earlier versions used, so an
 * update over an existing install keeps every site.
 *
 * Every site is the user's, including the ones a build suggests for a first
 * run: they are added to the list once and can be removed like any other.
 */
class SiteStore(context: Context) {
    enum class AddResult { ADDED, EXISTS, INVALID, FULL }

    /**
     * What [remove] leaves behind.
     *
     * @property next  The origin to connect to now: a neighbour of the site
     *                  that was removed, or null when that was the last one.
     */
    class Removal(val next: String?)

    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    private fun saved(): List<String> = SavedOrigins.normalize(preferences.getStringSet(KEY_SITES, emptySet()) ?: emptySet())

    private fun names(origins: Collection<String>): Map<String, String> =
        origins.mapNotNull { origin -> preferences.getString(NAME_PREFIX + origin, null)?.let { origin to it } }.toMap()

    /** Every site by label. On a first run the build's suggested sites are added. */
    fun sites(): List<Site> {
        val origins = origins()
        return SiteDirectory.resolve(origins, names(origins))
    }

    /** The stored origins, with the build's suggestions seeded on a first run. */
    private fun origins(): List<String> {
        val stored = saved()
        if (preferences.getBoolean(SEEDED, false)) return stored
        val (list, _) = SiteList.seeded(stored, false, suggested())
        preferences.edit().putStringSet(KEY_SITES, list.toSet()).putBoolean(SEEDED, true).commit()
        return list
    }

    private fun suggested(): List<String> =
        listOfNotNull(ConfiguredOrigins.default, ConfiguredOrigins.development).mapNotNull(OriginPolicy::normalize)

    fun name(origin: String): String? = preferences.getString(NAME_PREFIX + origin, null)

    /** The shell's language, as stored. Null until the user chooses one. */
    fun storedLanguage(): String? = preferences.getString(KEY_LANGUAGE, null)?.let { Strings.language(it) }

    fun keepLanguage(code: String): Boolean = preferences.edit().putString(KEY_LANGUAGE, Strings.language(code)).commit()

    /** The stored connection target, normalized, or null on a first launch. */
    fun storedOrigin(): String? = OriginPolicy.normalize(preferences.getString(KEY_ORIGIN, null) ?: "")

    /** The origin to connect to: the stored choice, else the first site. Null with no site. */
    fun selectedOrigin(): String? = SiteList.selected(storedOrigin(), origins())

    /** Switches the connection. False only when the choice cannot be stored. */
    fun select(origin: String): Boolean =
        preferences.edit().putString(KEY_ORIGIN, origin).commit()

    /**
     * Removes a site, whichever it is. Returns null only when the write
     * failed and nothing changed.
     */
    fun remove(origin: String): Removal? {
        val before = origins()
        val (remaining, next) = SiteList.afterRemoval(origin, before)
        val editor = preferences.edit()
            .putStringSet(KEY_SITES, remaining.toSet())
            .remove(NAME_PREFIX + origin)
        if (next == null) editor.remove(KEY_ORIGIN) else editor.putString(KEY_ORIGIN, next)
        return if (editor.commit()) Removal(next) else null
    }

    /** The site the app is connected to, with its label if it has one. Null until one is chosen. */
    fun current(): Site? {
        val origins = origins()
        val chosen = SiteList.selected(storedOrigin(), origins)
            ?: // The stored choice is kept while the list is empty, so it
               // comes back if the site is added again.
            storedOrigin()
        return chosen?.let { held -> SiteDirectory.resolve(listOf(held), names(listOf(held))).single() }
    }

    fun add(raw: String): AddResult {
        if (raw.length > SavedOrigins.MAX_LENGTH) return AddResult.INVALID
        val selected = OriginPolicy.normalize(raw) ?: return AddResult.INVALID
        val current = saved()
        if (selected in current) return AddResult.EXISTS
        val updated = SavedOrigins.add(current, raw) ?: return AddResult.FULL
        return if (preferences.edit().putStringSet(KEY_SITES, updated.toSet()).commit()) AddResult.ADDED else AddResult.INVALID
    }

    /** A blank label clears it. Returns false when the write failed. */
    fun rename(origin: String, label: String): Boolean {
        val editor = preferences.edit()
        val clean = SiteDirectory.cleanName(label)
        if (clean == null) editor.remove(NAME_PREFIX + origin) else editor.putString(NAME_PREFIX + origin, clean)
        return editor.commit()
    }


    companion object {
        const val PREFERENCES = "connection"
        private const val KEY_SITES = "saved_origins"
        private const val KEY_ORIGIN = "origin"
        private const val KEY_LANGUAGE = "shell_language"
        private const val NAME_PREFIX = "site_name:"
        private const val SEEDED = "suggested_sites_added"
    }
}
