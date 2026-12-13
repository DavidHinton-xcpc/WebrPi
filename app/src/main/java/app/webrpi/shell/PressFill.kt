package app.webrpi.shell

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.view.animation.DecelerateInterpolator

/**
 * A rounded fill that fades in while its view is pressed and fades out when
 * the press ends, over the page's `--ui-transition`.
 *
 * A state-list drawable switches in one frame, which reads as a flicker on a
 * touch screen. Animating the fill is what makes a press feel deliberate, and
 * it is the only pressed feedback the page's own rows give.
 */
class PressFill(context: Context, private val fill: Int, radiusDp: Int) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val radius = Style.dp(context, radiusDp).toFloat()
    private var fraction = 0f
    private var animator: ValueAnimator? = null

    // Pressed and released are two states, so the drawable is told about both.
    override fun isStateful() = true

    override fun onStateChange(state: IntArray): Boolean {
        val pressed = state.contains(android.R.attr.state_pressed)
        val target = if (pressed) 1f else 0f
        if (fraction == target) return false
        animator?.cancel()
        animator = ValueAnimator.ofFloat(fraction, target).apply {
            duration = Style.TRANSITION_MS
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                fraction = it.animatedValue as Float
                invalidateSelf()
            }
            start()
        }
        return true
    }

    override fun draw(canvas: Canvas) {
        if (fraction <= 0f) return
        paint.color = (fill and 0x00FFFFFF) or ((Color.alpha(fill) * fraction).toInt() shl 24)
        val b = bounds
        canvas.drawRoundRect(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(), radius, radius, paint)
    }

    override fun setAlpha(alpha: Int) { /* the fill's own alpha is used */ }

    @Deprecated("Deprecated in Java")
    override fun getOpacity() = android.graphics.PixelFormat.TRANSLUCENT

    override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
        paint.colorFilter = colorFilter
    }
}
