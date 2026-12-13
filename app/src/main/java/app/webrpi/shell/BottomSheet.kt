package app.webrpi.shell

import android.app.Dialog
import android.content.Context
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout

/**
 * A panel that rises from the bottom edge, the way the page presents its
 * session switcher. Tapping the dimmed area above it, or back, dismisses it.
 *
 * A plain [Dialog] with its own window: it dims the WebView too and handles
 * back on its own, with no state left in the activity.
 */
class BottomSheet(context: Context) : Dialog(context) {
    private val scrim = FrameLayout(context)
    private val panel = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        elevation = Style.dp(context, 8).toFloat()
    }
    private var body: View? = null
    private var closing = false

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCancelable(true)
        setCanceledOnTouchOutside(true)
        setContentView(scrim, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        scrim.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.BOTTOM
        })
    }

    /** The sheet's body. Call before [show]. */
    fun content(view: View) {
        body = view
        panel.addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.apply {
            setBackgroundDrawable(ColorDrawable(0))
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setWindowAnimations(0)
            // With a field in the sheet, the keyboard pushes the sheet up
            // instead of covering it.
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            statusBarColor = Style.color(context, R.color.shell_background)
            navigationBarColor = Style.color(context, R.color.shell_background)
        }
    }

    override fun onStart() {
        super.onStart()
        scrim.setOnClickListener { dismiss() }
        scrim.setBackgroundColor(Style.color(context, R.color.scrim))
        // The page's sheets: a flat top edge with a hairline, no corner radius,
        // and the shadow the page draws above it.
        panel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Style.color(context, R.color.shell_background))
            setStroke(Style.dp(context, 1).coerceAtLeast(1), Style.color(context, R.color.shell_line))
        }
        scrim.alpha = 0f
        panel.translationY = Style.dp(context, 90).toFloat()
        scrim.animate().alpha(1f).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        panel.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(1.6f)).start()
        scrim.setOnApplyWindowInsetsListener { _, insets ->
            val pad = Style.dp(context, 16)
            if (Build.VERSION.SDK_INT >= 30) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                body?.setPadding(bars.left + pad, 0, bars.right + pad, maxOf(bars.bottom, pad))
                WindowInsets.CONSUMED
            } else {
                @Suppress("DEPRECATION")
                body?.setPadding(
                    insets.systemWindowInsetLeft + pad, 0,
                    insets.systemWindowInsetRight + pad, maxOf(insets.systemWindowInsetBottom, pad),
                )
                @Suppress("DEPRECATION")
                insets.consumeSystemWindowInsets()
            }
        }
    }

    override fun dismiss() {
        if (closing || !isShowing) return super.dismiss()
        closing = true
        scrim.animate().alpha(0f).setDuration(150).setInterpolator(DecelerateInterpolator()).start()
        panel.animate().translationY(Style.dp(context, 90).toFloat()).setDuration(200).setInterpolator(DecelerateInterpolator()).start()
        panel.postDelayed({ super.dismiss() }, 200)
    }

    override fun onStop() {
        panel.animate().cancel()
        scrim.animate().cancel()
        super.onStop()
    }
}
