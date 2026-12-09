package com.tablotoolbox.signal

import java.util.ArrayDeque
import java.util.Locale
import kotlin.math.max

/**
 * Kotlin port of TabloView's live picture-integrity meter (app/reception.py).
 * It scores frames that arrive intact, not RF power or dBm.
 */
data class ReceptionReport(
    val score: Int?,
    val state: String,
    val detail: String
)

class ReceptionMeter {
    private val lock = Any()
    private val incoming = StringBuilder()
    private val header = StringBuilder()
    private val history = ArrayDeque<Pair<Long, Double>>()
    private val quietSamples = ArrayList<Long>()

    private var videoStreamId: String? = null
    private var fps: Double? = null
    private var outFps: Double? = null
    private var lastFrames: Long? = null
    private var lastTimeline = 0.0
    private var lastDup = 0L
    private var lastProgressAt: Long? = null
    private var missingReference: Double? = null
    private var corruptWaiting = 0
    private var lastDetail = "Waiting for video stream information…"
    private var lastSpeed: Double? = null

    fun onLog(message: String) {
        synchronized(lock) {
            incoming.append(message).append('\n')
            // Guard against an unexpectedly verbose startup log.
            if (incoming.length > 512_000) incoming.delete(0, incoming.length - 256_000)
        }
    }

