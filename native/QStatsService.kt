package com.qstats.originos

import java.util.Locale
import org.json.JSONObject
import org.json.JSONArray

class QStatsService : IQStatsService.Stub() {
    private val monitor = LiveMonitor(::findLayers, ::presentationTimes, foregroundProbe = ::foregroundPackage)
    override fun startMonitoring(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Enter a valid game package name." }
        return monitor.start(packageName).asJson()
    }
    override fun startAutoMonitoring(gamePackages: Array<String>): String {
        require(gamePackages.all { PACKAGE_NAME.matches(it) }) { "Invalid game package." }
        return monitor.startAuto(gamePackages.toSet()).asJson()
    }

    private fun foregroundPackage(): String? =
        ForegroundParser.packageName(dump("activity", "activities"))

    override fun monitorSnapshot(): String = monitor.current().asJson()
    override fun stopMonitoring(): String = monitor.stop().asJson()

    override fun layers(): String = surfaceFlinger("--list")

    override fun captureFrameTimes(packageName: String): String {
        require(PACKAGE_NAME.matches(packageName)) { "Enter a valid game package name." }
        Thread.sleep(8_000)

        val candidates = findLayers(packageName)
        check(candidates.isNotEmpty()) {
            "No rendering surface found for $packageName. Open the game and keep it on screen during capture."
        }

        val baselines = candidates.mapNotNull { candidate ->
            presentationTimes(candidate).lastOrNull()?.let { candidate to it }
        }
        Thread.sleep(500)

        for ((candidate, latestBeforeCapture) in baselines) {
            val times = presentationTimes(candidate).filter { it > latestBeforeCapture }
            if (times.size < 2) continue

            val fps = (times.size - 1) * 1_000_000_000.0 / (times.last() - times.first())
            return buildString {
                appendLine("Estimated FPS: " + String.format(Locale.US, "%.2f", fps))
                appendLine("Presented frames: " + times.size)
                appendLine("Layer: $candidate")
                appendLine()
                appendLine("Presentation timestamps (ns)")
                append(times.joinToString("\n"))
            }
        }

        error("No new presentation timestamps for $packageName. Keep the game actively rendering during capture.")
    }

    private fun findLayers(packageName: String): List<String> {
        val packageToken = Regex(
            "(?<![a-zA-Z0-9_.])" + Regex.escape(packageName) + "(?![a-zA-Z0-9_.])"
        )
        return layers().lineSequence()
            .map(::layerName)
            .filter { packageToken.containsMatchIn(it) }
            .filter { it.contains("SurfaceView", ignoreCase = true) || it.startsWith("VRI-") }
            .distinct()
            .sortedByDescending { candidate ->
                when {
                    candidate.contains("SurfaceView", ignoreCase = true) &&
                        candidate.contains("BLAST", ignoreCase = true) -> 2
                    candidate.contains("SurfaceView", ignoreCase = true) -> 1
                    else -> 0
                }
            }
            .take(6)
            .toList()
    }

    private fun layerName(line: String): String {
        val name = line.trim()
        if (!name.startsWith("RequestedLayerState{")) return name
        return name.removePrefix("RequestedLayerState{").removeSuffix("}")
            .replace(LAYER_METADATA, "")
    }

    private fun presentationTimes(layer: String): List<Long> =
        surfaceFlinger("--latency", layer).lineSequence()
            .drop(1)
            .mapNotNull { line ->
                val columns = line.trim().split(WHITESPACE)
                if (columns.size == 3) columns[1].toLongOrNull() else null
            }
            .filter { it > 0 && it != Long.MAX_VALUE }
            .distinct()
            .sorted()
            .toList()

    private fun surfaceFlinger(vararg args: String): String = dump("SurfaceFlinger", *args)

    private fun dump(service: String, vararg args: String): String {
        val process = ProcessBuilder("/system/bin/dumpsys", "-t", "3", service, *args)
            .redirectErrorStream(true)
            .start()
        try {
            val output = process.inputStream.bufferedReader().use { it.readText() }
            check(process.waitFor() == 0) { output.ifBlank { "$service command failed." } }
            return output
        } finally {
            process.destroy()
        }
    }

    override fun destroy() {
        monitor.close()
        kotlin.system.exitProcess(0)
    }

    private fun MonitorSnapshot.asJson(): String = JSONObject()
        .put("state", state)
        .put("packageName", packageName ?: JSONObject.NULL)
        .put("layer", layer ?: JSONObject.NULL)
        .put("fps", fps ?: JSONObject.NULL)
        .put("average", average ?: JSONObject.NULL)
        .put("minimum", minimum ?: JSONObject.NULL)
        .put("maximum", maximum ?: JSONObject.NULL)
        .put("low", low ?: JSONObject.NULL)
        .put("frames", frames)
        .put("gaps", gaps)
        .put("overlapLosses", overlapLosses)
        .put("layerChanges", layerChanges)
        .put("bufferFrames", bufferFrames)
        .put("maxReadMs", maxReadMs)
        .put("elapsedMs", elapsedMs)
        .put("observedMs", observedMs)
        .put("automatic", automatic)
        .put("foregroundPackage", foregroundPackage ?: JSONObject.NULL)
        .put("gameSwitches", gameSwitches)
        .put("frameTimes", JSONArray(frameTimes))
        .put("error", error ?: JSONObject.NULL)
        .toString()

    private companion object {
        val PACKAGE_NAME = Regex("[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)+")
        val LAYER_METADATA = Regex("(?: (?:parentId|relativeParentId|z)=-?\\d+)+$")
        val WHITESPACE = Regex("\\s+")
    }
}
