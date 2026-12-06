package com.qstats.originos

internal object OverlayPolicy {
    fun visible(enabled: Boolean, permitted: Boolean, screenOn: Boolean, state: String,
                target: String?, foreground: String?, ageMs: Long): Boolean =
        enabled && permitted && screenOn && state in setOf("monitoring", "idle", "warming") &&
            !target.isNullOrBlank() && target == foreground && ageMs in 0..2000

    fun opacity(requested: Float, locked: Boolean, maximum: Float = 0.8f): Float {
        val safe = if (requested.isFinite()) requested.coerceIn(0.25f, 1f) else 0.75f
        return if (locked) safe.coerceAtMost(maximum.coerceIn(0f, 1f)) else safe
    }

    fun position(fraction: Float, available: Int): Int =
        ((if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f) * available.coerceAtLeast(0)).toInt()

    fun fraction(position: Int, available: Int): Float =
        if (available <= 0) 0f else (position.toFloat() / available).coerceIn(0f, 1f)
}
