package com.qtools.originos
import com.reandroid.apk.ApkModule
import com.reandroid.apk.AndroidManifestBlockMerger
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Feature-aware, conflict-checked merge. No forced overwrite or executable rewriting. */
internal object ApkMergeEngine{
 fun isDex(name:String)=ApkDexInspector.isDex(name)
 private fun code(files:List<File>,cancel:()->Unit):Pair<List<String>,Map<String,String>>{
  val dexes=mutableListOf<String>();val libs=HashMap<String,String>()
  for(f in files)for((name,hash) in ApkArchivePolicy.codeHashes(f,cancel)){
   if(isDex(name))dexes.add(hash)
   else{val old=libs.putIfAbsent(name,hash);require(old==null||old==hash){"Conflicting executable entry: $name"}}
  }
  return dexes.sorted() to libs
 }
 private fun fileHashes(files:List<File>,cancel:()->Unit):Map<String,String>{
  val seen=HashMap<String,String>();var resourceBytes=0L
  for(f in files)ZipFile(f).use{zip->
   val entries=zip.entries();val buf=ByteArray(65536)
   while(entries.hasMoreElements()){
    cancel();val e=entries.nextElement();val n=e.name
    if(e.isDirectory||ApkArchivePolicy.signature(n)||n=="AndroidManifest.xml"||isDex(n))continue
    if(n=="resources.arsc"){resourceBytes+=e.size;require(resourceBytes<=64*ApkArchivePolicy.MIB){"Resource table merge budget exceeded"};continue}
    val hash=MessageDigest.getInstance("SHA-256")
    zip.getInputStream(e).use{src->var size=0L;while(true){cancel();val count=src.read(buf);if(count<0)break;if(count==0)continue;size+=count;require(size<=ApkArchivePolicy.MAX_ENTRY);hash.update(buf,0,count)};require(size==e.size)}
    val digest=java.util.Base64.getEncoder().encodeToString(hash.digest())
    val old=seen.putIfAbsent(n,digest);require(old==null||old==digest){"Conflicting archive entry: $n ("+f.name+")"}
   }
  }
  return seen
 }
 private fun resources(modules:List<ApkModule>,cancel:()->Unit):Map<String,String>{
  val ids=HashMap<String,String>();val names=HashMap<Int,String>();var bytes=0L
  for(a in modules)if(a.hasTableBlock())for(resource in a.getTableBlock(false).getResources().asSequence()){
   cancel()
   val identity=resource.getPackageName()+":"+resource.getType()+"/"+resource.getName()
   for(entry in resource.iterator(true).asSequence()){
    cancel();if(entry.isNull())continue
    val old=names.putIfAbsent(resource.getResourceId(),identity)
    require(old==null||old==identity){"Conflicting resource identity: $identity"}
    val key=entry.getResourceId().toString()+":"+entry.getResConfig().toString()
    val digest=java.util.Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(entry.toJson().toString().toByteArray(Charsets.UTF_8)))
    val prev=ids.putIfAbsent(key,identity+":"+digest)
    require(prev==null||prev==identity+":"+digest){"Conflicting resource configuration: $identity / "+entry.getResConfig()}
    if(prev==null)bytes+=key.length+identity.length+digest.length
    require(ids.size<=300000&&bytes<=48*ApkArchivePolicy.MIB){"Resource index exceeds memory budget"}
   }
  }
  return ids
 }
 private fun order(parts:List<ApkSetValidator.Part>):List<ApkSetValidator.Part>{
  val out=mutableListOf<ApkSetValidator.Part>();val seen=HashSet<String>();val byName=parts.associateBy{it.name}
  fun visit(p:ApkSetValidator.Part){if(p.name in seen)return;for(d in (p.dependencies+listOfNotNull(p.configFor?.takeIf{it.isNotEmpty()})).sorted())visit(checkNotNull(byName[d]));seen.add(p.name);out.add(p)}
  visit(parts.single{it.name.isEmpty()});parts.sortedBy{it.name}.forEach(::visit);return out
 }
 /** Read-only independent checks; the real build repeats all checks and output verification. */
 fun diagnose(files:List<File>,scratch:File,cancel:()->Unit,report:ApkDiagnostics){
  val info=report.run("Archive and split dependencies"){ApkSetValidator.inspect(files,cancel,verify=false)}
  if(info==null){report.skip("Merge checks","A valid split topology is required");return}
  report.run("Module count"){require(info.parts.size>1){"Select at least two compatible APK modules"}}
  report.run("Archive payload conflicts"){fileHashes(files,cancel)}
  report.run("Executable payload conflicts"){code(files,cancel)}
  report.run("DEX class definitions"){ApkDexInspector.unique(files,scratch,cancel)}
  val loaded=mutableListOf<Pair<ApkSetValidator.Part,ApkModule>>()
  try{
   val ready=report.run("Load resource and manifest tables"){
    for((i,part) in order(info.parts).withIndex()){
     cancel();val a=ApkModule.loadApkFile(part.file,"diagnostic_$i")
     loaded.add(part to a);a.setLoadDefaultFramework(false)
    }
   }
   if(ready==null){report.skip("Manifest and resources","A module could not be parsed");return}
   val base=loaded.first()
   for(pair in loaded.drop(1)){
    report.run("Manifest: "+pair.first.name){ApkManifestMergePolicy.preflight(listOf(base,pair))}
   }
   report.run("Combined manifest declarations"){ApkManifestMergePolicy.preflight(loaded)}
   report.run("Resource identities and values"){resources(loaded.map{it.second},cancel)}
  }finally{loaded.asReversed().forEach{runCatching{it.second.close()}}}
 }
 fun merge(files:List<File>,out:File,cancel:()->Unit={}){
  val info=ApkSetValidator.inspect(files,cancel,verify=false)
  require(info.parts.size>1){"Select at least two compatible APK modules"}
  val expectedFiles=fileHashes(files,cancel);val before=code(files,cancel)
  ApkDexInspector.unique(files,checkNotNull(out.parentFile),cancel)
  val loaded=mutableListOf<Pair<ApkSetValidator.Part,ApkModule>>()
  val result=ApkModule()
  try{
   result.setLoadDefaultFramework(false)
   for((i,part) in order(info.parts).withIndex()){
    cancel();val a=ApkModule.loadApkFile(part.file,"part_$i");a.setLoadDefaultFramework(false);loaded.add(part to a)
   }
   val manifestExpected=ApkManifestMergePolicy.preflight(loaded)
   val resourcesExpected=resources(loaded.map{it.second},cancel)
   result.merge(loaded.first().second,true)
   val merger=AndroidManifestBlockMerger().initializeBase(result.getAndroidManifest())
   for((_,a) in loaded.drop(1)){cancel();result.merge(a,true);merger.merge(a.getAndroidManifest())}
   merger.getSplitSanitizer().sanitize(result.getAndroidManifest())
   ApkManifestMergePolicy.removeDeliveryMetadata(result)
   result.refreshManifest();result.refreshTable()
   ApkManifestMergePolicy.verify(result,info.base.pkg,manifestExpected)
   ApkEditorEngine.write(result,out)
   cancel();ApkArchivePolicy.validate(out,true,cancel)
   ApkEditorEngine.open(out){a->
    val p=ApkSetValidator.read(out,a);require(p.name.isEmpty()&&p.pkg==info.base.pkg&&p.low==info.base.low&&p.high==info.base.high){"Merged identity mismatch"}
    ApkManifestMergePolicy.verify(a,info.base.pkg,manifestExpected)
    ApkRenameEngine.declaredAuthorities(a)
    if(a.getAndroidManifest().isExtractNativeLibs()==false)ZipFile(out).use{z->require(z.entries().asSequence().filter{it.name.startsWith("lib/")&&it.name.endsWith(".so")}.all{it.method==java.util.zip.ZipEntry.STORED}){"Native libraries must remain uncompressed"}}
    require(resources(listOf(a),cancel)==resourcesExpected){"Merged resource contents do not match inputs"}
   }
   require(fileHashes(listOf(out),cancel)==expectedFiles){"Merged file contents do not match inputs"}
   require(code(listOf(out),cancel)==before){"Merged executable contents do not match inputs"}
  }finally{
   runCatching{result.close()}
   loaded.asReversed().forEach{runCatching{it.second.close()}}
  }
 }
}
