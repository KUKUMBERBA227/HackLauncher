package com.matrix.launcher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.random.Random

/** Animated "digital rain" background. */
class MatrixRainView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var rainEnabled: Boolean = true
        set(value) {
            field = value
            invalidate()
        }

    var tint: Int = Color.parseColor("#00FF41")
        set(value) {
            field = value
            invalidate()
        }

    private val glyphs =
        "アイウエオカキクケコサシスセソタチツテトナニヌネノハヒフヘホマミムメモヤユヨラリルレロワヲン0123456789ABCDEF<>/\\|*+-=:."
            .toCharArray()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 34f
    }

    private var columns = 0
    private var drops = FloatArray(0)
    private val cell = 34f

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        columns = (w / cell).toInt() + 1
        val rows = (h / cell) + 1f
        drops = FloatArray(columns) { Random.nextFloat() * rows }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.BLACK)
        if (!rainEnabled || drops.isEmpty()) return

        val rowsVisible = height / cell
        for (i in 0 until columns) {
            val x = i * cell
            val head = drops[i]
            for (t in 0 until TRAIL) {
                val row = head - t
                if (row < 0f) continue
                paint.color = if (t == 0) Color.WHITE else tint
                paint.alpha = (255 * (1f - t.toFloat() / TRAIL)).toInt().coerceAtLeast(25)
                val ch = glyphs[Random.nextInt(glyphs.size)]
                canvas.drawText(ch.toString(), x, row * cell, paint)
            }
            drops[i] += 0.35f + (i % 5) * 0.08f
            if (head - TRAIL > rowsVisible && Random.nextFloat() > 0.97f) {
                drops[i] = 0f
            }
        }
        paint.alpha = 255
        postInvalidateDelayed(45)
    }

    companion object {
        private const val TRAIL = 14
    }
}
