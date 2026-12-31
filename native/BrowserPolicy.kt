package com.qtools.originos

import java.net.URI
import java.util.Locale

internal object BrowserPolicy {
 const val MAX_URL=8192
 const val MAX_ITEMS=200
 const val MAX_SELECTED=8
 const val MAX_BLOB=8L*1024*1024
 private val extensions=setOf("zip","rar","7z","tar","gz","tgz","xz","bz2","apk","apks","xapk","aab","pdf","iso","img","bin","exe","msi","dmg","deb","rpm","doc","docx","xls","xlsx","ppt","pptx","csv","txt","epub","mp4","webm","mkv","mov","avi","mp3","wav","flac","ogg","json","torrent")
 private val streaming=setOf("m3u8","mpd","m4s","ts")
 fun webUrl(raw:String):String?=runCatching {
  val text=raw.trim();require(text.length in 1..MAX_URL)
  val u=URI(text);require(u.scheme.equals("https",true)||u.scheme.equals("http",true));require(!u.host.isNullOrBlank()&&u.userInfo==null&&u.port in -1..65535)
  u.toASCIIString()
 }.getOrNull()
 fun origin(raw:String):String?=runCatching{
  val u=URI(webUrl(raw)?:error("Invalid URL"))
  val scheme=u.scheme.lowercase(Locale.ROOT)
  val host=u.host.lowercase(Locale.ROOT)
  val port=if(u.port<0)if(scheme=="https")443 else 80 else u.port
  "$scheme://$host:$port"
 }.getOrNull()
 fun sameOrigin(a:String,b:String):Boolean=origin(a)?.let{it==origin(b)}==true
 fun samePath(a:String,b:String):Boolean=sameOrigin(a,b)&&runCatching{val x=URI(a);val y=URI(b);x.rawPath.orEmpty().ifEmpty{"/"}==y.rawPath.orEmpty().ifEmpty{"/"}}.getOrDefault(false)
 fun withoutFragment(raw:String):String?=webUrl(raw)?.substringBefore('#')
 fun safePage(raw:String):String?=withoutFragment(raw)?.substringBefore('?')
 fun extension(raw:String):String=runCatching{URI(raw).path.orEmpty().substringAfterLast('/').substringAfterLast('.',"").lowercase(Locale.ROOT)}.getOrDefault("")
 fun eligible(raw:String,explicit:Boolean,label:String=""):Boolean{
  val url=webUrl(raw)?:return false
  val ext=extension(url)
  if(ext in streaming)return false
  return explicit||ext in extensions||label.trim().lowercase(Locale.ROOT).let{it=="download"||it.startsWith("download ")||it.startsWith("get file")}
 }
 fun isExecutable(name:String):Boolean=name.substringAfterLast('.',"").lowercase(Locale.ROOT) in setOf("apk","apks","xapk","aab","exe","msi","bat","cmd","sh","jar","dmg","deb","rpm")
 fun blobAllowed(raw:String,page:String):Boolean=raw.startsWith("blob:")&&raw.length<=MAX_URL&&sameOrigin(raw.removePrefix("blob:"),page)
 fun header(value:String?,max:Int):String?=value?.takeIf{it.length in 1..max&&it.none{c->c.code<32||c.code==127}}
 fun searchOrUrl(raw:String):String?{
  val value=raw.trim();if(value.isEmpty()||value.length>MAX_URL)return null
  webUrl(value)?.let{return it}
  if(value.contains("://")||value.substringBefore(':').lowercase(Locale.ROOT) in setOf("javascript","data","file","content","intent","blob","about"))return null
  if(!value.any{it.isWhitespace()}&&value.contains('.'))webUrl("https://$value")?.let{return it}
  return "https://duckduckgo.com/?q="+java.net.URLEncoder.encode(value,"UTF-8")
 }
}

/** Browser credentials stay in process memory and never enter task JSON, logs or JS snapshots. */
internal data class BrowserRequestSession(val url:String,val page:String,val userAgent:String?,val cookie:String?,val captured:Long=System.currentTimeMillis()){
 fun headersFor(target:String,now:Long=System.currentTimeMillis()):Map<String,String>{
  if(now<captured||now-captured>6*60*60*1000L)return emptyMap()
  val headers=linkedMapOf<String,String>()
  BrowserPolicy.header(userAgent,512)?.let{headers["User-Agent"]=it}
  if(BrowserPolicy.samePath(url,target)){
   BrowserPolicy.header(cookie,8192)?.let{headers["Cookie"]=it}
   if(BrowserPolicy.sameOrigin(page,target))BrowserPolicy.safePage(page)?.let{headers["Referer"]=it}
  }
  return headers
 }
}
