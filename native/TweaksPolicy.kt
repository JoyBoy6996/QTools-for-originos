package com.qtools.originos

/** Typed settings only. No caller-controlled table names or shell strings. */
internal object TweaksPolicy {
    enum class Key(val table:String,val row:String,val vendor:Boolean=false) {
        POWER_TYPE("secure","system_property_power_mode_type",true),
        GAME_PLUS("system","game_plus_mode_key",true),
        POWER_SYSTEM("system","power_save_type",true),
        POWER_SECURE("secure","power_save_type",true),
        TOUCH("system","vts_game_para_adjust",true),
        CLOCK("secure","clock_seconds"),
        ICONS("secure","icon_blacklist"),
        ROTATION("secure","show_rotation_suggestions"),
        WINDOW("global","window_animation_scale"),
        TRANSITION("global","transition_animation_scale"),
        ANIMATOR("global","animator_duration_scale"),
        BRIGHTNESS("system","vico_brightness_nit",true),
        TIMEOUT("system","screen_off_timeout"),
        DPI("wm","density")
    }
    val features=linkedMapOf(
        "boost" to listOf(Key.POWER_TYPE,Key.GAME_PLUS,Key.POWER_SYSTEM,Key.POWER_SECURE),
        "clock" to listOf(Key.CLOCK),"icons" to listOf(Key.ICONS),
        "rotation" to listOf(Key.ROTATION),"animation" to listOf(Key.WINDOW,Key.TRANSITION,Key.ANIMATOR),
        "brightness" to listOf(Key.BRIGHTNESS),"timeout" to listOf(Key.TIMEOUT),"dpi" to listOf(Key.DPI))
    val slots=listOf("performance_mode","monster_mode","mute","volume","wifi","alarm_clock","vpn","vivo_headset","no_sim","zen","hd")
    // Retired feature key is retained solely to decode and restore existing journals.
    const val LEGACY_TOUCH="touch"
    private const val LEGACY_TOUCH_TARGET="1,7,7,7"
    fun keys(feature:String)=features[feature]?:error("Unknown tweak")
    fun recoveryKeys(feature:String)=if(feature==LEGACY_TOUCH)listOf(Key.TOUCH)else keys(feature)
    fun writable(key:Key,expected:String?,desired:String?)=key!=Key.TOUCH||(expected==LEGACY_TOUCH_TARGET&&desired!=LEGACY_TOUCH_TARGET&&baseline(key,desired))
    fun vendorDevice(manufacturer:String,brand:String)=listOf(manufacturer,brand).any{it.equals("vivo",true)||it.equals("iqoo",true)}
    fun baseline(key:Key,value:String?):Boolean{
        if(value==null)return !key.vendor
        if(value.length>4096||value.any{it=='\n'||it=='\r'||it=='\u0000'})return false
        // An existing null-like/empty SystemUI row is not the same as an absent row.
        // Preserve the exact listed text for rollback. Vendor profiles remain strict.
        if(value=="null"||value.isEmpty())return key==Key.CLOCK||key==Key.ICONS
        return when(key){
            Key.TOUCH->value.matches(Regex("[0-9]{1,4}(,[0-9]{1,4}){3}"))
            Key.ICONS->true
            Key.CLOCK,Key.ROTATION->value in listOf("0","1")
            Key.WINDOW,Key.TRANSITION,Key.ANIMATOR->value.toDoubleOrNull()?.let{it.isFinite()&&it in 0.0..100.0}==true
            Key.BRIGHTNESS->value.toDoubleOrNull()?.let{it.isFinite()&&it>=0}==true
            Key.TIMEOUT->value.toLongOrNull()?.let{it in 1..Int.MAX_VALUE.toLong()}==true
            Key.DPI->DpiPolicy.validStored(value)
            else->value.matches(Regex("[0-9]{1,6}"))
        }
    }
    /** Parse only the exact key, preserving empty and literal null values. */
    fun listedValue(rows:String,key:Key):String?{
        val matches=rows.lineSequence().map{it.removeSuffix("\r")}.filter{it.startsWith(key.row+"=")}.toList()
        check(matches.size<=1){"Ambiguous setting: "+key.row}
        return matches.firstOrNull()?.substringAfter('=')
    }
    fun changeIcon(current:String?,slot:String,hide:Boolean):String?{
        require(slot in slots)
        val original=current?.takeUnless{it=="null"||it.isEmpty()}?.split(',').orEmpty()
        val already=original.any{it.trim()==slot}
        if(already==hide)return current
        val kept=original.filter{it.trim()!=slot}
        return if(hide) (if(current.isNullOrEmpty()||current=="null")slot else current+","+slot) else kept.joinToString(",")
    }
    fun toggle(feature:String,on:Boolean):Map<Key,String?> = when(feature){
        "boost"->{require(on);linkedMapOf(Key.POWER_TYPE to "5",Key.GAME_PLUS to "1",Key.POWER_SYSTEM to "8",Key.POWER_SECURE to "8")}
        "brightness"->{require(on);mapOf(Key.BRIGHTNESS to "9999")}
        "clock"->mapOf(Key.CLOCK to if(on)"1" else "0")
        "rotation"->mapOf(Key.ROTATION to if(on)"0" else "1")
        else->error("Not a toggle")
    }
    fun animation(values:List<String>):Map<Key,String?>{
        require(values.size==3)
        require(values.all{it.matches(Regex("[0-9]{1,2}(\\.[0-9]{1,2})?"))&&it.toDoubleOrNull()?.let{v->v in 0.0..10.0}==true}){"Animation scale must be 0–10"}
        return keys("animation").zip(values).toMap()
    }
    fun timeout(raw:String):Map<Key,String?>{
        val ms=raw.toLongOrNull()
        require(ms!=null&&ms in 1000L..Int.MAX_VALUE.toLong()){"Invalid timeout"}
        return mapOf(Key.TIMEOUT to ms.toString())
    }
}

/** Android's display-density override is distinct from the physical density. */
internal object DpiPolicy {
    const val MIN=320
    const val MAX=600
    data class State(val physical:Int,val overrideValue:String?)
    fun validStored(raw:String)=raw.matches(Regex("[1-9][0-9]{0,3}"))&&raw.toIntOrNull()?.let{it in 72..2000}==true
    fun validInput(raw:String)=raw.matches(Regex("[0-9]{3}"))&&raw.toIntOrNull()?.let{it in MIN..MAX}==true
    fun parse(output:String):State {
        val lines=output.lineSequence().map{it.trim()}.filter{it.isNotEmpty()}.toList()
        val physical=lines.filter{it.startsWith("Physical density: ")}.single().substringAfter(": ")
        require(validStored(physical)){"Invalid physical density"}
        val overrides=lines.filter{it.startsWith("Override density: ")}
        require(overrides.size<=1&&lines.size==1+overrides.size){"Unexpected density response"}
        val overrideValue=overrides.singleOrNull()?.substringAfter(": ")
        require(overrideValue==null||validStored(overrideValue)){"Invalid override density"}
        return State(physical.toInt(),overrideValue)
    }
}
