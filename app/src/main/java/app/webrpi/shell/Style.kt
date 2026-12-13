package app.webrpi.shell

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * The page's visual language, in native views. Every value here was measured
 * from the deployed site's CSS, so the shell reads as the top strip of the
 * page instead of a browser frame around it.
 */
object Style {
    /** `--ui-transition` of the page. */
    const val TRANSITION_MS = 160L

    /** `--ui-touch-height` of the page: the smallest comfortable touch target. */
    const val TOUCH_DP = 40

    fun dp(context: Context, value: Int) = (value * context.resources.displayMetrics.density).toInt()

    fun color(context: Context, id: Int): Int = context.getColor(id)


    /**
     * A touch target holding a line icon, the page's `.icon-button`:
     * nothing at rest, a soft disc under the finger, the icon itself turning
     * from muted to full strength while pressed.
     */
    fun iconButton(context: Context, icon: LineIcon, description: String, sizeDp: Int = 20): ImageView {
        val muted = color(context, R.color.shell_muted)
        val glyph = LineIconDrawable(icon)
        glyph.setColor(muted)
        return ImageView(context).apply {
            setImageDrawable(glyph)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = description
            isFocusable = true
            background = PressFill(context, color(context, R.color.shell_hover), TOUCH_DP / 2)
            layoutParams = LinearLayout.LayoutParams(dp(context, TOUCH_DP), dp(context, TOUCH_DP)).also { it.gravity = Gravity.CENTER }
            setPadding(dp(context, (TOUCH_DP - sizeDp) / 2), dp(context, (TOUCH_DP - sizeDp) / 2), dp(context, (TOUCH_DP - sizeDp) / 2), dp(context, (TOUCH_DP - sizeDp) / 2))
        }
    }

    /** A plain line icon with no touch target of its own, e.g. inside a row. */
    fun icon(context: Context, icon: LineIcon, sizeDp: Int, color: Int): ImageView = ImageView(context).apply {
        setImageDrawable(LineIconDrawable(icon).apply { setColor(color) })
        scaleType = ImageView.ScaleType.FIT_CENTER
        layoutParams = LinearLayout.LayoutParams(dp(context, sizeDp), dp(context, sizeDp))
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /**
     * The status dot the page puts next to its connection state: 7dp on
     * mobile, a flat disc with no ring.
     */
    fun statusDot(context: Context): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(dp(context, 7), dp(context, 7))
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color(context, R.color.status_checking))
        }
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    fun setStatusDot(view: View, color: Int) {
        (view.background.mutate() as GradientDrawable).setColor(color)
    }

    /** Whether a text is semi-bold, as the page's `font-weight: 550`. */
    enum class Weight { NORMAL, MEDIUM, SEMI_BOLD }

    fun text(context: Context, text: CharSequence, sizeSp: Float, color: Int, weight: Weight = Weight.NORMAL): TextView =
        TextView(context).apply {
            this.text = text
            textSize = sizeSp
            setTextColor(color)
            typeface = typeface(context, weight)
            includeFontPadding = false
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

    /**
     * The page asks for 450, 550 and 600. Android has normal, medium and
     * bold; the medium family is the closest to all three of the page's
     * in-between weights, so nothing here is heavier than the page's text.
     */
    private fun typeface(context: Context, weight: Weight): Typeface = when (weight) {
        Weight.NORMAL -> Typeface.create("sans-serif", Typeface.NORMAL)
        Weight.MEDIUM, Weight.SEMI_BOLD -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    /** Rounded, hairline-bordered surface: the page's `.settings-group` / `.dropdown-popover`. */
    fun roundedSurface(context: Context, fill: Int, border: Int, radiusDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadii = FloatArray(8) { dp(context, radiusDp).toFloat() }
        setColor(fill)
        setStroke(dp(context, 1).coerceAtLeast(1), border)
    }
}
