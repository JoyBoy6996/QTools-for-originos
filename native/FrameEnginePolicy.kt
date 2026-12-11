package com.qtools.originos

/** Fixed vendor keys only. No generic privileged settings API is exposed. */
internal object FrameEnginePolicy {
    enum class Key(val table:String,val setting:String) {
        FI("system","gamecube_frame_interpolation"),
        GPU("global","gpu_memc_frame_rate"),
        SR("system","vivo_sr_status"),
        VSR("global","vsr_value_from_gamecube")
    }
    enum class Backend { SOLCUBE, NATIVE_106 }
    data class Ratio(val source:Int,val target:Int)
    val documented=setOf(Ratio(45,90),Ratio(60,120))
    val ratios=documented+setOf(Ratio(30,60),Ratio(30,90),Ratio(30,120),Ratio(60,90),Ratio(72,144))
    data class Profile(val pkg:String,val fg:Boolean,val sr:Boolean,val ratio:Ratio,
        val backend:Backend=Backend.SOLCUBE)
    data class Thermal(val enabled:Boolean=true,val hot:Int=450,val cool:Int=420) {
        init { require(hot in 380..450&&cool in 300 until hot) }
        /** Unknown temperature pauses when protection is enabled. */
        fun paused(previous:Boolean,temperature:Int?):Boolean =
            enabled&&(temperature==null||temperature !in -200..800||
                if(previous)temperature>cool else temperature>=hot)
    }
    fun validPackage(pkg:String)=GameModePolicy.validPackage(pkg)
    fun request(profile:Profile,pid:Int):Map<Key,String> {
        require(validPackage(profile.pkg)&&pid>0&&profile.ratio in ratios)
        require(profile.fg||profile.sr){"No enhancement selected"}
        val (src,dst)=profile.ratio
        val out=linkedMapOf<Key,String>()
        if(profile.fg){
            if(profile.backend==Backend.NATIVE_106){
                // Only the observed native BGMI request is supported initially.
                require(profile.pkg=="com.pubg.imobile"&&profile.ratio==Ratio(72,144))
                out[Key.FI]="1:106:$pid:$src:$dst"
            }else{
                out[Key.FI]="1:3:$pid:$src:$dst"
                out[Key.GPU]="${profile.pkg}_0_${pid}_1_30_${src}_${dst}"
            }
        }
        if(profile.sr){
            out[Key.SR]="2"
            out[Key.VSR]="1"
        }
        return out
    }
    fun inactive(key:Key,value:String?):Boolean = value==null||when(key){
        Key.FI->Regex("0:-1:[0-9]+:0:0").matches(value)
        Key.GPU->value=="x_0_0_0_-1_-1_-1"||
            Regex("[A-Za-z][A-Za-z0-9_.]{1,254}_0_[0-9]+_0_-1_-1_-1").matches(value)
        Key.SR,Key.VSR->value=="0"
    }
}
