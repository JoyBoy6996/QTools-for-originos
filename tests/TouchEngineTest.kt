package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class TouchEngineTest{
    private val default=TouchEnginePolicy.Key.DEFAULT
    private val games=TouchEnginePolicy.Key.GAMES
    private val tuning=TouchEnginePolicy.Key.TUNING
    private fun reject(work:()->Unit){assertTrue("Expected rejection",runCatching(work).isFailure)}
    @Test fun validProfileAndExactPackageEdits(){
        assertEquals("0,1,5,5",TouchEnginePolicy.tune("0,1,3,5",2,5))
        assertEquals("1,5,1,3",TouchEnginePolicy.tune("1,3,1,3",1,5))
        assertEquals("1,3,3,1",TouchEnginePolicy.tune("1,3,3,5",3,1))
        assertEquals("a.bc#0,a.b#1,c.d#1",TouchEnginePolicy.game("a.bc#0,a.b#0,c.d#1","a.b",true))
        assertEquals("a.b#0,c.d#1",TouchEnginePolicy.game("a.b#1,c.d#1","a.b",false))
        assertTrue(TouchEnginePolicy.valid(default,null))
        assertTrue(TouchEnginePolicy.valid(games,""))
        assertNull(TouchEnginePolicy.listedValue("other=1",default))
        assertEquals("null",TouchEnginePolicy.listedValue("vivo_sync_enabled_def=null",default))
        assertFalse(TouchEnginePolicy.valid(default,"null"))
        assertEquals("",TouchEnginePolicy.listedValue("vivo_sync_game_switch_status=\r\nother=1",games))
        reject{TouchEnginePolicy.listedValue("vivo_sync_enabled_def=0\nvivo_sync_enabled_def=1",default)}
    }
    @Test fun rejectsUnknownProfilesAndPackageInjection(){
        for(raw in listOf(null,"","1,7,7,7","0,3,3","2,3,3,3","0,2,3,3")){
            assertFalse(TouchEnginePolicy.valid(tuning,raw))
            reject{TouchEnginePolicy.tune(raw,2,5)}
        }
        reject{TouchEnginePolicy.tune("0,3,3,3",0,5)}
        reject{TouchEnginePolicy.tune("0,3,3,3",2,7)}
        reject{TouchEnginePolicy.checkedChange(tuning,"0,3,3,3","1,3,5,3")}
        for(raw in listOf("a.b#0,a.b#1","a.b#0,","*#0","a.b#2","a.b;reboot#1","a.b#1\n")){
            assertFalse(TouchEnginePolicy.valid(games,raw))
        }
        reject{TouchEnginePolicy.game("a.bc#0","a.b",true)}
        reject{TouchEnginePolicy.preserveOriginalGames("a.b#0","c.d#1")}
        reject{TouchEnginePolicy.checkedChange(games,"a.b#0,c.d#0","c.d#1,a.b#0")}
    }
    @Test fun customGamesPreserveOriginalEntriesAndRestoreAbsentRows(){
        val original="a.b#1,c.d#0"
        val added=TouchEnginePolicy.addGame(original,"e.f")
        assertEquals("a.b#1,c.d#0,e.f#0",added)
        assertEquals(setOf("e.f"),TouchEnginePolicy.customGames(original,added))
        reject{TouchEnginePolicy.addGame(added,"e.f")}
        reject{TouchEnginePolicy.addGame(added,"bad;cmd")}
        reject{TouchEnginePolicy.removeGame(added,original,"a.b")}
        assertEquals(original,TouchEnginePolicy.removeGame(added,original,"e.f"))
        val io=Settings(null);val store=Store()
        TouchEngineTransaction.apply(io,store,games,null,TouchEnginePolicy.addGame(null,"e.f"))
        assertEquals("e.f#0",io.value)
        assertNull(TouchEnginePolicy.removeGame(io.value,store.record!!.original,"e.f"))
        TouchEngineTransaction.restore(io,store,games)
        assertNull(io.value);assertNull(store.record)
        val existing=Settings(original);val backup=Store()
        TouchEngineTransaction.apply(existing,backup,games,original,added)
        reject{TouchEngineTransaction.apply(existing,backup,games,added,"c.d#0,e.f#0")}
        existing.value="a.b#1,c.d#0,e.f#0,g.h#0"
        reject{TouchEngineTransaction.restore(existing,backup,games)}
        assertEquals("a.b#1,c.d#0,e.f#0,g.h#0",existing.value)
        assertNotNull(backup.record)
    }
    @Test fun parcelChecksUseActualDeviceReplyShape(){
        assertEquals(1,TouchEnginePolicy.capability("Result: Parcel(\t00000000 00000001   '........')"))
        assertEquals(2,TouchEnginePolicy.capability("Result: Parcel(00000000 00000002 '........')"))
        TouchEnginePolicy.checkSetter("Result: Parcel(\t00000000    '....')")
        reject{TouchEnginePolicy.capability("Result: Parcel(ffffffff 00000001 '........')")}
        reject{TouchEnginePolicy.capability("Result: Parcel(00000000 '....')")}
        reject{TouchEnginePolicy.checkSetter("Result: Parcel(00000000 00000001 '........')")}
        reject{TouchEnginePolicy.checkSetter("Result: Parcel(ffffffff '....')")}
        reject{TouchEnginePolicy.checkSetter("Security exception")}
        for(cap in listOf(-1,0,3,240))assertFalse(TouchEnginePolicy.supported(cap))
    }
    private class Store:TouchEngineTransaction.Store{
        var record:TouchEngineTransaction.Record?=null
        override fun load()=record
        override fun save(record:TouchEngineTransaction.Record){this.record=record}
        override fun clear(){record=null}
    }
    private class Settings(var value:String?):TouchEngineTransaction.Settings{
        var failAfter=false
        var writes=0
        override fun read(key:TouchEnginePolicy.Key)=value
        override fun write(key:TouchEnginePolicy.Key,expected:String?,desired:String?){
            TouchEnginePolicy.checkedChange(key,expected,desired)
            check(value==expected)
            writes++;value=desired
            if(failAfter){failAfter=false;error("injected write failure after side effect")}
        }
    }
    @Test fun originalBackupSurvivesRepeatedEditsAndRestore(){
        val io=Settings("0,3,3,3");val store=Store()
        TouchEngineTransaction.apply(io,store,tuning,io.value,"0,3,5,3")
        TouchEngineTransaction.apply(io,store,tuning,io.value,"0,5,5,3")
        assertEquals("0,3,3,3",store.record!!.original)
        assertFalse(store.record!!.pending)
        TouchEngineTransaction.restore(io,store,tuning)
        assertEquals("0,3,3,3",io.value);assertNull(store.record)
        val missing=Settings(null);val backup=Store()
        TouchEngineTransaction.apply(missing,backup,default,null,"1")
        TouchEngineTransaction.restore(missing,backup,default)
        assertNull(missing.value);assertNull(backup.record)
    }
    @Test fun failedEditRollsBackWithoutLosingEarlierBackup(){
        val io=Settings("0,3,3,3");val store=Store()
        TouchEngineTransaction.apply(io,store,tuning,io.value,"0,3,5,3")
        val previous=store.record
        io.failAfter=true
        reject{TouchEngineTransaction.apply(io,store,tuning,io.value,"0,5,5,3")}
        assertEquals("0,3,5,3",io.value);assertEquals(previous,store.record)
    }
    @Test fun externalAndPendingChangesAreNeverOverwrittenBlindly(){
        val io=Settings("0,3,3,3");val store=Store()
        TouchEngineTransaction.apply(io,store,tuning,io.value,"0,3,5,3")
        io.value="1,7,7,7";val count=io.writes
        reject{TouchEngineTransaction.restore(io,store,tuning)}
        reject{TouchEngineTransaction.apply(io,store,tuning,"0,3,5,3","0,5,5,3")}
        assertEquals(count,io.writes);assertNotNull(store.record)
        io.value="0,3,5,3"
        store.record=TouchEngineTransaction.Record("0,3,3,3","0,5,5,3","0,3,5,3",true)
        reject{TouchEngineTransaction.apply(io,store,tuning,io.value,"0,5,5,3")}
        TouchEngineTransaction.restore(io,store,tuning)
        assertEquals("0,3,3,3",io.value);assertNull(store.record)
    }
    private class RateIO:TouchEngineRateSession.IO{
        var state="0";var gameName="";var cap=1;var rejectAfter=false
        var ignoreReset=false
        val requests=mutableListOf<Int>()
        override fun guard(){}
        override fun status()=state
        override fun game()=gameName
        override fun capability()=cap
        override fun mode(value:Int){
            requests.add(value)
            if(value!=0||!ignoreReset)state=if(value==0)"0" else "1"
            if(rejectAfter){rejectAfter=false;error("injected Binder failure")}
        }
    }
    private class Fixture{
        val io=RateIO();var clock=1000L;var callback:(()->Unit)?=null
        val session=TouchEngineRateSession(io,{clock}){delay,action->
            assertEquals(60000L,delay);callback=action
            val cancel:()->Unit={callback=null};cancel
        }
        fun expire(){clock+=60000;callback?.invoke()}
    }
    @Test fun rateActivationExpiryAndExplicitStop(){
        val f=Fixture();f.session.start()
        assertTrue(f.session.owns);assertEquals(60000L,f.session.remainingMs)
        assertEquals(listOf(1),f.io.requests)
        reject{f.session.start()}
        f.expire()
        assertEquals(listOf(1,0),f.io.requests);assertFalse(f.session.owns);assertEquals("0",f.io.state);assertNull(f.callback)
        f.io.cap=2;f.session.start();f.session.stop()
        assertEquals(listOf(1,0,2,0),f.io.requests);assertFalse(f.session.owns)
    }
    @Test fun failedActivationAndExternalState(){
        val f=Fixture()
        f.io.state="1";reject{f.session.start()};assertTrue(f.io.requests.isEmpty())
        f.io.state="0";f.io.cap=3;reject{f.session.start()};assertTrue(f.io.requests.isEmpty())
        f.io.cap=1;f.io.rejectAfter=true;reject{f.session.start()}
        assertEquals(listOf(1,0),f.io.requests);assertFalse(f.session.owns)
        f.session.start();f.io.state="0";f.session.observe("0");f.expire()
        assertEquals(listOf(1,0,1),f.io.requests);assertFalse(f.session.owns)
    }
    @Test fun expiryPreservesNewGameAndFailedResetRequiresRecovery(){
        val f=Fixture();f.session.start();f.io.gameName="com.example.game";f.expire()
        assertEquals(listOf(1),f.io.requests);assertTrue(f.session.owns);assertEquals(0L,f.session.remainingMs)
        reject{f.session.recover()};f.io.gameName=""
        f.io.ignoreReset=true;reject{f.session.stop()}
        assertTrue(f.session.owns)
        f.io.ignoreReset=false;f.session.recover();assertFalse(f.session.owns);assertEquals("0",f.io.state)
        val interrupted=Fixture();interrupted.io.state="1";interrupted.session.recover()
        assertEquals(listOf(0),interrupted.io.requests);assertFalse(interrupted.session.owns)
    }
    @Test fun samplingIncludesEqualTimeBatchesAndRejectsBadSequences(){
        val meter=TouchEngineSamples()
        meter.add(100);meter.add(100);meter.add(600);meter.add(1100)
        val result=meter.result()!!
        assertEquals(4,result.count);assertEquals(3.0,result.samplesPerSecond,0.00001)
        assertEquals(1000.0/3,result.averageIntervalMs,0.00001)
        val short=TouchEngineSamples();short.add(0);short.add(999);assertNull(short.result())
        val reverse=TouchEngineSamples();reverse.add(100);reverse.add(90);reverse.add(2000);assertNull(reverse.result())
        assertEquals(3.0,TouchEngineSamples.median(listOf(5.0,1.0,3.0))!!,0.00001)
        assertEquals(2.0,TouchEngineSamples.median(listOf(1.0,3.0))!!,0.00001)
        assertNull(TouchEngineSamples.median(emptyList()))
    }
}
