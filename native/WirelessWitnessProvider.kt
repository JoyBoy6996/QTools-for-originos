package com.qtools.originos

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle

class WirelessWitnessProvider:ContentProvider(){
    override fun onCreate()=true
    override fun call(method:String,arg:String?,extras:Bundle?):Bundle{
        check(Binder.getCallingUid()==2000){"ADB shell UID required"}
        check(method=="verifyWireless"&&(extras==null||extras.isEmpty)){"Unsupported wireless verification request"}
        val request=requireNotNull(arg)
        val identity=Binder.clearCallingIdentity()
        return try{Bundle().apply{putString("status",WirelessAdbTransport.answerWitness(request))}}
        finally{Binder.restoreCallingIdentity(identity)}
    }
    override fun query(uri:Uri,projection:Array<out String>?,selection:String?,selectionArgs:Array<out String>?,sortOrder:String?):Cursor?=throw UnsupportedOperationException()
    override fun getType(uri:Uri):String?=null
    override fun insert(uri:Uri,values:ContentValues?):Uri?=throw UnsupportedOperationException()
    override fun delete(uri:Uri,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
    override fun update(uri:Uri,values:ContentValues?,selection:String?,selectionArgs:Array<out String>?):Int=throw UnsupportedOperationException()
}
