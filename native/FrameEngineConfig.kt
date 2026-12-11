package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject

internal data class FrameEngineConfig(
    val enabled:Boolean=false,val boot:Boolean=true,
    val thermal:FrameEnginePolicy.Thermal=FrameEnginePolicy.Thermal(),
    val profiles:List<FrameEnginePolicy.Profile> = emptyList()
){
    fun json()=JSONObject().put("enabled",enabled).put("boot",boot)
        .put("thermal",thermal.enabled).put("hot",thermal.hot).put("cool",thermal.cool)
        .put("profiles",JSONArray(profiles.map{p->JSONObject().put("pkg",p.pkg)
            .put("fg",p.fg).put("sr",p.sr).put("source",p.ratio.source).put("target",p.ratio.target)
            .put("backend",p.backend.name)}))
    companion object{
        fun parse(raw:String):FrameEngineConfig{
            require(raw.length<=45000){"Profile configuration too large"}
            val o=JSONObject(raw)
            val a=o.getJSONArray("profiles")
            require(a.length()<=100){"Add at most 100 applications"}
            val profiles=(0 until a.length()).map{i->
                val v=a.getJSONObject(i)
                val p=FrameEnginePolicy.Profile(v.getString("pkg"),v.getBoolean("fg"),v.getBoolean("sr"),
                    FrameEnginePolicy.Ratio(v.getInt("source"),v.getInt("target")),
                    FrameEnginePolicy.Backend.valueOf(v.getString("backend")))
                require(FrameEnginePolicy.validPackage(p.pkg)&&p.ratio in FrameEnginePolicy.ratios)
                require(p.backend!=FrameEnginePolicy.Backend.NATIVE_106||
                    (p.pkg=="com.pubg.imobile"&&p.ratio==FrameEnginePolicy.Ratio(72,144)))
                p
            }
            require(profiles.map{it.pkg}.distinct().size==profiles.size){"Duplicate applications"}
            return FrameEngineConfig(o.getBoolean("enabled"),o.getBoolean("boot"),
                FrameEnginePolicy.Thermal(o.getBoolean("thermal"),o.getInt("hot"),o.getInt("cool")),profiles)
        }
    }
}
