package com.qtools.originos

import org.junit.Test
import org.junit.Assert.*

class DaemonRecoveryPolicyTest {
    @Test fun onlyExactDaemonCandidates(){
        val rows="""PID UID NAME ARGS
1 0 init /init
50 2000 qtools-daemon qtools-daemon
51 shell app_process64 /system/bin/app_process64 /system/bin --nice-name=qtools-daemon com.qtools.QToolsDaemonMain --key-stdin
52 shell scene-daemon scene-daemon
53 shell qtools-daemon-old qtools-daemon-old
54 10001 qtools-daemon qtools-daemon
55 shell sh sh -c grep qtools-daemon
56 shell qtools-daemon qtools-daemon
57 2000 sh sh -c /system/bin/app_process --nice-name=qtools-daemon com.qtools.QToolsDaemonMain
"""
        assertEquals(listOf(50,51),DaemonRecoveryPolicy.candidates(rows,56))
        assertFalse(DaemonRecoveryPolicy.commandMatches(listOf("scene-daemon")))
        assertFalse(DaemonRecoveryPolicy.commandMatches(listOf("/system/bin/app_process","--nice-name=qtools-daemon","unrelated.Main")))
        assertTrue(DaemonRecoveryPolicy.commandMatches(listOf("qtools-daemon")))
        assertTrue(DaemonRecoveryPolicy.executableMatches("/system/bin/app_process64"))
        assertFalse(DaemonRecoveryPolicy.executableMatches("/data/local/tmp/scene-daemon"))
    }
    @Test fun parseProcessIdentity(){
        val stat="42 (name with ) paren) S "+(4..21).joinToString(" "){"0"}+" 12345 0"
        assertEquals(DaemonRecoveryPolicy.Stat('S',12345),DaemonRecoveryPolicy.parseStat(stat))
        assertTrue(DaemonRecoveryPolicy.parseUid("Name:\tqtools-daemon\nUid:\t2000\t2000\t2000\t2000\n"))
        assertFalse(DaemonRecoveryPolicy.parseUid("Uid: 2000 0 2000 2000"))
        assertTrue(runCatching{DaemonRecoveryPolicy.candidates("Permission denied",100)}.isFailure)
    }
}
