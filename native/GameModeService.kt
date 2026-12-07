package com.qtools.originos

import android.content.Context
import android.os.Binder
import android.os.Process
import org.json.JSONArray
import org.json.JSONObject

/** Structured shell service, no arbitrary shell text or game process manipulation. */
class GameModeService(private val context:Context):IGameModeService.Stub(){
    private val engine=GameModeEngine(context.applicationInfo.uid/100000)
    private fun authorized(){check(Process.myUid()==2000&&Binder.getCallingUid()==context.applicationInfo.uid){"Authorized Shizuku shell required"}}
    override fun inspect(pkg:String):String{authorized();return engine.inspect(pkg)}
    override fun apply(pkg:String,mode:String,fps:Int,scale:Int):String{authorized();return engine.apply(pkg,mode,fps,scale)}
    override fun reset(pkg:String):String{authorized();return engine.reset(pkg)}
    // Shizuku's service lifecycle calls destroy independently of the application caller.
    override fun destroy(){engine.close();kotlin.system.exitProcess(0)}
}
internal class GameModeEngine(private val user:Int){
    private val runner=DumpRunner(6000,48000)
    private fun guard(pkg:String){
        check(Process.myUid()==2000){"Shell UID required"}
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
        val help=runner.run(listOf("/system/bin/cmd","game","help"),GameModePolicy::validHelp).trim()
        check(GameModePolicy.validHelp(help)){"Unrecognized Game Mode help: "+help.take(3000)}
        val cap=GameModePolicy.capabilities(help)
        check(cap.read){"This firmware does not expose Game Mode read commands"}
        val raw=command(listOf("list-modes",pkg))
        val parsed=GameModePolicy.parseModes(raw)
        val config=command(listOf("list-configs",pkg))
        return JSONObject().put("uid",Process.myUid()).put("current",parsed.current?:JSONObject.NULL)
            .put("available",JSONArray(parsed.available)).put("rawModes",raw).put("configs",config)
            .put("canMode",cap.mode&&parsed.current!=null)
            .put("canCustom",cap.custom&&cap.fpsOff.isNotEmpty()&&parsed.current!=null&&"custom" in parsed.available)
            .put("canReset",cap.reset&&cap.mode&&parsed.current!=null&&"standard" in parsed.available)
            .put("fpsOff",cap.fpsOff).put("customCommand",cap.customCommand).put("customUser",cap.customUser)
            .put("help",help).also{out->GameModePolicy.parseCustom(config)?.let{out.put("actualFps",it.fps).put("actualScale",it.scale)}}
    }
    @Synchronized fun inspect(pkg:String):String{guard(pkg);return read(pkg).toString()}
    @Synchronized fun apply(pkg:String,mode:String,fps:Int,scale:Int):String{
        guard(pkg)
        require(mode in GameModePolicy.modes&&fps in GameModePolicy.fpsValues&&scale in GameModePolicy.scales){"Invalid configuration"}
        val before=read(pkg)
        val available=before.getJSONArray("available")
        check(before.getBoolean("canMode")&&(0 until available.length()).any{available.getString(it)==mode}){"Game mode not supported"}
        if(mode=="custom"){
            check(before.getBoolean("canCustom")){"Custom intervention syntax unavailable"}
            command(GameModePolicy.customArgs(pkg,fps,scale,user,before.getString("fpsOff"),before.getString("customCommand"),before.getBoolean("customUser")))
        }
        command(GameModePolicy.modeArgs(pkg,mode,user))
        val after=read(pkg)
        val modeOk=after.optString("current")==mode
        val configOk=mode!="custom"||GameModePolicy.customMatches(after.getString("configs"),fps,scale)
        return after.put("modeVerified",modeOk).put("configVerified",configOk).put("verified",modeOk&&configOk).toString()
    }
    @Synchronized fun reset(pkg:String):String{
        guard(pkg);val before=read(pkg)
        check(before.getBoolean("canReset")){"Reset unsupported by firmware"}
        // Neutralize Custom separately; standard reset may only affect non-custom modes.
        if(before.getBoolean("canCustom"))command(GameModePolicy.customArgs(pkg,0,100,user,before.getString("fpsOff"),before.getString("customCommand"),before.getBoolean("customUser")))
        command(listOf("reset","--user",user.toString(),pkg))
        // Reset may not change the current mode; explicitly select Standard.
        command(GameModePolicy.modeArgs(pkg,"standard",user))
        val after=read(pkg)
        val configOk=GameModePolicy.neutralOrAbsentCustom(after.getString("configs"))
        return after.put("configVerified",configOk).put("verified",after.optString("current")=="standard"&&configOk).toString()
    }
    fun close(){runner.close()}
}
