package com.qtools.originos
import org.json.JSONObject

internal data class RecorderConfig(val raw:String,val resolution:String,val fps:Int,val codec:String,val bitrate:Int,val audio:String,val pkg:String,val thermal:Int,val performance:Boolean){
    companion object{
        fun parse(raw:String):RecorderConfig{
            val j=JSONObject(raw)
            val resolution=j.getString("resolution");require(resolution in setOf("game","phone"))
            val fps=j.getInt("fps");require(fps in ScreenRecorderPolicy.rates)
            val codec=j.getString("codec");require(codec in setOf("avc","hevc"))
            val bitrate=j.getInt("bitrate");require(bitrate==0||bitrate in 4..50)
            val audio=j.getString("audio");require(audio in ScreenRecorderPolicy.audioModes)
            val pkg=j.optString("pkg");require(pkg.isEmpty()||ScreenRecorderPolicy.validPackage(pkg))
            require(resolution!="game"||pkg.isNotEmpty()){"Select a game first"}
            val thermal=j.optInt("thermal",0);require(thermal in setOf(0,3,4))
            return RecorderConfig(raw,resolution,fps,codec,bitrate,audio,pkg,thermal,j.optBoolean("performance"))
        }
    }
}
