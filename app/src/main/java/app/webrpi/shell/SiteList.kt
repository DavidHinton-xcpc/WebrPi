package app.webrpi.shell

/**
 * The site list as pure data: which sites exist and which is selected.
 *
 * The store hands this what it remembers and applies what comes back, so the
 * rules of the list can be tested without Android:
 *
 *  - the build's suggestions are added once, to an empty list, and are then
 *    ordinary sites;
 *  - every site can be removed, including a suggestion and the selected one;
 *  - once the last site is removed the list stays empty: the suggestions do
 *    not come back, and nothing is selected.
 */
object SiteList {
    /**
     * The list after [suggestions] are seeded.
     *
     * @param origins      What is stored, normalized and bounded.
     * @param seeded       Whether suggestions were added before. They are
     *                     only ever added to an empty list that has not had
     *                     them.
     * @param suggestions  The build's suggested origins, normalized.
     */
    fun seeded(origins: Collection<String>, seeded: Boolean, suggestions: Collection<String>): Pair<List<String>, Boolean> {
        // Before this flag exists, the pinned sites lived outside the saved
        // list and could never be removed, so an upgrade must merge them in
        // even when the saved list is not empty. After the flag is set, the
        // list is the user's alone.
        if (seeded) return SavedOrigins.normalize(origins) to true
        // Stop at the limit rather than letting a late suggestion push an
        // earlier site out: a full list is left as it is.
        val list = suggestions.fold(SavedOrigins.normalize(origins)) { list, item ->
            if (list.size >= SavedOrigins.LIMIT) list else SavedOrigins.add(list, item) ?: list
        }
        return list to true
    }

    /** The selected origin when the stored choice is missing or no longer listed. */
    fun selected(stored: String?, origins: Collection<String>): String? =
        stored?.takeIf { it in origins } ?: SavedOrigins.normalize(origins).firstOrNull()

    /** The selection left after [origin] is removed: a neighbour, or none. */
    fun afterRemoval(origin: String, origins: Collection<String>): Pair<List<String>, String?> {
        val remaining = SavedOrigins.normalize(origins).filterNot { it == origin }
        // The site that took the removed one's place keeps the position.
        val index = SavedOrigins.normalize(origins).indexOf(origin).coerceAtLeast(0)
        return remaining to remaining.getOrNull(index.coerceAtMost(remaining.lastIndex))
    }
}
