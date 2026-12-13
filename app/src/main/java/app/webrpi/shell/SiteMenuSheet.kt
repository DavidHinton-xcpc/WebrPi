package app.webrpi.shell

import android.widget.LinearLayout

/**
 * The sheet behind the site control: every recorded site, the current one
 * marked. Adding and managing live only in settings; this sheet is just a
 * switcher, like the page's session list.
 */
class SiteMenuSheet(host: SheetHost, private val forms: SiteForms) : Sheet(host) {
    override fun build() {
        val current = host.store.current()
        val sites = host.store.sites()
        body.addView(Rows.heading(context, t("sites")))
        if (sites.isEmpty()) {
            body.addView(Style.text(context, t("site_none_text"), 12.5f, Style.color(context, R.color.shell_muted)).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, Style.dp(context, 2), 0, Style.dp(context, 6))
                }
            })
        }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        sites.forEach { site ->
            val status = Style.statusDot(context)
            val row = Rows.option(
                context,
                site.label,
                site.displayAddress,
                leading = status,
                selected = site.origin == current?.origin,
                trailing = if (site.origin == current?.origin) Style.icon(context, LineIcon.CHECK, 16, Style.color(context, R.color.shell_text)) else null,
            ) {
                // The next sheet rises only once this one has dropped away.
                if (site.origin != current?.origin) host.closeSheets(onClosed = { forms.confirmSwitch(site) })
                else host.closeSheets()
            }
            list.addView(row)
            host.probe(site) { up ->
                Style.setStatusDot(status, Style.color(context, if (up) R.color.status_online else R.color.status_offline))
            }
        }
        body.addView(list)
    }
}
