package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class OverlayPolicyTest {
    @Test fun customOverlayColorRoundTripsWithoutChangingOpacity() {
        val custom = OverlaySettings.parse("""{"color":"#01a9fe","opacity":0}""")
        assertEquals("#01A9FE", custom.color)
        assertEquals(0xff01a9fe.toInt(), custom.textColor)
        assertEquals(0, custom.opacity)
        assertEquals(custom, OverlaySettings.parse(custom.json()))
        for ((name, argb) in mapOf("white" to 0xffffffff.toInt(), "mint" to 0xffa9e8ce.toInt(),
            "cyan" to 0xff67e8f9.toInt(), "amber" to 0xffffd166.toInt())) {
            assertEquals(name, OverlayPolicy.normalizeColor(name))
            assertEquals(argb, OverlayPolicy.colorArgb(name))
        }
        for (invalid in listOf("#123", "#12345678", "#12345G", "red", "#123456 ", "#ABCDEF\n")) {
            assertEquals("mint", OverlayPolicy.normalizeColor(invalid))
            assertEquals(0xffa9e8ce.toInt(), OverlayPolicy.colorArgb(invalid))
        }
    }

    @Test fun onlyFreshMatchingForegroundCanDisplay() {
        fun visible(state: String = "monitoring", target: String? = "game.first",
                    foreground: String? = "game.first", age: Long = 0L, enabled: Boolean = true,
                    permitted: Boolean = true, screen: Boolean = true) =
            OverlayPolicy.visible(enabled, permitted, screen, state, target, foreground, age)
        assertTrue(visible())
        assertTrue(visible(state = "idle"))
        assertTrue(visible(state = "warming"))
        for (state in listOf("paused","waiting_game","searching","stopped","error","disconnected","unavailable"))
            assertFalse(visible(state = state))
        assertFalse(visible(foreground = "launcher.app"))
        assertFalse(visible(target = null, foreground = null))
        assertFalse(visible(age = 2001))
        assertFalse(visible(age = -1))
        assertFalse(visible(enabled = false))
        assertFalse(visible(permitted = false))
        assertFalse(visible(screen = false))
    }

    @Test fun armedOverlayUsesPlaceholdersUntilFreshGameData() {
        fun mode(state: String, target: String? = "game.first", foreground: String? = "game.first",
                 age: Long = 10L, enabled: Boolean = true, allowed: Boolean = true, screen: Boolean = true) =
            OverlayPolicy.displayMode(enabled, allowed, screen, state, target, foreground, age)
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("waiting_game", null, "launcher.app", Long.MAX_VALUE))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("searching"))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("warming"))
        assertEquals(OverlayPolicy.DisplayMode.LIVE, mode("monitoring"))
        assertEquals(OverlayPolicy.DisplayMode.LIVE, mode("idle"))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("paused"))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("monitoring", foreground = "launcher.app"))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("monitoring", age = 2001L))
        assertEquals(OverlayPolicy.DisplayMode.WAITING, mode("unavailable"))
        for (state in listOf("stopped", "error", "disconnected", "invalid"))
            assertEquals(OverlayPolicy.DisplayMode.HIDDEN, mode(state))
        assertEquals(OverlayPolicy.DisplayMode.HIDDEN, mode("monitoring", enabled = false))
        assertEquals(OverlayPolicy.DisplayMode.HIDDEN, mode("monitoring", allowed = false))
        assertEquals(OverlayPolicy.DisplayMode.HIDDEN, mode("monitoring", screen = false))
    }

    @Test fun touchThroughUsesWindowOpacityLimit() {
        assertEquals(0.8f, OverlayPolicy.opacity(1f,true),0.0001f)
        assertEquals(0.6f, OverlayPolicy.opacity(1f,true,0.6f),0.0001f)
        assertEquals(1f, OverlayPolicy.opacity(1f,false),0.0001f)
        assertEquals(0f, OverlayPolicy.opacity(-1f,true),0.0001f)
        assertEquals(0.75f, OverlayPolicy.opacity(Float.NaN,true),0.0001f)
    }

    @Test fun positionsRemainInsideAvailableBounds() {
        assertEquals(200,OverlayPolicy.position(0.5f,400))
        assertEquals(0,OverlayPolicy.position(-2f,400))
        assertEquals(400,OverlayPolicy.position(2f,400))
        assertEquals(0,OverlayPolicy.position(0.5f,-10))
        assertEquals(0.5f,OverlayPolicy.fraction(200,400),0.001f)
        assertEquals(1f,OverlayPolicy.fraction(999,400),0.001f)
        assertEquals(0f,OverlayPolicy.fraction(20,0),0.001f)
    }

    @Test fun addOnsPreserveLegacyDefaultsAndRoundTrip() {
        val legacy = OverlaySettings.parse("{}")
        assertEquals(0, legacy.addOnCount)
        assertTrue(legacy.showMetricLabels)
        for (mask in 0..7) {
            val settings = legacy.copy(batteryTemperature = mask and 1 != 0,
                cpuUsage = mask and 2 != 0, cpuTemperature = mask and 4 != 0, showMetricLabels = false)
            assertEquals(Integer.bitCount(mask), settings.addOnCount)
            assertEquals(settings, OverlaySettings.parse(settings.json()))
            assertEquals(56f + 80f * settings.addOnCount, OverlayPolicy.widgetWidth(settings.addOnCount), 0f)
            assertEquals(38f, OverlayPolicy.widgetHeight(settings.addOnCount, false, true), 0f)
        }
        assertEquals(48f, OverlayPolicy.widgetHeight(3, true, false), 0f)
        assertEquals(48f, OverlayPolicy.widgetHeight(3, true, true), 0f)
        assertEquals(38f, OverlayPolicy.widgetHeight(0, true, false), 0f)
    }

    @Test fun compactDurationAndFreshMetrics() {
        assertEquals(0,OverlayPolicy.backgroundColor(0,false) ushr 24)
        assertEquals(204,OverlayPolicy.backgroundColor(0,true) ushr 24)
        assertEquals(0x00A42835,OverlayPolicy.backgroundColor(75,true) and 0x00ffffff)
        for (i in 0..999) assertEquals(i.toString(), OverlayPolicy.fpsText(i.toString()))
        assertEquals("999+", OverlayPolicy.fpsText("1000"))
        assertEquals("—", OverlayPolicy.fpsText("-1"))
        assertEquals("—", OverlayPolicy.fpsText("NaN"))
        assertEquals(56f, OverlayPolicy.widgetWidth(0), 0f)
        assertEquals(296f, OverlayPolicy.widgetWidth(3), 0f)
        assertEquals("—", OverlayPolicy.fpsText("-"))
        assertEquals("—", OverlayPolicy.fpsText("—"))
        for (i in 0..3) assertEquals(i, OverlayPolicy.durationOption(i * 38f + 19f, 28f))
        assertNull(OverlayPolicy.durationOption(152f, 28f))
        assertNull(OverlayPolicy.durationOption(10f, 5f))
        assertNull(OverlayPolicy.durationOption(Float.NaN, 28f))
        assertEquals("39°", OverlayPolicy.metricText(OverlayPolicy.Metric(38.6, 1000L), 3000L, false))
        assertEquals("46%", OverlayPolicy.metricText(OverlayPolicy.Metric(46.0, 1000L), 4000L, true))
        assertEquals("—", OverlayPolicy.metricText(OverlayPolicy.Metric(46.0, 1000L), 4001L, true))
        assertEquals("—", OverlayPolicy.metricText(OverlayPolicy.Metric(58.0, 1000L), 6001L, false))
        assertEquals("—", OverlayPolicy.metricText(OverlayPolicy.Metric(101.0, 1000L), 2000L, true))
        assertEquals("—", OverlayPolicy.metricText(OverlayPolicy.Metric(20.0, 2001L), 2000L, true))
        assertEquals("—", OverlayPolicy.metricText(null, 1000L, false))
    }

    @Test fun settingsClampAndRoundTrip() {
        val settings = OverlaySettings.parse("""{"enabled":true,"locked":false,"detailed":true,"graph":true,"size":500,"opacity":1,"color":"invalid"}""")
        assertTrue(settings.enabled)
        assertFalse(settings.locked)
        assertEquals(100,settings.size)
        assertEquals(1,settings.opacity)
        assertEquals("mint",settings.color)
        assertEquals(settings,OverlaySettings.parse(settings.json()))
        assertFalse(OverlaySettings.parse("{}").enabled)
        assertFalse(OverlaySettings.parse("{}").locked)
        assertEquals(33, OverlaySettings.parse("""{"size":100}""").size)
        assertEquals(0, OverlaySettings.parse("""{"sizeScale":2,"size":0,"opacity":0}""").opacity)
    }
}
