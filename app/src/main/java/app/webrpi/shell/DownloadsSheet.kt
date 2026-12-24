package app.webrpi.shell

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView

/**
 * The in-app download list: every attachment the shell fetched, newest
 * first, with progress for the active ones and open/share/retry/remove for
 * the settled ones.
 *
 * At most three rows are shown at once; additional rows are reached by
 * scrolling the list. The list keeps its scroll position when a download
 * changes, so progress moves without the sheet being reopened. The activity
 * stays the one that opens files and shares them: the sheet only reports
 * what the user tapped.
 */
class DownloadsSheet(host: SheetHost, private val actions: DownloadsActions) : Sheet(host) {
    companion object {
        private const val VISIBLE_ROWS = 3
    }

    private var unsubscribe: (() -> Unit)? = null
    private var scroller: ScrollView? = null
    private val downloads get() = Downloads.of(context)

    override fun build() {
        val entries = downloads.list()
        body.addView(Rows.heading(context, t("downloads")))
        if (entries.isEmpty()) {
            scroller = null
            body.addView(Style.text(context, t("downloads_empty"), 12.5f, Style.color(context, R.color.shell_muted)).apply {
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(0, Style.dp(context, 2), 0, Style.dp(context, 8))
                }
            })
            return
        }
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 10)
        }
        entries.forEachIndexed { index, entry ->
            list.addView(row(entry))
            if (index < entries.lastIndex) list.addView(divider())
        }
        val maxHeight = Style.dp(context, 48) * VISIBLE_ROWS +
            Style.dp(context, 10) * (VISIBLE_ROWS - 1) +
            Style.dp(context, 6) +
            Style.dp(context, 1) * (VISIBLE_ROWS - 1)
        val scroll = ScrollView(context).apply {
            isVerticalScrollBarEnabled = entries.size > VISIBLE_ROWS
            scrollBarStyle = View.SCROLLBARS_INSIDE_OVERLAY
            addView(list, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scroller = scroll
        body.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, maxHeight))
    }

    private fun row(entry: DownloadEntry): View {
        val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        column.addView(Rows.option(context, entry.name, subtitleOf(entry), leading = leadingIcon(entry)) {
            if (entry.state == DownloadState.DONE) actions.open(entry)
        })
        if (entry.isActive) column.addView(bar(entry))
        val buttons = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(Style.dp(context, 8), 0, Style.dp(context, 8), Style.dp(context, 6))
        }
        when {
            entry.isActive -> buttons.addView(actionButton(t("download_cancel")) { downloads.cancel(entry.id) })
            entry.state == DownloadState.DONE -> {
                buttons.addView(actionButton(t("download_open")) { actions.open(entry) })
                buttons.addView(actionButton(t("download_share")) { actions.share(entry) })
                buttons.addView(actionButton(t("download_remove")) { downloads.remove(entry.id) })
            }
            else -> {
                buttons.addView(actionButton(t("download_retry")) { downloads.retry(entry.id) })
                buttons.addView(actionButton(t("download_remove")) { downloads.remove(entry.id) })
            }
        }
        column.addView(buttons)
        return column
    }

    private fun leadingIcon(entry: DownloadEntry): View = when (entry.state) {
        DownloadState.DONE -> Style.icon(context, LineIcon.CHECK, 16, Style.color(context, R.color.status_online))
        DownloadState.FAILED -> Style.icon(context, LineIcon.DOWNLOAD, 16, Style.color(context, R.color.danger))
        else -> Style.icon(context, LineIcon.DOWNLOAD, 16, Style.color(context, R.color.shell_muted))
    }

    private fun subtitleOf(entry: DownloadEntry): String {
        val language = ShellLanguage.current
        return when (entry.state) {
            DownloadState.QUEUED -> Strings[language, "download_queued"]
            DownloadState.RUNNING -> if (entry.totalBytes > 0) {
                Strings.format(language, "download_progress", formatDownloadSize(entry.bytes), formatDownloadSize(entry.totalBytes))
            } else {
                Strings.format(language, "download_progress_unknown", formatDownloadSize(entry.bytes))
            }
            DownloadState.DONE -> Strings.format(language, "download_done", formatDownloadSize(entry.bytes))
            DownloadState.FAILED -> Strings.format(language, "download_failed_text", DownloadError.text(language, entry.error))
            DownloadState.CANCELLED -> Strings[language, "download_cancelled"]
        }
    }

    /** A thin progress line under an active row, filling from the start. */
    private fun bar(entry: DownloadEntry): View {
        val track = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Style.color(context, R.color.shell_line))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 2)).apply {
                marginStart = Style.dp(context, 8)
                marginEnd = Style.dp(context, 8)
            }
        }
        if (entry.totalBytes > 0) {
            val fraction = (entry.bytes.toFloat() / entry.totalBytes).coerceIn(0f, 1f).coerceAtLeast(0.02f)
            track.addView(View(context).apply { setBackgroundColor(Style.color(context, R.color.shell_accent)) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, fraction))
        }
        return track
    }

    private fun actionButton(label: String, action: () -> Unit): View = Style.text(
        context, label, 12f, Style.color(context, R.color.shell_text), weight = Style.Weight.MEDIUM,
    ).apply {
        gravity = Gravity.CENTER
        setPadding(Style.dp(context, 10), Style.dp(context, 7), Style.dp(context, 10), Style.dp(context, 7))
        background = PressFill(context, Style.color(context, R.color.shell_hover), 8)
        isClickable = true
        isFocusable = true
        setOnClickListener { action() }
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(Style.color(context, R.color.shell_line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 1)).apply { marginStart = Style.dp(context, 8) }
    }

    override fun onShown() {
        unsubscribe?.invoke()
        // Download changes arrive on worker threads; the sheet is a view tree.
        unsubscribe = downloads.subscribe { body.post { if (isAttached()) rebuild() } }
    }

    override fun onDismissed() {
        unsubscribe?.invoke()
        unsubscribe = null
    }

    private fun isAttached(): Boolean = body.windowToken != null

    /** Rebuilds the body in place while the sheet is on screen. */
    private fun rebuild() {
        if (!isAttached()) return
        val scrollY = scroller?.scrollY ?: 0
        body.removeAllViews()
        build()
        scroller?.post { scroller?.scrollTo(0, scrollY) }
    }
}

/** What the download sheet asks the activity to do. */
interface DownloadsActions {
    fun open(entry: DownloadEntry)
    fun share(entry: DownloadEntry)
}

/** Turns a stored failure code into the shell's current language. */
object DownloadError {
    fun text(language: String, code: String): String = when {
        code == "auth" -> Strings[language, "download_error_auth"]
        code == "network" -> Strings[language, "download_error_network"]
        code == "tls" -> Strings[language, "download_error_tls"]
        code == "storage" -> Strings[language, "download_error_storage"]
        code == "interrupted" -> Strings[language, "download_error_interrupted"]
        code == "origin" -> Strings[language, "download_error_origin"]
        code.startsWith("http:") -> Strings.format(language, "download_error_http", code.removePrefix("http:").toIntOrNull() ?: 0)
        else -> Strings[language, "download_error_network"]
    }
}
