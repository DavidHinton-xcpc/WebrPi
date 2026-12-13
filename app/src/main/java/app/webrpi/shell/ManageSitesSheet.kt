package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout

/**
 * Every site, each with rename and remove. The list is the user's: nothing
 * in it is exempt from either.
 */
class ManageSitesSheet(host: SheetHost, private val forms: SiteForms) : Sheet(host) {
    override fun build() {
        body.addView(Rows.heading(context, t("site_manage")))
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 10)
        }
        val sites = host.store.sites()
        if (sites.isEmpty()) body.addView(Style.text(context, t("site_none_text"), 12.5f, Style.color(context, R.color.shell_muted)).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(0, Style.dp(context, 2), 0, Style.dp(context, 6))
            }
        })
        sites.forEachIndexed { index, site ->
            val status = Style.statusDot(context)
            val row = Rows.option(context, site.label, site.displayAddress, leading = status) {}
            // Tapping the row itself does nothing here: rename and remove are
            // the only actions, and they must not fire from a stray tap.
            val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
            actions.addView(Style.iconButton(context, LineIcon.PENCIL, t("site_rename"), 16).apply {
                setOnClickListener { forms.renameSite(site) { show() } }
            })
            actions.addView(Style.iconButton(context, LineIcon.TRASH, t("site_remove"), 16).apply {
                setOnClickListener { forms.confirmRemove(site) { show() } }
            })
            row.addView(actions)
            list.addView(row)
            if (index < sites.lastIndex) list.addView(divider())
            host.probe(site) { up ->
                Style.setStatusDot(status, Style.color(context, if (up) R.color.status_online else R.color.status_offline))
            }
        }
        body.addView(list)
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(Style.color(context, R.color.shell_line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 1)).apply { marginStart = Style.dp(context, 8) }
    }
}
