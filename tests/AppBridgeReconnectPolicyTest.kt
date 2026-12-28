package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class AppBridgeReconnectPolicyTest {
 @Test fun retriesAreBounded(){
    assertEquals(1000L,AppBridgeReconnectPolicy.delay(0))
    assertEquals(2000L,AppBridgeReconnectPolicy.delay(1))
    assertEquals(8000L,AppBridgeReconnectPolicy.delay(99))
 }
 @Test fun lifecycleAndManualRetry(){
    val p=AppBridgeReconnectPolicy
    assertFalse(p.eligible(false,false,false,false,false,10,0,manual=true))
    assertFalse(p.eligible(true,true,false,false,false,10,0,newProcess=true))
    assertFalse(p.eligible(true,false,true,false,false,10,0,newProcess=true))
    assertFalse(p.eligible(true,false,false,true,false,10,0,newProcess=true))
    assertFalse(p.eligible(true,false,false,false,true,10,0,newProcess=true))
    assertFalse(p.eligible(true,false,false,false,false,10,100))
    assertTrue(p.eligible(true,false,false,false,false,10,100,newProcess=true))
    assertTrue(p.eligible(true,false,false,false,true,10,100,manual=true))
    assertTrue(p.eligible(true,false,false,false,false,100,100))
 }
 @Test fun runningProcessRequiresVerifiedUid(){
    val p=AppBridgeReconnectPolicy
    assertTrue(p.matches(10408,"10408 99 custom"))
    assertFalse(p.matches(10408,"10409 99 com.example"))
    assertTrue(p.matches(10408,"u0_a408 99 com.example:remote"))
    assertTrue(p.matches(10408,"u0_a408 99 custom"))
    assertFalse(p.matches(10408,"UID PID NAME"))
    assertFalse(p.matches(10408,"shell 99 com.example"))
    assertFalse(p.matches(10408,"u10_a408 99 com.example"))
    assertFalse(p.matches(10408,"u0_a409 99 com.example"))
 }
}
