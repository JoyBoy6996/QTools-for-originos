package com.qtools.originos

import java.net.URI

internal object DownloadPolicy {
    data class Part(val start: Long,val end: Long) { val length get()=end-start+1 }
    fun url(value:String):String {
        require(value.length<=16384){"Download URL is too long"}
        val uri=URI(value.trim())
        require(uri.scheme.equals("https",true)||uri.scheme.equals("http",true)) {"Only HTTP and HTTPS links are supported"}
        require(!uri.host.isNullOrBlank() && uri.userInfo==null && uri.port in -1..65535) {"Invalid download URL"}
        return uri.toASCIIString().substringBefore('#')
    }
    fun name(value:String):String {
        val safe=value.map{ if(it.code<32||it.code==127||it in listOf('/',92.toChar(),':','*','?',34.toChar(),'<','>','|')) '_' else it }.joinToString("").trim().trim('.')
        val out=StringBuilder();var count=0;var i=0
        while(i<safe.length){val code=safe.codePointAt(i);val piece=String(Character.toChars(code));val bytes=piece.toByteArray(Charsets.UTF_8).size;if(count+bytes>180)break;out.append(piece);count+=bytes;i+=Character.charCount(code)}
        return out.toString().trimEnd(' ','.').ifBlank{"download"}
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
    // Smaller independent work units let any free worker pick up remaining ranges.
    fun workParts(size:Long,workers:Int):List<Part>{
        require(size>0)
        val desired=(workers.coerceIn(1,32)*8).coerceAtMost(256)
        val count=minOf(desired.toLong(),(size-1)/(4L*1024*1024)+1).toInt()
        val unit=size/count;val extra=size%count;var cursor=0L
        return List(count){i->val n=unit+if(i<extra)1 else 0;Part(cursor,cursor+n-1).also{cursor+=n}}
    }
    fun validParts(size:Long,parts:List<Part>):Boolean =
        size>0&&parts.isNotEmpty()&&parts.size<=256&&parts.first().start==0L&&parts.last().end==size-1&&
        parts.all{it.start in 0 until size&&it.end in it.start until size}&&parts.zipWithNext().all{(a,b)->a.end+1==b.start}
    fun sameResource(a:String,b:String):Boolean=runCatching{
        val x=URI(a);val y=URI(b)
        fun port(u:URI)=if(u.port!=-1)u.port else if(u.scheme.equals("https",true))443 else 80
        x.scheme.equals(y.scheme,true)&&x.host.equals(y.host,true)&&port(x)==port(y)&&x.rawPath==y.rawPath
    }.getOrDefault(false)
    fun workerCount(requested:Int,availableJobs:Int)=minOf(if(requested==0)8 else requested.coerceIn(1,32),32/availableJobs.coerceIn(1,3))
    fun retryAfter(value:String?,now:Long=System.currentTimeMillis()):Long?{
        val v=value?.trim()?:return null;v.toLongOrNull()?.let{return it.coerceAtLeast(0)}
        return runCatching{val f=java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz",java.util.Locale.US);f.isLenient=false;f.timeZone=java.util.TimeZone.getTimeZone("GMT");((f.parse(v)!!.time-now).coerceAtLeast(0)+999)/1000}.getOrNull()
    }
    fun retryDelay(attempt:Int,retryAfterSeconds:Long?):Long =
        maxOf(minOf(30000L,1000L*(1L shl attempt.coerceIn(0,5))), (retryAfterSeconds?:0).coerceIn(0,120)*1000)
    fun uniqueName(name:String,existing:Set<String>):String{
        val safe=this.name(name);val folded=existing.map{it.lowercase(java.util.Locale.ROOT)}.toHashSet();if(safe.lowercase(java.util.Locale.ROOT) !in folded)return safe
        val dot=safe.lastIndexOf('.').takeIf{it>0}?:safe.length
        for(i in 1..10000){val candidate=safe.substring(0,dot)+" ("+i+")"+safe.substring(dot);if(candidate.lowercase(java.util.Locale.ROOT) !in folded)return candidate}
        error("Too many files with this name")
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
