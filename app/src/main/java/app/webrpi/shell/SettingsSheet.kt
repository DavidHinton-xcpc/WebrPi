package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout

/**
 * Settings: the language, the site list, and the system switches the session
 * watch depends on. Everything else about the work itself lives on the page.
 */
class SettingsSheet(host: SheetHost, private val forms: SiteForms) : Sheet(host) {
    override fun build() {
        body.addView(Rows.heading(context, t("settings")))
        body.addView(Rows.caption(context, t("language")))
        body.addView(languageSwitch { language ->
            if (ShellLanguage.current == language) return@languageSwitch
            // The page reads its language from localStorage at start-up, so
            // the reload is what carries the new choice into the page.
            host.store.keepLanguage(language)
            ShellLanguage.set(language)
            host.toolbarChanged()
            host.closeSheets()
            host.reloadPage()
        })
        body.addView(Rows.caption(context, t("sites")))
        body.addView(group(
            Rows.option(context, t("site_add"), leading = Style.icon(context, LineIcon.PLUS, 16, Style.color(context, R.color.shell_muted))) {
                host.closeSheets(onClosed = { forms.addSite() })
            },
            Rows.option(context, t("site_manage"), leading = Style.icon(context, LineIcon.PENCIL, 16, Style.color(context, R.color.shell_muted))) {
                host.closeSheets(onClosed = { ManageSitesSheet(host, forms).show() })
            },
        ))
        body.addView(Rows.caption(context, t("background")))
        body.addView(backgroundGroup())
        body.addView(Style.text(context, t("background_vendor"), 11f, Style.color(context, R.color.shell_muted)).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                setMargins(Style.dp(context, 8), Style.dp(context, 8), Style.dp(context, 8), 0)
            }
        })
    }

    /**
     * The two system switches the session watch depends on, each showing its
     * live state. Tapping a row opens the matching system page; the sheet is
     * dismissed first so the status is read fresh on the next open.
     */
    private fun backgroundGroup(): View {
        val batteryOn = BackgroundSettings.ignoringBatteryOptimizations(context)
        val notifyOn = BackgroundSettings.notificationsEnabled(context)
        val battery = Rows.option(
            context,
            t("background_battery"),
            if (batteryOn) t("background_battery_on") else t("background_battery_off"),
            leading = Style.icon(
                context,
                if (batteryOn) LineIcon.CHECK else LineIcon.SETTINGS,
                16,
                Style.color(context, if (batteryOn) R.color.status_online else R.color.shell_muted),
            ),
        ) { host.closeSheets(onClosed = { BackgroundSettings.openBatterySettings(context) }) }
        val notifications = Rows.option(
            context,
            t("background_notifications"),
            if (notifyOn) t("background_notifications_on") else t("background_notifications_off"),
            leading = Style.icon(
                context,
                if (notifyOn) LineIcon.CHECK else LineIcon.SETTINGS,
                16,
                Style.color(context, if (notifyOn) R.color.status_online else R.color.danger),
            ),
        ) { host.closeSheets(onClosed = { BackgroundSettings.openNotificationSettings(context) }) }
        return group(battery, notifications)
    }

    /**
     * The page's `.project-mode` control: a soft track with the chosen
     * segment lifted out by a hairline and a faint shadow.
     */
    private fun languageSwitch(onPick: (String) -> Unit): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        val pad = Style.dp(context, 3)
        setPadding(pad, pad, pad, pad)
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), 0, 8)
        for ((code, label) in listOf("zh" to t("language_zh"), "en" to t("language_en"))) {
            val chosen = ShellLanguage.current == code
            val ink = if (chosen) R.color.shell_text else R.color.shell_muted
            addView(Style.text(context, label, 12f, Style.color(context, ink), if (chosen) Style.Weight.MEDIUM else Style.Weight.NORMAL).apply {
                gravity = android.view.Gravity.CENTER
                background = if (chosen) Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 6) else null
                layoutParams = LinearLayout.LayoutParams(0, Style.dp(context, 36), 1f).apply { marginEnd = pad }
                isClickable = true
                isFocusable = true
                contentDescription = label
                setOnClickListener { onPick(code) }
            })
        }
    }

    /** Rows stacked inside one rounded hairline group, the page's `.settings-group`. */
    private fun group(vararg rows: View): View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 10)
        clipToOutline = true
        rows.forEachIndexed { index, row ->
            addView(row)
            if (index < rows.lastIndex) addView(View(context).apply {
                setBackgroundColor(Style.color(context, R.color.shell_line))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 1)).apply { marginStart = Style.dp(context, 8) }
            })
        }
    }
}
