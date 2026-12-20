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
        body.addView(statusGroup())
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
        val startup = Rows.option(
            context,
            t("background_startup"),
            if (BackgroundSettings.isHuaweiFamily()) t("background_vendor") else t("background_startup_hint"),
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
                val ago = elapsedText(last)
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
                elapsedText(maxOf(state.watchdogLastAt(), last)),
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
            // Tapping runs one immediate check, then rebuilds the sheet.
            origin(host)?.let { target ->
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
        return group(*rows.toTypedArray()).also {
            // Give the rows the same spacing as the other groups.
            (it.layoutParams as? LinearLayout.LayoutParams)?.topMargin = Style.dp(context, 8)
        }
    }

    private fun origin(host: SheetHost): String? = host.store.selectedOrigin()

    /** Coarse elapsed text for status rows; matches the standing notification. */
    private fun elapsedText(then: Long): String {
        val minutes = (System.currentTimeMillis() - then) / 60_000
        return when {
            minutes < 1 -> t("watch_under_minute")
            minutes < 60 -> Strings.format(language, "watch_minutes", minutes.toInt())
            else -> Strings.format(language, "watch_hours", (minutes / 60).toInt())
        }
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
