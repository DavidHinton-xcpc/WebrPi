package app.webrpi.shell

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout

/** What the toolbar asks its owner to do. */
interface ToolbarActions {
    fun openSiteMenu()
    fun openSettings()
    fun refresh()
    fun openDownloads()
}

/** Whether the active site answers. */
enum class SiteStatus { ONLINE, OFFLINE, CHECKING }

/**
 * The strip above the page: the current site with its connection state, a
 * refresh button, and settings.
 *
 * The site control shows one thing: the site's name, centred against its
 * status dot, left-aligned in the toolbar. The address is left out — it is
 * visible in site management when it matters. The name is whatever the user
 * chose to call the site, and takes the ellipsis when it is long.
 */
@Suppress("ViewConstructor") // built in code only; never inflated from XML
class Toolbar(context: Context, private val store: SiteStore, private val actions: ToolbarActions) : LinearLayout(context) {
    private val dot = Style.statusDot(context)
    private val name = Style.text(context, "", 15f, Style.color(context, R.color.shell_text), weight = Style.Weight.MEDIUM)
    private val site = LinearLayout(context)
    private val refreshIcon: ImageView
    private val downloadsIcon: ImageView
    private val settingsIcon: ImageView
    private var status: SiteStatus? = null

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(Style.color(context, R.color.shell_background))
        val pad = Style.dp(context, 6)
        setPadding(pad, 0, pad, 0)
        layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Style.dp(context, HEIGHT_DP))

        site.apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            background = pressedDisc(context, radiusDp = 8)
            setPadding(Style.dp(context, 8), 0, Style.dp(context, 8), 0)
            layoutParams = LayoutParams(0, Style.dp(context, HEIGHT_DP), 1f)
            addView(dot, LayoutParams(Style.dp(context, 8), Style.dp(context, 8)).also { it.rightMargin = Style.dp(context, 10) })
            // Weight 1 keeps the chevron at the end of the control and lets
            // a long name ellipsize instead of pushing the icons off screen.
            name.maxLines = 1
            name.ellipsize = android.text.TextUtils.TruncateAt.END
            addView(name, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(Style.icon(context, LineIcon.CHEVRON_DOWN, 16, Style.color(context, R.color.shell_muted)).apply {
                layoutParams = LayoutParams(Style.dp(context, 16), Style.dp(context, 16)).also { it.leftMargin = Style.dp(context, 6) }
            })
            setOnClickListener { actions.openSiteMenu() }
        }
        addView(site)

        refreshIcon = Style.iconButton(context, LineIcon.REFRESH, Strings[ShellLanguage.current, "refresh"])
        downloadsIcon = Style.iconButton(context, LineIcon.DOWNLOAD, Strings[ShellLanguage.current, "downloads"])
        settingsIcon = Style.iconButton(context, LineIcon.SETTINGS, Strings[ShellLanguage.current, "settings"])
        refreshIcon.setOnClickListener {
            actions.refresh()
            spinRefresh()
        }
        downloadsIcon.setOnClickListener { actions.openDownloads() }
        settingsIcon.setOnClickListener { actions.openSettings() }
        addView(refreshIcon)
        addView(downloadsIcon)
        addView(settingsIcon)
        render()
    }

    /** Transparent at rest, the page's hover fill fading in under the finger. */
    private fun pressedDisc(context: Context, radiusDp: Int) = android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf((Style.color(context, R.color.shell_text) and 0x00FFFFFF) or 0x1F000000),
        PressFill(context, Style.color(context, R.color.shell_hover), radiusDp),
        null,
    )

    /**
     * One full turn, decelerating, the way a pull-to-refresh spinner settles.
     * The turn always starts from 0 so repeated taps keep spinning instead of
     * adding up to a rotation that no longer animates.
     */
    private fun spinRefresh() {
        refreshIcon.animate().cancel()
        refreshIcon.rotation = 0f
        refreshIcon.animate().rotation(360f).setDuration(560)
            .setInterpolator(android.view.animation.DecelerateInterpolator(1.4f)).start()
    }

    /** Reads the current site and language into the views; no site yet shows that. */
    fun render() {
        val siteInfo = store.current()
        name.text = siteInfo?.label ?: Strings[ShellLanguage.current, "site_none"]
        site.contentDescription = Strings[ShellLanguage.current, "site_switch"]
        refreshIcon.contentDescription = Strings[ShellLanguage.current, "refresh"]
        downloadsIcon.contentDescription = Strings[ShellLanguage.current, "downloads"]
        settingsIcon.contentDescription = Strings[ShellLanguage.current, "settings"]
        applyStatus(status)
    }

    fun setStatus(state: SiteStatus) {
        val changed = status != state
        status = state
        applyStatus(state)
        // A short fade at the moment of change: the colour is read fresh from
        // the drawable each frame while the view animates.
        if (changed && isAttachedToWindow && state != SiteStatus.CHECKING) {
            dot.alpha = 0.25f
            dot.animate().alpha(1f).setDuration(Style.TRANSITION_MS).start()
        }
    }

    private fun applyStatus(state: SiteStatus?) {
        val color = when (state) {
            SiteStatus.ONLINE -> Style.color(context, R.color.status_online)
            SiteStatus.OFFLINE -> Style.color(context, R.color.status_offline)
            // Not asked yet, or asking.
            else -> Style.color(context, R.color.status_checking)
        }
        Style.setStatusDot(dot, color)
    }

    companion object {
        const val HEIGHT_DP = 50
    }
}
