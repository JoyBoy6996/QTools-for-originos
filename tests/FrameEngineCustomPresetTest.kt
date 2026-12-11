package com.qtools.originos

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class FrameEngineCustomPresetTest{
    private val p=FrameEnginePolicy
    private val fi=FrameEnginePolicy.Key.FI
    private val gpu=FrameEnginePolicy.Key.GPU
    private val pkg="com.noodlecake.altosadventure"
    private val base=FrameEngineConfig(enabled=true,profiles=listOf(
        FrameEnginePolicy.Profile(pkg,true,true,FrameEnginePolicy.Ratio(60,120))))
    private fun edit(c:FrameEngineConfig,src:Any,dst:Any,op:String="customPreset")=
        FrameEngineEdit.apply(c,JSONObject().put("op",op).put("pkg",pkg).put("source",src).put("target",dst))
    @Test fun allAllowedIntegerRatiosGenerateRecoverableRequests(){
        var count=0
        for(s in 10..144)for(t in 10..144){
            val r=FrameEnginePolicy.Ratio(s,t)
            assertEquals(t>s,p.validRatio(r))
            if(t>s){
                val profile=base.profiles.single().copy(ratio=r,custom=true)
                val values=p.request(profile,42)
                assertEquals("1:3:42:$s:$t",values[fi])
                assertEquals("${pkg}_0_42_1_30_${s}_${t}",values[gpu])
                assertTrue(values.all{(k,v)->p.validJournalRequest(k,v)})
                assertEquals(42,p.staleGpuPid(values[gpu],"0:-1:0:0:0"){it==42})
                count++
            }
        }
        assertEquals(9045,count)
    }
    @Test fun threeDigitSourceIsRecoverable(){
        val c=edit(base,120,144)
        val values=p.request(c.profiles.single(),42)
        assertEquals("1:3:42:120:144",values[fi])
        assertTrue(values.all{(k,v)->p.validJournalRequest(k,v)})
        assertEquals(42,p.staleGpuPid(values[gpu],"0:-1:0:0:0"){it==42})
    }
    @Test fun customPersistenceAndBuiltinSelection(){
        val c=edit(base,15,30)
        assertTrue(c.enabled);assertTrue(c.profiles.single().custom);assertTrue(c.profiles.single().sr)
        assertEquals(c,FrameEngineConfig.parse(c.json().toString()))
        val same=edit(c,60,120)
        assertTrue(same.profiles.single().custom)
        val builtin=edit(same,60,120,"preset")
        assertFalse(builtin.profiles.single().custom)
        assertEquals(FrameEnginePolicy.Ratio(60,120),builtin.profiles.single().ratio)
        val legacy=base.json()
        legacy.getJSONArray("profiles").getJSONObject(0).remove("custom")
        assertEquals(base,FrameEngineConfig.parse(legacy.toString()))
    }
    @Test fun rejectsBoundsNonIntegerAndWrongMode(){
        for((s,t) in listOf(9 to 30,15 to 145,20 to 20,20 to 19,144 to 145,-1 to 60,Int.MAX_VALUE to 120))
            assertTrue(runCatching{edit(base,s,t)}.isFailure)
        for(v in listOf<Any>(15.5,"15",true,Long.MAX_VALUE))
            assertTrue(runCatching{edit(base,v,30)}.isFailure)
        assertTrue(runCatching{edit(base,15,30,"preset")}.isFailure)
        assertFalse(p.validJournalRequest(fi,"1:106:42:15:30"))
        assertFalse(p.validJournalRequest(fi,"1:3:42:20:20"))
        assertFalse(p.validJournalRequest(gpu,"${pkg}_0_42_1_30_15_145"))
    }
    @Test fun nativeModeRemainsRestricted(){
        val c=base.copy(profiles=listOf(base.profiles.single().copy(pkg="com.pubg.imobile")))
        val native=FrameEngineEdit.apply(c,JSONObject("""{"op":"customPreset","pkg":"com.pubg.imobile","source":72,"target":144}"""))
        assertEquals(FrameEnginePolicy.Backend.NATIVE_106,native.profiles.single().backend)
        assertEquals("1:106:42:72:144",p.request(native.profiles.single(),42)[fi])
        val other=edit(base,72,144)
        assertEquals(FrameEnginePolicy.Backend.SOLCUBE,other.profiles.single().backend)
    }
    @Test fun staleCustomRequestCanBeReplacedAndRestored(){
        val stale="${pkg}_0_4126_1_30_15_30"
        val settings=object:FrameEngineTransaction.Settings,FrameEngineTransaction.Journal{
            val values=mutableMapOf<FrameEnginePolicy.Key,String?>(fi to "0:-1:0:0:0",gpu to stale)
            var snapshot:FrameEngineTransaction.Snapshot?=null
            override fun read(key:FrameEnginePolicy.Key)=values[key]
            override fun write(key:FrameEnginePolicy.Key,value:String?){check(snapshot!=null);values[key]=value}
            override fun load()=snapshot
            override fun save(snapshot:FrameEngineTransaction.Snapshot){check(snapshot.entries.all{p.validJournalRequest(it.key,it.requested)});this.snapshot=snapshot}
            override fun clear(){snapshot=null}
        }
        val profile=edit(base,20,40).profiles.single()
        assertTrue(FrameEngineTransaction.apply(profile,42,settings,settings,{it==4126}){true}.requested)
        assertEquals("${pkg}_0_42_1_30_20_40",settings.values[gpu])
        assertEquals(FrameEngineTransaction.Recovery.RESTORED,FrameEngineTransaction.recover(settings,settings))
        assertEquals(FrameEnginePolicy.GPU_OFF,settings.values[gpu])
        assertNull(settings.snapshot)
        assertNull(p.staleGpuPid(stale,"0:-1:0:0:0"){false})
    }
}
