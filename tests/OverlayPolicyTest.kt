package com.qstats.originos

import org.junit.Assert.*
import org.junit.Test

class OverlayPolicyTest {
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
