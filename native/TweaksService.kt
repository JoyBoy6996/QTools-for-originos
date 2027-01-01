package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Build
import android.os.Process
import org.json.JSONObject

/** An authenticated, bounded, typed settings endpoint for both providers. */
class TweaksService(private val context:Context):ITweaksService.Stub(){
    @Synchronized override fun exchange(raw:String):String{
        check(Binder.getCallingUid()==context.applicationInfo.uid){"Unauthorized caller"}
        return TweaksShell(context.applicationInfo.uid).use{it.exchange(raw)}
    }
    override fun destroy(){kotlin.system.exitProcess(0)}
}

internal class TweaksShell(private val owner:Int):AutoCloseable {
    private val runner=DumpRunner(4000,2_000_000)
    private val provider=TweaksProvider()
    private fun command(vararg args:String):String {
        val output=runner.run(args.toList()).removeSuffix("\n").removeSuffix("\r")
        check(!Regex("(?im)^\\s*(Error|Exception|SecurityException|Permission denial|Permission denied|Failed to)\\b").containsMatchIn(output)){"Settings request rejected: "+output.take(180)}
        return output
    }
    private fun guard(){
        check(Process.myUid()==2000&&owner in 10000..99999){"Authorized owner shell required"}
        check(command("/system/bin/am","get-current-user").trim()=="0"){"Android owner profile must be active"}
    }
    private fun list(table:String):Map<TweaksPolicy.Key,String?> {
        val rows=command("/system/bin/settings","--user","0","list",table)
        check(rows.isNotBlank()){"Settings table unavailable"}
        val keys=TweaksPolicy.Key.entries.filter{it.table==table}
        return keys.associateWith{key->TweaksPolicy.listedValue(rows,key)}
    }
    private fun density()=DpiPolicy.parse(command("/system/bin/wm","density"))
    private fun read(key:TweaksPolicy.Key):String? {
        if(key==TweaksPolicy.Key.DPI)return density().overrideValue
        val raw=command("/system/bin/settings","--user","0","get",key.table,key.row)
        if(raw=="null"||raw.isEmpty()||key==TweaksPolicy.Key.CLOCK||key==TweaksPolicy.Key.ICONS){
            val listed=list(key.table)[key]
            // Some OriginOS builds report null-like rows through settings get.
            // Listing preserves presence and exact stored text; never turn a failed
            // query into absence or substitute "null" for a missing row.
            if(raw!="null"&&raw.isNotEmpty())check(listed==raw){"Setting changed during read: "+key.row}
            return listed
        }
        return raw
    }
    private fun enhancedCompatible():Boolean{
        if(!TweaksPolicy.vendorDevice(Build.MANUFACTURER,Build.BRAND)||!EnhancedTouchPolicy.knownHardware(Build.MODEL,command("/system/bin/getprop","ro.soc.model").trim(),command("/system/bin/getprop","ro.board.platform").trim()))return false
        return command("/system/bin/service","list").lineSequence().any{
            it.trim().matches(Regex("""\d+\s+bbk_touch_screen_service:\s*\[vivo\.app\.touchscreen\.ITouchScreen\]"""))
        }
    }
    private val enhancedIO=object:EnhancedTouchControl.IO{
        override fun status()=command("/system/bin/getprop","persist.vivo.game.high.rate.status").trim()
        override fun game()=command("/system/bin/settings","--user","0","get","secure","current_game_package").trim().let{if(it=="null")"" else it}
        override fun capability():Int{
            check(enhancedCompatible()){"High-rate service or hardware mapping unavailable"}
            return EnhancedTouchPolicy.capability(command("/system/bin/service","call",EnhancedTouchPolicy.SERVICE,EnhancedTouchPolicy.CAPABILITY.toString()))
        }
        override fun mode(value:Int){
            require(value in 0..2);guard()
            check(enhancedCompatible()){"High-rate service or hardware mapping unavailable"}
            EnhancedTouchPolicy.checkSetter(command("/system/bin/service","call",EnhancedTouchPolicy.SERVICE,EnhancedTouchPolicy.SET_MODE.toString(),"i32",value.toString()))
        }
    }
    private fun enhancedStatus():JSONObject{
        val cap=runCatching{enhancedIO.capability()}
        val status=runCatching{enhancedIO.status()}.getOrDefault("")
        val game=runCatching{enhancedIO.game()}
        return JSONObject().put("capability",cap.getOrNull()?:JSONObject.NULL).put("status",status)
            .put("game",game.getOrNull()?:JSONObject.NULL)
            .put("reason",cap.exceptionOrNull()?.message?:game.exceptionOrNull()?.message?:JSONObject.NULL)
    }
    private fun retiredRead(key:RetiredTouchProfilePolicy.Key):String?{
        val rows=command("/system/bin/settings","--user","0","list",key.table)
        check(rows.isNotBlank()){"Settings table unavailable"}
        return RetiredTouchProfilePolicy.listedValue(rows,key)
    }
    private fun retiredRestore(key:RetiredTouchProfilePolicy.Key,expected:String?,original:String?){
        check(TweaksPolicy.vendorDevice(Build.MANUFACTURER,Build.BRAND)){"Unsupported vendor"}
        RetiredTouchProfilePolicy.checkedChange(key,expected,original)
        if(key==RetiredTouchProfilePolicy.Key.GAMES)RetiredTouchProfilePolicy.preserveOriginalGames(original,expected)
        check(retiredRead(key)==expected){"External change preserved"}
        if(expected==original)return
        guard()
        check(retiredRead(key)==expected){"External change preserved"}
        // Some vendor settings reject settings put but accept a provider INSERT.
        // Never retry if the first attempt changed the row unexpectedly.
        runCatching{
            if(original==null)command("/system/bin/settings","--user","0","delete",key.table,key.row)
            else command("/system/bin/settings","--user","0","put",key.table,key.row,original)
        }
        val current=retiredRead(key)
        if(current!=original){
            check(current==expected){"External change preserved"}
            guard()
            check(retiredRead(key)==expected){"External change preserved"}
            if(original==null)command("/system/bin/content","delete","--user","0","--uri","content://settings/"+key.table,"--where","name='"+key.row+"'")
            else command("/system/bin/content","insert","--user","0","--uri","content://settings/"+key.table,"--bind","name:s:"+key.row,"--bind","value:s:"+original.replace(":","\\:"))
        }
        check(retiredRead(key)==original){"Legacy restore readback mismatch"}
    }
    private fun nullable(j:JSONObject,k:String):String?{require(j.has(k));return if(j.isNull(k))null else j.getString(k)}
    fun exchange(raw:String):String {
        require(raw.length<=52000)
        guard()
        val j=JSONObject(raw)
        require(raw.length<=16000||j.getString("action")=="retiredRestore")
        return when(j.getString("action")){
            "snapshot"->{
                require(j.length()==1)
                val values=JSONObject()
                for(table in listOf("system","secure","global"))for((key,value) in list(table))values.put(key.name,value?:JSONObject.NULL)
                val dpi=runCatching{density()}
                values.put("DPI",dpi.getOrNull()?.overrideValue?:JSONObject.NULL)
                values.put("DPI_PHYSICAL",dpi.getOrNull()?.physical?.toString()?:JSONObject.NULL)
                JSONObject().put("values",values).put("uid",Process.myUid()).toString()
            }
            "enhancedStatus"->{require(j.length()==1);enhancedStatus().toString()}
            "enhancedSet"->{require(j.length()==2);EnhancedTouchControl.set(enhancedIO,j.getBoolean("enabled"));enhancedStatus().toString()}
            "retiredRead"->{require(j.length()==2);val key=RetiredTouchProfilePolicy.Key.valueOf(j.getString("key"));JSONObject().put("value",retiredRead(key)?:JSONObject.NULL).toString()}
            "retiredRestore"->{require(j.length()==4);val key=RetiredTouchProfilePolicy.Key.valueOf(j.getString("key"));retiredRestore(key,nullable(j,"expected"),nullable(j,"original"));JSONObject().put("value",retiredRead(key)?:JSONObject.NULL).toString()}
            "read"->{
                require(j.length()==2)
                val key=TweaksPolicy.Key.valueOf(j.getString("key"))
                JSONObject().put("value",read(key)?:JSONObject.NULL).toString()
            }
            "write"->{
                require(j.length()==4)
                val key=TweaksPolicy.Key.valueOf(j.getString("key"))
                val expected=nullable(j,"expected");val desired=nullable(j,"desired")
                require(TweaksPolicy.baseline(key,expected)&&TweaksPolicy.baseline(key,desired)){"Invalid settings value"}
                require(TweaksPolicy.writable(key,expected,desired)){"Retired touch profile is recovery-only"}
                check(!key.vendor||TweaksPolicy.vendorDevice(Build.MANUFACTURER,Build.BRAND)){"Unsupported vendor"}
                if(key==TweaksPolicy.Key.DPI){
                    guard()
                    check(density().overrideValue==expected){"External density change preserved"}
                    if(expected!=desired)command("/system/bin/wm","density",desired?:"reset")
                    val actual=density().overrideValue
                    check(actual==desired){"Density readback mismatch"}
                    return JSONObject().put("value",actual?:JSONObject.NULL).toString()
                }
                val cli=TweaksWritePath.Method("settings"){guard()
                    if(desired==null)command("/system/bin/settings","--user","0","delete",key.table,key.row)
                    else command("/system/bin/settings","--user","0","put",key.table,key.row,desired)
                }
                val content=TweaksWritePath.Method("content"){guard()
                    if(desired==null)command("/system/bin/content","delete","--user","0","--uri","content://settings/"+key.table,"--where","name='"+key.row+"'")
                    else command("/system/bin/content","insert","--user","0","--uri","content://settings/"+key.table,
                        "--bind","name:s:"+key.row,"--bind","value:s:"+desired.replace(":","\\:"))
                }
                val binder=TweaksWritePath.Method("provider"){guard();provider.write(key,requireNotNull(desired))}
                // Vendor profiles prefer INSERT, as in the existing frame engine.
                val methods=when{
                    desired==null->listOf(cli,content)
                    key.vendor||desired=="null"||desired.isEmpty()->listOf(binder,content,cli)
                    else->listOf(cli,binder,content)
                }
                val transport=TweaksWritePath.apply(key,expected,desired,{read(key)},methods)
                val actual=read(key)
                check(actual==desired){"Setting readback mismatch: "+key.table+"/"+key.row}
                JSONObject().put("value",actual?:JSONObject.NULL).put("transport",transport).toString()
            }
            else->error("Unknown settings operation")
        }
    }
    override fun close(){try{provider.close()}finally{runner.close()}}
}
