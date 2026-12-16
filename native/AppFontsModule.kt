package com.qtools.originos

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import com.facebook.react.bridge.BaseActivityEventListener
import com.facebook.react.bridge.Promise
import com.facebook.react.bridge.ReactApplicationContext
import com.facebook.react.bridge.ReactContextBaseJavaModule
import com.facebook.react.bridge.ReactMethod
import java.util.concurrent.Executors

class AppFontsModule(private val react:ReactApplicationContext):ReactContextBaseJavaModule(react){
    override fun getName()="QToolsFonts"
    private val worker=Executors.newSingleThreadExecutor()
    private val main=Handler(Looper.getMainLooper())
    private val code=0x6941
    private var picker:Promise?=null
    @Volatile private var closed=false
    private fun submit(p:Promise,work:()->String){
        if(closed){p.reject("FONT","Font service closed");return}
        try{worker.execute{try{check(!closed);p.resolve(work())}catch(e:Exception){p.reject("FONT",e)}catch(e:OutOfMemoryError){p.reject("FONT_MEMORY","Not enough memory to load these fonts",e)}}}
        catch(e:Exception){p.reject("FONT",e)}
    }
    @ReactMethod fun restore(p:Promise)=submit(p){AppFontStore.selection(react,AppFontStore.restore(react))}
    @ReactMethod fun catalog(p:Promise)=submit(p){AppFontStore.catalog(react)}
    @ReactMethod fun select(id:String,p:Promise)=submit(p){AppFontStore.selection(react,AppFontStore.select(react,id))}
    @ReactMethod fun importFonts(p:Promise){
        main.post{
            if(closed||picker!=null){p.reject("FONT","Font picker is busy");return@post}
            try{
                val a=currentActivity?:error("Open QTools first")
                val intent=Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                picker=p;a.startActivityForResult(intent,code)
            }catch(e:Exception){picker=null;p.reject("FONT",e)}
        }
    }
    private val events=object:BaseActivityEventListener(){
        override fun onActivityResult(activity:Activity,requestCode:Int,resultCode:Int,data:Intent?){
            if(requestCode!=code)return
            val p=picker?:return;picker=null
            val uri=data?.data
            if(resultCode!=Activity.RESULT_OK||uri==null){p.resolve(null);return}
            if(uri.scheme!="content"){p.reject("FONT","Select a file through Android storage");return}
            submit(p){
                val name=react.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use{if(it.moveToFirst())it.getString(0)else null}?: "Imported font"
                AppFontStore.importArchive(react,name,checkNotNull(react.contentResolver.openInputStream(uri)){"Selected file unavailable"})
            }
        }
    }
    override fun initialize(){super.initialize();react.addActivityEventListener(events)}
    override fun invalidate(){closed=true;react.removeActivityEventListener(events);main.post{picker?.reject("FONT","Font picker closed");picker=null};worker.shutdown();super.invalidate()}
}
