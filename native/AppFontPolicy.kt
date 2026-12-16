package com.qtools.originos

import java.security.MessageDigest

/** Small, bounded SFNT inspector. Only ordinary Unicode text fonts may become the UI face. */
internal object AppFontPolicy {
    const val MAX_FONT=4*1024*1024
    const val MAX_ARCHIVE=16*1024*1024
    const val MAX_TOTAL=24*1024*1024
    const val MAX_FILES=24
    const val MAX_ENTRIES=64
    const val SYSTEM="system"
    val builtins=linkedMapOf("qtf_arial" to "Arial MT Pro","qtf_billionthine" to "Billionthine","qtf_itcsymbol" to "ITC Symbol","qtf_lavineta" to "Lavineta","qtf_librecaslon" to "Libre Caslon Text","qtf_splash" to "Splash","qtf_times" to "Times New Roman MT Pro","qtf_soda" to "Soda","qtf_splashpoint" to "Splashpoint","qtf_vodka" to "Vodka","qtf_wingdings" to "Wingdings")
    val builtinAssets=mapOf("qtf_arial" to "fonts/ArialMTPro.otf","qtf_billionthine" to "fonts/Billionthine.otf","qtf_itcsymbol" to "fonts/ITCSymbol.otf","qtf_lavineta" to "fonts/Lavineta.ttf","qtf_librecaslon" to "fonts/LibreCaslonText.ttf","qtf_splash" to "fonts/Splash.ttf","qtf_times" to "fonts/TimesNRMTPro.ttf","qtf_soda" to "fonts/Soda.ttf","qtf_splashpoint" to "fonts/Splashpoint.otf","qtf_vodka" to "fonts/Vodka.ttf","qtf_wingdings" to "fonts/Wingdings.ttf")
    // These exact archive fonts do not provide ordinary letters/digits/punctuation.
    val previewOnly=setOf("qtf_soda","qtf_wingdings")
    fun selectable(id:String)=validId(id)&&id !in previewOnly
    private val required=("ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789 .,!?%+-/:()[]").map{it.code}.distinct()
    fun localId(bytes:ByteArray)="qtf_"+MessageDigest.getInstance("SHA-256").digest(bytes).take(16).joinToString(""){"%02x".format(it.toInt() and 255)}
    fun isLocal(id:String)=id.matches(Regex("qtf_[0-9a-f]{32}"))
    fun validId(id:String)=id==SYSTEM||id in builtins||isLocal(id)
    fun label(path:String):String=path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.').replace(Regex("[\\p{Cntrl}]")," ").trim().take(100).ifBlank{"Imported font"}
    fun isFont(path:String)=path.substringAfterLast('.').lowercase() in setOf("ttf","otf")
    data class Info(val pdfAllowed:Boolean)
    fun inspect(b:ByteArray):Info{
        require(b.size in 12..MAX_FONT){"Font size unsupported"}
        fun range(off:Int,size:Int){require(off>=0&&size>=0&&off<=b.size-size){"Invalid font table"}}
        fun u16(off:Int):Int{range(off,2);return ((b[off].toInt() and 255) shl 8) or (b[off+1].toInt() and 255)}
        fun u32(off:Int):Long{range(off,4);return (u16(off).toLong() shl 16) or u16(off+2).toLong()}
        fun tag(off:Int):String{range(off,4);return String(b,off,4,Charsets.US_ASCII)}
        fun int(v:Long):Int{require(v in 0..Int.MAX_VALUE.toLong());return v.toInt()}
        require(u32(0)==0x00010000L||tag(0)=="OTTO"||tag(0)=="true"){"Only TTF and OTF fonts are supported"}
        val count=u16(4);require(count in 1..128);range(12,count*16)
        val tables=linkedMapOf<String,Pair<Int,Int>>()
        repeat(count){i->val at=12+i*16;val offset=int(u32(at+8));val length=int(u32(at+12));range(offset,length);require(tables.put(tag(at),offset to length)==null)}
        val (cmap,len)=tables["cmap"]?:error("Font has no Unicode character map")
        require(len>=4);val end=cmap+len;val maps=u16(cmap+2);require(maps in 1..128&&4+maps*8<=len)
        val unicode=ArrayList<Pair<Int,Int>>()
        repeat(maps){i->
            val at=cmap+4+i*8;val platform=u16(at);val enc=u16(at+2);val rel=int(u32(at+4))
            if(platform==0||platform==3&&enc in setOf(1,10)){
                require(rel<=len-2);val sub=cmap+rel
                val format=u16(sub)
                if(format==4||format==12){val size=if(format==4)u16(sub+2)else int(u32(sub+4));require(size>=16);require(sub<=end-size);unicode.add(sub to size)}
            }
        }
        fun has(sub:Int,size:Int,cp:Int):Boolean{
            val limit=sub+size
            if(u16(sub)==12){
                val groups=int(u32(sub+12));require(groups<=(size-16)/12)
                var lo=0;var hi=groups
                while(lo<hi){val i=(lo+hi)/2;val at=sub+16+i*12;val first=u32(at);val last=u32(at+4)
                    if(cp.toLong()<first)hi=i else if(cp.toLong()>last)lo=i+1 else return u32(at+8)+cp-first>0}
                return false
            }
            val raw=u16(sub+6);require(raw%2==0);val n=raw/2;require(n>0&&16+n*8<=size)
            val ends=sub+14;val starts=ends+n*2+2;val deltas=starts+n*2;val ranges=deltas+n*2
            for(i in 0 until n){
                val last=u16(ends+i*2);if(cp>last)continue
                val first=u16(starts+i*2);if(cp<first)return false
                val delta=u16(deltas+i*2);val r=u16(ranges+i*2)
                if(r==0)return ((cp+delta) and 65535)!=0
                val glyphAt=ranges+i*2+r+(cp-first)*2
                require(glyphAt>=ranges&&glyphAt<=limit-2)
                val glyph=u16(glyphAt);return glyph!=0&&((glyph+delta) and 65535)!=0
            }
            return false
        }
        require(required.all{cp->unicode.any{(sub,size)->has(sub,size,cp)}}){"Missing ordinary letters, digits or punctuation"}
        val os2=tables["OS/2"]
        val fsType=if(os2!=null&&os2.second>=10)u16(os2.first+8)else 0
        // Restricted embedding, no-subsetting and bitmap-only flags cannot be honored by the vector PDF writer.
        return Info((fsType and 0x0302)==0)
    }
}
