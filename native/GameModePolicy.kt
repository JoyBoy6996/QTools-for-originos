package com.qtools.originos

/** Pure allowlisted command construction and conservative AOSP response parsing. */
internal object GameModePolicy {
    val modes=listOf("standard","performance","battery","custom")
    val fpsValues=listOf(0,30,45,60,90,120)
    val scales=(30..90 step 5).toList()+100
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    fun validPackage(pkg:String)=pkg.length<=255&&packagePattern.matches(pkg)
    data class Capabilities(val read:Boolean,val mode:Boolean,val custom:Boolean,val reset:Boolean,val fpsOff:String)
    fun capabilities(help:String):Capabilities{
        val h=help.lowercase()
        val custom=h.contains("custom")&&h.contains("--fps")&&h.contains("--downscale")&&Regex("(?m)^\\s*set\\s").containsMatchIn(h)
        return Capabilities(h.contains("list-modes")&&h.contains("list-configs"),
            Regex("(?m)^\\s*mode\\s").containsMatchIn(h),custom,
            Regex("(?m)^\\s*reset\\s").containsMatchIn(h),
            if(h.contains("0 to disable")||h.contains("0 to disable."))"0" else if(Regex("--fps[^\\n]*disable").containsMatchIn(h))"disable" else "")
    }
    data class Modes(val current:String?,val available:List<String>)
    private fun modeName(s:String):String?=when(s.trim().lowercase()){
        "1","standard"->"standard";"2","performance"->"performance";"3","battery"->"battery";"4","custom"->"custom";else->null
    }
    fun parseModes(raw:String):Modes{
        val current=Regex("current mode\\s*:\\s*([A-Za-z0-9]+)",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let(::modeName)
        val available=Regex("available game modes\\s*:\\s*\\[([^]]*)]",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
            ?.split(",")?.mapNotNull(::modeName)?.distinct().orEmpty()
        return Modes(current,available)
    }
    fun modeArgs(pkg:String,mode:String,user:Int):List<String>{
        require(validPackage(pkg)&&mode in modes&&user>=0)
        return listOf("mode","--user",user.toString(),mode,pkg)
    }
    fun customArgs(pkg:String,fps:Int,scale:Int,user:Int,off:String):List<String>{
        require(validPackage(pkg)&&fps in fpsValues&&scale in scales&&user>=0&&off in listOf("0","disable"))
        val ratio=if(scale==100)"disable" else (scale/100.0).toString()
        return listOf("set","--user",user.toString(),"--fps",if(fps==0)off else fps.toString(),"--downscale",ratio,pkg)
    }
}
