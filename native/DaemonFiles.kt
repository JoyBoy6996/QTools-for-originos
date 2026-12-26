package com.qtools.originos

import org.json.JSONArray
import org.json.JSONObject
import java.io.*
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.Executors
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Authenticated typed filesystem API, with a separate bounded worker for long operations. */
internal class DaemonFiles(private val scope:FileManagerPolicy.Scope=FileManagerPolicy.Scope(),private val stopApp:((String)->Unit)?=null):AutoCloseable{
 private val executor=Executors.newSingleThreadExecutor()
 private val jobs=linkedMapOf<String,Job>()
 @Volatile private var closed=false
 private class Job(val id:String,val kind:String,val sources:List<String>,val dest:String,val query:String,val category:String,val archiveName:String,val packageName:String){
  @Volatile var state="queued";@Volatile var bytes=0L;@Volatile var total=0L
  @Volatile var files=0;@Volatile var message="";@Volatile var paused=false;@Volatile var cancelled=false
  @Volatile var started=0L
  val created=System.currentTimeMillis()
  @Volatile var results:List<JSONObject> = emptyList()
  fun json()=JSONObject().put("id",id).put("kind",kind).put("sources",JSONArray(sources.take(3))).put("sourceCount",sources.size).put("dest",dest).put("state",state).put("bytes",bytes).put("total",total).put("files",files).put("message",message).put("created",created).put("started",started).put("paused",paused)
  fun check(){
   while(paused&&!cancelled&&!Thread.currentThread().isInterrupted)Thread.sleep(100)
   if(cancelled||Thread.currentThread().isInterrupted)throw InterruptedIOException("Cancelled")
  }
 }
 private val nofollow=LinkOption.NOFOLLOW_LINKS
 private val maxNodes=50000
 private val maxBytes=32L*1024*1024*1024
 private fun path(raw:String,write:Boolean=false,listing:Boolean=false):Path{
  val p=FileManagerPolicy.normalize(raw);val s=p.toString()
  require(if(write)scope.canChange(s) else if(listing)scope.canList(s) else scope.canRead(s)){"Access restricted: $s"}
  // Reject links throughout the path. Android's shared storage path is used directly.
  var cursor=p.root
  for(part in p){
   cursor=cursor.resolve(part)
   if(Files.exists(cursor,nofollow))require(!Files.isSymbolicLink(cursor)){"Symbolic links are not followed"}
  }
  return p
 }
 private fun attrs(p:Path)=Files.readAttributes(p,BasicFileAttributes::class.java,nofollow)
 private fun existing(raw:String,write:Boolean=false,listing:Boolean=false):Path=path(raw,write,listing).also{val a=attrs(it);require(a.isDirectory||a.isRegularFile){"Unsupported special file"}}
 private fun directory(raw:String):Path=existing(raw,listing=true).also{require(attrs(it).isDirectory){"Not a directory"}}
 private fun input(p:Path):InputStream=java.nio.channels.Channels.newInputStream(Files.newByteChannel(path(p.toString()),setOf<OpenOption>(StandardOpenOption.READ,nofollow)))
 private fun output(p:Path):OutputStream=java.nio.channels.Channels.newOutputStream(Files.newByteChannel(path(p.toString(),true),setOf<OpenOption>(StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,nofollow)))
 private fun row(p:Path):JSONObject{
  val a=attrs(p);val kind=when{a.isSymbolicLink->"link";a.isDirectory->"folder";a.isRegularFile->"file";else->"special"}
  return JSONObject().put("name",p.fileName?.toString()?:"/").put("path",p.toString()).put("kind",kind).put("bytes",if(a.isRegularFile)a.size()else 0).put("modified",a.lastModifiedTime().toMillis())
   .put("readable",!a.isSymbolicLink&&scope.canRead(p.toString())&&Files.isReadable(p)).put("writable",!a.isSymbolicLink&&scope.canChange(p.toString())&&Files.isWritable(p))
   .put("permissions",runCatching{java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(p,nofollow))}.getOrNull()?:JSONObject.NULL)
 }
 private fun visible(p:Path):Boolean{
  val s=p.toString()
  if(s.length>2048||p.any{it.toString().startsWith(".qtools-transfer-")})return false
  if(p.parent?.toString()==scope.temp)return s==scope.work
  return scope.canList(s)||scope.canRead(s)
 }
 private fun list(a:JSONObject):String{
  val raw=a.getString("path")
  if(raw==scope.temp){
   // Create only a dedicated user workspace, not a general shell scratch directory.
   val w=path(scope.work,listing=true)
   if(!Files.exists(w,nofollow))runCatching{Files.createDirectory(w)}
  }
  val p=directory(raw);val offset=a.optInt("offset");require(offset in 0..maxNodes)
  val rows=ArrayList<Pair<Path,Boolean>>();var scanned=0
  Files.newDirectoryStream(p).use{stream->for(child in stream){
   check(!closed&&!Thread.currentThread().isInterrupted){"Daemon stopping"}
   require(++scanned<=maxNodes){"Directory exceeds listing budget"}
   if(visible(child))try{rows.add(child to attrs(child).isDirectory)}catch(_:IOException){}
  }}
  rows.sortWith(compareBy<Pair<Path,Boolean>>{!it.second}.thenBy{it.first.fileName.toString().lowercase(java.util.Locale.ROOT)}.thenBy{it.first.fileName.toString()})
  val slice=rows.drop(offset).take(200);val page=slice.mapNotNull{(child,_)->try{row(child)}catch(_:IOException){null}}
  return JSONObject().put("path",p.toString()).put("rows",JSONArray(page)).put("next",if(offset+slice.size<rows.size)offset+slice.size else -1).put("count",rows.size)
   .put("total",File(scope.internalRoot).totalSpace).put("free",File(scope.internalRoot).usableSpace).toString()
 }
 private fun fingerprint(p:Path):String{
  val a=attrs(p);return a.size().toString()+":"+a.lastModifiedTime().toMillis()+":"+a.fileKey()
 }
 private fun chunk(a:JSONObject):String{
  val p=existing(a.getString("path"));require(attrs(p).isRegularFile)
  val mark=fingerprint(p);require(a.optString("fingerprint").isEmpty()||a.getString("fingerprint")==mark){"File changed"}
  val size=attrs(p).size();val offset=a.getLong("offset");require(offset in 0..size)
  val length=a.optInt("length",1024*1024);require(length in 0..1024*1024){"Invalid read length"}
  val data=ByteArray(minOf(length.toLong(),size-offset).toInt())
  Files.newByteChannel(p,setOf<OpenOption>(StandardOpenOption.READ,nofollow)).use{ch->
   ch.position(offset);val b=java.nio.ByteBuffer.wrap(data)
   while(b.hasRemaining())require(ch.read(b)>0){"File changed during read"}
  }
  require(fingerprint(p)==mark){"File changed during read"}
  return JSONObject().put("size",size).put("fingerprint",mark).put("data",java.util.Base64.getEncoder().encodeToString(data)).toString()
 }
 private fun sources(a:JSONObject):List<String>{
  val arr=a.getJSONArray("sources");require(arr.length() in 1..100)
  val paths=(0 until arr.length()).map{FileManagerPolicy.normalize(arr.getString(it)).toString()}
  require(paths.sumOf{it.length}<=12000){"Selection exceeds request budget"}
  require(paths.distinct().size==paths.size&&paths.none{x->paths.any{y->x!=y&&FileManagerPolicy.within(x,y)}}){"Overlapping selection"}
  return paths
 }
 @Synchronized private fun enqueue(a:JSONObject):String{
  check(!closed);val kind=a.getString("kind")
  require(kind in setOf("copy","move","delete","zip","extract","hash","search","size","appBackup","appRestore"))
  val sources=sources(a);val dest=a.optString("dest")
  if(kind in setOf("delete","move","appBackup","appRestore"))require(a.optBoolean("consent")){"Explicit confirmation required"}
  require(jobs.values.count{it.state in setOf("queued","running")}<8){"Transfer queue full"}
  while(jobs.size>=40){val old=jobs.entries.firstOrNull{it.value.state !in setOf("queued","running")}?:error("Transfer history full");jobs.remove(old.key)}
  val query=a.optString("query");val category=a.optString("category","All");require(query.length<=128&&category in setOf("All","Images","Videos","APKs","Archives"))
  val archiveName=a.optString("archiveName");if(archiveName.isNotEmpty()){require(kind=="extract"||kind=="zip"&&archiveName.endsWith(".zip",true));FileManagerPolicy.name(archiveName)}
  val id=UUID.randomUUID().toString()
  val pkg=if(kind in setOf("appBackup","appRestore"))AppDataArchive.packageName(a.getString("packageName")) else ""
  if(kind=="appBackup")require(sources==listOf(scope.internalRoot)){"Invalid backup selection"}
  if(kind=="appRestore")require(sources.size==1){"Select one app data archive"}
  val j=Job(id,kind,sources,dest,query,category,archiveName,pkg);jobs[j.id]=j
  executor.execute{runJob(j)}
  return j.json().toString()
 }
 private fun runJob(j:Job){
  j.started=System.currentTimeMillis();j.state="running"
  try{
   j.check()
   if(j.kind=="appBackup"||j.kind=="appRestore"){
    appArchive(j)
    j.state="completed"
    return
   }
   val sources=j.sources.map{existing(it,write=j.kind in setOf("move","delete"))}
   if(j.kind=="search"||j.kind=="size"){
    require(sources.size==1);scan(sources.single(),j)
   }else if(j.kind=="hash"){
    require(sources.size==1&&attrs(sources.single()).isRegularFile)
    val p=sources.single();j.total=attrs(p).size();val before=fingerprint(p)
    val sha=MessageDigest.getInstance("SHA-256");val md5=MessageDigest.getInstance("MD5")
    input(p).use{src->stream(src,null,j,listOf(sha,md5))}
    require(fingerprint(p)==before){"File changed during checksum"}
    j.message="SHA-256: "+hex(sha.digest())+"\nMD5: "+hex(md5.digest())
   }else if(j.kind=="delete"){
    for(p in sources)inventory(p,j)
    for(p in sources)deleteTree(p,j)
   }else{
    val dest=directory(j.dest);require(scope.mutable(dest.toString())){"Destination is read-only"}
    if(j.kind=="copy"||j.kind=="move"){
     val targets=sources.map{p->path(dest.resolve(p.fileName).toString(),true)}
     require(targets.distinct().size==targets.size)
     for((p,t) in sources.zip(targets)){
      require(!FileManagerPolicy.within(t.toString(),p.toString())&&!Files.exists(t,nofollow)){"Destination exists or is inside source: "+t}
      inventory(p,j)
     }
     for((p,t) in sources.zip(targets)){
      j.check()
      // Moves use same-filesystem rename only, not a destructive copy/delete fallback.
      if(j.kind=="move"){j.check();path(p.toString(),true);require(Files.getFileStore(p)==Files.getFileStore(dest)){"Cross-filesystem move unsupported; copy then delete manually"};publish(p,t)}
      else{
       val stage=stagingDirectory(dest);val payload=stage.resolve("payload")
       try{copyTree(p,payload,j);j.check();publish(payload,t)}finally{clean(stage)}
      }
     }
    }else if(j.kind=="zip"){
     val t=path(dest.resolve(FileManagerPolicy.name(j.archiveName.ifBlank{"QTools-"+j.id+".zip"})).toString(),true)
     require(!Files.exists(t,nofollow)){"Archive destination exists"}
     require(sources.map{it.fileName.toString()}.distinct().size==sources.size){"Duplicate archive root name"}
     for(p in sources){require(!FileManagerPolicy.within(dest.toString(),p.toString())){"Destination inside source"};inventory(p,j)}
     val stage=stagingDirectory(dest);val payload=stage.resolve("payload")
     try{ZipOutputStream(output(payload)).use{z->for(p in sources)zipTree(p,p.fileName.toString(),z,j)};j.check();publish(payload,t);j.message=t.toString()}finally{clean(stage)}
    }else if(j.kind=="extract"){
     require(sources.size==1&&attrs(sources.single()).isRegularFile)
     val source=sources.single();val t=path(dest.resolve(FileManagerPolicy.name(j.archiveName.ifBlank{source.fileName.toString().substringBeforeLast('.')+"-extracted"})).toString(),true)
     require(!Files.exists(t,nofollow)){"Destination exists"}
     val stage=stagingDirectory(dest);val payload=stage.resolve("payload")
     try{Files.createDirectory(payload);extract(source,payload,j);j.check();publish(payload,t);j.message=t.toString()}finally{clean(stage)}
    }
   }
   j.state="completed"
  }catch(e:Exception){j.message=(e.message?:e.javaClass.simpleName).take(1000);j.state=if(j.cancelled||e is InterruptedIOException||e is InterruptedException)"cancelled" else "failed"}
 }
 /** Compatible external data/OBB archive; no private app data or system package writes. */
 private fun appArchive(j:Job){
  val pkg=j.packageName
  val stopper=stopApp?:error("App data archive unavailable")
  fun target(key:String):Path=path("${scope.internalRoot}/Android/$key/$pkg",true)
  val sections=listOf("data","obb")
  if(j.kind=="appBackup"){
   val dest=directory(j.dest);require(scope.mutable(dest.toString())){"Choose writable storage"}
   val present=sections.filter{key->Files.exists(target(key),nofollow)}
   require(present.isNotEmpty()){"No accessible external data or OBB for this package"}
   for(key in present){val t=target(key);require(attrs(t).isDirectory&&!FileManagerPolicy.within(dest.toString(),t.toString())){"Choose a backup destination outside the app's data"}}
   stopper(pkg);j.check()
   for(key in present)inventory(target(key),j)
   val result=path(dest.resolve(AppDataArchive.fileName(pkg)).toString(),true)
   require(!Files.exists(result,nofollow)){"Backup already exists"}
   val stage=stagingDirectory(dest);val payload=stage.resolve("payload")
   try{
    ZipOutputStream(output(payload)).use{zip->
     AppDataArchive.writeManifest(zip,pkg,present)
     for(key in present)zipTree(target(key),key,zip,j)
    }
    j.check();publish(payload,result);j.message="Backup: "+result.toString()
   }finally{clean(stage)}
   return
  }
  val source=existing(j.sources.single());require(attrs(source).isRegularFile){"Select a ZIP archive"}
  val archiveMark=fingerprint(source)
  val manifest=AppDataArchive.readManifest(source.toFile())
  require(fingerprint(source)==archiveMark){"Archive changed during manifest check"}
  require(manifest.packageName==pkg){"Archive belongs to ${manifest.packageName}, not $pkg"}
  val stage=stagingDirectory(directory(scope.internalRoot))
  val payload=stage.resolve("payload")
  // Keep prior sections beside the original in Android/data or Android/obb.
  // Never delete the previous data automatically, even after a successful restore.
  val old=linkedMapOf<Path,Path>()
  val installed=mutableListOf<Pair<Path,Path>>()
  try{
   Files.createDirectory(payload);extract(source,payload,j);j.check()
   require(fingerprint(source)==archiveMark){"Archive changed before restore"}
   val extractedManifest=payload.resolve(AppDataArchive.MANIFEST)
   require(attrs(extractedManifest).isRegularFile&&attrs(extractedManifest).size() in 1L..65536L){"Invalid staged manifest"}
   require(AppDataArchive.parseManifest(String(Files.readAllBytes(extractedManifest),Charsets.UTF_8))==manifest){"Staged manifest differs"}
   val actual=Files.newDirectoryStream(payload).use{it.map{p->p.fileName.toString()}.toSet()}
   require(actual==manifest.sections.toSet()+AppDataArchive.MANIFEST){"Archive does not match manifest"}
   for(key in manifest.sections){
    val t=target(key);require(attrs(payload.resolve(key)).isDirectory){"Invalid section: $key"}
    require(attrs(t.parent).isDirectory){"Missing Android storage directory"}
    require(Files.getFileStore(payload)==Files.getFileStore(t.parent)){"Restore requires a same-filesystem staging area"}
    require(!FileManagerPolicy.within(source.toString(),t.toString())){"Move the backup outside the app data first"}
    if(Files.exists(t,nofollow))require(attrs(t).isDirectory){"Target is not a directory"}
   }
   stopper(pkg);j.check()
   for(key in manifest.sections){
    val t=target(key)
    if(Files.exists(t,nofollow)){
     val backup=path(t.resolveSibling(t.fileName.toString()+".qtools-restore-"+j.id).toString(),true)
     publish(t,backup);old[t]=backup
    }
   }
   // Do not interrupt the short publication/rollback sequence between directory renames.
   for(key in manifest.sections){
    val t=target(key);val from=payload.resolve(key)
    publish(from,t);installed.add(t to from)
   }
   j.message=if(old.isEmpty())"App data restored" else "Restored. Prior data retained at "+old.values.joinToString()
  }catch(e:Exception){
   var rollbackFailed=false
   for((t,from) in installed.asReversed())if(!runCatching{publish(t,from)}.isSuccess)rollbackFailed=true
   for((t,backup) in old.entries.toList().asReversed())if(!runCatching{publish(backup,t)}.isSuccess)rollbackFailed=true
   if(rollbackFailed)throw IOException("Restore rollback incomplete. Prior data retained at "+old.values.joinToString(),e)
   throw e
  }finally{clean(stage)}
 }
 private fun scan(root:Path,j:Job){
  val found=mutableListOf<JSONObject>();var skipped=0;var truncated=false
  fun match(p:Path):Boolean{
   val n=p.fileName?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty();val ext=n.substringAfterLast('.',"")
   val type=when(j.category){"Images"->ext in setOf("png","jpg","jpeg","webp","gif","bmp","heic");"Videos"->ext in setOf("mp4","mkv","webm","mov","avi","3gp");"APKs"->ext in setOf("apk","apks","apkm","xapk");"Archives"->ext in setOf("zip","rar","7z","tar","gz","apks","xapk","apkm");else->true}
   return type&&n.contains(j.query.lowercase(java.util.Locale.ROOT))
  }
  Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   private fun inspect(p:Path,a:BasicFileAttributes):Boolean{
    j.check();if(++j.files>maxNodes){truncated=true;return false}
    if(a.isRegularFile){j.total+=a.size();if(j.total>maxBytes){truncated=true;return false}}
    if(j.kind=="search"&&p!=root&&(a.isRegularFile||a.isDirectory&&j.category=="All")&&visible(p)&&match(p)){
     if(found.size<200)found.add(row(p))else truncated=true
    }
    return true
   }
   override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{
    if(!scope.canRead(dir.toString())||dir!=root&&!visible(dir)){skipped++;return FileVisitResult.SKIP_SUBTREE}
    return if(inspect(dir,attrs))FileVisitResult.CONTINUE else FileVisitResult.TERMINATE
   }
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
    if(!attrs.isRegularFile||!visible(file)){skipped++;return FileVisitResult.CONTINUE}
    return if(inspect(file,attrs))FileVisitResult.CONTINUE else FileVisitResult.TERMINATE
   }
   override fun visitFileFailed(file:Path,exc:IOException):FileVisitResult{j.check();skipped++;return FileVisitResult.CONTINUE}
  })
  j.results=found;j.message=(if(j.kind=="search")found.size.toString()+" matches" else j.files.toString()+" entries · "+j.total+" bytes")+(if(truncated)" · scan/result limit reached"else "")+(if(skipped>0)" · "+skipped+" inaccessible or special entries skipped"else "")
 }
 private fun hex(b:ByteArray)=b.joinToString(""){"%02x".format(it.toInt() and 255)}
 private fun stagingDirectory(dir:Path)=path(dir.resolve(".qtools-transfer-"+UUID.randomUUID()).toString(),true).also{Files.createDirectory(it)}
 private fun publish(stage:Path,target:Path){path(target.toString(),true);require(!Files.exists(target,nofollow)){"Destination already exists"};Files.move(stage,target)}
 private fun stream(src:InputStream,dest:OutputStream?,j:Job,hashes:List<MessageDigest> = emptyList()):Long{
  val buf=ByteArray(65536);var count=0L
  while(true){j.check();val n=src.read(buf);if(n<0)break;if(n==0)continue
   count+=n;j.bytes+=n;require(j.bytes<=maxBytes){"Transfer byte budget exceeded"}
   dest?.write(buf,0,n);hashes.forEach{it.update(buf,0,n)}
  }
  return count
 }
 private fun inventory(root:Path,j:Job){
  Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   private fun add(p:Path,a:BasicFileAttributes){j.check();path(p.toString());require(visible(p)){"Source contains reserved or inaccessible path"};require(++j.files<=maxNodes){"File count budget exceeded"};require(a.isDirectory||a.isRegularFile){"Links and special files are unsupported"};if(a.isRegularFile){j.total+=a.size();require(j.total<=maxBytes){"Transfer byte budget exceeded"}}}
   override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{add(dir,attrs);return FileVisitResult.CONTINUE}
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{add(file,attrs);return FileVisitResult.CONTINUE}
  })
 }
 private fun copyTree(root:Path,target:Path,j:Job){
  Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{j.check();path(dir.toString());Files.createDirectory(path(target.resolve(root.relativize(dir)).toString(),true));return FileVisitResult.CONTINUE}
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{
    j.check();require(attrs.isRegularFile);val mark=fingerprint(file);val to=target.resolve(root.relativize(file));val digest=MessageDigest.getInstance("SHA-256")
    input(file).use{src->output(to).use{dest->require(stream(src,dest,j,listOf(digest))==attrs.size()){"Source size changed"}}}
    val expected=digest.digest();val check=MessageDigest.getInstance("SHA-256")
    input(to).use{src->val b=ByteArray(65536);while(true){j.check();val n=src.read(b);if(n<0)break;if(n>0)check.update(b,0,n)}}
    require(fingerprint(file)==mark&&MessageDigest.isEqual(expected,check.digest())){"Copy verification failed"}
    return FileVisitResult.CONTINUE
   }
  })
 }
 private fun deleteTree(root:Path,j:Job){
  Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{j.check();require(attrs.isRegularFile);Files.delete(path(file.toString(),true));return FileVisitResult.CONTINUE}
   override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{j.check();path(dir.toString(),true);require(visible(dir)){"Reserved path in delete tree"};return FileVisitResult.CONTINUE}
   override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult{if(exc!=null)throw exc;j.check();Files.delete(path(dir.toString(),true));return FileVisitResult.CONTINUE}
  })
 }
 private fun clean(root:Path){
  if(!Files.exists(root,nofollow))return
  // Never follow links during cleanup, and only delete our own staging tree.
  runCatching{Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{Files.deleteIfExists(file);return FileVisitResult.CONTINUE}
   override fun postVisitDirectory(dir:Path,exc:IOException?):FileVisitResult{Files.deleteIfExists(dir);return FileVisitResult.CONTINUE}
  })}
 }
 private fun zipTree(root:Path,name:String,z:ZipOutputStream,j:Job){
  Files.walkFileTree(root,object:SimpleFileVisitor<Path>(){
   private fun entry(p:Path)=name+(if(p==root)"" else "/"+root.relativize(p).toString())
   override fun preVisitDirectory(dir:Path,attrs:BasicFileAttributes):FileVisitResult{j.check();path(dir.toString());z.putNextEntry(ZipEntry(FileManagerPolicy.archiveName(entry(dir))+"/"));z.closeEntry();return FileVisitResult.CONTINUE}
   override fun visitFile(file:Path,attrs:BasicFileAttributes):FileVisitResult{j.check();require(attrs.isRegularFile);val mark=fingerprint(file);z.putNextEntry(ZipEntry(FileManagerPolicy.archiveName(entry(file))));input(file).use{require(stream(it,z,j)==attrs.size())};z.closeEntry();require(fingerprint(file)==mark){"Source changed"};return FileVisitResult.CONTINUE}
  })
 }
 private fun extract(source:Path,stage:Path,j:Job){
  val mark=fingerprint(source)
  ZipFile(source.toFile()).use{z->
   val seen=HashSet<String>();val all=z.entries()
   while(all.hasMoreElements()){
    j.check();val e=all.nextElement();val n=FileManagerPolicy.archiveName(e.name)
    require(seen.add(n)&&seen.size<=maxNodes&&e.size>=0){"Invalid or duplicate ZIP entry"}
    if(!e.isDirectory){j.total+=e.size;require(j.total<=maxBytes){"Expanded archive exceeds limit"}}
   }
   val entries=z.entries()
   while(entries.hasMoreElements()){
    j.check();val e=entries.nextElement();val t=path(stage.resolve(FileManagerPolicy.archiveName(e.name)).toString(),true)
    require(t.startsWith(stage))
    if(e.isDirectory)Files.createDirectories(t)else{
     Files.createDirectories(t.parent);val crc=java.util.zip.CRC32()
     val before=j.bytes
     z.getInputStream(e).use{src->output(t).use{out->
      val b=ByteArray(65536);var count=0L
      while(true){j.check();val n=src.read(b);if(n<0)break;if(n==0)continue;count+=n;j.bytes+=n;require(count<=e.size&&j.bytes<=maxBytes);crc.update(b,0,n);out.write(b,0,n)}
     }}
     require(j.bytes-before==e.size&&crc.value==e.crc){"ZIP entry integrity failed"}
    }
   }
  }
  require(fingerprint(source)==mark){"Archive changed during extraction"}
 }
 @Synchronized private fun control(a:JSONObject):String{
  val j=jobs[a.getString("id")]?:error("Transfer unavailable")
  when(a.getString("action")){
   "pause"->if(j.state in setOf("queued","running"))j.paused=true
   "resume"->j.paused=false
   "cancel"->{if(j.state in setOf("queued","running")){j.cancelled=true;j.paused=false}}
   else->error("Invalid transfer action")
  }
  return j.json().toString()
 }
 @Synchronized fun requireIdleForHandover(){idle()}
 private fun idle(){synchronized(this){check(jobs.values.none{it.state in setOf("queued","running")}){"Finish active transfers before editing files"}}}
 private fun create(a:JSONObject):String{
  idle()
  val p=directory(a.getString("path"));val t=path(p.resolve(FileManagerPolicy.name(a.getString("name"))).toString(),true)
  if(a.getBoolean("folder"))Files.createDirectory(t)else output(t).close()
  return row(t).toString()
 }
 private fun rename(a:JSONObject):String{
  idle()
  val p=existing(a.getString("path"),true);val t=path(p.resolveSibling(FileManagerPolicy.name(a.getString("name"))).toString(),true)
  if(p==t)return row(p).toString()
  require(!Files.exists(t,nofollow)){"Destination exists"};Files.move(p,t);return row(t).toString()
 }
 private fun text(a:JSONObject):String{
  val p=existing(a.getString("path"));val mark=fingerprint(p);require(attrs(p).isRegularFile&&attrs(p).size()<=32768){"Text preview limit: 0.032768 MB"}
  val bytes=input(p).use{src->val out=ByteArrayOutputStream();val b=ByteArray(4096);while(true){val n=src.read(b);if(n<0)break;require(out.size()+n<=32768){"Text file grew beyond limit"};out.write(b,0,n)};out.toByteArray()};require(fingerprint(p)==mark)
  val value=Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
  require(!value.contains('\u0000')){"Not a text file"}
  return JSONObject().put("text",value).put("fingerprint",mark).toString()
 }
 private fun save(a:JSONObject):String{
  idle()
  val p=existing(a.getString("path"),true);require(attrs(p).isRegularFile&&attrs(p).size()<=32768)
  val data=a.getString("text").toByteArray(Charsets.UTF_8);require(data.size<=32768&&!a.getString("text").contains('\u0000'))
  val stage=stagingDirectory(p.parent);val payload=stage.resolve("payload")
  try{output(payload).use{it.write(data)};require(fingerprint(p)==a.getString("fingerprint")){"File changed; reopen it before saving"}
   runCatching{Files.setPosixFilePermissions(payload,Files.getPosixFilePermissions(p,nofollow))}
   path(p.toString(),true);Files.move(payload,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
   return row(p).toString()
  }finally{clean(stage)}
 }
 @Synchronized fun dispatch(op:String,a:JSONObject):String{
  check(!closed)
  // Internal staging files are never addressable by external requests.
  for(key in listOf("path","dest"))if(a.has(key))require(a.getString(key).split('/').none{it.startsWith(".qtools-transfer-")}){"Reserved transfer path"}
  if(a.has("sources")){val paths=a.getJSONArray("sources");for(i in 0 until paths.length())require(paths.getString(i).split('/').none{it.startsWith(".qtools-transfer-")}){"Reserved transfer path"}}
  return when(op){
   "file.list"->list(a)
   "file.stat"->{val p=existing(a.getString("path"),listing=true);row(p).also{if(attrs(p).isRegularFile)it.put("fingerprint",fingerprint(p))}.toString()}
   "file.chunk"->chunk(a)
   "file.create"->create(a)
   "file.rename"->rename(a)
   "file.text"->text(a)
   "file.save"->save(a)
   "file.enqueue"->enqueue(a)
   "file.jobs"->synchronized(this){JSONArray(jobs.values.map{it.json()}).toString()}
   "file.result"->synchronized(this){val j=jobs[a.getString("id")]?:error("Job unavailable");require(j.state=="completed"&&j.kind=="search");JSONObject().put("rows",JSONArray(j.results)).put("message",j.message).toString()}
   "file.clear"->{jobs.entries.removeAll{it.value.state !in setOf("queued","running")};JSONArray(jobs.values.map{it.json()}).toString()}
   "file.control"->control(a)
   else->error("Unsupported file operation")
  }
 }
 override fun close(){closed=true;synchronized(this){jobs.values.forEach{it.cancelled=true;it.paused=false}};executor.shutdownNow()}
}
