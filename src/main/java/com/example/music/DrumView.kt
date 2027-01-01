package com.example.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View

// 8 sounds x 16 steps. Tap = on/off, drag = scroll.
class DrumView(context: Context, private val grid: Array<BooleanArray>) : View(context) {
    private val d = resources.displayMetrics.density
    private val cellW = 40 * d
    private val rowH = 40 * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var playStep = -1
        set(v) { field = v; invalidate() }

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension((16 * cellW).toInt(), (grid.size * rowH).toInt())

    override fun onDraw(c: Canvas) {
        for (r in grid.indices) for (s in 0 until 16) {
            paint.color = when {
                grid[r][s] -> Color.rgb(48, 128, 220)
                s / 4 % 2 == 0 -> Color.rgb(34, 36, 40)
                else -> Color.rgb(68, 70, 76)
            }
            paint.alpha = if (s == playStep) 140 else 255
            c.drawRoundRect(s * cellW + 2 * d, r * rowH + 2 * d,
                (s + 1) * cellW - 2 * d, (r + 1) * rowH - 2 * d, 6 * d, 6 * d, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val s = (e.x / cellW).toInt().coerceIn(0, 15)
            val r = (e.y / rowH).toInt().coerceIn(0, grid.size - 1)
            grid[r][s] = !grid[r][s]
            invalidate()
        }
        return true
    }
}
