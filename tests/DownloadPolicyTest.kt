package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class DownloadPolicyTest {
 @Test fun partitionsCoverLargeFileExactly(){
  val n=9_876_543_210L
  val p=DownloadPolicy.parts(n,32)
  assertEquals(32,p.size);assertEquals(0L,p.first().start);assertEquals(n-1,p.last().end)
  assertEquals(n,p.sumOf{it.length});p.zipWithNext().forEach{(a,b)->assertEquals(a.end+1,b.start)}
 }
 @Test fun tinyFileUsesOnePart(){assertEquals(listOf(DownloadPolicy.Part(0,0)),DownloadPolicy.parts(1,32))}
 @Test fun rangeValidation(){
  assertEquals(DownloadPolicy.Range(0,0,50),DownloadPolicy.range("bytes 0-0/50"))
  assertNull(DownloadPolicy.range("bytes 1-0/50"));assertNull(DownloadPolicy.range("bytes 0-50/50"))
  assertNull(DownloadPolicy.range("bytes 0-0/*"));assertNull(DownloadPolicy.range("bytes 0-0/999999999999999999999"))
 }
 @Test fun validatorPolicy(){assertEquals("date",DownloadPolicy.validator("W/\"x\"","date"));assertEquals("\"x\"",DownloadPolicy.validator("\"x\"","date"));assertEquals("",DownloadPolicy.validator(null,null))}
 @Test fun safeName(){assertFalse(DownloadPolicy.name("../etc/passwd").contains("/"));assertEquals("download",DownloadPolicy.name(".."))}
 @Test fun rejectUnsupportedSchemes(){assertTrue(runCatching{DownloadPolicy.url("file:///etc/passwd")}.isFailure);assertTrue(runCatching{DownloadPolicy.url("https://user:pass@example.com/file")}.isFailure)}
 @Test fun retryOnlyTransientCodes(){assertTrue(DownloadPolicy.transient(429));assertTrue(DownloadPolicy.transient(503));assertFalse(DownloadPolicy.transient(403));assertFalse(DownloadPolicy.transient(416))}
}
