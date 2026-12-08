package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/** Container entries never become filesystem paths. OBB data remains separate from APKs. */
internal object ApkSetImporter{
 data class Input(val files:List<File>,val extras:JSONArray,val ignored:Int)
 fun part(dir:File,index:Int)=File(dir,"part-"+index+".apk")
 fun extra(dir:File,index:Int)=File(dir,"extra-"+index+".obb")
 fun unpack(container:File,dir:File,cancel:()->Unit):Input{
  ApkArchivePolicy.validate(container,cancel=cancel,maxArchive=ApkSetValidator.MAX_SET,maxEntry=ApkSetValidator.MAX_SET,maxExpanded=ApkSetValidator.MAX_SET,apk=false)
  val files=mutableListOf<File>();val extras=JSONArray();var ignored=0
  ZipFile(container).use{zip->
   val entries=zip.entries()
   while(entries.hasMoreElements()){
    cancel();val e=entries.nextElement();if(e.isDirectory)continue
    val n=e.name.lowercase(java.util.Locale.ROOT)
    when{
     n.endsWith(".apk")->{
      require(files.size<ApkSetValidator.MAX_PARTS&&e.size in 1L..ApkSetValidator.MAX_PART){"APK part exceeds tested limit"}
      val f=part(dir,files.size);zip.getInputStream(e).use{src->f.outputStream().use{ApkArchivePolicy.copy(src,it,ApkSetValidator.MAX_PART,cancel)}};files.add(f)
     }
     n.endsWith(".obb")->{
      require(extras.length()<16&&e.size>0){"Too many expansion files"}
      val f=extra(dir,extras.length());zip.getInputStream(e).use{src->f.outputStream().use{ApkArchivePolicy.copy(src,it,ApkSetValidator.MAX_SET,cancel)}}
      extras.put(JSONObject().put("name",e.name).put("bytes",f.length()))
     }
     else->ignored++
    }
   }
  }
  require(files.isNotEmpty()){"No readable APKs in container"}
  return Input(files,extras,ignored)
 }
 fun copyFiles(dir:File,inputs:List<()->java.io.InputStream>,cancel:()->Unit):Input{
  require(inputs.size in 1..ApkSetValidator.MAX_PARTS)
  var total=0L
  val files=inputs.mapIndexed{i,open->
   cancel();val f=part(dir,i);open().use{src->f.outputStream().use{out->total+=ApkArchivePolicy.copy(src,out,minOf(ApkSetValidator.MAX_PART,ApkSetValidator.MAX_SET-total),cancel)}}
   require(f.length()>0);f
  }
  return Input(files,JSONArray(),0)
 }
}
