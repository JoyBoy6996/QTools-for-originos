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
 @Test fun dynamicWorkQueueBoundedAndExact(){
  for(size in listOf(1L,4L*1024*1024,4L*1024*1024+1,9_876_543_210L,Long.MAX_VALUE)){
   for(workers in listOf(1,2,4,8,16,32)){
    val parts=DownloadPolicy.workParts(size,workers)
    assertTrue(DownloadPolicy.validParts(size,parts));assertTrue(parts.size<=256);assertEquals(size,parts.sumOf{it.length})
   }
  }
 }
 @Test fun invalidPersistedRangesRejected(){
  assertFalse(DownloadPolicy.validParts(10,listOf(DownloadPolicy.Part(0,4),DownloadPolicy.Part(4,9))))
  assertFalse(DownloadPolicy.validParts(10,listOf(DownloadPolicy.Part(0,3),DownloadPolicy.Part(5,9))))
  assertFalse(DownloadPolicy.validParts(10,listOf(DownloadPolicy.Part(1,9))))
  assertFalse(DownloadPolicy.validParts(10,listOf(DownloadPolicy.Part(0,10))))
 }
 @Test fun signedUrlIdentity(){
  assertTrue(DownloadPolicy.sameResource("https://example.com/a?token=x","https://example.com:443/a?token=y"))
  assertFalse(DownloadPolicy.sameResource("https://example.com/a","https://other.example/a"))
  assertFalse(DownloadPolicy.sameResource("https://example.com/a","https://example.com/b"))
 }
 @Test fun collisionsAndUtf8(){
  assertEquals("file (2).zip",DownloadPolicy.uniqueName("file.zip",setOf("FILE.ZIP","file (1).zip")))
  assertTrue(DownloadPolicy.name("😀".repeat(200)).toByteArray(Charsets.UTF_8).size<=180)
 }
 @Test fun limitsAndRetryAfter(){
  assertEquals(8,DownloadPolicy.workerCount(0,1));assertEquals(32,DownloadPolicy.workerCount(32,1));assertEquals(10,DownloadPolicy.workerCount(32,3))
  assertEquals(120000L,DownloadPolicy.retryDelay(1,9999));assertEquals(2000L,DownloadPolicy.retryDelay(1,null));assertEquals(5L,DownloadPolicy.retryAfter("5"));assertNull(DownloadPolicy.retryAfter("invalid"))
 }
}
