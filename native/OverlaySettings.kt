package com.qstats.originos

import android.content.Context
import org.json.JSONObject

internal data class OverlaySettings(val enabled: Boolean = false, val locked: Boolean = false,
    val detailed: Boolean = false, val graph: Boolean = false, val size: Int = 33,
    val opacity: Int = 75, val color: String = "mint") {
    fun json(): String = JSONObject().put("enabled", enabled).put("locked", locked)
        .put("detailed", detailed).put("graph", graph).put("sizeScale", 2).put("size", size)
        .put("opacity", opacity).put("color", color).toString()
    companion object {
        fun parse(raw: String): OverlaySettings {
            val j = JSONObject(raw)
            return OverlaySettings(j.optBoolean("enabled", false), j.optBoolean("locked", false),
                j.optBoolean("detailed", false), j.optBoolean("graph", false),
                (if (j.optInt("sizeScale", 1) == 2) j.optInt("size",33) else ((j.optInt("size",100).coerceIn(75,150)-75)*100.0/75).toInt()).coerceIn(0,100), j.optInt("opacity",75).coerceIn(0,100),
                j.optString("color", "mint").takeIf { it in setOf("mint", "white", "amber", "cyan") } ?: "mint")
        }
        fun load(context: Context): OverlaySettings = try {
            parse(context.getSharedPreferences("qstats_overlay", Context.MODE_PRIVATE).getString("settings", "{}") ?: "{}")
        } catch (_: Exception) { OverlaySettings() }
        fun save(context: Context, settings: OverlaySettings) {
            context.getSharedPreferences("qstats_overlay", Context.MODE_PRIVATE).edit()
                .putString("settings", settings.json()).apply()
        }
    }
}
