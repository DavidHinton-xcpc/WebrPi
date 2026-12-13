package app.webrpi.shell

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout

/**
 * Rows and headings in the style of the page's session sheet.
 *
 * Measured from the deployed site: rows are 48dp tall with a 7px status dot,
 * a 12.5sp title over a 10sp muted subtitle, and the selected row is a soft
 * fill inside a hairline border. Nothing here has an elevation or a shadow.
 */
object Rows {
    fun column(context: Context, vararg children: View) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        children.forEach { addView(it) }
    }

    /** The page's `h2` in a sheet heading: 14sp, semi-bold, 36dp tall. */
    fun heading(context: Context, text: String) = Style.text(context, text, 14f, Style.color(context, R.color.shell_text), weight = Style.Weight.SEMI_BOLD).apply {
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Style.dp(context, 36))
    }

    /** A small muted caption above a group, the page's `h3` in settings. */
    fun caption(context: Context, text: String) = Style.text(context, text, 11f, Style.color(context, R.color.shell_muted), weight = Style.Weight.MEDIUM).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Style.dp(context, 14)
            bottomMargin = Style.dp(context, 6)
            marginStart = Style.dp(context, 8)
        }
    }

    /**
     * A tappable row: a leading icon or dot, a title over a subtitle, and
     * optional trailing icons. [selected] gets the soft fill and border the
     * page uses for the current session.
     */
    fun option(
        context: Context,
        title: String,
        subtitle: String? = null,
        leading: View? = null,
        selected: Boolean = false,
        trailing: View? = null,
        onClick: () -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pad = Style.dp(context, 8)
        setPadding(pad, 0, pad, 0)
        minimumHeight = Style.dp(context, 48)
        isClickable = true
        isFocusable = true
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        background = rowBackground(context, selected)
        // The leading slot is always reserved, so titles line up whether or
        // not a row has an icon there.
        val slotWidth = Style.dp(context, 16)
        val slotGap = Style.dp(context, 9)
        val lead = leading ?: space(context, 16)
        lead.layoutParams = LinearLayout.LayoutParams(slotWidth, slotWidth).apply { rightMargin = slotGap }
        addView(lead)
        val copy = column(context, titleView(context, title), *listOfNotNull(subtitle?.let { subtitleView(context, it) }).toTypedArray()).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        addView(copy)
        trailing?.let { addView(it) }
        setOnClickListener { onClick() }
    }

    private fun titleView(context: Context, text: String) =
        Style.text(context, text, 12.5f, Style.color(context, R.color.shell_text), weight = Style.Weight.MEDIUM)
            .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }

    private fun subtitleView(context: Context, text: String) =
        Style.text(context, text, 10f, Style.color(context, R.color.shell_muted))
            .apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.MIDDLE }

    /**
     * A selected row is the page's soft fill inside a hairline; on top of
     * that, the hover fill fades in while the row is pressed.
     */
    private fun rowBackground(context: Context, selected: Boolean) = android.graphics.drawable.LayerDrawable(
        arrayOf(
            Style.roundedSurface(context, if (selected) Style.color(context, R.color.shell_soft) else 0, if (selected) Style.color(context, R.color.shell_line) else 0, 8),
            PressFill(context, Style.color(context, R.color.shell_hover), 8),
        ),
    )

    fun space(context: Context, widthDp: Int) = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(Style.dp(context, widthDp), 0)
    }

    /** The page's search input in a sheet: soft fill, hairline border, 16sp. */
    fun input(context: Context, hint: String, initial: String = "", uri: Boolean = false) = EditText(context).apply {
        setSingleLine()
        this.hint = hint
        setText(initial)
        textSize = 16f
        setHintTextColor(Style.color(context, R.color.shell_muted))
        setTextColor(Style.color(context, R.color.shell_text))
        if (uri) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
        setPadding(Style.dp(context, 10), 0, Style.dp(context, 10), 0)
        background = Style.roundedSurface(context, Style.color(context, R.color.shell_soft), Style.color(context, R.color.shell_line), 8)
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Style.dp(context, 44)).apply { topMargin = Style.dp(context, 8) }
        setSelection(text.length)
    }

    /** An inline error under an input, in the page's danger colour. */
    fun fieldError(context: Context) = Style.text(context, "", 11f, Style.color(context, R.color.danger)).apply {
        visibility = View.GONE
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = Style.dp(context, 6); marginStart = Style.dp(context, 2)
        }
    }
}
