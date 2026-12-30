package com.qtools.originos

import org.json.JSONObject

/** Pure, fail-closed policy. User confirmation is not a replacement for a fresh native check. */
internal object PackagePolicy {
    val risks=setOf("Recommended","Advanced","Expert","Unsafe")
    private val ranking=listOf("Recommended","Advanced","Expert","Unsafe")
    val validPackage=Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)*$")
    private val exact=setOf("android","com.android.systemui","com.android.settings","com.android.phone","com.android.server.telecom",
        "com.android.shell","com.android.inputdevices","com.android.bluetooth","com.android.nfc","com.android.networkstack",
        "com.android.networkstack.tethering","com.android.permissioncontroller","com.google.android.permissioncontroller",
        "com.android.packageinstaller","com.google.android.packageinstaller","com.android.documentsui","com.google.android.documentsui",
        "com.android.keychain","com.android.externalstorage","com.android.emergency","com.android.cellbroadcastreceiver",
        "com.google.android.cellbroadcastreceiver","com.google.android.gms","com.google.android.gsf","com.android.vending",
        "moe.shizuku.privileged.api","com.qtools"+".originos","com.qtools")
    fun inherentlyProtected(pkg:String)=pkg in exact||pkg.startsWith("com.android.providers.")||
        pkg.startsWith("com.android.internal.")||pkg.startsWith("com.android.modulemetadata")||
        pkg.startsWith("com.android.connectivity")||pkg.startsWith("com.android.resolv")||
        pkg.contains("permissioncontroller",true)||pkg.contains("packageinstaller",true)||
        pkg.contains("emergency",true)||pkg.contains("cellbroadcast",true)
    fun checkDatabase(raw:String):JSONObject{
        require(raw.length in 100..4_000_000){"Database size is invalid"}
        val db=JSONObject(raw);require(db.length() in 1000..20000){"Incomplete database"}
        for(k in db.keys()){
            require(k.length<=300&&validPackage.matches(k)){"Invalid package key"}
            val o=db.getJSONObject(k);require(o.optString("removal") in risks){"Invalid risk"}
            require(o.opt("description") is String&&o.optString("description").length<=30000){"Invalid description"}
            for(field in listOf("dependencies","neededBy")){
                val a=o.getJSONArray(field);require(a.length()<=2000){"Invalid dependency list"}
                for(i in 0 until a.length())require(a.opt(i) is String&&validPackage.matches(a.getString(i))){"Invalid dependency"}
            }
        }
        return db
    }
    fun merged(base:JSONObject,update:JSONObject?):JSONObject{
        if(update==null)return base
        val out=JSONObject(base.toString())
        for(k in update.keys()){
            val next=update.getJSONObject(k);val prior=base.optJSONObject(k)
            if(prior==null){out.put(k,next);continue}
            val o=JSONObject(next.toString())
            if(ranking.indexOf(prior.getString("removal"))>ranking.indexOf(next.getString("removal")))o.put("removal",prior.getString("removal"))
            for(field in listOf("dependencies","neededBy")){
                val set=linkedSetOf<String>()
                for(entry in listOf(prior,next)){val a=entry.getJSONArray(field);for(i in 0 until a.length())set.add(a.getString(i))}
                o.put(field,org.json.JSONArray(set.toList()))
            }
            out.put(k,o)
        }
        return out
    }
    fun reverse(db:JSONObject):Map<String,Set<String>>{
        val reverse=mutableMapOf<String,MutableSet<String>>()
        for(k in db.keys()){
            val o=db.getJSONObject(k)
            val a=o.getJSONArray("dependencies")
            for(i in 0 until a.length())reverse.getOrPut(a.getString(i)){linkedSetOf()}.add(k)
            val b=o.getJSONArray("neededBy")
            for(i in 0 until b.length())reverse.getOrPut(k){linkedSetOf()}.add(b.getString(i))
        }
        return reverse
    }
    fun risk(pkg:String,system:Boolean,protected:Boolean,upstream:String?)=when{
        protected||inherentlyProtected(pkg)->"Critical"
        upstream in risks->upstream!!
        system->"Unknown"
        else->"Unclassified"
    }
    /** Null means allowed. Recovery actions never destroy data. Unknown system packages fail closed. */
    fun denied(action:String,risk:String,system:Boolean,installed:Boolean,enabled:Boolean,dependents:Set<String>,ack:String):String?{
        if(action=="restore")return if(!installed&&system)null else "Not a restorable system package"
        if(action=="enable")return if(installed&&!enabled)null else "Package is not disabled"
        if(action !in setOf("disable","uninstall","forceStop","clearData"))return "Unsupported operation"
        if(!installed)return "Package is not installed for this user"
        if(risk=="Critical"||risk=="Unsafe")return "Protected package"
        if(dependents.isNotEmpty())return "Installed dependencies require this package: "+dependents.take(6).joinToString(", ")
        if(system&&risk=="Unknown")return "Unknown system package; destructive operations blocked"
        if(action=="disable"&&!enabled)return "Already disabled"
        if(risk in setOf("Advanced","Expert")&&action!="disable")return "Only disabling is allowed for this risk level"
        if(ack!=risk)return "Package risk changed or confirmation missing; review again"
        return null
    }
}
