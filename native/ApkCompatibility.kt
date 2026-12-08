package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal object ApkCompatibility{
 fun rename(old:String,original:String,new:String,results:List<ApkRenameEngine.Result>,files:List<File>,cancel:()->Unit):String{
  val authorities=results.flatMap{it.authorities}.distinct()
  val permissions=results.flatMap{it.permissions}.distinct()
  val warnings=results.flatMap{it.warnings}.distinct().toMutableList()
  val needles=(authorities+permissions).map{it.substringBefore(" → ")}.flatMap{it.split(';')}+listOf(old,original)
  val scan=ApkReferenceScanner.scan(files,needles,cancel)
  if(scan.hits.isNotEmpty())warnings.add("Executable byte matches are hints only; runtime package strings are not rewritten.")
  if(scan.truncated)warnings.add("Reference scan reached its budget; additional references may exist.")
  return JSONObject().put("status","warnings").put("title","Rename compatibility")
   .put("from",old).put("to",new).put("authorities",JSONArray(authorities.take(100))).put("permissions",JSONArray(permissions.take(100)))
   .put("warnings",JSONArray(warnings.take(100))).put("hits",JSONArray(scan.hits)).toString()
 }
 fun mergeSuccess(bytes:Long,modules:Int)=JSONObject().put("status","warnings").put("title","Merge compatibility")
  .put("warnings",JSONArray(listOf("Unsigned dry-run passed for "+modules+" APKs ("+bytes+" output bytes).","Signing, Android installation and runtime behavior still require verification."))).toString()
}
