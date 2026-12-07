package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class NetworkLockTransactionTest {
    private class Store(var value:String?=null):AssistantStore {
        var journal:AssistantSnapshot?=null
        var reject=false
        var failClear=false
        override fun current()=value
        override fun write(value:String?):Boolean{if(reject)return false;this.value=value;return true}
        override fun pending()=journal!=null
        override fun snapshot()=checkNotNull(journal)
        override fun save(value:AssistantSnapshot){journal=value}
        override fun clear(){check(!failClear);journal=null}
    }
    @Test fun restoresNullAndLiteralNullSeparately(){
        for(before in listOf(null,"null","original/Assistant")){
            val s=Store(before)
            val result=NetworkLockTransaction.launch(s,"target"){assertEquals("target",s.value);"primary"}
            assertTrue(result.requested);assertEquals(AssistantCleanup.RESTORED,result.cleanup)
            assertEquals(before,s.value);assertFalse(s.pending())
        }
    }
    @Test fun restoresAfterTriggerFailure(){
        val s=Store("original")
        val result=NetworkLockTransaction.launch(s,"target"){error("failed")}
        assertFalse(result.requested);assertEquals("original",s.value);assertFalse(s.pending())
    }
    @Test fun preservesExternalChange(){
        val s=Store("original")
        val result=NetworkLockTransaction.launch(s,"target"){s.value="external";"primary"}
        assertEquals(AssistantCleanup.CHANGED_EXTERNALLY,result.cleanup);assertEquals("external",s.value)
    }
    @Test fun blocksLaunchUntilRecovered(){
        val s=Store("target");s.journal=AssistantSnapshot("original","target");s.reject=true
        assertEquals(AssistantCleanup.FAILED,NetworkLockTransaction.recover(s));assertTrue(s.pending())
        try{NetworkLockTransaction.launch(s,"target"){"bad"};fail("Expected pending recovery rejection")}catch(_:IllegalStateException){}
        s.reject=false;assertEquals(AssistantCleanup.RESTORED,NetworkLockTransaction.recover(s));assertFalse(s.pending())
    }
    @Test fun rejectedWriteDoesNotTrigger(){
        val s=Store("original");s.reject=true
        val result=NetworkLockTransaction.launch(s,"target"){fail("Must not trigger");"bad"}
        assertFalse(result.requested);assertEquals("original",s.value);assertFalse(s.pending())
    }
    @Test fun linkageFailureStillRestores(){
        val s=Store("original")
        val result=NetworkLockTransaction.launch(s,"target"){throw NoClassDefFoundError("platform")}
        assertFalse(result.requested);assertEquals("original",s.value);assertFalse(s.pending())
    }
    @Test fun keepsMarkerOnClearFailure(){
        val s=Store("original");s.failClear=true
        assertEquals(AssistantCleanup.FAILED,NetworkLockTransaction.launch(s,"target"){"primary"}.cleanup)
        assertTrue(s.pending());assertEquals("original",s.value)
    }
}
