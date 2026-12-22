package com.qtools.originos

internal object OverlayPolicy {
    enum class DisplayMode { HIDDEN, WAITING, LIVE }

    private val customColor = Regex("^#[0-9A-Fa-f]{6}$")
    fun normalizeColor(value: String): String = when {
        value in setOf("white", "mint", "cyan", "amber") -> value
        customColor.matches(value) -> value.uppercase(java.util.Locale.ROOT)
        else -> "mint"
    }
    fun colorArgb(value: String): Int = when (val color = normalizeColor(value)) {
        "white" -> 0xffffffff.toInt()
        "amber" -> 0xffffd166.toInt()
        "cyan" -> 0xff67e8f9.toInt()
        "mint" -> 0xffa9e8ce.toInt()
        else -> (0xff000000L or color.substring(1).toLong(16)).toInt()
    }

    const val FPS_WIDTH = 56f
    const val METRIC_WIDTH = 80f
    const val METRIC_TEXT_SIZE = 19f
    const val MENU_WIDTH = 152f
    const val MENU_HEIGHT = 44f
    const val MENU_CELL = 38f

    fun widgetWidth(count: Int): Float = FPS_WIDTH + METRIC_WIDTH * count.coerceIn(0, 3)
    fun widgetHeight(count: Int, labels: Boolean, recording: Boolean): Float =
        if (count > 0 && labels) 48f else 38f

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
        return java.lang.Math.round(metric.value).toString() + if (usage) "%" else "°"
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
