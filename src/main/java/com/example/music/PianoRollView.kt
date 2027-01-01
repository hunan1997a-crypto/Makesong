package com.example.music

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

class Note(@Volatile var midi: Int, @Volatile var start: Int, @Volatile var length: Int)

class PianoRollView(context: Context, private val notes: MutableList<Note>,
                    private val base: Int, private val steps: Int,
                    private val noteColor: Int) : View(context) {
    private val d = resources.displayMetrics.density
    private val cellW = 40 * d
    private val rowH = 36 * d
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    var playStep = -1
        set(v) { field = v; invalidate() }

    private var held: Note? = null
    private var resizing = false
    private var moved = false
    private var downX = 0f
    private var downY = 0f
    private var oldStart = 0
    private var oldLength = 0
    private var oldMidi = 0

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((steps * cellW).toInt(), (12 * rowH).toInt())

    private fun box(c: Canvas, x: Float, y: Float, w: Float, h: Float, color: Int) {
        paint.color = color
        c.drawRect(x, y, x + w, y + h, paint)
    }

    override fun onDraw(c: Canvas) {
        for (r in 0 until 12) {
            val sharp = (11 - r) in listOf(1, 3, 6, 8, 10)
            box(c, 0f, r * rowH, width.toFloat(), rowH - d,
                if (sharp) Color.rgb(34, 36, 40) else Color.rgb(54, 56, 60))
        }
        for (s in 0..steps) {
            val color = if (s % 4 == 0) Color.rgb(140, 140, 140) else Color.rgb(20, 20, 20)
            box(c, s * cellW, 0f, if (s % 8 == 0) 2 * d else d, height.toFloat(), color)
        }
        for (n in notes) {
            val r = 11 - (n.midi - base)
            if (r !in 0..11) continue
            val x = n.start * cellW
            val w = n.length * cellW
            box(c, x + d, r * rowH + 2 * d, w - 2 * d, rowH - 5 * d, noteColor)
            box(c, x + w - 8 * d, r * rowH + 9 * d, 2 * d, rowH - 19 * d, Color.WHITE)
        }
        if (playStep >= 0) box(c, playStep * cellW, 0f, 3 * d, height.toFloat(), Color.WHITE)
    }

    private fun stepAt(x: Float) = (x / cellW).toInt().coerceIn(0, steps - 1)
    private fun midiAt(y: Float) = base + 11 - (y / rowH).toInt().coerceIn(0, 11)

    // Tap empty cell = add. Drag note = move. Drag its end = resize. Tap note = delete.
    // Dragging empty space scrolls.
    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; moved = false
                val s = stepAt(e.x)
                val m = midiAt(e.y)
                held = notes.lastOrNull { it.midi == m && s >= it.start && s < it.start + it.length }
                held?.let {
                    oldStart = it.start; oldLength = it.length; oldMidi = it.midi
                    resizing = e.x > (it.start + it.length) * cellW - min(24 * d, cellW * 0.45f)
                    parent.requestDisallowInterceptTouchEvent(true)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                if (hypot(e.x - downX, e.y - downY) > 8 * d) moved = true
                val n = held
                if (n != null && moved) {
                    val delta = ((e.x - downX) / cellW).roundToInt()
                    if (resizing) {
                        n.length = (oldLength + delta).coerceIn(1, max(1, steps - n.start))
                    } else {
                        n.start = (oldStart + delta).coerceIn(0, max(0, steps - n.length))
                        n.midi = (oldMidi - ((e.y - downY) / rowH).roundToInt()).coerceIn(base, base + 11)
                    }
                    invalidate()
                }
            }
            MotionEvent.ACTION_UP -> {
                val n = held
                if (!moved) {
                    if (n != null) notes.remove(n) else notes.add(Note(midiAt(e.y), stepAt(e.x), 1))
                    invalidate()
                }
                held = null
            }
            MotionEvent.ACTION_CANCEL -> held = null
        }
        return true
    }
}
