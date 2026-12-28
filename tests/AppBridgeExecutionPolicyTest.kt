package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class AppBridgeExecutionPolicyTest {
 @Test fun shellAndExplicitArgumentsPreserved(){
    val req=AppBridgeExecutionPolicy.parse(listOf("sh","-c","getprop debug.hwui.renderer"),null,null)
    assertEquals(listOf("sh","-c","getprop debug.hwui.renderer"),req.argv)
    assertEquals("/data/local/tmp",req.directory)
    assertFalse(req.environment.containsKey("QTOOLS_DAEMON_TOKEN"))
    assertEquals("shell",req.environment["USER"])
    assertEquals("value",AppBridgeExecutionPolicy.parse(listOf("id"),listOf("EXTRA=value"),"/").environment["EXTRA"])
 }
 @Test fun malformedRequestsDenied(){
    assertThrows(IllegalArgumentException::class.java){AppBridgeExecutionPolicy.parse(emptyList(),null,null)}
    assertThrows(IllegalArgumentException::class.java){AppBridgeExecutionPolicy.parse(listOf(""),null,null)}
    assertThrows(IllegalArgumentException::class.java){AppBridgeExecutionPolicy.parse(listOf("id"),listOf("QTOOLS_DAEMON_TOKEN=x"),null)}
    assertThrows(IllegalArgumentException::class.java){AppBridgeExecutionPolicy.parse(listOf("id"),listOf("BAD"),null)}
    assertThrows(IllegalArgumentException::class.java){AppBridgeExecutionPolicy.parse(listOf("id"),null,"relative")}
 }
}
