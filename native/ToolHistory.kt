package com.qtools.originos

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Serializes history writers from package, installer, and receiver paths. */
internal object ToolHistory{
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_tools",Context.MODE_PRIVATE)
    @Synchronized fun read(c:Context)=prefs(c).getString("packageHistory","[]")?:"[]"
    @Synchronized fun clear(c:Context){check(prefs(c).edit().remove("packageHistory").commit())}
    @Synchronized fun append(c:Context,pkg:String,action:String,user:Int,result:JSONObject){
        val old=try{JSONArray(read(c))}catch(_:Exception){JSONArray()}
        val out=JSONArray().put(JSONObject().put("pkg",pkg).put("action",action).put("user",user).put("at",System.currentTimeMillis()).put("result",result))
        for(i in 0 until minOf(199,old.length()))out.put(old.get(i))
        check(prefs(c).edit().putString("packageHistory",out.toString()).commit()){"Operation finished, but history could not be saved; refresh package state"}
    }
}
