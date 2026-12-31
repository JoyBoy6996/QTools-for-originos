package com.qtools.originos

import java.net.URI

internal object DownloadPolicy {
    data class Part(val start: Long,val end: Long) { val length get()=end-start+1 }
    fun url(value:String):String {
        val uri=URI(value.trim())
        require(uri.scheme.equals("https",true)||uri.scheme.equals("http",true)) {"Only HTTP and HTTPS links are supported"}
        require(!uri.host.isNullOrBlank() && uri.userInfo==null && uri.port in -1..65535) {"Invalid download URL"}
        return uri.toASCIIString()
    }
    fun name(value:String):String {
        val safe=value.map{ if(it.code<32||it.code==127||it in listOf('/',92.toChar(),':','*','?',34.toChar(),'<','>','|')) '_' else it }.joinToString("").trim().trim('.').take(120)
        return safe.ifBlank{"download"}
    }
    fun parts(size:Long,requested:Int):List<Part> {
        require(size>0)
        val count=minOf(requested.coerceIn(1,32).toLong(),(size-1)/1048576+1).toInt()
        val unit=size/count
        val extra=size%count
        var cursor=0L
        return List(count){ i ->
            val length=unit+if(i<extra)1 else 0
            Part(cursor,cursor+length-1).also{cursor+=length}
        }
    }
    data class Range(val first:Long,val last:Long,val total:Long)
    fun range(value:String?):Range? {
        val m=Regex("bytes (\\d+)-(\\d+)/(\\d+)").matchEntire(value.orEmpty())?:return null
        val a=m.groupValues[1].toLongOrNull()?:return null
        val b=m.groupValues[2].toLongOrNull()?:return null
        val n=m.groupValues[3].toLongOrNull()?:return null
        return if(a>=0&&b>=a&&b<n)Range(a,b,n) else null
    }
    fun validator(etag:String?,modified:String?):String =
        etag?.takeIf{it.startsWith("\"")&&it.endsWith("\"")}?:modified.orEmpty()
    fun transient(code:Int)=code==408||code==425||code==429||code in 500..599
}