    fun sample(nowMs: Long = System.currentTimeMillis()): ReceptionReport {
        val text = synchronized(lock) {
            val copy = incoming.toString()
            incoming.setLength(0)
            copy
        }

        if (videoStreamId == null) {
            header.append(text)
            if (header.length > 20_000) header.delete(0, header.length - 20_000)
            parseStreams()
            if (videoStreamId == null || fps == null || outFps == null) {
                lastDetail = "Tuning channel; waiting for FFmpeg video information…"
                return ReceptionReport(null, "starting", lastDetail)
            }
        }

        val stream = Regex.escape(videoStreamId!!)
        val packetPattern = Regex("Packet corrupt \\(stream = $stream,")
        val decodedPattern = Regex("\\[vist#0:$stream/[^]]*]\\s+\\[dec:[^]]*]\\s+corrupt decoded frame")
        val foundPackets = packetPattern.findAll(text).count()
        val foundDecoded = decodedPattern.findAll(text).count()
        val corrupt = foundPackets + foundDecoded + corruptWaiting
        // Thrown-away packets also make a gap in the timeline. TabloView moves the running
        // reference by that amount so the same lost frame is not counted a second time.
        val currentMissingReference = missingReference
        if (currentMissingReference != null && foundPackets > 0) {
            missingReference = currentMissingReference + foundPackets * (outFps ?: 1.0) / (fps ?: 1.0)
        }

        Regex("speed=\\s*([\\d.]+)x").findAll(text).lastOrNull()?.groupValues?.getOrNull(1)
            ?.toDoubleOrNull()?.let { lastSpeed = it }

        val progressPattern = Regex(
            "frame=\\s*(\\d+).*?time=(-?)(\\d+):(\\d+):([\\d.]+)(?:.*?dup=(\\d+))?",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        val progress = progressPattern.findAll(text).lastOrNull()
        if (progress == null) {
            if (lastProgressAt != null) {
                quietSamples += nowMs
                corruptWaiting = corrupt
            }
            return makeReport(nowMs)
        }

        val groups = progress.groupValues
        val currentFrames = groups[1].toLongOrNull() ?: return makeReport(nowMs)
        val negative = groups[2] == "-"
        val h = groups[3].toLongOrNull() ?: 0L
        val m = groups[4].toLongOrNull() ?: 0L
        val sec = groups[5].toDoubleOrNull() ?: 0.0
        val timeline = if (negative) 0.0 else h * 3600.0 + m * 60.0 + sec
        val dup = groups.getOrNull(6)?.toLongOrNull() ?: 0L

        val previousFrames = lastFrames
        if (previousFrames == null || currentFrames < previousFrames) {
            lastFrames = currentFrames
            lastTimeline = timeline
            lastDup = dup
            lastProgressAt = nowMs
            quietSamples.clear()
            corruptWaiting = 0
            missingReference = null
            lastDetail = "Video acquired; allowing the meter to settle…"
            return ReceptionReport(null, "starting", lastDetail)
        }

        val newFrames = currentFrames - previousFrames
        if (newFrames == 0L) {
            quietSamples += nowMs
            corruptWaiting = corrupt
            return makeReport(nowMs)
        }

        val inputFps = fps ?: return ReceptionReport(null, "starting", "Reading broadcast frame rate…")
        val outputFps = outFps ?: inputFps
        val timelineDelta = max(timeline - lastTimeline, 0.0)
        val copying = dup > lastDup
        lastFrames = currentFrames
        lastTimeline = timeline
        lastDup = dup
        lastProgressAt = nowMs

        var missingOutput = 0.0
        if (timeline >= 15.0) {
            val total = timeline * outputFps - currentFrames + dup
            val ref = missingReference
            if (ref == null) {
                if (!copying) missingReference = total
            } else if (total - ref > 10.0) {
                missingOutput = total - ref
                missingReference = total
            } else if (total < ref - 10.0) {
                missingReference = total
            }
        }
        val missing = missingOutput * inputFps / outputFps
        val due = max(timelineDelta * inputFps, 1.0)
        val score = (100.0 * (1.0 - (corrupt + missing) / due)).coerceIn(0.0, 100.0)
        val stamps = (quietSamples + nowMs).toList()
        addScores(stamps, score)
        quietSamples.clear()
        corruptWaiting = 0
        lastDetail = "Live video measured from decoded frames"
        return makeReport(nowMs)
    }

    private fun parseStreams() {
        val all = header.toString()
        val input = Regex("Stream #0:(\\d+)\\S*: Video: .*?([\\d.]+) fps").find(all)
        val output = Regex("Output #0.*?Stream #0:\\d+\\S*: Video: .*?([\\d.]+) fps", setOf(RegexOption.DOT_MATCHES_ALL)).find(all)
        if (input != null && output != null) {
            videoStreamId = input.groupValues[1]
            fps = input.groupValues[2].toDoubleOrNull()
            outFps = output.groupValues[1].toDoubleOrNull()
            if ((fps ?: 0.0) > 0.0 && (outFps ?: 0.0) > 0.0) {
                lastDetail = String.format(Locale.US, "Broadcast %.2f fps", fps)
            } else {
                videoStreamId = null
            }
        }
    }

    private fun addScores(stamps: List<Long>, score: Double) {
        stamps.forEach { history.addLast(it to score) }
        while (history.size > 300) history.removeFirst()
    }

    private fun makeReport(nowMs: Long): ReceptionReport {
        val lastProgress = lastProgressAt
        val noSignal = lastProgress != null && quietSamples.isNotEmpty() && nowMs - lastProgress >= 5_000L
        val recentHistory = history.toList()
        if (recentHistory.isEmpty()) {
            val elapsed = lastProgress?.let { ((nowMs - it) / 1000L).coerceAtLeast(0L) }
            val detail = if (elapsed != null && elapsed >= 5) "No video frames received for $elapsed seconds" else lastDetail
            return ReceptionReport(null, "starting", detail)
        }

        val score = if (noSignal) {
            0
        } else {
            val recent = recentHistory.filter { nowMs - it.first <= 3_500L }.ifEmpty { listOf(recentHistory.last()) }
            recent.map { it.second }.average().toInt().coerceIn(0, 100)
        }
        val state = when {
            noSignal || score == 0 -> "no_signal"
            score >= 99 -> "clean"
            score >= 90 -> "minor"
            score >= 50 -> "breaking"
            else -> "losing"
        }
        val baseDetail = when (state) {
            "clean" -> "Clean picture data"
            "minor" -> "Minor picture damage detected"
            "breaking" -> "Picture breakup likely"
            "losing" -> "Many frames are arriving damaged or missing"
            else -> "No video frames received — check reception or the Tablo stream"
        }
        val speed = lastSpeed
        val detail = if (speed != null && speed < 0.95) {
            String.format(Locale.US, "%s · FFmpeg is only decoding at %.2fx; score may be unreliable", baseDetail, speed)
        } else baseDetail
        return ReceptionReport(score, state, detail)
    }
}
