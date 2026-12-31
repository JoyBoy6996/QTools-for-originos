package com.qtools.originos

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

internal data class BrowserSelection(
 val url:String,val name:String,val mime:String,val size:Long,val page:String,val agent:String?,val cookie:String?,val blobId:String?=null
){
 fun privateJson()=JSONObject().put("url",url).put("name",name).put("mime",mime).put("size",size).put("page",page).put("agent",agent.orEmpty()).put("cookie",cookie.orEmpty()).put("blobId",blobId.orEmpty())
 fun session()=if(blobId==null)BrowserRequestSession(url,page,agent,cookie) else null
 companion object{
  fun from(o:JSONObject):BrowserSelection{
   val blob=o.optString("blobId").takeIf{it.isNotEmpty()}
   if(blob!=null)require(UUID.fromString(blob).toString()==blob)
   val url=if(blob==null)BrowserPolicy.withoutFragment(o.getString("url"))?:error("Unsupported browser download URL") else ""
   val name=DownloadPolicy.name(o.optString("name","download"))
   val mime=BrowserPolicy.header(o.optString("mime"),128)?.substringBefore(';')?:"application/octet-stream"
   val size=o.optLong("size",-1).coerceAtLeast(-1)
   if(blob!=null)require(size in 0..BrowserPolicy.MAX_BLOB){"Invalid browser file size"}
   val page=BrowserPolicy.safePage(o.optString("page")).orEmpty()
   return BrowserSelection(url,name,mime,size,page,BrowserPolicy.header(o.optString("agent"),512),BrowserPolicy.header(o.optString("cookie"),8192),blob)
  }
 }
}

/** Activity-result handoff only. Opaque JS tokens contain no cookies or local paths. */
internal object BrowserHandoff{
 const val RESULT="qtools.browser.result"
 const val START="qtools.browser.start"
 const val PRIVATE="qtools.browser.private"
 private const val TTL=30*60*1000L
 private data class Entry(val selected:BrowserSelection,val at:Long)
 private val entries=linkedMapOf<String,Entry>()
 fun directory(c:Context)=File(c.cacheDir,"qtools-browser-blobs").apply{mkdirs()}
 fun blobFile(c:Context,id:String):File{
  require(UUID.fromString(id).toString()==id)
  val dir=directory(c).canonicalFile
  val file=File(dir,id)
  require(file.canonicalFile.parentFile==dir&&file.canonicalFile==file){"Invalid browser file"}
  return file
 }
 @Synchronized fun prune(c:Context){
  val now=System.currentTimeMillis()
  entries.entries.filter{now-it.value.at>TTL||now<it.value.at}.map{it.key}.forEach{discard(c,it)}
  val retained=entries.values.mapNotNull{it.selected.blobId}.toSet()
  directory(c).listFiles()?.filter{it.name !in retained&&now-it.lastModified()>TTL}?.forEach{runCatching{it.delete()}}
 }
 @Synchronized fun register(c:Context,raw:String):String{
  require(raw.length<=200000){"Too many selected files"}
  prune(c)
  val a=JSONArray(raw);require(a.length() in 1..BrowserPolicy.MAX_SELECTED)
  val parsed=List(a.length()){i->BrowserSelection.from(a.getJSONObject(i))}
  for(item in parsed)if(item.blobId!=null){val file=blobFile(c,item.blobId);require(file.isFile&&file.length()==item.size){"Browser temporary file expired"}}
  val result=JSONArray()
  for(item in parsed){
   while(entries.size>=32)discard(c,entries.keys.first())
   val token=UUID.randomUUID().toString();entries[token]=Entry(item,System.currentTimeMillis())
   result.put(JSONObject().put("token",token).put("url",item.url).put("name",item.name).put("mime",item.mime).put("size",item.size).put("blob",item.blobId!=null))
  }
  return result.toString()
 }
 @Synchronized fun peek(c:Context,token:String):BrowserSelection{
  prune(c);return entries[token]?.selected?:error("Browser session expired; detect the file again")
 }
 @Synchronized fun discard(c:Context,token:String){
  val item=entries.remove(token)?.selected?:return
  item.blobId?.let{runCatching{blobFile(c,it).delete()}}
 }
}
