package com.qtools.originos

import java.nio.file.Path
import java.nio.file.Paths

/** Deliberately narrower than shell. Never expose private app data, device nodes or daemon credentials. */
internal object FileManagerPolicy{
 const val INTERNAL="/storage/emulated/0"
 const val TEMP="/data/local/tmp"
 const val WORK="/data/local/tmp/qtools-files"
 val quick=listOf(INTERNAL,"$INTERNAL/Android/data","$INTERNAL/Android/obb",TEMP,"/system","/")
 private val system=listOf("/system","/system_ext","/product","/vendor","/odm","/apex")
 fun within(path:String,root:String)=path==root||root=="/"&&path.startsWith("/")||path.startsWith(root+"/")
 fun name(value:String):String{
  require(value.isNotBlank()&&value.length<=255&&value!="."&&value!=".."&&!value.any{it=='/'||it=='\\'||it.code<32||it.code==127}){"Invalid file name"}
  require(!value.startsWith(".qtools-transfer-")){"Reserved file name"}
  return value
 }
 fun normalize(raw:String):Path{
  require(raw.length in 1..2048&&raw.startsWith("/")&&!raw.any{it=='\\'||it.code<32||it.code==127}){"Invalid absolute path"}
  require(raw.split('/').none{it==".."||it=="."}){"Relative path segments are forbidden"}
  return Paths.get(raw).normalize()
 }
 class Scope(val internalRoot:String=INTERNAL,val temp:String=TEMP,private val systemRoots:List<String> = system){
  val work="$temp/qtools-files"
  fun mutable(path:String)=within(path,internalRoot)||within(path,work)
  fun protected(path:String)=path in setOf(internalRoot,temp,work,"$internalRoot/Android","$internalRoot/Android/data","$internalRoot/Android/obb","$internalRoot/Android/media")
  fun canList(path:String)=path=="/"||path==temp||mutable(path)||systemRoots.any{within(path,it)}
  fun canRead(path:String)=mutable(path)||systemRoots.any{within(path,it)}
  fun canChange(path:String)=mutable(path)&&!protected(path)
 }
 private val standard=Scope()
 fun canList(path:String)=standard.canList(path)
 fun canRead(path:String)=standard.canRead(path)
 fun canChange(path:String)=standard.canChange(path)
 fun archiveName(value:String):String{
  require(value.length in 1..2048&&!value.startsWith("/")&&!value.contains('\\')){"Unsafe archive path"}
  val clean=value.removeSuffix("/")
  clean.split('/').forEach{ name(it);require(!it.contains(':')){"Unsafe archive path"} }
  return clean
 }
}
