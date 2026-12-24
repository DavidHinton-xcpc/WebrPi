package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout

/**
 * The background watch management page: the system switches the watch needs,
 * the system settings shortcuts, the HarmonyOS/Droitong notes and a test
 * notification. It is a page of its own so the settings sheet stays short.
 */
class BackgroundSheet(host: SheetHost) : Sheet(host) {
    override fun build() {
        body.addView(Rows.heading(context, t("background_manage")))
        body.addView(Rows.caption(context, t("background_system")))
        body.addView(switchesGroup())
        if (BackgroundSettings.isHuaweiFamily()) {
            body.addView(Rows.caption(context, t("background_harmony_title")))
            body.addView(note(t("background_vendor")))
        }
        body.addView(Rows.caption(context, t("background_actions")))
        body.addView(actionGroup())
    }

    /**
     * Shortcuts to the system settings the session watch depends on, each
     * showing its current state. The sheet is dismissed first so the next
     * open reads the state fresh.
     */
    private fun switchesGroup(): View {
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
        val startup = Rows.option(
            context,
            t("background_startup"),
            t("background_startup_hint"),
            leading = Style.icon(context, LineIcon.SETTINGS, 16, Style.color(context, R.color.shell_muted)),
        ) { host.closeSheets(onClosed = { BackgroundSettings.openVendorStartupSettings(context) }) }
        return group(battery, notifications, startup)
    }

    /** A test notification for checking that alerts are allowed. */
    private fun actionGroup(): View = group(
        Rows.option(
            context,
            t("background_test_notify"),
            if (BackgroundSettings.notificationsEnabled(context)) t("background_test_sent")
            else t("background_notifications_off"),
            leading = Style.icon(context, LineIcon.SETTINGS, 16, Style.color(context, R.color.shell_muted)),
        ) {
            SessionNotifications(context).ensureChannel()
            SessionNotifications(context).test()
            host.closeSheets()
        },
    )

    /** The vendor guidance as a wrapped paragraph instead of a clipped subtitle. */
    private fun note(text: String): View = Style.text(context, text, 11.5f, Style.color(context, R.color.shell_muted)).apply {
        setLineSpacing(Style.dp(context, 3).toFloat(), 1f)
        setPadding(Style.dp(context, 12), Style.dp(context, 10), Style.dp(context, 12), Style.dp(context, 10))
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), 0, 8)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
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
