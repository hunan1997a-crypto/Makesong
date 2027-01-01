package com.example.music

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.view.View
import android.widget.*
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread
import kotlin.math.*
import kotlin.random.Random

private const val RATE = 44100
private const val STEPS = 16
private const val MAX_TRACKS = 8

class Track(val kind: String, val name: String) {
    @Volatile var volume = 0.7f
    @Volatile var pan = 0.5f
    @Volatile var mute = false
    @Volatile var solo = false
    val grid = Array(if (kind == "Drum") 3 else 8) { BooleanArray(STEPS) }  // drum, piano
    val chords = intArrayOf(1, 5, 6, 4)   // guitar: C G Am F
    @Volatile var arpeggio = false
    @Volatile var electric = false
}

// data = sound samples, pos < 0 means "not started yet"
private class Voice(val track: Track, val data: FloatArray, var pos: Int)

class MainActivity : Activity() {
    private val tracks = CopyOnWriteArrayList<Track>()
    private lateinit var selected: Track
    @Volatile private var playing = false
    @Volatile private var bpm = 100
    private var worker: Thread? = null
    private val cache = HashMap<String, FloatArray>()   // used by audio thread only

    private lateinit var trackBar: LinearLayout
    private lateinit var editor: LinearLayout
    private val columns = Array(STEPS) { mutableListOf<View>() }

    private val accent = Color.rgb(128, 203, 196)
    private val dark = Color.rgb(48, 48, 48)
    private val gray = Color.rgb(90, 90, 92)
    private val chordNames = listOf("-", "C", "Dm", "Em", "F", "G", "Am")
    private val chordNotes = listOf(
        intArrayOf(), intArrayOf(48, 52, 55, 60, 64), intArrayOf(50, 57, 62, 65),
        intArrayOf(40, 47, 52, 55, 59, 64), intArrayOf(41, 48, 53, 57, 60, 65),
        intArrayOf(43, 47, 50, 55, 59, 67), intArrayOf(45, 52, 57, 60, 64))
    private val pianoNames = listOf("Do", "Re", "Mi", "Fa", "Sol", "La", "Si", "Do'")
    private val pianoMidi = intArrayOf(60, 62, 64, 65, 67, 69, 71, 72)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addTrack("Drum")
        for (s in 0 until STEPS) {
            if (s % 4 == 0) selected.grid[0][s] = true
            if (s % 4 == 2) selected.grid[1][s] = true
        }
        addTrack("Piano")
        val tune = intArrayOf(0, 2, 4, 2, 5, 4, 2, 1)
        for (s in 0 until STEPS) selected.grid[tune[s % 8]][s] = true
        selected = tracks[0]

        val root = column().apply { setBackgroundColor(dark); setPadding(dp(12), dp(32), dp(12), dp(12)) }
        val tempo = text("BPM $bpm")
        root.addView(tempo)
        root.addView(slider((bpm - 60) / 120f) { bpm = 60 + (it * 120).roundToInt(); tempo.text = "BPM $bpm" })
        trackBar = LinearLayout(this)
        root.addView(HorizontalScrollView(this).apply { addView(trackBar) })
        editor = column()
        root.addView(ScrollView(this).apply { addView(editor) }, LinearLayout.LayoutParams(-1, 0, 1f))
        val bottom = LinearLayout(this)
        bottom.addView(button("▶ Play") { play() }, LinearLayout.LayoutParams(0, -2, 1f))
        bottom.addView(button("■ Stop") { stop() }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(bottom)
        setContentView(root)
        refresh()
    }

    // ---------- UI ----------
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun text(t: String) = TextView(this).apply {
        text = t; textSize = 16f; setTextColor(Color.WHITE); setPadding(0, dp(10), 0, dp(4))
    }

    private fun button(t: String, on: Boolean = false, click: (Button) -> Unit) = Button(this).apply {
        text = t; isAllCaps = false
        setTextColor(if (on) Color.BLACK else Color.WHITE)
        setBackgroundColor(if (on) accent else gray)
        setOnClickListener { click(this) }
    }

