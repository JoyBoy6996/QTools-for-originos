package com.qtools.originos

import org.json.JSONObject

/** Small typed mutations applied to the latest state under the runtime lock. */
internal object FrameEngineEdit {
    fun apply(old:FrameEngineConfig,a:JSONObject):FrameEngineConfig{
        val op=a.getString("op")
        val next=when(op){
            "enabled"->old.copy(enabled=a.getBoolean("value"))
            "boot"->old.copy(boot=a.getBoolean("value"))
            "thermal"->old.copy(thermal=old.thermal.copy(enabled=a.getBoolean("value")))
            "hot"->{
                val hot=a.getInt("value")
                require(hot in 380..450)
                old.copy(thermal=old.thermal.copy(hot=hot,cool=minOf(old.thermal.cool,hot-10)))
            }
            "cool"->old.copy(thermal=old.thermal.copy(cool=a.getInt("value")))
            "add"->{
                val pkg=a.getString("pkg")
                require(old.profiles.none{it.pkg==pkg}){"Application already added"}
                old.copy(profiles=old.profiles+FrameEnginePolicy.Profile(pkg,true,false,FrameEnginePolicy.Ratio(60,120)))
            }
            "remove"->old.copy(profiles=old.profiles.filterNot{it.pkg==a.getString("pkg")})
            "fi","sr","preset","customPreset"->{
                val pkg=a.getString("pkg")
                require(old.profiles.any{it.pkg==pkg}){"Application profile no longer exists"}
                old.copy(profiles=old.profiles.map{p->
                    if(p.pkg!=pkg)p else when(op){
                        "fi"->p.copy(fg=a.getBoolean("value"))
                        "sr"->p.copy(sr=a.getBoolean("value"))
                        else->{
                            val r=FrameEnginePolicy.Ratio(FrameEngineConfig.fps(a,"source"),FrameEngineConfig.fps(a,"target"))
                            val custom=op=="customPreset"
                            require(FrameEnginePolicy.validProfileRatio(r,custom)){"Source and target must be whole numbers, 10–144 FPS, with target greater than source"}
                            val backend=if(pkg=="com.pubg.imobile"&&r==FrameEnginePolicy.Ratio(72,144))
                                FrameEnginePolicy.Backend.NATIVE_106 else FrameEnginePolicy.Backend.SOLCUBE
                            p.copy(ratio=r,backend=backend,custom=custom)
                        }
                    }
                })
            }
            else->error("Unknown FI & SR edit")
        }
        return FrameEngineConfig.parse(next.json().toString())
    }
}
