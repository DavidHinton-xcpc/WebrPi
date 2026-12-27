package app.webrpi.shell

import android.view.View
import android.widget.LinearLayout

/**
 * The "open with" picker for one finished download.
 *
 * Rows, in order: the device's file manager, then every app the system
 * resolver would have offered for the file's type. The file manager comes
 * first and is always present because it is the one target that works for
 * every file — the system chooser leaves it out for exactly the types the
 * user has trouble with (see [OpenWith]).
 *
 * The activity does the work; the sheet only reports which row was tapped.
 */
class OpenWithSheet(host: SheetHost, private val entry: DownloadEntry, private val actions: Actions) : Sheet(host) {
    /** What the picker asks the activity to do. */
    interface Actions {
        fun openInFileManager(entry: DownloadEntry)
        fun openWith(entry: DownloadEntry, target: OpenWith.Target.App)
    }

    private val targets by lazy { OpenWith.targets { OpenWith.apps(context, uri, entry.mimeType.ifBlank { MimeTypes.forName(entry.name) }) } }

    /** The private copy's URI, built the same way the share sheet builds it. */
    private val uri get() = Downloads.of(context).uriFor(entry.id)

    override fun build() {
        body.addView(Rows.heading(context, t("open_with_title")))
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = Style.roundedSurface(context, Style.color(context, R.color.shell_background), Style.color(context, R.color.shell_line), 10)
        }
        targets.forEachIndexed { index, target ->
            list.addView(row(target))
            if (index < targets.lastIndex) list.addView(divider())
        }
        body.addView(list)
    }

    private fun row(target: OpenWith.Target): View = Rows.option(
        context,
        OpenWith.label(context, target).toString(),
        when (target) {
            OpenWith.Target.FileManager -> t("open_with_file_manager_hint")
            is OpenWith.Target.App -> null
        },
        leading = when (target) {
            OpenWith.Target.FileManager -> Style.icon(context, LineIcon.DOWNLOAD, 16, Style.color(context, R.color.shell_muted))
            is OpenWith.Target.App -> appIcon(target)
        },
    ) {
        when (target) {
            OpenWith.Target.FileManager -> actions.openInFileManager(entry)
            is OpenWith.Target.App -> actions.openWith(entry, target)
        }
    }

    /** The app's own icon, sized like the shell's line icons so rows line up. */
    private fun appIcon(target: OpenWith.Target.App): View = android.widget.ImageView(context).apply {
        setImageDrawable(target.info.loadIcon(context.packageManager))
        scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(Style.dp(context, 16), Style.dp(context, 16))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(Style.color(context, R.color.shell_line))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Style.dp(context, 1)).apply { marginStart = Style.dp(context, 8) }
    }
}
