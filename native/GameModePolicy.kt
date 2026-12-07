package com.qtools.originos

import kotlin.math.abs

internal object GameModePolicy {
    val modes=listOf("standard","performance","battery","custom")
    val fpsValues=listOf(0,30,45,60,90,120)
    val scales=(30..90 step 5).toList()+100
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    fun validPackage(pkg:String)=pkg.length<=255&&packagePattern.matches(pkg)
    private fun commandLine(help:String,name:String)=Regex("(?im)^\\s*"+name+"\\s+(?:\\[|<|\\d)").find(help)
    fun validHelp(raw:String)=raw.contains("Game manager (game) commands:",true)&&
        commandLine(raw,"list-modes")!=null&&commandLine(raw,"list-configs")!=null
    data class Capabilities(val read:Boolean,val mode:Boolean,val custom:Boolean,val reset:Boolean,val fpsOff:String,
        val customCommand:String="",val customUser:Boolean=false)
    fun capabilities(help:String):Capabilities{
        val h=help.lowercase()
        val customLine=commandLine(h,"custom")
        val setLine=commandLine(h,"set")
        // AOSP help can mention custom in prose yet expose only set.
        val name=if(customLine!=null)"custom" else if(setLine!=null)"set" else ""
        val begin=(customLine?:setLine)?.range?.first?:0
        val rest=h.substring(begin)
        val resetLine=commandLine(rest,"reset")
        val section=if(resetLine!=null)rest.substring(0,resetLine.range.first) else rest
        val off=when{
            Regex("\\b0\\s+to\\s+disable\\b").containsMatchIn(section)->"0"
            Regex("--fps[^\\n]*\\bdisable\\b").containsMatchIn(section)->"disable"
            else->""
        }
        val custom=name.isNotEmpty()&&section.contains("--fps")&&section.contains("--downscale")&&off.isNotEmpty()
        return Capabilities(commandLine(h,"list-modes")!=null&&commandLine(h,"list-configs")!=null,
            commandLine(h,"mode")!=null,custom,commandLine(h,"reset")!=null,off,name,section.contains("--user"))
    }
    data class Modes(val current:String?,val available:List<String>)
    private fun modeName(s:String):String?=when(s.trim().trim(96.toChar(),'"','\'').lowercase()){
        "1","standard"->"standard";"2","performance"->"performance";"3","battery"->"battery";"4","custom"->"custom";else->null
    }
    fun parseModes(raw:String):Modes{
        val current=Regex("current(?: game)? mode\\s*[:=]\\s*[\u0060\"']?([A-Za-z0-9]+)",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?.let(::modeName)
        val available=Regex("available(?: game)? modes\\s*[:=]\\s*\\[([^]]*)]",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)
            ?.split(",")?.mapNotNull(::modeName)?.distinct().orEmpty()
        return Modes(current,available)
    }
    fun modeArgs(pkg:String,mode:String,user:Int):List<String>{
        require(validPackage(pkg)&&mode in modes&&user>=0)
        return listOf("mode","--user",user.toString(),mode,pkg)
    }
    fun customArgs(pkg:String,fps:Int,scale:Int,user:Int,off:String,command:String="set",includeUser:Boolean=true):List<String>{
        require(validPackage(pkg)&&fps in fpsValues&&scale in scales&&user>=0&&off in listOf("0","disable")&&command in listOf("set","custom"))
        val ratio=if(scale==100)"disable" else (scale/100.0).toString()
        return listOf(command)+(if(includeUser)listOf("--user",user.toString())else emptyList())+
            listOf("--fps",if(fps==0)off else fps.toString(),"--downscale",ratio,pkg)
    }
    data class CustomConfig(val fps:Int,val scale:Int)
    fun parseCustom(raw:String):CustomConfig?{
        val record=Regex("\\[\\s*Game Mode\\s*:\\s*(?:4|custom)\\s*,([^]]*)]",RegexOption.IGNORE_CASE).find(raw)?.groupValues?.get(1)?:return null
        val scaleText=Regex("(?:^|,)\\s*Scaling\\s*:\\s*([^,]*)",RegexOption.IGNORE_CASE).find(record)?.groupValues?.get(1)?.trim()?:return null
        val fpsText=Regex("(?:^|,)\\s*Fps\\s*:\\s*([^,]*)",RegexOption.IGNORE_CASE).find(record)?.groupValues?.get(1)?.trim()?:return null
        val ratio=scaleText.toDoubleOrNull()
        val scale=if(scaleText.equals("disable",true)||ratio==-1.0||ratio==1.0)100 else scales.firstOrNull{ratio!=null&&abs(ratio-it/100.0)<0.002}?:return null
        val fps=if(fpsText.isEmpty()||fpsText.equals("disable",true)||fpsText=="-1")0 else fpsText.toIntOrNull()?:return null
        return CustomConfig(fps,scale)
    }
    fun customMatches(raw:String,fps:Int,scale:Int)=parseCustom(raw)==CustomConfig(fps,scale)
    fun neutralOrAbsentCustom(raw:String):Boolean {
        val present=Regex("Game Mode\\s*:\\s*(?:4|custom)\\b",RegexOption.IGNORE_CASE).containsMatchIn(raw)
        return if(present)customMatches(raw,0,100) else raw.contains("No interventions found",true)||raw.contains("Modes:",true)
    }
}
