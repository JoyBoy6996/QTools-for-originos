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
    const val MIN_FPS=10
    const val MAX_FPS=144
    fun validRatio(r:Ratio)=r.source in MIN_FPS until MAX_FPS&&r.target in (r.source+1)..MAX_FPS
    fun validProfileRatio(r:Ratio,custom:Boolean)=validRatio(r)&&(custom||r in ratios)
    data class Profile(val pkg:String,val fg:Boolean,val sr:Boolean,val ratio:Ratio,
        val backend:Backend=Backend.SOLCUBE,val custom:Boolean=false)
    data class Thermal(val enabled:Boolean=true,val hot:Int=450,val cool:Int=420) {
        init { require(hot in 380..450&&cool in 300 until hot) }
        /** Unknown temperature pauses when protection is enabled. */
        fun paused(previous:Boolean,temperature:Int?):Boolean =
            enabled&&(temperature==null||temperature !in -200..800||
                if(previous)temperature>cool else temperature>=hot)
    }
    fun validPackage(pkg:String)=GameModePolicy.validPackage(pkg)
    fun request(profile:Profile,pid:Int):Map<Key,String> {
        require(validPackage(profile.pkg)&&pid>0&&validProfileRatio(profile.ratio,profile.custom)){"Invalid FI preset"}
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
    const val GPU_OFF="x_0_0_0_-1_-1_-1"
    /** Only recognize the exact process-bound request format we issue.
     * A recycled PID or uncertain process lookup must never be reclaimed.
     */
    fun staleGpuPid(value:String?,fi:String?,pidAbsent:(Int)->Boolean):Int?{
        if(!inactive(Key.FI,fi)||value==null)return null
        val m=Regex("([A-Za-z][A-Za-z0-9_.]{1,254})_0_([1-9][0-9]{0,9})_1_30_([0-9]{2,3})_([0-9]{2,3})").matchEntire(value)?:return null
        val (pkg,rawPid,src,dst)=m.destructured
        val pid=rawPid.toIntOrNull()?.takeIf{it>1}?:return null
        if(!validPackage(pkg)||!validRatio(Ratio(src.toInt(),dst.toInt())))return null
        return pid.takeIf{pidAbsent(it)}
    }
    /** Recovery must accept every request we can generate, including custom ratios.
     * No arbitrary key/value writes are permitted by this parser.
     */
    fun validJournalRequest(key:Key,v:String):Boolean=when(key){
        Key.FI->{
            val m=Regex("1:(3|106):([1-9][0-9]{0,9}):([0-9]{2,3}):([0-9]{2,3})").matchEntire(v)
            if(m==null)false else {
                val (mode,pid,src,dst)=m.destructured
                val r=Ratio(src.toInt(),dst.toInt())
                (pid.toIntOrNull()?:0)>0&&validRatio(r)&&(mode!="106"||r==Ratio(72,144))
            }
        }
        Key.GPU->{
            val m=Regex("([A-Za-z][A-Za-z0-9_.]{1,254})_0_([1-9][0-9]{0,9})_1_30_([0-9]{2,3})_([0-9]{2,3})").matchEntire(v)
            if(m==null)false else {
                val (pkg,pid,src,dst)=m.destructured
                validPackage(pkg)&&(pid.toIntOrNull()?:0)>0&&validRatio(Ratio(src.toInt(),dst.toInt()))
            }
        }
        Key.SR->v=="2"
        Key.VSR->v=="1"
    }
    fun inactive(key:Key,value:String?):Boolean = value==null||when(key){
        Key.FI->Regex("0:-1:[0-9]+:0:0").matches(value)
        Key.GPU->value==GPU_OFF||
            Regex("[A-Za-z][A-Za-z0-9_.]{1,254}_0_[0-9]+_0_-1_-1_-1").matches(value)
        Key.SR,Key.VSR->value=="0"
    }
}