    private fun slider(start: Float, change: (Float) -> Unit) = SeekBar(this).apply {
        max = 120
        progress = (start * 120).roundToInt()
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) = change(p / 120f)
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
    }

    private fun params(w: Int) = LinearLayout.LayoutParams(dp(w), dp(44)).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) }

    private fun addTrack(kind: String) {
        if (tracks.size >= MAX_TRACKS) {
            Toast.makeText(this, "អតិបរមា $MAX_TRACKS track", Toast.LENGTH_SHORT).show()
            return
        }
        var n = 1
        while (tracks.any { it.name == "$kind $n" }) n++
        selected = Track(kind, "$kind $n")
        tracks.add(selected)
    }

    private fun refresh() {
        trackBar.removeAllViews()
        for (t in tracks) trackBar.addView(button(t.name, t === selected) { selected = t; refresh() })
        trackBar.addView(button("+ Track") {
            val kinds = arrayOf("Drum", "Piano", "Guitar")
            AlertDialog.Builder(this).setTitle("បន្ថែម Track")
                .setItems(kinds) { _, i -> addTrack(kinds[i]); refresh() }.show()
        })

        editor.removeAllViews()
        columns.forEach { it.clear() }
        val t = selected
        when (t.kind) {
            "Drum" -> grid(t, listOf("Kick", "Snare", "Hi-hat"), false)
            "Piano" -> grid(t, pianoNames, true)
            else -> guitar(t)
        }
        editor.addView(text("Volume"))
        editor.addView(slider(t.volume) { t.volume = it })
        editor.addView(text("Pan (L / R)"))
        editor.addView(slider(t.pan) { t.pan = it })
        val row = LinearLayout(this)
        row.addView(button("Mute", t.mute) { t.mute = !t.mute; refresh() })
        row.addView(button("Solo", t.solo) { t.solo = !t.solo; refresh() })
        row.addView(button("លុប Track") {
            if (tracks.size > 1) { tracks.remove(t); selected = tracks[0]; refresh() }
        })
        editor.addView(row)
    }

    private fun grid(t: Track, names: List<String>, highOnTop: Boolean) {
        val labels = column()
        val cells = column()
        val order = if (highOnTop) names.indices.reversed() else names.indices
        for (r in order) {
            labels.addView(text(names[r]).apply { setPadding(0, dp(12), 0, 0) }, params(48))
            val row = LinearLayout(this)
            for (s in 0 until STEPS) {
                val cell = button(if (s % 4 == 0) "${s / 4 + 1}" else "", t.grid[r][s]) { b ->
                    t.grid[r][s] = !t.grid[r][s]
                    b.setBackgroundColor(if (t.grid[r][s]) accent else gray)
                    b.setTextColor(if (t.grid[r][s]) Color.BLACK else Color.WHITE)
                }
                cell.setPadding(0, 0, 0, 0)
                columns[s].add(cell)
                row.addView(cell, params(40))
            }
            cells.addView(row)
        }
        val both = LinearLayout(this)
        both.addView(labels)
        both.addView(HorizontalScrollView(this).apply { addView(cells) })
        editor.addView(both)
    }

    private fun guitar(t: Track) {
        editor.addView(text("អង្កត់ (ចុចដើម្បីប្តូរ)"))
        val row = LinearLayout(this)
        for (i in 0 until 4) {
            val b = button(chordNames[t.chords[i]]) { b ->
                t.chords[i] = (t.chords[i] + 1) % chordNames.size
                b.text = chordNames[t.chords[i]]
            }
            for (s in i * 4 until i * 4 + 4) columns[s].add(b)
            row.addView(b, LinearLayout.LayoutParams(0, -2, 1f))
        }
        editor.addView(row)
        editor.addView(button(if (t.arpeggio) "របៀប៖ Arpeggio" else "របៀប៖ Strum") { t.arpeggio = !t.arpeggio; refresh() })
        editor.addView(button(if (t.electric) "សំឡេង៖ Electric" else "សំឡេង៖ Acoustic") { t.electric = !t.electric; refresh() })
    }

    private fun highlight(step: Int) {
        columns.forEach { c -> c.forEach { it.alpha = 1f } }
        if (step >= 0) columns[step].forEach { it.alpha = 0.5f }
    }

    // ---------- Sound ----------
    private fun freq(midi: Int) = 440.0 * 2.0.pow((midi - 69) / 12.0)

    private fun make(seconds: Double, f: (Double) -> Double) =
        FloatArray((RATE * seconds).toInt()) { f(it.toDouble() / RATE).toFloat() }

    private fun drumSound(r: Int) = cache.getOrPut("d$r") {
        when (r) {
            0 -> make(0.3) { sin(2 * PI * 60 * it) * exp(-it * 18) }
            1 -> make(0.2) { (Random.nextDouble() * 2 - 1) * exp(-it * 30) * 0.5 }
            else -> make(0.06) { (Random.nextDouble() * 2 - 1) * exp(-it * 120) * 0.3 }
        }
    }

    private fun pianoSound(midi: Int) = cache.getOrPut("p$midi") {
        val w = 2 * PI * freq(midi)
        make(1.2) { (sin(w * it) + 0.4 * sin(2 * w * it) + 0.15 * sin(3 * w * it)) * 0.5 * exp(-it * 4) * min(1.0, it * 200) }
    }

    // Karplus-Strong plucked string
    private fun guitarSound(midi: Int, electric: Boolean) = cache.getOrPut("g$midi$electric") {
        val ring = FloatArray((RATE / freq(midi)).toInt()) { Random.nextFloat() * 2 - 1 }
        var i = 0
        FloatArray(RATE * 3 / 2) { n ->
            val out = ring[i]
            val next = (i + 1) % ring.size
            ring[i] = (ring[i] + ring[next]) * if (electric) 0.4995f else 0.498f
            i = next
            val tone = if (electric) tanh(out * 3f) * 0.6f else out
            tone * 0.4f * min(1f, (RATE * 3 / 2 - n) / 2000f)
        }
    }

    private fun trigger(step: Int, stepLen: Int, voices: MutableList<Voice>) {
        for (t in tracks) {
            when (t.kind) {
                "Drum" -> for (r in 0 until 3) if (t.grid[r][step]) voices.add(Voice(t, drumSound(r), 0))
                "Piano" -> for (r in 0 until 8) if (t.grid[r][step]) voices.add(Voice(t, pianoSound(pianoMidi[r]), 0))
                else -> {
                    val notes = chordNotes[t.chords[step / 4]]
                    if (notes.isEmpty()) continue
                    if (t.arpeggio) {
                        voices.add(Voice(t, guitarSound(notes[(step % 4) % notes.size], t.electric), 0))
                    } else if (step % 2 == 0) {
                        // down strum on beat 1, up strum on beat 2
                        val order = if (step % 4 == 0) notes.toList() else notes.reversed()
                        val gap = min(RATE / 60, stepLen / 8)
                        order.forEachIndexed { i, m -> voices.add(Voice(t, guitarSound(m, t.electric), -i * gap)) }
                    }
                }
            }
        }
    }

    private fun play() {
        if (playing) return
        playing = true
        worker = thread {
            val stereo = AudioFormat.CHANNEL_OUT_STEREO
            val pcm = AudioFormat.ENCODING_PCM_16BIT
            val out = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(pcm).setChannelMask(stereo).build())
                .setBufferSizeInBytes(AudioTrack.getMinBufferSize(RATE, stereo, pcm) * 2)
                .build()
            out.play()
            val voices = ArrayList<Voice>()
            val buf = ShortArray(1024)
            var left = 0          // samples left in the current step
            var step = -1
            while (playing) {
                val solo = tracks.any { it.solo }
                for (f in 0 until buf.size / 2) {
                    if (left <= 0) {
                        left = RATE * 30 / bpm
                        step = (step + 1) % STEPS
                        trigger(step, left, voices)
                        val s = step
                        runOnUiThread { if (playing) highlight(s) }
                    }
                    left--
                    var l = 0.0
                    var r = 0.0
                    for (v in voices) {
                        val p = v.pos++
                        val t = v.track
                        if (p < 0 || p >= v.data.size || t.mute || (solo && !t.solo)) continue
                        val s = v.data[p] * t.volume * 0.35
                        l += s * cos(t.pan * PI / 2)
                        r += s * sin(t.pan * PI / 2)
                    }
                    buf[f * 2] = (l.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                    buf[f * 2 + 1] = (r.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                }
                voices.removeAll { it.pos >= it.data.size || it.track !in tracks }
                out.write(buf, 0, buf.size)
            }
            out.release()
        }
    }

    private fun stop() {
        playing = false
        worker?.join()
        highlight(-1)
    }

    override fun onStop() {
        stop()
        super.onStop()
    }
}
