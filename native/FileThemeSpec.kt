package com.qtools.originos

import org.json.JSONObject

/** Resolved UIModel palettes, delivered by the existing QTools UI on each launch.
 * No separate File Manager preferences or accent resolver. */
internal data class FilePalette(val light:Boolean,val colors:Map<String,String>){
    operator fun get(key:String):String=colors.getValue(key)
}
internal data class FileThemeSpec(val light:FilePalette,val dark:FilePalette,val haptics:Boolean,val reduce:Boolean){
    fun resolve(systemLight:Boolean)=if(systemLight)light else dark
    companion object{
        const val EXTRA="qtools.file.appearance"
        private val keys=listOf("bg","surface","raised","ink","muted","line","accent","onAccent","danger","good","warning")
        private val hex=Regex("^#[0-9A-Fa-f]{6}$")
        private fun read(o:JSONObject):FilePalette{
            val colors=keys.associateWith{key->o.getString(key).also{require(hex.matches(it)){"Invalid theme colour: $key"}}}
            return FilePalette(o.getBoolean("light"),colors)
        }
        fun parse(raw:String):FileThemeSpec{
            require(raw.length in 1..4096){"Invalid File Manager appearance"}
            val o=JSONObject(raw)
            return FileThemeSpec(read(o.getJSONObject("light")),read(o.getJSONObject("dark")),o.getBoolean("haptics"),o.getBoolean("reduce"))
        }
        // Activity recovery fallback only; normal launches receive the current UIModel palette.
        fun fallback():FileThemeSpec{
            val values=listOf("#000000","#141414","#242424","#F5F5F5","#A8A8AD","#373737","#F5F5F5","#101010","#FF9BAF","#91E5C3","#FFD28A")
            val p=FilePalette(false,keys.zip(values).toMap())
            return FileThemeSpec(p,p,true,true)
        }
    }
}
