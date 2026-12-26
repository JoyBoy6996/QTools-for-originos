package com.qtools.originos

internal object OverlayPolicy {
    enum class DisplayMode { HIDDEN, WAITING, LIVE }

    private val customColor = Regex("^#[0-9A-Fa-f]{6}$")
    fun normalizeColor(value: String): String = when {
        value in setOf("theme", "white", "mint", "cyan", "amber") -> value
        customColor.matches(value) -> value.uppercase(java.util.Locale.ROOT)
        else -> "mint"
    }
    fun colorArgb(value: String): Int = when (val color = normalizeColor(value)) {
        "theme" -> themeColor("Ice")
        "white" -> 0xffffffff.toInt()
        "amber" -> 0xffffd166.toInt()
        "cyan" -> 0xff67e8f9.toInt()
        "mint" -> 0xffa9e8ce.toInt()
        else -> (0xff000000L or color.substring(1).toLong(16)).toInt()
    }

    fun themeColor(accent: String): Int = when (accent) {
        "Monochrome" -> 0xfff5f5f5.toInt()
        "Mint" -> 0xff91e5c3.toInt()
        "Violet" -> 0xffc6aeff.toInt()
        "Amber" -> 0xffffd28a.toInt()
        "Rose" -> 0xffff9cb7.toInt()
        else -> 0xffabe0f6.toInt()
    }
    const val PILL_HEIGHT = 32f
    const val PILL_PADDING = 10f
    const val METRIC_TEXT_SIZE = 14f
    const val MIN_PILL_WIDTH = 56f
    const val SEPARATOR = " · "

    // Null means disabled. A dash means enabled but no fresh reading.
    // GPU groups disappear when neither GPU field is trustworthy.
    fun segments(fps: String, labels: Boolean, usage: String?, cpuTemp: String?,
                 gpuUsage: String?, gpuTemp: String?, battery: String?, power: String?): List<String> {
        fun group(label: String, vararg values: String?): String? {
            val fields=values.filterNotNull()
            return if(fields.isEmpty()) null else (if(labels) "$label " else "")+fields.joinToString(" ")
        }
        return listOfNotNull(fpsText(fps)+(if(labels) " FPS" else ""),
            group("CPU",usage,cpuTemp),
            group("GPU",gpuUsage?.takeUnless{it=="—"},gpuTemp?.takeUnless{it=="—"}),
            group("Battery",battery,power))
    }
    fun powerText(metric: Metric?, now: Long): String {
        if(metric==null || metric.at<0 || now-metric.at !in 0L..5000L ||
            !metric.value.isFinite() || metric.value !in -300.0..300.0) return "—"
        // Android reports charging current as positive. Positive draw here means discharge.
        val draw=if(kotlin.math.abs(metric.value)<0.05) 0.0 else -metric.value
        return String.format(java.util.Locale.US,"%.1fW",draw)
    }
    const val MENU_WIDTH = 152f
    const val MENU_HEIGHT = 44f
    const val MENU_CELL = 38f

    fun fpsText(value:String):String {
        val number=value.toLongOrNull()?:return "—"
        return when {
            number<0 -> "—"
            number>999 -> "999+"
            else -> number.toString()
        }
    }
    fun durationOption(x: Float, y: Float): Int? {
        if (!x.isFinite() || !y.isFinite() || x < 0f || x >= MENU_WIDTH || y < 14f || y >= MENU_HEIGHT) return null
        return (x / MENU_CELL).toInt().takeIf { it in 0..3 }
    }

    data class Metric(val value: Double, val at: Long)
    fun metricText(metric: Metric?, now: Long, usage: Boolean): String {
        if (metric == null || metric.at < 0 || now - metric.at !in 0L..(if (usage) 3000L else 5000L) ||
            !metric.value.isFinite() || metric.value !in (if (usage) 0.0..100.0 else -40.0..150.0)) return "—"
        return java.lang.Math.round(metric.value).toString() + if (usage) "%" else "°C"
    }

    // The foreground argument is the resolved primary window. Keep the matching
    // target and freshness checks; raw mini-window focus is not visibility proof.
    fun displayMode(enabled: Boolean, permitted: Boolean, screenOn: Boolean, state: String,
                    target: String?, foreground: String?, ageMs: Long): DisplayMode {
        if (!enabled || !permitted || !screenOn ||
            state !in setOf("waiting_game", "paused", "searching", "warming", "monitoring", "idle", "unavailable"))
            return DisplayMode.HIDDEN
        return if (state != "warming" && visible(enabled, permitted, screenOn, state, target, foreground, ageMs))
            DisplayMode.LIVE else DisplayMode.WAITING
    }

    // Device-wide HUD demand follows overlay visibility, not FPS validity.
    fun hardwareMetrics(main:DisplayMode,mainMetrics:List<String>,secondary:DisplayMode,secondaryMetrics:List<String>):Set<String> =
        ((if(main!=DisplayMode.HIDDEN)mainMetrics else emptyList())+
            (if(secondary!=DisplayMode.HIDDEN)secondaryMetrics else emptyList())).toSet()

    fun visible(enabled: Boolean, permitted: Boolean, screenOn: Boolean, state: String,
                target: String?, foreground: String?, ageMs: Long): Boolean =
        enabled && permitted && screenOn && state in setOf("monitoring", "idle", "warming") &&
            !target.isNullOrBlank() && target == foreground && ageMs in 0..2000

    fun opacity(requested: Float, locked: Boolean, maximum: Float = 0.8f): Float {
        val safe = if (requested.isFinite()) requested.coerceIn(0f, 1f) else 0.75f
        return if (locked) safe.coerceAtMost(maximum.coerceIn(0f, 1f)) else safe
    }

    fun backgroundColor(percent:Int, recording:Boolean):Int =
        if(recording) (maxOf(backgroundAlpha(percent), 204) shl 24) or 0x00A42835 else (backgroundAlpha(percent) shl 24) or 0x00141415

    fun backgroundAlpha(percent:Int):Int=(percent.coerceIn(0,100)*255+50)/100

    fun position(fraction: Float, available: Int): Int =
        ((if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f) * available.coerceAtLeast(0)).toInt()

    fun fraction(position: Int, available: Int): Float =
        if (available <= 0) 0f else (position.toFloat() / available).coerceIn(0f, 1f)
}
