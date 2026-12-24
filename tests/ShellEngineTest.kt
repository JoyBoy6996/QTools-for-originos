package com.qtools.originos

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.TimeUnit

class ShellEngineTest {
    private fun engine()=ShellEngine(
        clock={TimeUnit.NANOSECONDS.toMillis(System.nanoTime())},
        launch={command->ProcessBuilder("/bin/sh","-c",command).start()}
    )
    private fun finished(engine:ShellEngine,id:String):JSONObject {
        val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(6)
        while(System.nanoTime()<deadline){
            val result=JSONObject(engine.read(id,0))
            if(result.getString("state")!="running")return result
            Thread.sleep(25)
        }
        error("Command did not finish")
    }
    @Test fun backgroundSurvivesFormerReadLeaseAndCanBeRecovered(){
        engine().use{e->
            val start=JSONObject(e.start("sleep 9; printf recovered"))
            val id=start.getString("id")
            assertEquals(id,e.currentId())
            assertTrue(runCatching{e.start("printf duplicate")}.isFailure)
            assertTrue(runCatching{e.acknowledge(id,0)}.isFailure)
            // No reads for longer than the retired eight-second lease.
            Thread.sleep(9200)
            val result=finished(e,id)
            assertEquals("finished",result.getString("state"))
            assertEquals(0,result.getInt("exit"))
            assertEquals("recovered",result.getJSONArray("chunks").getJSONObject(0).getString("text"))
            assertEquals(id,e.currentId())
            val cursor=result.getLong("cursor")
            assertEquals(0,JSONObject(e.read(id,cursor)).getJSONArray("chunks").length())
            assertTrue(runCatching{e.acknowledge(id,0)}.isFailure)
            e.acknowledge(id,cursor)
            assertNull(e.currentId())
            e.acknowledge(id,cursor)
        }
    }
    @Test fun explicitCancellationStillWorks(){
        engine().use{e->
            val id=JSONObject(e.start("exec sleep 25")).getString("id")
            e.cancel(id)
            val result=finished(e,id)
            assertEquals("cancelled",result.getString("state"))
            e.acknowledge(id,result.getLong("cursor"))
            assertNull(e.currentId())
        }
    }
}
