package app.webrpi.shell

import android.content.Context
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The small forms behind the site list: add, rename, and the two things that
 * deserve a confirmation, removing a site and switching to another.
 *
 * Validation is a line under the field, as the page does it. A field that
 * shows an error keeps the sheet open and takes focus back.
 */
class SiteForms(private val host: SheetHost) {
    private val context: Context get() = host.sheetContext()
    private val language get() = ShellLanguage.current
    private fun t(key: String, vararg args: Any?) = Strings.format(language, key, *args)

    fun addSite() {
        val input = Rows.input(context, t("site_add_hint"), uri = true)
        fun submit(): String? = when (host.store.add(input.text.toString().trim())) {
            SiteStore.AddResult.EXISTS -> t("site_add_exists")
            SiteStore.AddResult.FULL -> t("site_add_full")
            SiteStore.AddResult.INVALID -> t("site_add_invalid")
            SiteStore.AddResult.ADDED -> {
                host.toolbarChanged()
                host.siteAdded(input.text.toString())
                // Settings is the one place sites are managed: return there
                // so the new entry can be seen, named or removed right away.
                host.closeSheets(onClosed = { SettingsSheet(host, this).show() })
                null
            }
        }
        fieldSheet(t("site_add_title"), input, t("site_add")) { submit() }.show()
        focus(input)
    }

    /** [onChanged] runs after the sheet closes, on the main thread. */
    fun renameSite(site: Site, onChanged: () -> Unit) {
        val input = Rows.input(context, t("site_rename_empty"), host.store.name(site.origin) ?: "")
        fun submit(): String? {
            val raw = input.text.toString().trim()
            if (!SiteDirectory.isValidName(raw)) return t("site_name_too_long", SiteDirectory.NAME_LIMIT)
            if (!host.store.rename(site.origin, raw)) return t("storage_error")
            host.toolbarChanged()
            host.closeSheets(onClosed = onChanged)
            return null
        }
        fieldSheet(t("site_rename_title"), input, t("save")) { submit() }.show()
        focus(input)
    }

    fun confirmRemove(site: Site, onDone: () -> Unit) = notice(
        t("site_remove_title"),
        t("site_remove_text", site.label),
        destructive = t("remove"),
    ) {
        val removal = host.store.remove(site.origin) ?: run { host.storageFailed(); return@notice }
        host.toolbarChanged()
        host.siteRemoved(site, removal.next)
        onDone()
    }

    fun confirmSwitch(site: Site) = notice(
        t("site_switch_title", site.label),
        t("site_switch_text"),
        destructive = null,
    ) {
        if (host.store.select(site.origin)) host.connectTo(site)
    }

    /** A sheet with a heading, a field, its error line, and two buttons. */
    private fun fieldSheet(title: String, input: EditText, confirmLabel: String, submit: () -> String?): Sheet =
        object : Sheet(host) {
            override fun build() {
                val error = Rows.fieldError(context)
                body.addView(Rows.heading(context, title))
                body.addView(input)
                body.addView(error)
                body.addView(Buttons.row(context, t("cancel") to { host.closeSheets() }, confirmLabel to {
                    submit()?.let { reject(input, error, it) }
                }))
            }
        }

    /**
     * A heading, a sentence, and the buttons. [onConfirm] runs only after the
     * sheet has closed, so what it opens is not covered by this sheet.
     */
    private fun notice(title: String, text: String, destructive: String?, onConfirm: () -> Unit) {
        val confirmLabel = destructive ?: t("action_switch")
        host.showSheet(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Style.dp(context, 16), Style.dp(context, 12), Style.dp(context, 16), Style.dp(context, 12))
            addView(Rows.heading(context, title))
            addView(Style.text(context, text, 13f, Style.color(context, R.color.shell_muted)).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, Style.dp(context, 2), 0, Style.dp(context, 18))
                }
            })
            addView(Buttons.row(
                context,
                t("cancel") to { host.closeSheets() },
                confirmLabel to { host.closeSheets(onClosed = onConfirm) },
                destructive = destructive != null,
            ))
        })
    }

    private fun focus(input: EditText) {
        input.post {
            input.requestFocus()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(input, 0)
        }
    }
}

/** The page's dialog actions: equal buttons in a row, the confirming one filled. */
object Buttons {
    fun row(context: Context, vararg actions: Pair<String, () -> Unit>, destructive: Boolean = false): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        setPadding(0, Style.dp(context, 12), 0, 0)
        actions.forEachIndexed { index, (label, action) ->
            val last = index == actions.lastIndex
            val fill = when {
                last && destructive -> Style.color(context, R.color.danger)
                last -> Style.color(context, R.color.shell_text)
                else -> Style.color(context, R.color.shell_soft)
            }
            val ink = when {
                last -> Style.color(context, R.color.shell_background)
                else -> Style.color(context, R.color.shell_text)
            }
            addView(Style.text(context, label, 13f, ink, weight = Style.Weight.MEDIUM).apply {
                gravity = android.view.Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, Style.dp(context, 42), 1f)
                background = Style.roundedSurface(context, fill, 0, 9)
                isClickable = true
                isFocusable = true
                setOnClickListener { action() }
            })
            if (!last) addView(View(context).apply { layoutParams = LinearLayout.LayoutParams(Style.dp(context, 8), 0) })
        }
    }
}
