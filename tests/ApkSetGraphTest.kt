package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class ApkSetGraphTest{
 private fun node(n:String="",feature:Boolean=false,forSplit:String?=null,deps:Set<String> = emptySet(),required:Set<String> = emptySet(),types:Set<String> = emptySet(),requiredFlag:Boolean=false)=ApkSetGraph.Node(n,"com.example.test",7,0,feature,forSplit,deps,required,types,requiredFlag)
 private fun rejects(vararg n:ApkSetGraph.Node)=assertTrue(runCatching{ApkSetGraph.validate(n.toList())}.isFailure)
 @Test fun acceptsValidTopology(){
  val base=node(required=setOf("abi"),requiredFlag=true)
  val feature=node("camera",true)
  val config=node("camera.config.en",forSplit="camera",types=setOf("abi"))
  assertEquals(base,ApkSetGraph.validate(listOf(config,feature,base)))
 }
 @Test fun rejectsIdentityAndBaseConflicts(){
  val b=node();val c=node("config.arm64")
  rejects(c);rejects(b,b);rejects(b,c,c);rejects(b,c.copy(pkg="com.other.app"));rejects(b,c.copy(low=8));rejects(b,c.copy(high=1));rejects(b.copy(feature=true),c)
 }
 @Test fun rejectsMissingAndCyclicDependencies(){
  val b=node();val f=node("feature",true);val c=node("config.en",forSplit="feature")
  rejects(b,c);rejects(b,f.copy(dependencies=setOf("config.en")),c);rejects(b,f.copy(dependencies=setOf("other")),node("other",true,deps=setOf("feature")));rejects(b,f.copy(dependencies=setOf("feature")))
 }
 @Test fun rejectsRequiredSplitTypes(){
  rejects(node(requiredFlag=true));rejects(node(required=setOf("abi")),node("config.en",types=setOf("lang")))
  rejects(node(),node("feature",true,requiredFlag=true))
 }
}
