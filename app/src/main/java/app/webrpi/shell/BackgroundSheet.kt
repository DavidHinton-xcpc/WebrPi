package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout

/**
 * The background watch management page: the system switches the watch needs,
 * the live status and diagnostics, and the test notification. It is a page of
 * its own so the settings sheet stays short; the main settings sheet only
 * shows a one-line status row that opens this sheet.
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
        body.addView(Rows.caption(context, t("watch_status")))
        body.addView(statusGroup())
    }

    /**
     * The two system switches the session watch depends on, each showing its
     * live state. Tapping a row opens the matching system page; the sheet is
     * dismissed first so the status is read fresh on the next open.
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

    /**
     * Live diagnostics and two actions: read the node now, or post a test
     * notification so the user can tell a silent channel from a dead watcher.
     * The row subtitles read fresh on every sheet open; the sheet is dismissed
     * before either action so the next open shows the new state.
     */
    private fun statusGroup(): View {
        val state = SessionWatchState(context)
        val last = state.lastCheckedAt()
        val running = SessionWatchService.isRunning()
        val statusText = if (last == 0L) t("watch_waiting")
            else {
                val ago = elapsed(language, last)
                if (running && System.currentTimeMillis() - last < 120_000L) {
                    Strings.format(language, "background_watch_alive", ago)
                } else {
                    Strings.format(language, "background_watch_stale", ago)
                }
            }
        val watchdog = state.watchdogCount()
        val watchdogText = if (watchdog <= 0) null
            else Strings.format(
                language,
                "background_watchdog",
                watchdog,
                elapsed(language, maxOf(state.watchdogLastAt(), last)),
            )
        val fgs = state.foregroundType()
        val fgsText = if (fgs == 0) null else Strings.format(language, "background_fgs_type", "0x" + fgs.toString(16))
        val status = Rows.option(
            context,
            t("watch_title"),
            statusText,
            leading = Style.icon(
                context,
                if (running) LineIcon.CHECK else LineIcon.SETTINGS,
                16,
                Style.color(context, if (running) R.color.status_online else R.color.shell_muted),
            ),
        ) {
            // Tapping runs one immediate check, then closes the sheet.
            origin()?.let { target ->
                Thread({ SessionNotifier.checkOnce(context.applicationContext, target) }, "rpi-session-sheet-check")
                    .apply { isDaemon = true }.start()
            }
            host.closeSheets()
        }
        val diagnostics = if (watchdogText == null && fgsText == null) null else Rows.option(
            context,
            t("background_diagnostics"),
            listOfNotNull(watchdogText, fgsText).joinToString(" · "),
            leading = Style.icon(context, LineIcon.SETTINGS, 16, Style.color(context, R.color.shell_muted)),
        ) { host.closeSheets() }
        val test = Rows.option(
            context,
            t("background_test_notify"),
            if (BackgroundSettings.notificationsEnabled(context)) t("background_test_sent")
            else t("background_notifications_off"),
            leading = Style.icon(context, LineIcon.SETTINGS, 16, Style.color(context, R.color.shell_muted)),
        ) {
            SessionNotifications(context).ensureChannel()
            SessionNotifications(context).test()
            host.closeSheets()
        }
        val rows = listOfNotNull(status, diagnostics, test)
        return group(*rows.toTypedArray())
    }

    /** The vendor guidance as a wrapped paragraph instead of a clipped subtitle. */
    private fun note(text: String): View = Style.text(context, text, 11.5f, Style.color(context, R.color.shell_muted)).apply {
        setLineSpacing(Style.dp(context, 3).toFloat(), 1f)
        setPadding(Style.dp(context, 12), Style.dp(context, 10), Style.dp(context, 12), Style.dp(context, 10))
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), 0, 8)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
    }

    private fun origin(): String? = host.store.selectedOrigin()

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

    companion object {
        /** Coarse elapsed text for status rows; matches the standing notification. */
        fun elapsed(language: String, then: Long): String {
            val minutes = (System.currentTimeMillis() - then) / 60_000
            return when {
                minutes < 1 -> Strings[language, "watch_under_minute"]
                minutes < 60 -> Strings.format(language, "watch_minutes", minutes.toInt())
                else -> Strings.format(language, "watch_hours", (minutes / 60).toInt())
            }
        }
    }
}
