package app.webrpi.shell

/**
 * One entry of the site list, as the toolbar and the sheets present it.
 *
 * @property origin  The connection target, normalized by [OriginPolicy].
 * @property name    The user's own label, or null when the site goes by its
 *                   address. A renamed site shows its name everywhere.
 */
data class Site(val origin: String, val name: String? = null) {
    /** What the toolbar shows: the label if there is one, else the address. */
    val label: String get() = name?.takeIf { it.isNotBlank() } ?: displayAddress

    /**
     * The address as shown under a name: host and port, plus the `/local`
     * prefix when the site is reached through it. Without the prefix two
     * entries of one host would read the same.
     */
    val displayAddress: String get() = origin.removePrefix("https://").removeSuffix(":443")
}

/**
 * The list of sites and their labels, kept as plain data so it can be tested
 * without Android. A label belongs to a site, not to the connection: it
 * survives switching away and back, and leaves with the site.
 */
object SiteDirectory {
    const val NAME_LIMIT = 40

    /** The sites the user can switch to, in label order. */
    fun resolve(origins: Collection<String>, names: Map<String, String>): List<Site> =
        SavedOrigins.normalize(origins)
            .map { Site(it, cleanName(names[it])) }
            .sortedBy { it.label.lowercase() }

    /** Null when [raw] is blank or only whitespace: that removes the label. */
    fun cleanName(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    fun isValidName(raw: String): Boolean = raw.trim().length <= NAME_LIMIT

    /**
     * Applies one rename to [names]. A blank label deletes the entry, so the
     * map never accumulates empty strings.
     */
    fun renamed(names: Map<String, String>, origin: String, raw: String): Map<String, String> {
        val label = cleanName(raw)
        val rest = names.filterKeys { it != origin }
        return if (label == null) rest else rest + (origin to label)
    }

    /** Removes the labels of sites that are no longer listed. */
    fun withoutNames(names: Map<String, String>, origins: Collection<String>): Map<String, String> {
        val keep = origins.toSet()
        return names.filterKeys { it in keep }
    }
}
