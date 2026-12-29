package com.qtools.originos

import android.content.Context
import android.os.Build
import org.json.JSONObject

/** Local UI-only acknowledgement. No account data, membership or stars are queried. */
internal object CommunityVerificationPolicy {
    const val ALL=7
    data class State(val install:String,val opened:Int=0,val completed:Boolean=false)
    fun restore(install:String,savedInstall:String?,mask:Int,completed:Boolean):State{
        require(install.isNotBlank())
        if(savedInstall!=install||mask !in 0..ALL)return State(install)
        return State(install,mask,completed&&mask==ALL)
    }
    fun opened(state:State,expected:String,step:String):State{
        check(state.install==expected){"Installed version changed; reopen QTools"}
        val bit=when(step){"support"->1;"channel"->2;"repository"->4;else->error("Unknown community step")}
        return state.copy(opened=state.opened or bit)
    }
    fun complete(state:State,expected:String):State{
        check(state.install==expected&&state.opened==ALL){"Open all three links first"}
        return state.copy(completed=true)
    }
}

/** Owned by the app UI only. Package install/update timestamps invalidate restored or older progress. */
internal object CommunityVerification {
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_community_verification",Context.MODE_PRIVATE)
    private fun identity(c:Context):Pair<String,String>{
        @Suppress("DEPRECATION") val info=c.packageManager.getPackageInfo(c.packageName,0)
        @Suppress("DEPRECATION") val code=if(Build.VERSION.SDK_INT>=28)info.longVersionCode else info.versionCode.toLong()
        val name=info.versionName.orEmpty()
        return "${info.firstInstallTime}:${info.lastUpdateTime}:$code:$name" to name
    }
    private fun read(c:Context,install:String):CommunityVerificationPolicy.State{
        val p=prefs(c)
        return CommunityVerificationPolicy.restore(install,
            runCatching{p.getString("install",null)}.getOrNull(),
            runCatching{p.getInt("opened",0)}.getOrDefault(0),
            runCatching{p.getBoolean("completed",false)}.getOrDefault(false))
    }
    private fun persist(c:Context,s:CommunityVerificationPolicy.State){
        check(prefs(c).edit().putString("install",s.install).putInt("opened",s.opened)
            .putBoolean("completed",s.completed).commit()){"Unable to save verification progress"}
    }
    private fun json(s:CommunityVerificationPolicy.State,version:String)=JSONObject()
        .put("install",s.install).put("version",version).put("opened",s.opened).put("completed",s.completed).toString()
    @Synchronized fun status(c:Context):String{
        val (install,version)=identity(c)
        return json(read(c,install),version)
    }
    @Synchronized fun opened(c:Context,expected:String,step:String):String{
        val (install,version)=identity(c)
        val s=CommunityVerificationPolicy.opened(read(c,install),expected,step)
        persist(c,s)
        return json(s,version)
    }
    @Synchronized fun complete(c:Context,expected:String):String{
        val (install,version)=identity(c)
        val s=CommunityVerificationPolicy.complete(read(c,install),expected)
        persist(c,s)
        return json(s,version)
    }
}
