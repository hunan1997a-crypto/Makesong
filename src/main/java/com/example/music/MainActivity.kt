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
            val step = rate * 3 / 10          // one beat = 0.3 s
            val buf = ShortArray(1024)
            var n = 0L
            while (playing) {
                for (f in 0 until buf.size / 2) {
                    val beat = (n / step).toInt()
                    val t = (n % step).toDouble() / rate
                    // drum: kick on even beats, snare on odd beats
                    val drum = if (beat % 2 == 0) sin(2 * PI * 60 * t) * exp(-t * 18)
                               else (Random.nextDouble() * 2 - 1) * exp(-t * 30) * 0.5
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
