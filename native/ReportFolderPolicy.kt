package com.qtools.originos

/** SAF document IDs are opaque except for Android's external-storage provider. */
internal object ReportFolderPolicy {
    private const val AUTH="com.android.externalstorage.documents"
    fun allowed(authority:String,id:String):Boolean{
        if(authority.isBlank()||id.isBlank())return false
        if(authority!=AUTH)return true
        val path=id.substringAfter(':',"").trim('/').lowercase(java.util.Locale.ROOT)
        return path.isNotBlank()&&path!="download"&&path!="android/data"&&!path.startsWith("android/data/")&&
            path!="android/obb"&&!path.startsWith("android/obb/")
    }
    fun location(authority:String,id:String,name:String):String=
        if(authority==AUTH&&id.startsWith("primary:",true))"Internal storage/"+id.substringAfter(':')
        else name
}
