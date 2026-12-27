package com.qtools.originos

/** Strict, conservative surface parsing. Never treat a layer/window size as internal 3D render size. */
internal object ScreenRecorderPolicy {
    val rates = setOf(30,60,90,120)
    val audioModes = setOf("none","mic","internal","both")
    private val pkgPattern = Regex("[a-zA-Z0-9_]+(?:\\.[a-zA-Z0-9_]+)+")
    fun validPackage(pkg:String)=pkgPattern.matches(pkg)
    data class Size(val width:Int,val height:Int) {
        init { require(width in 64..8192 && height in 64..8192) }
        fun oriented(landscape:Boolean)=if((width>=height)==landscape)this else Size(height,width)
    }
    // SurfaceFlinger layer details vary across vendors. Reject ambiguous/no matching buffer.
    fun bufferSize(dump:String,pkg:String):Size? {
        require(validPackage(pkg))
        val token=Regex("(?<![a-zA-Z0-9_.])"+Regex.escape(pkg)+"(?![a-zA-Z0-9_.])")
        val header=Regex("^\\s*\\+\\s*.*SurfaceView",RegexOption.IGNORE_CASE)
        val buffer=Regex("activeBuffer\\s*[=:]\\s*\\[?\\s*(\\d+)\\s*[xX, ]\\s*(\\d+)",RegexOption.IGNORE_CASE)
        var matching=false
        val sizes=mutableSetOf<Size>()
        for(line in dump.lineSequence()){
            if(line.trimStart().startsWith("+"))matching=header.containsMatchIn(line)&&token.containsMatchIn(line)
            if(matching)buffer.find(line)?.let{m->
                val w=m.groupValues[1].toIntOrNull()?:0
                val h=m.groupValues[2].toIntOrNull()?:0
                if(w in 64..8192&&h in 64..8192)sizes.add(Size(w,h))
            }
        }
        return sizes.singleOrNull()
    }
    fun bitrate(width:Int,height:Int,fps:Int,custom:Int):Int {
        require(fps in rates && custom in 0..50)
        return if(custom==0)(width.toLong()*height*fps/12).coerceIn(4_000_000,50_000_000).toInt() else custom*1_000_000
    }
    fun elapsed(now:Long,started:Long,accumulated:Long,running:Boolean)=accumulated+if(running)(now-started).coerceAtLeast(0)else 0
}
