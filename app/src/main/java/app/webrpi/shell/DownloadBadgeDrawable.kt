package app.webrpi.shell

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

/**
 * What the toolbar's download button shows while something is happening.
 *
 * A finished download used to leave no trace in the shell at all: the list
 * lived behind the button, so after tapping a link there was nothing to say
 * whether the file had arrived. The icon now carries that by itself — a ring
 * that fills as an active download progresses, a tick that pops in when it
 * finishes, a mark when it fails — and goes back to the plain arrow once the
 * user has looked at the list.
 *
 * Drawn rather than animated with several drawables: the ring and the tick
 * both have to fade into the arrow at the same spot, and a Canvas drawable
 * keeps the two bars and the progress arc in one place.
 */
class DownloadBadgeDrawable(
    private val accent: Int,
    private val done: Int,
    private val danger: Int,
    private val muted: Int,
) : Drawable() {
    private val arrow = Path().apply {
        var at = 0
        val icon = LineIcon.DOWNLOAD
        for (count in icon.counts) {
            moveTo(icon.points[at], icon.points[at + 1])
            for (i in 1 until count) {
                val p = at + i * 2
                lineTo(icon.points[p], icon.points[p + 1])
            }
            at += count * 2
        }
    }
    private val tick = Path().apply {
        val icon = LineIcon.CHECK
        var at = 0
        for (count in icon.counts) {
            moveTo(icon.points[at], icon.points[at + 1])
            for (i in 1 until count) {
                val p = at + i * 2
                lineTo(icon.points[p], icon.points[p + 1])
            }
            at += count * 2
        }
    }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    /** 0..1 progress of the active download; negative when nothing is active. */
    private var progress = -1f
    private var state = Mode.IDLE

    private enum class Mode { IDLE, ACTIVE, DONE, FAILED }

    /** No download in flight and nothing to announce. */
    fun idle() {
        if (state == Mode.IDLE && progress < 0f) return
        state = Mode.IDLE
        progress = -1f
        invalidateSelf()
    }

    /** An active download at [fraction] (0..1), or unknown (-1). */
    fun active(fraction: Float) {
        val next = if (fraction > 0f) fraction.coerceIn(0f, 1f) else -1f
        if (state == Mode.ACTIVE && next == progress) return
        state = Mode.ACTIVE
        progress = next
        invalidateSelf()
    }

    /** A download just finished: show the tick. */
    fun finished() {
        if (state == Mode.DONE) return
        state = Mode.DONE
        progress = -1f
        invalidateSelf()
    }

    /** A download failed: show the mark. */
    fun failed() {
        if (state == Mode.FAILED) return
        state = Mode.FAILED
        progress = -1f
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        val bounds = bounds
        if (bounds.width() <= 0 || bounds.height() <= 0) return
        if (fill.alpha == 0 && stroke.alpha == 0) return
        val scale = minOf(bounds.width(), bounds.height()) / 24f
        canvas.save()
        canvas.translate(
            bounds.left + (bounds.width() - 24f * scale) / 2f,
            bounds.top + (bounds.height() - 24f * scale) / 2f,
        )
        canvas.scale(scale, scale)
        stroke.strokeWidth = STROKE
        when (state) {
            Mode.IDLE -> drawArrow(canvas, muted, 1f)
            Mode.ACTIVE -> {
                drawRing(canvas)
                drawArrow(canvas, accent, 0.85f)
            }
            Mode.DONE -> {
                drawRing(canvas, done, 1f, complete = true)
                drawTick(canvas, done)
            }
            Mode.FAILED -> {
                drawRing(canvas, danger, 1f, complete = true)
                drawCross(canvas, danger)
            }
        }
        canvas.restore()
    }

    private fun drawArrow(canvas: Canvas, color: Int, alpha: Float) {
        stroke.color = color
        stroke.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        stroke.pathEffect = null
        canvas.drawPath(arrow, stroke)
    }

    /**
     * A 24-unit ring around the icon; fills clockwise as [progress] grows.
     * With [complete] the ring is the full circle, which is the finished or
     * failed state the tick and the cross sit inside.
     */
    private fun drawRing(canvas: Canvas, color: Int = accent, alpha: Float = 1f, complete: Boolean = false) {
        val inset = 2.5f
        val rect = Rect()
        rect.set(inset.toInt(), inset.toInt(), (24 - inset).toInt(), (24 - inset).toInt())
        stroke.pathEffect = null
        stroke.color = color
        stroke.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        if (complete) {
            canvas.drawArc(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), -90f, 360f, false, stroke)
            return
        }
        // The track: the whole circle, faint.
        stroke.alpha = (255 * alpha * 0.22f).toInt().coerceIn(0, 255)
        canvas.drawArc(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), 0f, 360f, false, stroke)
        // The moving part: the known progress, or a spinning quarter arc.
        stroke.alpha = (255 * alpha).toInt().coerceIn(0, 255)
        val sweep = if (progress >= 0f) 360f * progress else 90f
        val start = if (progress >= 0f) -90f else spinAngle
        canvas.drawArc(rect.left.toFloat(), rect.top.toFloat(), rect.right.toFloat(), rect.bottom.toFloat(), start, sweep, false, stroke)
    }

    private fun drawTick(canvas: Canvas, color: Int) {
        stroke.color = color
        stroke.alpha = 255
        stroke.strokeWidth = STROKE * 1.15f
        // Centre the tick inside the ring.
        canvas.save()
        canvas.scale(0.72f, 0.72f, 12f, 12f)
        canvas.drawPath(tick, stroke)
        canvas.restore()
    }

    private fun drawCross(canvas: Canvas, color: Int) {
        stroke.color = color
        stroke.alpha = 255
        stroke.strokeWidth = STROKE * 1.15f
        canvas.save()
        canvas.scale(0.72f, 0.72f, 12f, 12f)
        canvas.drawLine(6f, 6f, 18f, 18f, stroke)
        canvas.drawLine(18f, 6f, 6f, 18f, stroke)
        canvas.restore()
    }

    /** The spin angle for a download whose size the site did not state. */
    private var spinAngle = -90f

    fun setSpinAngle(degrees: Float) {
        spinAngle = degrees
        invalidateSelf()
    }

    override fun setAlpha(alpha: Int) {
        stroke.alpha = alpha
        fill.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha(): Int = stroke.alpha

    override fun setColorFilter(colorFilter: ColorFilter?) {
        stroke.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val STROKE = 1.8f
    }
}
