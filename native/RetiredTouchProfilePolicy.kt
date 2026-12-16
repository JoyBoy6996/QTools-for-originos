package com.qtools.originos

/** Fixed legacy journal validation, for restoration only. No active touch tuning. */
internal object RetiredTouchProfilePolicy {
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
    fun preserveOriginalGames(original:String?,desired:String?){
        require(games(desired).keys.containsAll(games(original).keys)){"Original game entries must be preserved"}
    }
    fun listedValue(rows:String,key:Key):String?{
        val prefix=key.row+"="
        val matches=rows.lineSequence().filter{it.startsWith(prefix)}.toList()
        require(matches.size<=1){"Duplicate setting"}
        return matches.firstOrNull()?.substring(prefix.length)
    }
}
