package app.webrpi.shell

import android.content.Context
import android.view.View
import android.widget.LinearLayout

/**
 * What the sheets need from their host in order to act.
 *
 * The sheets are plain dialogs and own none of the app's state, so they ask
 * the activity to do anything that touches the connection.
 */
interface SheetHost {
    val store: SiteStore
    /** The site the shell is connected to, or null before the first one. */
    val activeOrigin: String?
    /** The remembered sign-in passwords, sealed in the Keystore. */
    val passwords: PasswordStore
    fun sheetContext(): Context
    fun showSheet(body: View, onDismissed: (() -> Unit)? = null)
    fun closeSheets(onClosed: (() -> Unit)? = null)
    /** Connects to [site], replacing the page. */
    fun connectTo(site: Site)
    /** A site was added: the first one becomes the connection. */
    fun siteAdded(raw: String)
    /** A site was removed: leaving the active one moves to [next], or to no site. */
    fun siteRemoved(site: Site, next: String?)
    /** A change could not be written; the user is told, nothing is switched. */
    fun storageFailed()
    /** Asks a site whether it is up, and calls [done] on the main thread. */
    fun probe(site: Site, done: (Boolean) -> Unit)
    /** Re-reads the active site and language into the toolbar. */
    fun toolbarChanged()
    /** Reloads the page so it picks up a new language. */
    fun reloadPage()
    /**
     * Asks for the site's password in the shell's own dialog, which the
     * system password vault can fill; when [store] the answer is remembered
     * and later sign-ins are automatic.
     */
    fun requestSignIn(store: Boolean)
}

/**
 * Common plumbing for the bottom sheets: a title, a scrolling body, and the
 * insets padding every sheet needs. Subclasses fill [body].
 */
abstract class Sheet(protected val host: SheetHost) {
    protected val context: Context get() = host.sheetContext()
    protected val language get() = ShellLanguage.current
    protected fun t(key: String) = Strings[language, key]

    /**
     * A fresh container for every show. Reusing one would let a re-shown
     * sheet meet the dialog its last container still lived in; a new one
     * can only ever belong to the sheet that is showing it now.
     */
    protected var body: LinearLayout = newBody()

    private fun newBody() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(Style.dp(context, 16), Style.dp(context, 12), Style.dp(context, 16), Style.dp(context, 8))
    }

    fun show() {
        body.removeAllViews()
        body = newBody()
        build()
        host.showSheet(body) { onDismissed() }
        onShown()
    }

    protected abstract fun build()

    /** Called after the sheet is on screen: subscribe to live updates here. */
    protected open fun onShown() {}

    /**
     * Called when the sheet leaves the screen, whether it was dismissed by
     * the user or closed by the host: drop subscriptions here.
     *
     * Not tied to `showSheet`'s callback: `closeSheets(onClosed = …)` replaces
     * that callback with its own continuation, so a cleanup placed there
     * would be lost exactly when a sheet closes itself.
     */
    protected open fun onDismissed() {}

    /** Shows [error] on [field] and focuses it; the page's inline validation. */
    protected fun reject(field: android.widget.EditText, error: android.widget.TextView, message: String) {
        error.text = message
        error.visibility = View.VISIBLE
        field.requestFocus()
    }
}
