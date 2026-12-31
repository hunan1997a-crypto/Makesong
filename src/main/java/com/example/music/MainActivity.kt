package com.example.music

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.*
import kotlin.random.Random

class MainActivity : Activity() {
    private val rate = 44100
    private val volume = floatArrayOf(0.8f, 0.6f)   // 0 = drum, 1 = melody
    private val pan = floatArrayOf(0.5f, 0.5f)      // 0 = left, 1 = right
    @Volatile private var playing = false
    @Volatile private var bpm = 100
    private val pattern = Array(3) { BooleanArray(8) }   // kick, snare, hi-hat
    private var worker: Thread? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        fun label(t: String) = root.addView(TextView(this).apply { text = t; textSize = 18f; setPadding(0, 40, 0, 8) })
        fun slider(start: Float, onChange: (Float) -> Unit) = root.addView(SeekBar(this).apply {
            max = 100
            progress = (start * 100).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) = onChange(p / 100f)
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        })
        pattern[0][0] = true; pattern[0][4] = true
        pattern[1][2] = true; pattern[1][6] = true
        listOf("Kick", "Snare", "Hi-hat").forEachIndexed { r, name ->
            label(name)
            val row = LinearLayout(this)
            for (c in 0 until 8) row.addView(ToggleButton(this).apply {
                textOn = "●"; textOff = "${c + 1}"
                isChecked = pattern[r][c]
                text = if (isChecked) textOn else textOff
                minWidth = 0; minimumWidth = 0; setPadding(0, 0, 0, 0)
                setOnCheckedChangeListener { _, on -> pattern[r][c] = on }
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            root.addView(row)
        }
        label("Speed"); slider((bpm - 60) / 120f) { bpm = 60 + (it * 120).toInt() }
        listOf("Drum", "Melody").forEachIndexed { i, name ->
            label("$name - Volume"); slider(volume[i]) { volume[i] = it }
            label("$name - Pan (L / R)"); slider(pan[i]) { pan[i] = it }
        }
        root.addView(Button(this).apply { text = "Play"; setOnClickListener { play() } })
        root.addView(Button(this).apply { text = "Stop"; setOnClickListener { stop() } })
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun play() {
        if (playing) return
        playing = true
        worker = thread {
            val format = AudioFormat.Builder().setSampleRate(rate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build()
            val size = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
            val out = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                .setAudioFormat(format).setBufferSizeInBytes(size * 2).build()
            out.play()
            val notes = doubleArrayOf(261.6, 329.6, 392.0, 329.6, 440.0, 392.0, 329.6, 293.7)
            val buf = ShortArray(1024)
            var n = 0L        // samples into the current step
            var beat = 0
            while (playing) {
                for (f in 0 until buf.size / 2) {
                    if (n >= rate * 30 / bpm) { n = 0; beat++ }
                    val t = n.toDouble() / rate
                    val c = beat % 8
                    val noise = Random.nextDouble() * 2 - 1
                    var drum = 0.0
                    if (pattern[0][c]) drum += sin(2 * PI * 60 * t) * exp(-t * 18)
                    if (pattern[1][c]) drum += noise * exp(-t * 30) * 0.5
                    if (pattern[2][c]) drum += noise * exp(-t * 120) * 0.3
                    val melody = sin(2 * PI * notes[beat % notes.size] * t) * exp(-t * 6) * min(1.0, t * 200)
                    var left = 0.0
                    var right = 0.0
                    doubleArrayOf(drum, melody).forEachIndexed { i, s ->
                        val v = s * volume[i] * 0.45
                        left += v * cos(pan[i] * PI / 2)
                        right += v * sin(pan[i] * PI / 2)
                    }
                    buf[f * 2] = (left.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                    buf[f * 2 + 1] = (right.coerceIn(-1.0, 1.0) * 32767).toInt().toShort()
                    n++
                }
                out.write(buf, 0, buf.size)
            }
            out.release()
        }
    }

    private fun stop() {
        playing = false
        worker?.join()
    }

    override fun onStop() {
        stop()
        super.onStop()
    }
}
