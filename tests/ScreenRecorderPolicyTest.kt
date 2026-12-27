package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class ScreenRecorderPolicyTest{
 @Test fun buffers(){
  val dump="+ Layer SurfaceView[com.game.test/Main] (BLAST)\n activeBuffer=[1920x864:1920,1]\n+ Layer SurfaceView[com.other.app/Main]\n activeBuffer=[2800x1260:2800,1]"
  assertEquals(ScreenRecorderPolicy.Size(1920,864),ScreenRecorderPolicy.bufferSize(dump,"com.game.test"))
  assertNull(ScreenRecorderPolicy.bufferSize(dump,"com.game"))
  assertNull(ScreenRecorderPolicy.bufferSize(dump+"\n+ Layer SurfaceView[com.game.test/Main]\n activeBuffer=[1000x500]", "com.game.test"))
 }
 @Test fun timerAndOptions(){
  assertEquals(4500L,ScreenRecorderPolicy.elapsed(5000,1000,500,true))
  assertEquals(500L,ScreenRecorderPolicy.elapsed(9000,1000,500,false))
  assertEquals(ScreenRecorderPolicy.Size(2800,1260),ScreenRecorderPolicy.Size(1260,2800).oriented(true))
  assertEquals(20_000_000,ScreenRecorderPolicy.bitrate(2800,1260,60,20))
 }
}
