package com.qtools.originos
import java.io.File
import java.util.zip.ZipFile

/** Bounded read-only multi-pattern byte scan; matches do not prove runtime breakage. */
internal object ApkReferenceScanner{
 data class Report(val hits:List<String>,val truncated:Boolean)
 private class Node{val next=IntArray(256){-1};var fail=0;var mask=0L}
 fun scan(files:List<File>,needles:List<String>,cancel:()->Unit):Report{
  val patterns=needles.filter{it.isNotBlank()&&it.toByteArray(Charsets.UTF_8).size<=512}.distinct().take(32)
  if(patterns.isEmpty())return Report(emptyList(),needles.isNotEmpty())
  val nodes=mutableListOf(Node())
  for((i,p) in patterns.withIndex()){
   var state=0
   for(b in p.toByteArray(Charsets.UTF_8)){
    val k=b.toInt() and 255
    if(nodes[state].next[k]<0){nodes[state].next[k]=nodes.size;nodes.add(Node())}
    state=nodes[state].next[k]
   }
   nodes[state].mask=nodes[state].mask or (1L shl i)
  }
  val queue=java.util.ArrayDeque<Int>()
  for(k in 0..255){val v=nodes[0].next[k];if(v<0)nodes[0].next[k]=0 else queue.add(v)}
  while(queue.isNotEmpty()){
   cancel();val id=queue.remove();val n=nodes[id];val fallback=nodes[n.fail]
   n.mask=n.mask or fallback.mask
   for(k in 0..255){val v=n.next[k];if(v<0)n.next[k]=fallback.next[k] else{nodes[v].fail=fallback.next[k];queue.add(v)}}
  }
  val found=linkedSetOf<String>();var remaining=128*ApkArchivePolicy.MIB
  val buf=ByteArray(65536);val complete=(1L shl patterns.size)-1L
  for((index,f) in files.withIndex())ZipFile(f).use{zip->
   val entries=zip.entries()
   while(entries.hasMoreElements()){
    cancel();val e=entries.nextElement()
    if(e.isDirectory||!(e.name.endsWith(".dex",true)||e.name.startsWith("lib/")&&e.name.endsWith(".so")))continue
    var state=0;var matched=0L
    zip.getInputStream(e).use{input->while(matched!=complete){
     cancel();if(remaining<=0)return Report(found.toList(),true)
     val n=input.read(buf,0,minOf(buf.size.toLong(),remaining).toInt());if(n<0)break;if(n==0)continue
     remaining-=n
     for(i in 0 until n){
      state=nodes[state].next[buf[i].toInt() and 255]
      var hits=nodes[state].mask and matched.inv()
      if(hits==0L)continue
      matched=matched or hits
      while(hits!=0L){
       val k=java.lang.Long.numberOfTrailingZeros(hits)
       found.add("APK "+(index+1)+" / "+e.name+": "+patterns[k])
       if(found.size>=100)return Report(found.toList(),true)
       hits=hits and (hits-1L)
      }
     }
    }}
   }
  }
  return Report(found.toList(),needles.distinct().size>patterns.size)
 }
}
