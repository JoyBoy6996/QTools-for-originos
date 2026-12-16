package com.qtools.originos

/** Firmware-specific contracts; no arbitrary command, property, URI or Binder input. */
internal object TouchEnginePolicy {
    const val FINGERPRINT="iQOO/I2405i/I2405:17/CP2A.260605.016_V000L1/261119180321:user/release-keys"
    const val SERVICE="bbk_touch_screen_service"
    const val DESCRIPTOR="vivo.app.touchscreen.ITouchScreen"
    const val CAPABILITY=16
    const val SET_MODE=17
    const val DURATION_MS=60000L
    enum class Key(val table:String,val row:String){
        DEFAULT("secure","vivo_sync_enabled_def"),
        GAMES("secure","vivo_sync_game_switch_status"),
        TUNING("system","vts_game_para_adjust")
    }
    private val packagePattern=Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    private val profilePattern=Regex("[01],[135],[135],[135]")
    fun games(raw:String?):LinkedHashMap<String,Boolean>{
        require(raw==null||raw.length<=24000){"Game configuration exceeds limit"}
        val result=linkedMapOf<String,Boolean>()
        if(raw.isNullOrEmpty())return result
        for(item in raw.split(',')){
            val fields=item.split('#')
            require(fields.size==2&&fields[0].length<=255&&packagePattern.matches(fields[0])&&fields[1] in listOf("0","1")){"Unknown game entry"}
            require(result.put(fields[0],fields[1]=="1")==null){"Duplicate game entry"}
        }
        return result
    }
    fun valid(key:Key,value:String?):Boolean=when(key){
        Key.DEFAULT->value==null||value=="0"||value=="1"
        Key.GAMES->runCatching{games(value)}.isSuccess
        Key.TUNING->value!=null&&profilePattern.matches(value)
    }
    fun checkedChange(key:Key,before:String?,after:String?){
        require(valid(key,before)&&valid(key,after)){"Missing or incompatible touch setting"}
        when(key){
            Key.GAMES->{
                val a=games(before).keys;val b=games(after).keys
                require(a.filter{it in b}==b.filter{it in a}){"Existing game order must be preserved"}
            }
            Key.TUNING->require(before!![0]==after!![0]){"Display field must be preserved"}
            Key.DEFAULT->Unit
        }
    }
    fun game(raw:String?,pkg:String,enabled:Boolean):String{
        val entries=games(raw)
        require(pkg in entries){"Game is not an existing GameCube entry"}
        entries[pkg]=enabled
        return entries.entries.joinToString(","){it.key+"#"+if(it.value)"1" else "0"}
    }
    fun validPackage(pkg:String)=pkg.length<=255&&packagePattern.matches(pkg)
    private fun encode(entries:Map<String,Boolean>):String=entries.entries.joinToString(","){it.key+"#"+if(it.value)"1" else "0"}.also{require(it.length<=24000){"Game configuration exceeds limit"}}
    fun addGame(raw:String?,pkg:String):String{
        require(validPackage(pkg)){"Invalid package"}
        val entries=games(raw)
        require(pkg !in entries){"Game already registered"}
        entries[pkg]=false
        return encode(entries)
    }
    fun customGames(original:String?,requested:String?):Set<String> = games(requested).keys-games(original).keys
    fun removeGame(raw:String?,original:String?,pkg:String):String?{
        val entries=games(raw)
        require(pkg in customGames(original,raw)){"Only QTools-added games may be removed"}
        entries.remove(pkg)
        return if(entries.isEmpty()&&original==null)null else encode(entries)
    }
    fun preserveOriginalGames(original:String?,desired:String?){
        require(games(desired).keys.containsAll(games(original).keys)){"Original game entries must be preserved"}
    }
    fun tune(raw:String?,field:Int,level:Int):String{
        require(valid(Key.TUNING,raw)&&field in 1..3&&level in listOf(1,3,5)){"Invalid touch profile or level"}
        val parts=raw!!.split(',').toMutableList()
        parts[field]=level.toString()
        return parts.joinToString(",")
    }
    fun listedValue(rows:String,key:Key):String?{
        val prefix=key.row+"="
        val matches=rows.lineSequence().filter{it.startsWith(prefix)}.toList()
        require(matches.size<=1){"Duplicate setting"}
        return matches.firstOrNull()?.substring(prefix.length)
    }
    private val parcel=Regex("""Result:\s*Parcel\(\s*([0-9a-fA-F]{8})(?:\s+([0-9a-fA-F]{8}))?\s+'[^']*'\s*\)""")
    fun capability(raw:String):Int{
        val m=parcel.matchEntire(raw.trim())?:error("Unexpected capability reply")
        check(m.groupValues[1]=="00000000"&&m.groupValues[2].isNotEmpty()){"Touch capability rejected"}
        return m.groupValues[2].toLong(16).toInt()
    }
    fun checkSetter(raw:String){
        val m=parcel.matchEntire(raw.trim())?:error("Unexpected sampling reply")
        check(m.groupValues[1]=="00000000"&&m.groupValues[2].isEmpty()){"Sampling request rejected"}
    }
    fun supported(cap:Int)=cap in 1..2
}
