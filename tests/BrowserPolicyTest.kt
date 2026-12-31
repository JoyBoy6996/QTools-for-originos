package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class BrowserPolicyTest {
 @Test fun schemeAndUserInfoValidation(){
  assertNotNull(BrowserPolicy.webUrl("https://example.com/file.zip"))
  for(u in listOf("file:///tmp/x","javascript:alert(1)","https://user:pass@example.com/x","https://example.com:65536/x","intent://x"))assertNull(BrowserPolicy.webUrl(u))
  assertNull(BrowserPolicy.searchOrUrl("javascript:alert(1)"))
  assertEquals("https://example.com",BrowserPolicy.searchOrUrl("example.com"))
  assertTrue(BrowserPolicy.searchOrUrl("some download")!!.startsWith("https://duckduckgo.com/?q="))
 }
 @Test fun fileDetection(){
  assertTrue(BrowserPolicy.eligible("https://example.com/FILE.ZIP?token=x",false))
  assertTrue(BrowserPolicy.eligible("https://example.com/file",true))
  assertTrue(BrowserPolicy.eligible("https://example.com/file",false,"Download now"))
  assertFalse(BrowserPolicy.eligible("https://example.com/index",false))
  assertFalse(BrowserPolicy.eligible("https://example.com/stream.m3u8",true))
  assertTrue(BrowserPolicy.isExecutable("update.APK"))
 }
 @Test fun cookiesAreScopedAndExpire(){
  val url="https://files.example.com/download?id=1"
  val session=BrowserRequestSession(url,"https://files.example.com/page?secret=x","Agent","sid=secret",1000)
  assertEquals("sid=secret",session.headersFor(url,1001)["Cookie"])
  assertEquals("https://files.example.com/page",session.headersFor(url,1001)["Referer"])
  for(u in listOf("http://files.example.com/download","https://files.example.com:444/download","https://files.example.com/other","https://evil.example.com/download","https://files.example.com.evil.test/download")){
   assertNull(session.headersFor(u,1001)["Cookie"]);assertNull(session.headersFor(u,1001)["Referer"])
  }
  assertTrue(session.headersFor(url,1000+6*60*60*1000L+1).isEmpty())
  assertTrue(session.headersFor(url,999).isEmpty())
 }
 @Test fun unsafeHeadersAndBlobOrigins(){
  assertNull(BrowserPolicy.header("x\r\ny",8192))
  assertNull(BrowserPolicy.header("x".repeat(8193),8192))
  assertTrue(BrowserPolicy.blobAllowed("blob:https://example.com/uuid","https://example.com/page"))
  assertFalse(BrowserPolicy.blobAllowed("blob:https://other.com/id","https://example.com/page"))
  assertFalse(BrowserPolicy.blobAllowed("blob:null/id","https://example.com/page"))
 }
}
