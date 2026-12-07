package com.qtools.originos
import org.junit.Test
import org.junit.Assert.*

class DaemonDatabaseUploadTest {
    private val rev="a".repeat(40)
    @Test fun completeSequentialUpload(){
        val u=DaemonDatabaseUpload(rev,100)
        u.append(0,ByteArray(40){65});u.append(40,ByteArray(60){66})
        assertEquals("A".repeat(40)+"B".repeat(60),u.finish())
    }
    @Test fun rejectsInvalidAndIncomplete(){
        assertTrue(runCatching{DaemonDatabaseUpload("bad",100)}.isFailure)
        assertTrue(runCatching{DaemonDatabaseUpload(rev,4000001)}.isFailure)
        val u=DaemonDatabaseUpload(rev,100)
        assertTrue(runCatching{u.append(1,ByteArray(10))}.isFailure)
        assertTrue(runCatching{u.append(0,ByteArray(101))}.isFailure)
        u.append(0,ByteArray(50))
        assertTrue(runCatching{u.finish()}.isFailure)
        assertTrue(runCatching{u.append(0,ByteArray(50))}.isFailure)
    }
}
