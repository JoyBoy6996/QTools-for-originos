package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Structured shell service, no arbitrary shell text or game process manipulation. */
class GameModeService(private val context:Context):IGameModeService.Stub(){
    private val user=context.applicationInfo.uid/100000
    private val runner=DumpRunner(6000,48000)
    private fun guard(pkg:String){
        check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}
        require(GameModePolicy.validPackage(pkg)){"Invalid package ID"}
        val current=runner.run(listOf("/system/bin/am","get-current-user")).trim().toIntOrNull()
        check(current==user){"Only QTools' active Android user is supported"}
        val installed=runner.run(listOf("/system/bin/pm","list","packages","--user",user.toString(),pkg))
        check(installed.lineSequence().any{it.trim()=="package:"+pkg}){"Package is not installed for this user"}
    }
    private fun command(args:List<String>):String{
        val result=runner.run(listOf("/system/bin/cmd","game")+args).trim()
        check(!Regex("(?im)^\\s*(Error:|Exception|Unknown command|Permission denial|Failed to|Invalid |Game mode:.*not supported)").containsMatchIn(result)){result.take(500)}
        return result
    }
    private fun read(pkg:String):JSONObject{
        val cap=GameModePolicy.capabilities(command(listOf("help")))
        check(cap.read){"This firmware does not expose Game Mode read commands"}
        val raw=command(listOf("list-modes",pkg))
        val parsed=GameModePolicy.parseModes(raw)
        val config=command(listOf("list-configs",pkg))
        return JSONObject().put("uid",Process.myUid()).put("current",parsed.current?:JSONObject.NULL)
            .put("available",JSONArray(parsed.available)).put("rawModes",raw).put("configs",config)
            .put("canMode",cap.mode&&parsed.current!=null)
            .put("canCustom",cap.custom&&cap.fpsOff.isNotEmpty()&&parsed.current!=null&&"custom" in parsed.available)
            .put("canReset",cap.reset&&cap.mode&&parsed.current!=null&&"standard" in parsed.available)
            .put("fpsOff",cap.fpsOff)
    }
    @Synchronized override fun inspect(pkg:String):String{guard(pkg);return read(pkg).toString()}
    @Synchronized override fun apply(pkg:String,mode:String,fps:Int,scale:Int):String{
        guard(pkg)
        val before=read(pkg)
        val available=before.getJSONArray("available")
        check(before.getBoolean("canMode")&&(0 until available.length()).any{available.getString(it)==mode}){"Game mode not supported"}
        if(mode=="custom"){
            check(before.getBoolean("canCustom")){"Custom intervention syntax unavailable"}
            command(GameModePolicy.customArgs(pkg,fps,scale,user,before.getString("fpsOff")))
        }
        command(GameModePolicy.modeArgs(pkg,mode,user))
        val after=read(pkg)
        return after.put("verified",after.optString("current")==mode).toString()
    }
    @Synchronized override fun reset(pkg:String):String{
        guard(pkg);val before=read(pkg)
        check(before.getBoolean("canReset")){"Reset unsupported by firmware"}
        command(listOf("reset","--user",user.toString(),pkg))
        // Reset may not change the current mode; explicitly select Standard.
        command(GameModePolicy.modeArgs(pkg,"standard",user))
        val after=read(pkg)
        return after.put("verified",after.optString("current")=="standard").toString()
    }
    override fun destroy(){runner.close();kotlin.system.exitProcess(0)}
}
