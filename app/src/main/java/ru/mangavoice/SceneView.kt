package ru.mangavoice

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.View
import android.view.animation.AccelerateDecelerateInterpolator

/** «Камера» над страницей: плавный наезд и панорама. */
class SceneView(context: Context) : View(context) {
    var speed = 1f
    private var page: Bitmap? = null
    private val camera = RectF()
    private var animator: ValueAnimator? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun showPage(bitmap: Bitmap) {
        animator?.cancel()
        page = bitmap
        camera.set(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat())
        invalidate()
    }

    /** Наезд на реплику вместе с окружающим рисунком. */
    fun focus(box: Rect) {
        val bitmap = page ?: return
        val width = maxOf(box.width() * 2.2f, bitmap.width * 0.6f)
        val height = maxOf(box.height() * 2.2f, width * 0.8f)
        val x = box.exactCenterX()
        val y = box.exactCenterY()
        moveTo(RectF(x - width / 2, y - height / 2, x + width / 2, y + height / 2), 900)
    }

    /** Для страниц без текста: медленное приближение. */
    fun drift() {
        val target = RectF(camera)
        target.inset(camera.width() * 0.08f, camera.height() * 0.08f)
        moveTo(target, 2500)
    }

    private fun moveTo(target: RectF, millis: Long) {
        animator?.cancel()
        val start = RectF(camera)
        animator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = (millis / speed).toLong()
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener {
                val t = it.animatedValue as Float
                fun mix(a: Float, b: Float) = a + (b - a) * t
                camera.set(
                    mix(start.left, target.left), mix(start.top, target.top),
                    mix(start.right, target.right), mix(start.bottom, target.bottom)
                )
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(Color.BLACK)
        val bitmap = page ?: return
        val matrix = Matrix()
        matrix.setRectToRect(
            camera, RectF(0f, 0f, width.toFloat(), height.toFloat()), Matrix.ScaleToFit.CENTER
        )
        canvas.drawBitmap(bitmap, matrix, paint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        super.onDetachedFromWindow()
    }
}
