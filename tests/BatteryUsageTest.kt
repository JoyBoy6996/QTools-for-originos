package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*

class BatteryUsageTest{
    @Test fun originStyleSummary(){
        // Synthetic fixture matching the observed OriginOS format, no personal package or UID history.
        val raw="""Estimated screen on time: 10h 21m 20s 600ms
Statistics since last charge:
  Time on battery: 16h 49m 5s 752ms (96.5%) realtime, 7h 0m 30s 98ms (41.7%) uptime
  Time on battery screen off: 11h 30m 17s 209ms (68.4%) realtime, 1h 41m 41s 569ms (10.1%) uptime
  Screen on: 5h 18m 48s 543ms (31.6%) 140x, Interactive: 5h 17m 54s 579ms (31.5%)
  Amount discharged while screen on: 43
  Amount discharged while screen off: 14
  Estimated power use (mAh):
    Capacity: 3331, Computed drain: 1864, actual drain: 1864
    Global
    cpu: 985 apps: 984 duration: 7h
    screen: 462 apps: 462
      (on battery, screen on)
      cpu: 869 apps: 869
  UID 1000: 342 bg: 342
  UID u0a123: 201 fg: 83.4
  UID u999a123: 20.6
  UID -253: 0.00146
  UID u0a123: 99

Other data
  UID 999: 5"""
        val x=BatteryUsageReader.parse(raw);val s=x.getJSONObject("summary")
        assertTrue(x.getBoolean("available"));assertEquals(4,x.getJSONArray("rows").length())
        assertEquals(2,x.getJSONArray("components").length())
        assertEquals(3331.0,s.getDouble("accountingCapacityMah"),0.0)
        assertEquals(60545752L,s.getLong("batteryMs"))
        assertEquals(41417209L,s.getLong("offMs"))
        assertEquals(6101569L,s.getLong("offAwakeMs"))
        assertEquals(19128543L,s.getLong("screenOnMs"))
        assertEquals(43.0,s.getDouble("onPct"),0.0)
    }
    @Test fun noSection(){assertFalse(BatteryUsageReader.parse("Permission Denial").getBoolean("available"))}
}
