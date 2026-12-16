package app.webrpi.shell

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

/**
 * The outlines of the page's icons, as the page itself draws them (lucide, ISC).
 *
 * The shell used to draw its own approximations by hand. At 20dp they did not
 * read as the thing they stood for: the refresh arrow came out as two loose
 * slashes. These points are the page's own curves, sampled on a 24-unit grid
 * and simplified to within 0.08 of the true curve (under a hundredth of a
 * pixel at toolbar size), so a button here looks like the same button there.
 *
 * Each icon is a few strokes. [points] holds their x,y pairs end to end and
 * [counts] how many points each stroke has, so straight lines stay two points
 * and only the curves carry more.
 */
enum class LineIcon(val points: FloatArray, val counts: IntArray) {
    /** lucide `rotate-cw`: one arrow going around once. */
    REFRESH(floatArrayOf(21f, 12f, 20.83f, 13.73f, 20.33f, 15.4f, 19.52f, 16.94f, 18.43f, 18.3f, 17.1f, 19.42f, 15.57f, 20.26f, 13.92f, 20.8f, 12.19f, 21f, 10.45f, 20.87f, 8.77f, 20.4f, 7.21f, 19.62f, 5.84f, 18.56f, 4.55f, 17.05f, 3.71f, 15.52f, 3.19f, 13.85f, 3f, 12.12f, 3.1f, 10.63f, 3.45f, 9.18f, 4.03f, 7.81f, 4.84f, 6.55f, 6.02f, 5.27f, 7.22f, 4.38f, 8.54f, 3.69f, 9.96f, 3.23f, 11.44f, 3.02f, 12.93f, 3.05f, 14.4f, 3.31f, 15.82f, 3.79f, 16.93f, 4.36f, 18.15f, 5.22f, 21f, 8f, 21f, 3f, 21f, 8f, 16f, 8f), intArrayOf(32, 3)),
    /** lucide `settings-2`: two sliders. */
    SETTINGS(floatArrayOf(20f, 7f, 11f, 7f, 14f, 17f, 5f, 17f, 17f, 14f, 16.03f, 14.16f, 15.36f, 14.49f, 14.63f, 15.16f, 14.25f, 15.79f, 14.04f, 16.51f, 14.04f, 17.49f, 14.25f, 18.21f, 14.79f, 19.03f, 15.57f, 19.64f, 16.26f, 19.91f, 17.25f, 19.99f, 17.97f, 19.84f, 18.84f, 19.37f, 19.51f, 18.64f, 19.84f, 17.97f, 20f, 17f, 19.84f, 16.03f, 19.21f, 14.97f, 18.21f, 14.25f, 17f, 14f, 7f, 4f, 6.03f, 4.16f, 5.36f, 4.49f, 4.63f, 5.16f, 4.25f, 5.79f, 4.04f, 6.51f, 4.04f, 7.49f, 4.25f, 8.21f, 4.79f, 9.03f, 5.36f, 9.51f, 6.03f, 9.84f, 6.75f, 9.99f, 7.49f, 9.96f, 8.21f, 9.75f, 8.84f, 9.37f, 9.37f, 8.84f, 9.75f, 8.21f, 9.96f, 7.49f, 9.99f, 6.75f, 9.84f, 6.03f, 9.51f, 5.36f, 9.03f, 4.79f, 8.43f, 4.36f, 7.74f, 4.09f, 7f, 4f), intArrayOf(2, 2, 21, 25)),
    /** lucide `chevron-down`. */
    CHEVRON_DOWN(floatArrayOf(6f, 9f, 12f, 15f, 18f, 9f), intArrayOf(3)),
    /** lucide `pencil`. */
    PENCIL(floatArrayOf(21.17f, 6.81f, 21.74f, 6f, 21.99f, 5.03f, 21.81f, 3.81f, 21.3f, 2.96f, 20.52f, 2.34f, 19.57f, 2.03f, 18.34f, 2.13f, 17.46f, 2.59f, 3.67f, 16.37f, 3.33f, 17.04f, 2.03f, 21.34f, 2.11f, 21.81f, 2.31f, 21.96f, 2.79f, 21.93f, 7.1f, 20.62f, 7.74f, 20.24f, 21.17f, 6.81f, 15f, 5f, 19f, 9f), intArrayOf(18, 2)),
    /** lucide `trash-2`. */
    TRASH(floatArrayOf(3f, 6f, 21f, 6f, 19f, 6f, 18.98f, 20.23f, 18.72f, 20.93f, 18.24f, 21.5f, 17.6f, 21.88f, 16.87f, 22f, 6.88f, 22f, 6.17f, 21.78f, 5.42f, 21.14f, 5.07f, 20.47f, 5f, 19.98f, 5f, 6f, 8f, 6f, 8.02f, 3.76f, 8.28f, 3.06f, 9.17f, 2.22f, 10.13f, 2f, 14.12f, 2f, 15.04f, 2.35f, 15.58f, 2.86f, 15.93f, 3.52f, 16f, 6f, 10f, 11f, 10f, 17f, 14f, 11f, 14f, 17f), intArrayOf(2, 12, 10, 2, 2)),
    /** lucide `plus`. */
    PLUS(floatArrayOf(5f, 12f, 19f, 12f, 12f, 5f, 12f, 19f), intArrayOf(2, 2)),
    /** lucide `check`. */
    CHECK(floatArrayOf(20f, 6f, 9.1f, 16.9f, 8.92f, 16.92f, 4f, 12f), intArrayOf(4)),
    /** lucide `download`: an arrow into a tray. */
    DOWNLOAD(floatArrayOf(21f, 15f, 21f, 19f, 20.85f, 19.77f, 20.41f, 20.41f, 19.77f, 20.85f, 19f, 21f, 5f, 21f, 4.23f, 20.85f, 3.59f, 20.41f, 3.15f, 19.77f, 3f, 19f, 3f, 15f, 7f, 10f, 12f, 15f, 17f, 10f, 12f, 15f, 12f, 3f), intArrayOf(12, 3, 2)),
}

/** A line icon drawn from [LineIcon] points, stroked in one colour. */
class LineIconDrawable(private val icon: LineIcon, private val strokeWidth: Float = 1.8f) : Drawable() {
    private val path = Path().apply {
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
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = this@LineIconDrawable.strokeWidth
    }

    fun setColor(color: Int) {
        paint.color = color
        invalidateSelf()
    }

    override fun draw(canvas: Canvas) {
        if (paint.color == 0) return
        canvas.save()
        val b = bounds
        val scale = minOf(b.width(), b.height()) / 24f
        canvas.translate(
            b.left + (b.width() - 24f * scale) / 2f,
            b.top + (b.height() - 24f * scale) / 2f,
        )
        canvas.scale(scale, scale)
        canvas.drawPath(path, paint)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
        invalidateSelf()
    }

    override fun getAlpha() = paint.alpha

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
        invalidateSelf()
    }

    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
