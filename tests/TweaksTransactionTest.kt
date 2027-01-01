package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class TweaksTransactionTest {
    private val clock=TweaksPolicy.Key.CLOCK
    private val rotation=TweaksPolicy.Key.ROTATION
    private class Store: TweaksTransaction.Journal{
        var record:TweaksTransaction.Record?=null
        override fun load()=record
        override fun save(record:TweaksTransaction.Record){this.record=record}
        override fun clear(){record=null}
    }
    private class Settings: TweaksTransaction.Settings{
        val values=mutableMapOf<TweaksPolicy.Key,String?>()
        var failing:TweaksPolicy.Key?=null
        override fun read(key:TweaksPolicy.Key)=values[key]
        override fun writeChecked(key:TweaksPolicy.Key,expected:String?,desired:String?){
            check(read(key)==expected)
            if(key==failing)error("injected failure")
            values[key]=desired
        }
    }
    @Test fun mappings(){
        assertEquals(13,TweaksPolicy.Key.entries.size)
        assertEquals(7,TweaksPolicy.features.size)
        assertFalse("touch" in TweaksPolicy.features)
        assertTrue(runCatching{TweaksPolicy.keys("touch")}.isFailure)
        assertTrue(runCatching{TweaksPolicy.toggle("touch",true)}.isFailure)
        assertEquals(listOf(TweaksPolicy.Key.TOUCH),TweaksPolicy.recoveryKeys("touch"))
        assertFalse(TweaksPolicy.writable(TweaksPolicy.Key.TOUCH,"0,3,3,3","1,7,7,7"))
        assertTrue(TweaksPolicy.writable(TweaksPolicy.Key.TOUCH,"1,7,7,7","0,3,3,3"))
        assertFalse(TweaksPolicy.writable(TweaksPolicy.Key.TOUCH,"0,3,3,3","0,5,3,3"))
        assertEquals("0",TweaksPolicy.toggle("rotation",true)[rotation])
        assertEquals("1",TweaksPolicy.toggle("clock",true)[clock])
        assertEquals("8",TweaksPolicy.toggle("boost",true)[TweaksPolicy.Key.POWER_SECURE])
        assertFalse(TweaksPolicy.baseline(TweaksPolicy.Key.TOUCH,null))
        assertFalse(TweaksPolicy.baseline(TweaksPolicy.Key.TOUCH,"1,7,7"))
        assertEquals("future,wifi",TweaksPolicy.changeIcon("future","wifi",true))
        assertEquals("future",TweaksPolicy.changeIcon("future,wifi","wifi",false))
    }
    @Test fun nullLikeSystemUiRowsRemainDistinct(){
        val icons=TweaksPolicy.Key.ICONS
        assertNull(TweaksPolicy.listedValue("unrelated=1",clock))
        assertEquals("null",TweaksPolicy.listedValue("clock_seconds=null\r\nother=1",clock))
        assertEquals("",TweaksPolicy.listedValue("icon_blacklist=\nother=1",icons))
        assertTrue(TweaksPolicy.baseline(clock,"null"))
        assertTrue(TweaksPolicy.baseline(clock,""))
        assertTrue(TweaksPolicy.baseline(icons,"null"))
        assertFalse(TweaksPolicy.baseline(TweaksPolicy.Key.TOUCH,"null"))
        assertEquals("wifi",TweaksPolicy.changeIcon("null","wifi",true))
        val s=Settings();val j=Store();s.values[clock]="null"
        TweaksTransaction.apply(s,j,mapOf(clock to "1"))
        assertTrue(TweaksTransaction.restore(s,j))
        assertEquals("null",s.read(clock))
    }
    @Test fun absentAndRepeatedActivation(){
        val s=Settings();val j=Store()
        TweaksTransaction.apply(s,j,mapOf(clock to "1"))
        TweaksTransaction.apply(s,j,mapOf(clock to "1"))
        assertNull(j.record!!.entries.single().original)
        assertTrue(TweaksTransaction.restore(s,j))
        assertNull(s.read(clock));assertNull(j.record)
    }
    @Test fun partialFailureRestores(){
        val s=Settings();val j=Store();s.values[clock]="0";s.values[rotation]="1";s.failing=rotation
        try{TweaksTransaction.apply(s,j,linkedMapOf(clock to "1",rotation to "0"));fail("Expected failure")}catch(_:IllegalStateException){}
        assertEquals("0",s.read(clock));assertEquals("1",s.read(rotation));assertNull(j.record)
    }
    @Test fun staleIconListCannotOverwriteConcurrentEdit(){
        val s=Settings();val j=Store();val key=TweaksPolicy.Key.ICONS
        s.values[key]="future"
        try{
            TweaksTransaction.apply(s,j,mapOf(key to "wifi"),mapOf(key to null))
            fail("Expected stale snapshot rejection")
        }catch(_:IllegalStateException){}
        assertEquals("future",s.read(key));assertNull(j.record)
    }
    @Test fun writeFallbackOnlyWhenUnchanged(){
        val key=TweaksPolicy.Key.TOUCH
        var actual:String?="0,3,3,3";val desired="1,7,7,7"
        var attempts=0
        val result=TweaksWritePath.apply(key,actual,desired,{actual},listOf(
            TweaksWritePath.Method("provider"){attempts++;error("rejected")},
            TweaksWritePath.Method("content"){attempts++;actual=desired},
            TweaksWritePath.Method("settings"){fail("Unexpected fallback")}
        ))
        assertEquals("content",result);assertEquals(2,attempts)
        actual="0,3,3,3"
        assertTrue(runCatching{TweaksWritePath.apply(key,actual,desired,{actual},listOf(
            TweaksWritePath.Method("provider"){actual="0,2,2,2"},
            TweaksWritePath.Method("content"){fail("External edit must stop fallback")}
        ))}.isFailure)
        assertEquals("0,2,2,2",actual)
    }
    @Test fun lostReadbackStopsFallback(){
        var reads=0;var writes=0
        val failure=runCatching{TweaksWritePath.apply(clock,"0","1",{
            if(++reads>=3)error("connection lost");"0"
        },listOf(TweaksWritePath.Method("settings"){writes++},TweaksWritePath.Method("content"){writes++}))}.exceptionOrNull()
        assertNotNull(failure);assertEquals(1,writes)
        assertTrue(failure!!.message!!.contains("stop retries"))
    }
    @Test fun recoveryClassification(){
        val entry=TweaksTransaction.Entry(clock,"0","1",null)
        assertTrue(TweaksTransaction.recoverable(entry,"0",false))
        assertTrue(TweaksTransaction.recoverable(entry,"1",false))
        assertTrue(TweaksTransaction.recoverable(entry,null,true))
        assertFalse(TweaksTransaction.recoverable(entry,null,false))
        assertFalse(TweaksTransaction.recoverable(entry,"external",true))
    }
    @Test fun numericBounds(){
        assertEquals("600000",TweaksPolicy.timeout("600000")[TweaksPolicy.Key.TIMEOUT])
        assertTrue(runCatching{TweaksPolicy.timeout("2147483648")}.isFailure)
        assertTrue(runCatching{TweaksPolicy.animation(listOf("0.25","1","2"))}.isSuccess)
        assertTrue(runCatching{TweaksPolicy.animation(listOf("NaN","1","2"))}.isFailure)
    }
    @Test fun failedEditPreservesEarlierProfileAndBackup(){
        val key=TweaksPolicy.Key.ICONS;val s=Settings();val j=Store()
        s.values[key]="future"
        TweaksTransaction.apply(s,j,mapOf(key to "future,wifi"))
        val prior=j.record
        s.failing=key
        val error=runCatching{TweaksTransaction.apply(s,j,mapOf(key to "future,wifi,alarm_clock"))}.exceptionOrNull()
        assertTrue(error!!.message!!.contains("previous settings restored"))
        assertTrue(error.message!!.contains("injected failure"))
        assertEquals(prior,j.record);assertEquals("future,wifi",s.read(key))
        s.failing=null
        assertTrue(TweaksTransaction.restore(s,j));assertEquals("future",s.read(key))
    }
    @Test fun legacyTouchRecoveryPreservesConflicts(){
        val key=TweaksPolicy.Key.TOUCH;val s=Settings();val j=Store()
        j.record=TweaksTransaction.Record(listOf(TweaksTransaction.Entry(key,"0,3,3,3","1,7,7,7","0,3,3,3")),false)
        s.values[key]="0,5,3,3"
        assertFalse(TweaksTransaction.restore(s,j));assertEquals("0,5,3,3",s.read(key));assertNotNull(j.record)
        s.values[key]="1,7,7,7"
        assertTrue(TweaksTransaction.restore(s,j));assertEquals("0,3,3,3",s.read(key));assertNull(j.record)
    }
    @Test fun externalValuePreserved(){
        val s=Settings();val j=Store()
        TweaksTransaction.apply(s,j,mapOf(clock to "1"))
        s.values[clock]="0"
        assertFalse(TweaksTransaction.restore(s,j))
        assertEquals("0",s.read(clock));assertNotNull(j.record)
    }
}
