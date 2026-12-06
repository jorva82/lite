package com.lectorlite

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.abs

/** Vista ligera para mostrar una página: zoom con pellizco, arrastre y zonas de toque. */
class PageView(ctx: Context) : View(ctx) {
    var onTap: ((Int) -> Unit)? = null
    var fitWidth = false

    private var bmp: Bitmap? = null
    private val m = Matrix()
    private val v = FloatArray(9)
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var base = 1f
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var lx = 0f
    private var ly = 0f
    private var sx = 0f
    private var sy = 0f
    private var moved = false
    private var multi = false

    private val scaler = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            val cur = scale()
            val f = (cur * d.scaleFactor).coerceIn(base, base * 3f) / cur
            m.postScale(f, f, d.focusX, d.focusY)
            clamp()
            invalidate()
            return true
        }
    })

    private fun scale(): Float {
        m.getValues(v)
        return v[Matrix.MSCALE_X]
    }

    fun setFilter(kind: Int) {
        paint.colorFilter = when (kind) {
            1 -> ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                0.957f, 0f, 0f, 0f, 0f, 0f, 0.925f, 0f, 0f, 0f,
                0f, 0f, 0.847f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))
            2 -> ColorMatrixColorFilter(ColorMatrix(floatArrayOf(
                -0.85f, 0f, 0f, 0f, 217f, 0f, -0.85f, 0f, 0f, 217f,
                0f, 0f, -0.85f, 0f, 217f, 0f, 0f, 0f, 1f, 0f)))
            else -> null
        }
        invalidate()
    }

    fun setBitmap(b: Bitmap, atBottom: Boolean) {
        bmp = b
        val vw = width.toFloat()
        val vh = height.toFloat()
        val bw = b.width.toFloat()
        val bh = b.height.toFloat()
        base = if (fitWidth) vw / bw else minOf(vw / bw, vh / bh)
        m.reset()
        m.postScale(base, base)
        val sh = bh * base
        val ty = if (sh <= vh) (vh - sh) / 2 else if (atBottom) vh - sh else 0f
        m.postTranslate((vw - bw * base) / 2, ty)
        invalidate()
    }

    /** Desplaza casi una pantalla dentro de la página. Devuelve false si ya no hay más que mostrar. */
    fun scrollStep(dir: Int): Boolean {
        val b = bmp ?: return false
        if (!fitWidth && scale() > base * 1.05f) return false
        m.getValues(v)
        val ty = v[Matrix.MTRANS_Y]
        val bottom = ty + b.height * v[Matrix.MSCALE_X]
        val step = height * 0.9f
        if (dir > 0 && bottom > height + 4) {
            m.postTranslate(0f, -minOf(step, bottom - height)); invalidate(); return true
        }
        if (dir < 0 && ty < -4) {
            m.postTranslate(0f, minOf(step, -ty)); invalidate(); return true
        }
        return false
    }

    private fun clamp() {
        val b = bmp ?: return
        m.getValues(v)
        val s = v[Matrix.MSCALE_X]
        val w = b.width * s
        val h = b.height * s
        v[Matrix.MTRANS_X] = if (w <= width) (width - w) / 2 else v[Matrix.MTRANS_X].coerceIn(width - w, 0f)
        v[Matrix.MTRANS_Y] = if (h <= height) (height - h) / 2 else v[Matrix.MTRANS_Y].coerceIn(height - h, 0f)
        m.setValues(v)
    }

    override fun onDraw(canvas: Canvas) {
        bmp?.let { canvas.drawBitmap(it, m, paint) }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        scaler.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lx = e.x; ly = e.y; sx = e.x; sy = e.y; moved = false; multi = false
            }
            MotionEvent.ACTION_POINTER_DOWN -> { multi = true; moved = true }
            MotionEvent.ACTION_POINTER_UP -> {
                val i = if (e.actionIndex == 0) 1 else 0
                lx = e.getX(i); ly = e.getY(i)
            }
            MotionEvent.ACTION_MOVE -> if (!scaler.isInProgress && e.pointerCount == 1) {
                if (!moved && (abs(e.x - sx) > slop || abs(e.y - sy) > slop)) moved = true
                if (moved) {
                    m.postTranslate(e.x - lx, e.y - ly); clamp(); invalidate()
                }
                lx = e.x; ly = e.y
            }
            MotionEvent.ACTION_UP -> if (!moved && !multi && e.eventTime - e.downTime < 400) {
                onTap?.invoke(if (e.x < width * 0.3f) -1 else if (e.x > width * 0.7f) 1 else 0)
            }
        }
        return true
    }
}
