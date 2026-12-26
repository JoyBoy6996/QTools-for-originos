package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class OverlayPolicyTest {
    @Test fun hardwareDemandSurvivesOnlyVisibleOverlayStates() {
        val main=listOf("fps","cpuUsage","ramPercent")
        val secondary=listOf("gpuTemperature","ramPercent","rxKBps")
        val live=OverlayPolicy.DisplayMode.LIVE
        val waiting=OverlayPolicy.DisplayMode.WAITING
        val hidden=OverlayPolicy.DisplayMode.HIDDEN
        val both=(main+secondary).toSet()
        assertEquals(both,OverlayPolicy.hardwareMetrics(live,main,live,secondary))
        assertEquals(both,OverlayPolicy.hardwareMetrics(waiting,main,waiting,secondary))
        assertEquals(both,OverlayPolicy.hardwareMetrics(waiting,main,live,secondary))
        assertEquals(main.toSet(),OverlayPolicy.hardwareMetrics(waiting,main,hidden,secondary))
        assertEquals(secondary.toSet(),OverlayPolicy.hardwareMetrics(hidden,main,waiting,secondary))
        assertTrue(OverlayPolicy.hardwareMetrics(hidden,main,hidden,secondary).isEmpty())
        for(state in listOf("searching","warming","paused","waiting_game","unavailable")){
            val mode=OverlayPolicy.displayMode(true,true,true,state,"game","new.app",0L)
            assertEquals(waiting,mode)
            assertEquals(main.toSet(),OverlayPolicy.hardwareMetrics(mode,main,hidden,secondary))
        }
        for(state in listOf("stopped","error","disconnected")){
            val mode=OverlayPolicy.displayMode(true,true,true,state,"game","game",0L)
            assertEquals(hidden,mode)
            assertTrue(OverlayPolicy.hardwareMetrics(mode,main,hidden,secondary).isEmpty())
        }
        for((allowed,screen) in listOf(false to true,true to false)){
            val mode=OverlayPolicy.displayMode(true,allowed,screen,"monitoring","game","game",0L)
            assertEquals(hidden,mode)
            assertTrue(OverlayPolicy.hardwareMetrics(mode,main,hidden,secondary).isEmpty())
        }
    }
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

    @Test fun addOnsPreserveSavedChoicesAndRoundTrip() {
        val fresh = OverlaySettings.parse("{}")
        assertEquals(6, fresh.addOnCount)
        assertEquals("theme", fresh.color)
        val compact = OverlaySettings.parse("""{"batteryTemperature":false,"cpuUsage":false,"cpuTemperature":false}""")
        assertEquals(0, compact.addOnCount)
        val expanded = OverlaySettings.parse("""{"batteryTemperature":true,"cpuUsage":false,"cpuTemperature":false}""")
        assertEquals(4, expanded.addOnCount)
        for (mask in 0..63) {
            val settings = fresh.copy(batteryTemperature=mask and 1 != 0,
                cpuUsage=mask and 2 != 0, cpuTemperature=mask and 4 != 0,
                gpuUsage=mask and 8 != 0, gpuTemperature=mask and 16 != 0,
                batteryPower=mask and 32 != 0, showMetricLabels=false)
            assertEquals(Integer.bitCount(mask), settings.addOnCount)
            assertEquals(settings, OverlaySettings.parse(settings.json()))
        }
        assertEquals(32f,OverlayPolicy.PILL_HEIGHT,0f)
    }

    @Test fun compactPillSegmentsAndPowerFreshness() {
        assertEquals(listOf("120 FPS","CPU 48% 62°C","GPU 76% 64°C","Battery 38°C 5.2W"),
            OverlayPolicy.segments("120",true,"48%","62°C","76%","64°C","38°C","5.2W"))
        assertEquals(listOf("120 FPS","CPU —","Battery —"),
            OverlayPolicy.segments("120",true,"—",null,"—","—","—",null))
        assertEquals(listOf("120","64°C"),OverlayPolicy.segments("120",false,null,null,"—","64°C",null,null))
        assertEquals(listOf("—"),OverlayPolicy.segments("-",false,null,null,null,null,null,null))
        assertEquals("5.2W",OverlayPolicy.powerText(OverlayPolicy.Metric(-5.2,1000),2000))
        assertEquals("-2.0W",OverlayPolicy.powerText(OverlayPolicy.Metric(2.0,1000),2000))
        assertEquals("0.0W",OverlayPolicy.powerText(OverlayPolicy.Metric(0.01,1000),2000))
        assertEquals("—",OverlayPolicy.powerText(OverlayPolicy.Metric(-5.2,1000),6001))
        assertEquals("—",OverlayPolicy.powerText(OverlayPolicy.Metric(Double.NaN,1000),2000))
        assertEquals("—",OverlayPolicy.powerText(null,2000))
        assertEquals(0xffabe0f6.toInt(),OverlayPolicy.colorArgb("theme"))
        assertEquals(0xff91e5c3.toInt(),OverlayPolicy.themeColor("Mint"))
    }

    @Test fun compactDurationAndFreshMetrics() {
        assertEquals(0,OverlayPolicy.backgroundColor(0,false) ushr 24)
        assertEquals(204,OverlayPolicy.backgroundColor(0,true) ushr 24)
        assertEquals(0x00A42835,OverlayPolicy.backgroundColor(75,true) and 0x00ffffff)
        for (i in 0..999) assertEquals(i.toString(), OverlayPolicy.fpsText(i.toString()))
        assertEquals("999+", OverlayPolicy.fpsText("1000"))
        assertEquals("—", OverlayPolicy.fpsText("-1"))
        assertEquals("—", OverlayPolicy.fpsText("NaN"))
        assertEquals("—", OverlayPolicy.fpsText("-"))
        assertEquals("—", OverlayPolicy.fpsText("—"))
        for (i in 0..3) assertEquals(i, OverlayPolicy.durationOption(i * 38f + 19f, 28f))
        assertNull(OverlayPolicy.durationOption(152f, 28f))
        assertNull(OverlayPolicy.durationOption(10f, 5f))
        assertNull(OverlayPolicy.durationOption(Float.NaN, 28f))
        assertEquals("39°C", OverlayPolicy.metricText(OverlayPolicy.Metric(38.6, 1000L), 3000L, false))
        assertEquals("62°C", OverlayPolicy.metricText(OverlayPolicy.Metric(62.1, 1000L), 1000L, false))
        assertEquals("64°C", OverlayPolicy.metricText(OverlayPolicy.Metric(64.0, 1000L), 6000L, false))
        assertEquals("-5°C", OverlayPolicy.metricText(OverlayPolicy.Metric(-5.0, 1000L), 2000L, false))
        assertEquals("—", OverlayPolicy.metricText(OverlayPolicy.Metric(Double.NaN, 1000L), 2000L, false))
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
