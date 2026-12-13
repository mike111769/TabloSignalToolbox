package com.tablotoolbox.signal

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlin.math.PI
import kotlin.math.sin

/**
 * Picture-quality alert:
 * 100% is a continuous tone. Below 100%, a short gentle pulse repeats less often
 * as the picture-integrity score falls. A missing score is silent.
 */
class ToneEngine {
    @Volatile private var enabled = true
    @Volatile private var score: Int? = null
    @Volatile private var running = false
    private var worker: Thread? = null
    @Volatile private var track: AudioTrack? = null
    @Volatile private var lastLoggedScore: Int? = null

    fun setEnabled(value: Boolean) {
        enabled = value
        DiagnosticLogger.log("AUDIO", "TONE_ENABLED_CHANGED", "enabled=$value")
        if (value) start()
    }

    fun update(report: ReceptionReport) {
        val previous = score
        score = report.score?.coerceIn(0, 100)
        if (previous != score || lastLoggedScore != score) {
            lastLoggedScore = score
            DiagnosticLogger.log(
                "AUDIO", "TONE_INPUT",
                "enabled=$enabled score=${score ?: "unknown"} state=${report.state}"
            )
        }
        if (enabled) start()
    }

    fun start() {
        if (!enabled || running) return
        running = true
        DiagnosticLogger.log("AUDIO", "TONE_THREAD_START_REQUESTED")
        worker = Thread({ audioLoop() }, "TabloSignalTone").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        DiagnosticLogger.log("AUDIO", "TONE_STOP_REQUESTED")
        running = false
        stopAudio()
        worker?.interrupt()
        worker = null
    }

    private fun stopAudio() {
        try {
            track?.pause()
            track?.flush()
        } catch (e: Exception) {
            DiagnosticLogger.warn("AUDIO", "TRACK_PAUSE_FAILED", throwable = e)
        }
    }

    private fun intervalMs(value: Int): Long {
        // 99% is almost continuous; 0% produces a pulse about every three seconds.
        return 120L + ((100 - value).coerceIn(0, 99) * 29L)
    }

    private fun audioLoop() {
        var audio: AudioTrack? = null
        try {
            val sampleRate = 44_100
            val chunkSamples = sampleRate / 20 // 50 ms; score changes are picked up quickly.
            val rawMinBuffer = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
            )
            val minBuffer = rawMinBuffer.coerceAtLeast(chunkSamples * 4 * 2)
            DiagnosticLogger.log(
                "AUDIO", "TRACK_CONFIGURATION",
                "sampleRate=$sampleRate chunkSamples=$chunkSamples rawMinBuffer=$rawMinBuffer chosenBuffer=$minBuffer"
            )

            val created = AudioTrack.Builder()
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

            audio = created
            track = created
            if (created.state != AudioTrack.STATE_INITIALIZED) {
                throw IllegalStateException("Android AudioTrack was not initialized")
            }
            created.play()
            DiagnosticLogger.log(
                "AUDIO", "TRACK_PLAYING",
                "playState=${created.playState} sessionId=${created.audioSessionId}"
            )

            val block = ShortArray(chunkSamples)
            var sampleCursor = 0L

            while (running && !Thread.currentThread().isInterrupted) {
                block.fill(0)
                val current = if (enabled) score else null
                if (current != null) {
                    val continuous = current >= 100
                    val pulseMs = intervalMs(current)
                    val pulseSamples = (sampleRate * 0.085).toInt()
                    val pulsePeriodSamples = (sampleRate * pulseMs / 1_000.0).toLong()
                    val frequency = 660.0
                    for (i in block.indices) {
                        val absoluteSample = sampleCursor + i
                        val inPulse = if (continuous) true
                            else (absoluteSample % pulsePeriodSamples) < pulseSamples
                        if (inPulse) {
                            val within = if (continuous) absoluteSample % sampleRate else absoluteSample % pulsePeriodSamples
                            val edge = if (continuous) {
                                1.0
                            } else {
                                val rampIn = (within / 220.0).coerceIn(0.0, 1.0)
                                val rampOut = ((pulseSamples - within) / 300.0).coerceIn(0.0, 1.0)
                                minOf(rampIn, rampOut)
                            }
                            val wave = sin(2.0 * PI * frequency * absoluteSample / sampleRate)
                            block[i] = (wave * edge * 3_600.0).toInt().toShort()
                        }
                    }
                }

                var offset = 0
                while (offset < block.size && running) {
                    val written = created.write(block, offset, block.size - offset)
                    if (written <= 0) {
                        DiagnosticLogger.warn("AUDIO", "TRACK_WRITE_STOPPED", "written=$written offset=$offset")
                        break
                    }
                    offset += written
                }
                sampleCursor += block.size
            }
        } catch (e: Exception) {
            DiagnosticLogger.error("AUDIO", "PLAYBACK_FAILED", e)
        } finally {
            if (audio != null) {
                try {
                    if (audio.playState == AudioTrack.PLAYSTATE_PLAYING) audio.stop()
                } catch (e: Exception) {
                    DiagnosticLogger.warn("AUDIO", "TRACK_STOP_FAILED", throwable = e)
                }
                try { audio.release() } catch (e: Exception) {
                    DiagnosticLogger.warn("AUDIO", "TRACK_RELEASE_FAILED", throwable = e)
                }
            }
            if (track === audio) track = null
            running = false
            DiagnosticLogger.log("AUDIO", "TONE_THREAD_EXITED")
        }
    }
}
