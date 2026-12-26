package com.qtools.originos

import android.content.Context
import org.json.JSONObject

internal data class OverlaySettings(val enabled: Boolean = false, val locked: Boolean = false,
    val detailed: Boolean = false, val graph: Boolean = false, val size: Int = 33,
    val opacity: Int = 75, val color: String = "theme",
    val batteryTemperature: Boolean = true, val cpuUsage: Boolean = true,
    val cpuTemperature: Boolean = true, val showMetricLabels: Boolean = true,
    val gpuUsage: Boolean = true, val gpuTemperature: Boolean = true, val batteryPower: Boolean = true,
    val metrics: List<String> = HudPolicy.mainDefault, val layout: String = "stacked", val secondary: HudStyle = HudStyle()) {
    fun mainStyle()=HudStyle(enabled,metrics,layout,size,opacity,color,showMetricLabels)
    val textColor: Int = OverlayPolicy.colorArgb(color)
    val addOnCount: Int = listOf(batteryTemperature, cpuUsage, cpuTemperature, gpuUsage, gpuTemperature, batteryPower).count { it }
    fun json(): String = JSONObject().put("enabled", enabled).put("locked", locked)
        .put("detailed", detailed).put("graph", graph).put("sizeScale", 2).put("size", size)
        .put("opacity", opacity).put("color", color)
        .put("batteryTemperature", batteryTemperature).put("cpuUsage", cpuUsage)
        .put("cpuTemperature", cpuTemperature).put("showMetricLabels", showMetricLabels)
        .put("gpuUsage", gpuUsage).put("gpuTemperature", gpuTemperature).put("batteryPower", batteryPower)
        .put("metrics",org.json.JSONArray(metrics)).put("layout",layout).put("secondary",secondary.json()).toString()
    companion object {
        fun parse(raw: String): OverlaySettings {
            val j = JSONObject(raw)
            // Preserve explicitly saved switches; new metrics follow an existing expanded layout.
            val expanded = !j.has("batteryTemperature") || j.optBoolean("batteryTemperature") || j.optBoolean("cpuUsage") || j.optBoolean("cpuTemperature")
            return OverlaySettings(j.optBoolean("enabled", false), false,
                false, false,
                (if (j.optInt("sizeScale", 1) == 2) j.optInt("size",33) else ((j.optInt("size",100).coerceIn(75,150)-75)*100.0/75).toInt()).coerceIn(0,100), j.optInt("opacity",75).coerceIn(0,100),
                OverlayPolicy.normalizeColor(j.optString("color", "theme")),
                j.optBoolean("batteryTemperature", true), j.optBoolean("cpuUsage", true),
                j.optBoolean("cpuTemperature", true), j.optBoolean("showMetricLabels", true),
                j.optBoolean("gpuUsage", expanded), j.optBoolean("gpuTemperature", expanded), j.optBoolean("batteryPower", expanded),
                HudPolicy.mainMetrics(j.optJSONArray("metrics"),if(!j.has("batteryTemperature")&&!j.has("cpuUsage")&&!j.has("metrics"))HudPolicy.mainDefault else listOf("fps")+listOf("cpuUsage" to j.optBoolean("cpuUsage",true),"cpuTemperature" to j.optBoolean("cpuTemperature",true),"gpuUsage" to j.optBoolean("gpuUsage",expanded),"gpuTemperature" to j.optBoolean("gpuTemperature",expanded),"batteryC" to j.optBoolean("batteryTemperature",true),"batteryPowerW" to j.optBoolean("batteryPower",expanded)).filter{it.second}.map{it.first}),
                if(j.optString("layout","stacked")=="stacked")"stacked" else "pill",HudStyle.parse(j.optJSONObject("secondary")))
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
