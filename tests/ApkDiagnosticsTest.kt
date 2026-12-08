package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class ApkDiagnosticsTest{
 @Test fun retainsMultipleFailuresAndSuccessfulChecks(){
  val r=ApkDiagnostics{}
  assertNull(r.run("manifest"){error("bad manifest")})
  assertEquals(7,r.run("archive"){7} ?: -1)
  assertNull(r.run("DEX"){throw IllegalArgumentException("duplicate class")})
  r.skip("output","blocked")
  assertTrue(r.blocked)
  assertEquals(listOf("blocked","passed","blocked","skipped"),r.checks.map{it.status})
  assertEquals("bad manifest",r.checks.first().detail)
 }
 @Test fun cancellationIsNeverConvertedToFailure(){
  val r=ApkDiagnostics{throw java.util.concurrent.CancellationException("stop")}
  assertTrue(runCatching{r.run("test"){1}}.exceptionOrNull() is java.util.concurrent.CancellationException)
  assertTrue(r.checks.isEmpty())
  val other=ApkDiagnostics{}
  assertTrue(runCatching{other.run("test"){throw java.util.concurrent.CancellationException("stop")}}.exceptionOrNull() is java.util.concurrent.CancellationException)
  assertTrue(other.checks.isEmpty())
 }
}
