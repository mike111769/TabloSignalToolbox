package com.tablotoolbox.signal

import android.content.Context
import android.os.Build
import java.io.File
import java.util.Locale
import java.util.zip.ZipFile

object NativeCodecDetector {

    fun writeReport(context: Context): File {
        val app = context.applicationContext
        val info = app.applicationInfo

        val reportDir = File(app.filesDir, "diagnostics").apply {
            mkdirs()
        }
        val reportFile = File(reportDir, "native-codec-report.txt")

        val timestamp = java.text.SimpleDateFormat(
            "yyyy-MM-dd HH:mm:ss Z",
            Locale.US
        ).format(java.util.Date())

        // CPU feature detection
        val cpuResult = runCatching {
            File("/proc/cpuinfo").readText()
        }

        val featureLines = cpuResult.getOrNull()
            ?.lineSequence()
            ?.filter {
                it.contains("Features", true) ||
                    it.contains("flags", true)
            }
            ?.distinct()
            ?.take(8)
            ?.toList()
            ?: emptyList()

        val cpuHasNeon = featureLines.any {
            Regex("""\bneon\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(it)
        }

        // Read mappings from THIS app process.
        // Keep the read error separate from an empty result.
        val mapsResult = runCatching {
            File("/proc/self/maps").readLines()
        }

        val allMappings = mapsResult.getOrNull() ?: emptyList()

        // Preserve every mapping. Do not assume library names identify
        // which native code is loaded.
        val sharedLibraryMappings = allMappings.filter { line ->
            line.contains(".so") || line.contains("memfd:")
        }.distinct()

        // This is only a convenience subset of the complete mapping list.
        val ffmpegMappings = sharedLibraryMappings.filter { line ->
            val lower = line.lowercase(Locale.US)
            listOf(
                "ffmpeg", "avcodec", "avformat", "avutil",
                "avfilter", "avdevice", "swscale", "swresample"
            ).any { lower.contains(it) }
        }

        // Inspect libraries packaged inside the installed APK.
        val packagedResult = runCatching {
            ZipFile(info.sourceDir).use { zip ->
                zip.entries().asSequence()
                    .map { it.name }
                    .filter {
                        it.startsWith("lib/") && it.endsWith(".so")
                    }
                    .sorted()
                    .toList()
            }
        }

        val packaged = packagedResult.getOrNull() ?: emptyList()

        val packagedNeon = packaged.filter {
            it.contains("neon", ignoreCase = true)
        }

        val text = buildString {
            appendLine("TABLO SIGNAL TOOLBOX — NATIVE RUNTIME REPORT")
            appendLine("Generated: $timestamp")
            appendLine()

            appendLine("[DEVICE]")
            appendLine("Manufacturer: ${Build.MANUFACTURER}")
            appendLine("Model: ${Build.MODEL}")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("Supported ABIs: ${Build.SUPPORTED_ABIS.joinToString()}")
            appendLine("Native library directory: ${info.nativeLibraryDir}")
            appendLine()

            appendLine("[CPU NEON SUPPORT]")
            appendLine("NEON supported: ${if (cpuHasNeon) "YES" else "NOT CONFIRMED"}")
            if (featureLines.isEmpty()) {
                appendLine("CPU features could not be read.")
            } else {
                featureLines.forEach {
                    appendLine(it)
                }
            }
            appendLine()

            appendLine("[APK LIBRARIES]")
            appendLine("APK inspection: ${if (packagedResult.isSuccess) "SUCCESS" else "FAILED"}")
            appendLine("Total packaged native libraries: ${packaged.size}")
            appendLine("NEON-labelled packaged libraries: ${packagedNeon.size}")

            if (packagedResult.isFailure) {
                appendLine("Error: ${packagedResult.exceptionOrNull()?.message}")
            }

            packaged.forEach {
                appendLine(it)
            }
            appendLine()

            appendLine("[LIVE APP PROCESS MAPPINGS]")
            appendLine("Process maps read: ${if (mapsResult.isSuccess) "SUCCESS" else "FAILED"}")
            appendLine("Total mapping lines: ${allMappings.size}")
            appendLine("Shared-library mapping lines: ${sharedLibraryMappings.size}")
            appendLine("FFmpeg-related mapping lines: ${ffmpegMappings.size}")

            if (mapsResult.isFailure) {
                appendLine("Maps read error: ${mapsResult.exceptionOrNull()?.javaClass?.simpleName}")
                appendLine("Details: ${mapsResult.exceptionOrNull()?.message}")
            }
            appendLine()

            appendLine("[MAPPED SHARED LIBRARIES]")
            if (sharedLibraryMappings.isEmpty()) {
                appendLine("No .so or memfd mappings found.")
            } else {
                sharedLibraryMappings.forEach {
                    appendLine(it)
                }
            }
            appendLine()

            appendLine("[FFMPEG-RELATED MAPPINGS]")
            if (ffmpegMappings.isEmpty()) {
                appendLine("No mappings with recognizable FFmpeg library names.")
            } else {
                ffmpegMappings.forEach {
                    appendLine(it)
                }
            }
            appendLine()

            appendLine("[COMPLETE PROCESS MAPS]")
            appendLine("Every mapping reported by /proc/self/maps at capture time:")
            allMappings.forEach {
                appendLine(it)
            }
            appendLine()

            appendLine("[INTERPRETATION]")
            appendLine("These are mappings in this app process at capture time.")
            appendLine("Shared-library mappings identify mapped .so and memfd regions.")
            appendLine("FFmpeg-related mappings are identified by recognizable names only.")
            appendLine("CPU NEON support describes processor capability, not instruction execution.")
            appendLine("A mapping does not prove that the mapped code was actively executing.")
        }

        reportFile.writeText(text)

        DiagnosticLogger.log(
            "NATIVE",
            "REPORT_CONTENTS",
            "packaged=${packaged.size} " +
                "mapsRead=${mapsResult.isSuccess} " +
                "mapLines=${allMappings.size} " +
                "sharedLibraryLines=${sharedLibraryMappings.size} " +
                "ffmpegLines=${ffmpegMappings.size}"
        )

        return reportFile
    }
}
