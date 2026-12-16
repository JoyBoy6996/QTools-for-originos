package com.qtools.originos

import android.content.Context
import android.graphics.Typeface
import android.os.Build
import com.facebook.react.common.assets.ReactFontManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipFile

/** App-private fonts: no shell privilege, no external storage permission, no arbitrary paths. */
internal object AppFontStore {
    private val registered=HashSet<String>()
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_app_fonts",Context.MODE_PRIVATE)
    private fun directory(c:Context)=File(c.noBackupFilesDir,"fonts").apply{mkdirs()}
    private fun file(c:Context,id:String):File{require(AppFontPolicy.isLocal(id));return File(directory(c),id+".font")}
    private fun asset(id:String)=AppFontPolicy.builtinAssets[id]
    private val bundledPdf=HashMap<String,Boolean>()
    @Synchronized private fun canEmbed(c:Context,id:String,path:String):Boolean{
        if(id in AppFontPolicy.previewOnly)return false
        return bundledPdf.getOrPut(id){
            runCatching{c.assets.open(path).use{AppFontPolicy.inspect(readBounded(it,AppFontPolicy.MAX_FONT)).pdfAllowed}}.getOrDefault(false)
        }
    }
    private fun entry(c:Context,id:String):JSONObject?{
        val raw=prefs(c).getString("font:"+id,null)?:return null
        return runCatching{JSONObject(raw)}.getOrNull()
    }
    private fun localIds(c:Context)=prefs(c).all.keys.filter{it.startsWith("font:")}.map{it.removePrefix("font:")}.filter{AppFontPolicy.isLocal(it)}.sorted().take(AppFontPolicy.MAX_FILES)
    fun typeface(c:Context,id:String,forPdf:Boolean=false):Typeface?{
        if(id==AppFontPolicy.SYSTEM)return null
        require(AppFontPolicy.validId(id)){"Unknown font"}
        val bundled=asset(id)
        if(bundled!=null){
            if(forPdf&&!canEmbed(c,id,bundled))return null
            return Typeface.createFromAsset(c.assets,bundled)
        }
        val meta=entry(c,id)?:error("Font is not installed")
        if(forPdf&&!meta.optBoolean("pdfAllowed",false))return null
        val f=file(c,id);require(f.isFile&&f.length() in 1L..AppFontPolicy.MAX_FONT.toLong()){"Imported font unavailable"}
        return if(Build.VERSION.SDK_INT>=26)Typeface.Builder(f).setFallback("sans-serif").build()else Typeface.createFromFile(f)
    }
    @Synchronized fun register(c:Context,id:String){
        if(id==AppFontPolicy.SYSTEM||id in registered)return
        val face=checkNotNull(typeface(c,id))
        ReactFontManager.getInstance().addCustomFont(id,face)
        registered.add(id)
    }
    @Synchronized fun restore(c:Context):String{
        val id=prefs(c).getString("selected",AppFontPolicy.SYSTEM)?:AppFontPolicy.SYSTEM
        return try{require(AppFontPolicy.selectable(id));register(c,id);id}catch(_:Exception){prefs(c).edit().putString("selected",AppFontPolicy.SYSTEM).apply();AppFontPolicy.SYSTEM}
    }
    @Synchronized fun select(c:Context,id:String):String{
        require(AppFontPolicy.selectable(id)){"This font is preview-only because it cannot display ordinary UI text"}
        register(c,id)
        check(prefs(c).edit().putString("selected",id).commit()){"Font preference could not be saved"}
        return id
    }
    fun selection(c:Context,id:String):String {
        val meta=entry(c,id)
        return JSONObject().put("id",id).put("label",AppFontPolicy.builtins[id]?:meta?.optString("label")?: "System Default")
            .put("pdfAllowed",asset(id)?.let{canEmbed(c,id,it)}?:meta?.optBoolean("pdfAllowed",false)?:true).toString()
    }
    @Synchronized fun catalog(c:Context):String{
        val rows=JSONArray().put(JSONObject().put("id",AppFontPolicy.SYSTEM).put("label","System Default").put("pdfAllowed",true).put("builtIn",true))
        for((id,label) in AppFontPolicy.builtins){
            val path=asset(id)?:continue
            if(runCatching{register(c,id)}.isSuccess)rows.put(JSONObject().put("id",id).put("label",label).put("pdfAllowed",canEmbed(c,id,path)).put("builtIn",true).put("previewOnly",id in AppFontPolicy.previewOnly))
        }
        for(id in localIds(c)){
            val meta=entry(c,id)?:continue
            if(runCatching{register(c,id)}.isSuccess)rows.put(meta)
        }
        return rows.toString()
    }
    private fun readBounded(input:InputStream,limit:Int):ByteArray{
        val out=ByteArrayOutputStream();val buf=ByteArray(32768)
        while(true){val n=input.read(buf);if(n<0)break;if(n==0)continue;require(n<=limit-out.size()){"Font or archive exceeds size limit"};out.write(buf,0,n)}
        return out.toByteArray()
    }
    private fun install(c:Context,name:String,bytes:ByteArray):String{
        val info=AppFontPolicy.inspect(bytes);val id=AppFontPolicy.localId(bytes)
        val ids=localIds(c)
        if(id in ids){register(c,id);return AppFontPolicy.label(name)}
        require(ids.size<AppFontPolicy.MAX_FILES){"Imported font limit reached"}
        require(ids.sumOf{file(c,it).length()}+bytes.size<=AppFontPolicy.MAX_TOTAL){"Imported font storage limit reached"}
        val target=file(c,id)
        val temp=File.createTempFile("font-", ".tmp",directory(c))
        try{
            temp.writeBytes(bytes)
            // Ask Android to load the actual file before publishing it.
            Typeface.createFromFile(temp)
            check(temp.renameTo(target)){"Could not store font"}
            val meta=JSONObject().put("id",id).put("label",AppFontPolicy.label(name)).put("pdfAllowed",info.pdfAllowed).put("builtIn",false)
            try{check(prefs(c).edit().putString("font:"+id,meta.toString()).commit()){"Could not save font metadata"};register(c,id)}
            catch(e:Exception){prefs(c).edit().remove("font:"+id).apply();target.delete();throw e}
            return meta.getString("label")
        }finally{temp.delete()}
    }
    @Synchronized fun importArchive(c:Context,displayName:String,input:InputStream):String{
        val imported=JSONArray();val skipped=JSONArray()
        val bytes=input.use{readBounded(it,AppFontPolicy.MAX_ARCHIVE)}
        fun add(name:String,b:ByteArray){
            try{imported.put(install(c,name,b))}
            catch(e:Exception){skipped.put(JSONObject().put("name",AppFontPolicy.label(name)).put("reason",(e.message?:"Unsupported font").take(160)))}
        }
        val zip=bytes.size>=4&&bytes[0]==0x50.toByte()&&bytes[1]==0x4b.toByte()
        if(zip){
            val temp=File.createTempFile("fonts-", ".zip",c.cacheDir)
            try{
                temp.writeBytes(bytes)
                ZipFile(temp).use{z->
                    require(z.size()<=AppFontPolicy.MAX_ENTRIES){"Archive has too many entries"}
                    var total=0
                    val all=z.entries()
                    while(all.hasMoreElements()){
                        val e=all.nextElement()
                        if(e.isDirectory||!AppFontPolicy.isFont(e.name)||e.name.startsWith("__MACOSX/"))continue
                        try{
                            require(e.size in 1L..AppFontPolicy.MAX_FONT.toLong()&&e.size<=AppFontPolicy.MAX_TOTAL-total){"Archive font size exceeds limit"}
                            val b=z.getInputStream(e).use{readBounded(it,minOf(AppFontPolicy.MAX_FONT,AppFontPolicy.MAX_TOTAL-total))}
                            total+=b.size;add(e.name,b)
                        }catch(err:Exception){skipped.put(JSONObject().put("name",AppFontPolicy.label(e.name)).put("reason",(err.message?:"Invalid archive entry").take(160)))}
                    }
                }
            }finally{temp.delete()}
        }else add(displayName,bytes)
        return JSONObject().put("imported",imported).put("skipped",skipped).toString()
    }
}
