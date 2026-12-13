package app.webrpi.shell

/**
 * The language of the shell, kept in step with the page.
 *
 * The page reads its language from `localStorage` once, at start-up, under
 * [Strings.KEY_LANGUAGE] with the values `zh` and `en`. The shell writes that
 * same key from the page that is already loaded, then reloads, so the two
 * never disagree and nothing is injected ahead of the page's own scripts.
 */
object ShellLanguage {
    @Volatile var current: String = "zh"
        private set

    fun set(code: String) { current = Strings.language(code) }

    /**
     * Stores the choice on the page's origin. Must run on a page of that
     * origin, i.e. before the WebView navigates away from it.
     */
    fun pageScript(): String =
        "try{localStorage.setItem(" + quote(Strings.KEY_LANGUAGE) + "," + quote(current) + ");}catch(e){}"

    private fun quote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
