package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout
import android.widget.CompoundButton
import android.graphics.drawable.GradientDrawable

/**
 * Settings: the language, and the site list. Nothing else lives here, the
 * page has its own settings for everything about the work itself.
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
        // Remembering the sign-in is per site: with none connected there is
        // nothing to remember. The switch asks for the password once, then
        // the shell signs in on its own whenever the session runs out.
        val origin = host.activeOrigin
        if (origin != null) {
            body.addView(Rows.caption(context, t("settings_signin")))
            body.addView(group(
                Rows.option(
                    context,
                    t("remember_password"),
                    null,
                    trailing = rememberSwitch(origin),
                ) {},
            ))
        }
    }

    /**
     * The remember switch: it carries the state and the action itself, so
     * the row's click can stay empty. Turning it on without a stored
     * password asks for one; turning it off forgets.
     */
    private fun rememberSwitch(origin: String): CompoundButton = object : CompoundButton(context) {
        private val track = GradientDrawable().apply { shape = GradientDrawable.RECTANGLE }
        private val thumb = GradientDrawable().apply { shape = GradientDrawable.OVAL }
        private var checkedState = host.passwords.remember(origin)

        init {
            buttonDrawable = null
            isClickable = true
            isFocusable = true
            contentDescription = t("remember_password")
            isChecked = checkedState
            paintIt()
            setOnClickListener { toggle() }
        }

        override fun toggle() {
            val next = !checkedState
            if (next && !host.passwords.has(origin)) {
                host.closeSheets { host.requestSignIn(store = true) }
                return
            }
            if (next != checkedState) {
                checkedState = next
                isChecked = next
                paintIt()
                if (!host.passwords.remember(origin, next)) host.storageFailed() else host.toolbarChanged()
            }
        }

        private fun paintIt() {
            background = track.apply {
                cornerRadius = Style.dp(context, 12).toFloat()
                setColor(Style.color(context, if (checkedState) R.color.shell_accent else R.color.shell_soft))
                setStroke(Style.dp(context, 1).coerceAtLeast(1), Style.color(context, R.color.shell_line))
            }
            thumb.setColor(Style.color(context, if (checkedState) R.color.shell_background else R.color.shell_accent))
            thumb.setSize(Style.dp(context, 18), Style.dp(context, 18))
            val pad = Style.dp(context, 3)
            val travel = Style.dp(context, 20)
            setCompoundDrawables(if (checkedState) null else thumb, null, if (checkedState) thumb else null, null)
            setPadding(if (checkedState) pad + travel else pad, pad, if (checkedState) pad else pad + travel, pad)
        }
    }.apply {
        layoutParams = LinearLayout.LayoutParams(Style.dp(context, 46), Style.dp(context, 26)).apply { marginEnd = Style.dp(context, 8) }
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
