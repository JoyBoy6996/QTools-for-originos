package com.qtools.originos

import com.reandroid.apk.ApkBundle
import com.reandroid.apk.ApkModule
import java.io.File
import java.util.zip.ZipFile

/** Strict configuration-only merging. Refuse ambiguous files/resources instead of silently picking one. */
internal object ApkMergeEngine{
 private val dex=Regex("classes([2-9]|[1-9][0-9]+)?\\.dex")
 private fun code(files:List<File>,cancel:()->Unit):Pair<List<String>,Map<String,String>>{
  val dexes=mutableListOf<String>();val libs=HashMap<String,String>()
  for(f in files)for((name,hash) in ApkArchivePolicy.codeHashes(f,cancel)){
   if(dex.matches(name))dexes.add(hash)
   else{val old=libs.putIfAbsent(name,hash);require(old==null||old==hash){"Conflicting executable entry: $name"}}
  }
  return dexes.sorted() to libs
 }
 private fun conflicts(files:List<File>,cancel:()->Unit){
  val seen=HashSet<String>()
  var resourceBytes=0L
  for(f in files)ZipFile(f).use{zip->
   val entries=zip.entries()
   while(entries.hasMoreElements()){
    cancel();val e=entries.nextElement();val n=e.name
    if(e.isDirectory||ApkArchivePolicy.signature(n)||n=="AndroidManifest.xml"||dex.matches(n))continue
    if(n=="resources.arsc"){resourceBytes+=e.size;require(resourceBytes<=64*ApkArchivePolicy.MIB){"Resource table merge budget exceeded"};continue}
    require(seen.add(n)){"Conflicting archive entry: $n"}
   }
  }
 }
 fun merge(files:List<File>,out:File,cancel:()->Unit={}){
  val info=ApkSetValidator.inspect(files,cancel,verify=false)
  require(info.parts.size>1&&info.parts.none{it.feature}){"AntiSplit supports configuration-only sets; preserve splits for feature modules"}
  conflicts(files,cancel);val before=code(files,cancel)
  ApkBundle().use{bundle->
   val ids=HashSet<String>();val names=HashMap<Int,String>()
   for((i,part) in info.parts.withIndex()){
    cancel();val a=ApkModule.loadApkFile(part.file,"part_$i")
    bundle.addModule(a)
    if(i==0)require(a.isBaseModule()){"Base must contain a launcher activity for this merge engine"}
    else{
     val manifest=a.getAndroidManifest()
     val root=checkNotNull(manifest.getManifestElement())
     require(root.iterator().asSequence().filterIsInstance<com.reandroid.arsc.chunk.xml.ResXmlElement>().all{it.getName() in setOf("application","uses-sdk","uses-split")}){"Configuration split has nontrivial manifest entries"}
     val app=manifest.getApplicationElement()
     require(app==null||app.iterator().asSequence().filterIsInstance<com.reandroid.arsc.chunk.xml.ResXmlElement>().none()){"Configuration split has application components"}
    }
    if(a.hasTableBlock())for(resource in a.getTableBlock(false).getResources().asSequence()){
     val identity=resource.getType()+"/"+resource.getName()
     val old=names.putIfAbsent(resource.getResourceId(),identity)
     require(old==null||old==identity){"Conflicting resource identity: $identity"}
     for(entry in resource.iterator(true).asSequence()){
      cancel();if(entry.isNull())continue
      require(ids.add(entry.getResourceId().toString()+":"+entry.getResConfig().toString())){"Overlapping resource configuration: $identity"}
     }
    }
   }
   cancel();val merged=bundle.mergeModules(true)
   try{ApkEditorEngine.write(merged,out)}finally{merged.close()}
  }
  cancel();ApkArchivePolicy.validate(out,true,cancel)
  ApkEditorEngine.open(out){a->val p=ApkSetValidator.read(out,a);require(p.name.isEmpty()&&p.pkg==info.base.pkg&&p.low==info.base.low&&p.high==info.base.high){"Merged identity mismatch"}}
  require(code(listOf(out),cancel)==before){"Merged executable contents do not match inputs"}
 }
}
