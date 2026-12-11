package com.qtools.originos

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SessionCheckpointTest {
    @Test fun preservesStatisticsAndClearsLiveFps() {
        val cache = SessionCheckpoint()
        cache.record("""{"state":"searching","packageName":"game.example"}""")
        cache.record("""{"state":"monitoring","packageName":"game.example","fps":60.0,"average":59.83,"minimum":52.79,"maximum":60.17,"low":39.33,"frames":1869,"gaps":5,"frameTimes":[16.6,25.0],"layer":"BLAST"}""")
        val result = JSONObject(cache.disconnect())
        assertEquals("disconnected",result.getString("state"))
        assertTrue(result.isNull("fps"))
        assertEquals(1869,result.getInt("frames"))
        assertEquals(5,result.getInt("gaps"))
        assertEquals(59.83,result.getDouble("average"),0.001)
        assertEquals(39.33,result.getDouble("low"),0.001)
        assertEquals(2,result.getJSONArray("frameTimes").length())
        assertEquals("BLAST",result.getString("layer"))
        assertFalse(cache.isActive())
        assertEquals(cache.current(),cache.disconnect())
    }
    @Test fun newSessionResetsOldMetrics() {
        val cache = SessionCheckpoint()
        cache.record("""{"state":"monitoring","frames":100}""")
        cache.disconnect()
        cache.record("""{"state":"searching","packageName":"other.game"}""")
        assertTrue(cache.isActive())
        assertFalse(JSONObject(cache.current()).has("frames"))
    }
    @Test fun automaticWaitingAndPausedSnapshotsAreValid() {
        val cache = SessionCheckpoint()
        cache.record("""{"state":"waiting_game","automatic":true}""")
        assertTrue(cache.isActive())
        cache.record("""{"state":"paused","automatic":true,"packageName":"game.first","frames":120}""")
        assertTrue(cache.isActive())
        val result = JSONObject(cache.disconnect())
        assertEquals("disconnected",result.getString("state"))
        assertEquals(120,result.getInt("frames"))
        assertTrue(result.getBoolean("automatic"))
    }
    @Test fun cachedSnapshotIsReplacedAtomicallyAndNeverMutatedByDisconnect() {
        val cache=SessionCheckpoint()
        cache.record("""{"state":"monitoring","recording":{"active":true,"frames":120}}""")
        val before=cache.readOnlyJson()
        assertSame(before,cache.readOnlyJson())
        cache.disconnect()
        assertEquals("monitoring",before.getString("state"))
        assertTrue(before.getJSONObject("recording").getBoolean("active"))
        assertEquals("disconnected",cache.readOnlyJson().getString("state"))
        assertFalse(cache.readOnlyJson().getJSONObject("recording").getBoolean("active"))
    }
    @Test fun stoppingDoesNotBecomeDisconnected() {
        val cache = SessionCheckpoint()
        val stopped = cache.record("""{"state":"stopped","frames":100}""")
        assertEquals(stopped,cache.disconnect())
    }
}
