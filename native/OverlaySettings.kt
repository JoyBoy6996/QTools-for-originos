package com.qtools.originos

import android.content.Context
import org.json.JSONObject

internal data class OverlaySettings(val enabled: Boolean = false, val locked: Boolean = false,
    val detailed: Boolean = false, val graph: Boolean = false, val size: Int = 33,
    val opacity: Int = 75, val color: String = "mint",
    val batteryTemperature: Boolean = false, val cpuUsage: Boolean = false,
    val cpuTemperature: Boolean = false, val showMetricLabels: Boolean = true) {
    val textColor: Int = OverlayPolicy.colorArgb(color)
    val addOnCount: Int get() = (if (batteryTemperature) 1 else 0) + (if (cpuUsage) 1 else 0) + (if (cpuTemperature) 1 else 0)
    fun json(): String = JSONObject().put("enabled", enabled).put("locked", locked)
        .put("detailed", detailed).put("graph", graph).put("sizeScale", 2).put("size", size)
        .put("opacity", opacity).put("color", color)
        .put("batteryTemperature", batteryTemperature).put("cpuUsage", cpuUsage)
        .put("cpuTemperature", cpuTemperature).put("showMetricLabels", showMetricLabels).toString()
    companion object {
        fun parse(raw: String): OverlaySettings {
            val j = JSONObject(raw)
            return OverlaySettings(j.optBoolean("enabled", false), false,
                false, false,
                (if (j.optInt("sizeScale", 1) == 2) j.optInt("size",33) else ((j.optInt("size",100).coerceIn(75,150)-75)*100.0/75).toInt()).coerceIn(0,100), j.optInt("opacity",75).coerceIn(0,100),
                OverlayPolicy.normalizeColor(j.optString("color", "mint")),
                j.optBoolean("batteryTemperature", false), j.optBoolean("cpuUsage", false),
                j.optBoolean("cpuTemperature", false), j.optBoolean("showMetricLabels", true))
        }
        fun load(context: Context): OverlaySettings = try {
            parse(context.getSharedPreferences("qtools_overlay", Context.MODE_PRIVATE).getString("settings", "{}") ?: "{}")
        } catch (_: Exception) { OverlaySettings() }
        fun save(context: Context, settings: OverlaySettings) {
            context.getSharedPreferences("qtools_overlay", Context.MODE_PRIVATE).edit()
                .putString("settings", settings.json()).apply()
        }
    }
}
