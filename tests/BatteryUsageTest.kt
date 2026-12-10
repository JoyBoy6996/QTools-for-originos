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
    @Test fun oversizedLinesDoNotAbortAccounting(){
        val longTail="x".repeat(100000)
        val raw="Unrelated "+longTail+"\n"+
            "Estimated power use (mAh):\n"+
            "Capacity: 3331, Computed drain: 1864, actual drain: 1864\n"+
            "Global\ncpu: 985 apps: 984 "+longTail+"\n"+
            "(on battery, screen on) "+longTail+"\n"+
            "cpu: 869 apps: 869\n"+
            "UID u0a123: 201 "+longTail+"\n"+
            "irrelevant "+longTail+"UID u0a999: 99\n"+
            "UID u0a124: 12.5\n\n"+
            "UID u0a125: 99"
        val parsed=BatteryUsageReader.parseStream(java.io.StringReader(raw))
        assertTrue(parsed.getBoolean("available"))
        val rows=parsed.getJSONArray("rows")
        assertEquals(2,rows.length())
        assertEquals("u0a123",rows.getJSONObject(0).getString("uid"))
        assertEquals(201.0,rows.getJSONObject(0).getDouble("mah"),0.0)
        assertEquals(12.5,rows.getJSONObject(1).getDouble("mah"),0.0)
        assertEquals(1,parsed.getJSONArray("components").length())
    }
    @Test fun selectedOutputStillBounded(){
        try{
            DumpRunner.readSelected(java.io.StringReader("a\nb\nc\n"),4){it}
            fail("Expected selected-output cap")
        }catch(e:IllegalStateException){assertEquals("Selected diagnostic output exceeded limit",e.message)}
    }
    @Test fun clippedNumericTokenNotAccepted(){
        val raw="Estimated power use (mAh):\nUID u0a123: "+"0".repeat(4084)+"9999999\nUID u0a124: 4\n"
        val rows=BatteryUsageReader.parseStream(java.io.StringReader(raw)).getJSONArray("rows")
        assertEquals(1,rows.length())
        assertEquals("u0a124",rows.getJSONObject(0).getString("uid"))
    }
    @Test fun completeAccountingRequiresRealTerminator(){
        val prefix="Statistics since last charge:\nSystem starts: 0, currently on battery: true\nStart clock time: 2026-01-01-00-00-00\nEstimated power use (mAh):\nCapacity: 3331, Computed drain: 10, actual drain: 10\n"
        fun parse(s:String)=BatteryUsageReader.parseStream(java.io.StringReader(s))
        val complete=parse(prefix+"UID u0a123: 2\n\nOther data")
        assertTrue(complete.getBoolean("complete"))
        assertTrue(complete.getJSONObject("summary").getBoolean("onBattery"))
        assertEquals(0,complete.getJSONObject("summary").getInt("systemStarts"))
        assertFalse(parse(prefix+"UID u0a123: 2\n").getBoolean("complete"))
        assertFalse(parse(prefix+"UID u0a123: invalid\nUID u0a124: 2\n\n").getBoolean("complete"))
        assertFalse(parse(prefix+"UID u0a123: 1\nUID u0a123: 2\n\n").getBoolean("complete"))
    }
    @Test fun processStatesSurviveStreamingSelection(){
        val raw="Estimated power use (mAh):\n"+
            "UID u0a123: 90 fg: 32.0 (5m 12s 200ms) bg: 4.1 (8m 34s) fgs: 0.00146 (20ms) cached: 3.2\n"+
            "  cpu=12 cpu:fg=99 cpu:bg=88\n"+
            "  (on battery, screen on) cpu=11 cpu:fg=10\n"+
            "UID 1000: 12 bg: 12\n"+
            "UID u0a124: 4 fg: 1 (0ms) fg: 2 (1s) bg: 0\n\n"
        val rows=BatteryUsageReader.parseStream(java.io.StringReader(raw)).getJSONArray("rows")
        val s=rows.getJSONObject(0).getJSONObject("states")
        assertEquals(32.0,s.getJSONObject("fg").getDouble("mah"),0.0)
        assertEquals(312200L,s.getJSONObject("fg").getLong("ms"))
        assertEquals(514000L,s.getJSONObject("bg").getLong("ms"))
        assertEquals(0.00146,s.getJSONObject("fgs").getDouble("mah"),0.0)
        assertFalse(s.getJSONObject("cached").has("ms"))
        val system=rows.getJSONObject(1).getJSONObject("states")
        assertFalse(system.has("fg"));assertFalse(system.getJSONObject("bg").has("ms"))
        val dup=rows.getJSONObject(2).getJSONObject("states")
        assertFalse(dup.has("fg"));assertEquals(0.0,dup.getJSONObject("bg").getDouble("mah"),0.0)
    }
    @Test fun clippedHeaderDoesNotInventStateFields(){
        val raw="Estimated power use (mAh):\nUID u0a123: 9 fg: 2 "+"x".repeat(5000)+"\n\n"
        val row=BatteryUsageReader.parseStream(java.io.StringReader(raw)).getJSONArray("rows").getJSONObject(0)
        assertEquals(9.0,row.getDouble("mah"),0.0);assertFalse(row.has("states"))
    }
    @Test fun noSection(){assertFalse(BatteryUsageReader.parse("Permission Denial").getBoolean("available"))}
}
