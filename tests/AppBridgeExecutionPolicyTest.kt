package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class AppBridgeExecutionPolicyTest {
 @Test fun exactDiagnosticsOnly(){
    assertEquals(listOf("/system/bin/id"),AppBridgeExecutionPolicy.diagnostic(listOf("id"),null,null))
    assertEquals(listOf("/system/bin/id"),AppBridgeExecutionPolicy.diagnostic(listOf("sh","-c","id"),null,"/data/local/tmp"))
    assertEquals(listOf("/system/bin/getprop","ro.build.version.sdk"),AppBridgeExecutionPolicy.diagnostic(listOf("sh","-c","getprop ro.build.version.sdk"),null,null))
    for(cmd in listOf(listOf("sh","-c","id; id"),listOf("sh","-c","id\ngetprop"),listOf("sh"),listOf("id","-u"),listOf("getprop","ro.serialno"),emptyList())){
        assertNull(AppBridgeExecutionPolicy.diagnostic(cmd,null,null))
    }
    assertNull(AppBridgeExecutionPolicy.diagnostic(listOf("id"),listOf("LD_PRELOAD=/tmp/x"),null))
    assertNull(AppBridgeExecutionPolicy.diagnostic(listOf("id"),null,"/sdcard"))
 }
}
