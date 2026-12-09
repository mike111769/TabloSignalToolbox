package com.tablotoolbox.signal

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/** Three short beeps per second; pitch follows the measured picture-integrity score. */
class ToneEngine {
    @Volatile private var enabled = true
    @Volatile private var score: Int? = null
    @Volatile private var running = false
    private var worker: Thread? = null
    private var track: AudioTrack? = null

    fun setEnabled(value: Boolean) {
        enabled = value
        if (value) start()
    }

    fun update(report: ReceptionReport) {
        score = report.score
        if (enabled) start()
    }

    fun start() {
        if (!enabled || running) return
        running = true
        worker = Thread({ audioLoop() }, "TabloSignalTone").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        stopAudio()
        worker?.interrupt()
        worker = null
    }

    private fun stopAudio() {
        try {
            track?.pause()
            track?.flush()
        } catch (_: Exception) { }
    }

    private fun audioLoop() {
        val sampleRate = 44_100
        val minBuffer = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(sampleRate / 2)
        val audio = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        track = audio
        try {
            audio.play()
            val block = ShortArray(sampleRate)
            while (running && !Thread.currentThread().isInterrupted) {
                block.fill(0)
                if (enabled) {
                    val current = score
                    if (current == 0) {
                        // TabloView's no-signal indication: a low 110 Hz sawtooth buzz.
                        val frequency = 110.0
                        for (i in block.indices) {
                            val phase = (i * frequency / sampleRate) % 1.0
                            block[i] = ((phase * 2.0 - 1.0) * 3_500.0).toInt().toShort()
                        }
                    } else if (current != null) {
                        val frequency = 220.0 + current.coerceIn(0, 100) * 11.0
                        val beepSamples = (sampleRate * 0.105).toInt()
                        val starts = intArrayOf(0, sampleRate / 3, (sampleRate * 2) / 3)
                        for (start in starts) {
                            for (i in 0 until beepSamples) {
                                val at = start + i
                                if (at >= block.size) break
                                val envelope = minOf(1.0, i / 500.0, (beepSamples - i) / 700.0)
                                val wave = sin(2.0 * PI * frequency * i / sampleRate)
                                block[at] = (wave * envelope * 5_000.0).toInt().toShort()
                            }
                        }
                    }
                }
                var offset = 0
                while (offset < block.size && running) {
                    val written = audio.write(block, offset, block.size - offset)
                    if (written <= 0) break
                    offset += written
                }
            }
        } catch (_: Exception) {
            // Audio is optional; the numeric meter continues if the TV's audio path is unavailable.
        } finally {
            try { audio.stop() } catch (_: Exception) { }
            audio.release()
            if (track === audio) track = null
            running = false
        }
    }
}
