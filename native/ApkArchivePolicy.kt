package com.qtools.originos

import java.io.*
import java.util.zip.CRC32
import java.util.zip.ZipFile

internal object ApkArchivePolicy {
 const val MIB=1024L*1024
 const val MAX_APK=1024*MIB
 const val MAX_EXPANDED=2048*MIB
 const val MAX_ENTRY=512*MIB
 const val MAX_BINARY=16*MIB
 const val MAX_BLOB=16*MIB
 const val MAX_ENTRIES=20000
 fun path(n:String)=n.removeSuffix("/").isNotEmpty()&&n.length<=512&&!n.startsWith("/")&&!n.contains('\\')&&
  !n.any{it.code<32||it.code==127}&&n.removeSuffix("/").split('/').all{it.isNotEmpty()&&it!="."&&it!=".."&&!it.contains(':')}
 fun asset(n:String)=path(n)&&n.startsWith("assets/")&&!n.endsWith("/")&&n.substringAfterLast('.',"").lowercase() in setOf("txt","json","xml","csv","png","jpg","jpeg","webp","properties")
 fun image(n:String)=path(n)&&n.startsWith("res/")&&!n.endsWith(".9.png",true)&&n.substringAfterLast('.',"").lowercase() in setOf("png","jpg","jpeg","webp")
 fun xml(n:String)=path(n)&&n.startsWith("res/")&&n.endsWith(".xml")
 fun signature(n:String):Boolean{
  val s=n.uppercase(java.util.Locale.ROOT)
  return s=="STAMP-CERT-SHA256"||(s.startsWith("META-INF/")&&!s.removePrefix("META-INF/").contains('/')&&(s.endsWith(".SF")||s.endsWith(".RSA")||s.endsWith(".DSA")||s.endsWith(".EC")||s=="META-INF/MANIFEST.MF"||s.startsWith("META-INF/SIG-")))
 }
 fun storageLimit(dir:File,requested:Long):Long{
  val limit=minOf(requested,dir.usableSpace-64*MIB)
  require(limit>0){"Insufficient free storage"};return limit
 }
 fun copy(input:InputStream,out:OutputStream,limit:Long,cancel:()->Unit={}):Long{
  require(limit>=0){"Invalid copy limit"}
  val b=ByteArray(65536);var count=0L
  while(true){cancel();val n=input.read(b);if(n<0)break;if(n==0){val one=input.read();if(one<0)break;require(++count<=limit){"File exceeds limit"};out.write(one);continue};count+=n;require(count<=limit){"File exceeds limit"};out.write(b,0,n)}
  return count
 }
 private fun RandomAccessFile.u16()=readUnsignedByte() or (readUnsignedByte() shl 8)
 private fun RandomAccessFile.u32()=u16().toLong() or (u16().toLong() shl 16)
 fun structure(file:File,aligned:Boolean=false,maxArchive:Long=MAX_APK,maxEntry:Long=MAX_ENTRY,apk:Boolean=true,cancel:()->Unit={}){
  require(file.length() in 22L..maxArchive){"Unsupported APK size"}
  RandomAccessFile(file,"r").use{r->
   val end=r.length();val min=(end-65557).coerceAtLeast(0);var at=end-22;var eocd=-1L
   while(at>=min){r.seek(at);if(r.u32()==0x06054b50L){r.seek(at+20);if(at+22+r.u16()==end){eocd=at;break}};at--}
   require(eocd>=0){"Invalid ZIP end record"};r.seek(eocd+4);require(r.u16()==0&&r.u16()==0){"Multi-disk ZIP unsupported"}
   val diskCount=r.u16();val count=r.u16();val cdSize=r.u32();val cd=r.u32()
   require(count==diskCount&&count in 1..MAX_ENTRIES&&cd+cdSize==eocd){"ZIP64 or malformed central directory"}
   var next=cd;val ranges=ArrayList<Pair<Long,Long>>();val names=HashSet<String>()
   val regularFiles=HashSet<String>()
   repeat(count){
    cancel();require(next+46<=eocd);r.seek(next);require(r.u32()==0x02014b50L);r.seek(next+8);val flags=r.u16();val method=r.u16()
    require(flags and 1==0&&method in setOf(0,8)){"Unsupported ZIP encryption or compression"}
    r.seek(next+16);val expectedCrc=r.u32();val compressed=r.u32();val expanded=r.u32();val nameLen=r.u16();val extra=r.u16();val comment=r.u16()
    require(r.u16()==0);r.seek(next+42);val local=r.u32()
    require(nameLen in 1..2048&&next+46+nameLen+extra+comment<=eocd)
    val raw=ByteArray(nameLen);r.readFully(raw);val name=Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString()
    require(path(name)&&names.add(name.removeSuffix("/"))){"Unsafe or duplicate ZIP entry"}
    if(!name.endsWith("/"))regularFiles.add(name)
    require(expanded<=maxEntry&&compressed<=maxArchive&&(method!=0||compressed==expanded))
    require(local+30<=cd);r.seek(local);require(r.u32()==0x04034b50L);r.seek(local+6);require(r.u16()==flags&&r.u16()==method){"ZIP header mismatch"}
    r.seek(local+14);val localCrc=r.u32();val localCompressed=r.u32();val localExpanded=r.u32()
    val descriptor=flags and 8!=0
    if(!descriptor)require(localCrc==expectedCrc&&localCompressed==compressed&&localExpanded==expanded){"Local ZIP size or CRC mismatch"}
    else require((localCrc==0L||localCrc==expectedCrc)&&(localCompressed==0L||localCompressed==compressed)&&(localExpanded==0L||localExpanded==expanded)){"Invalid local descriptor metadata"}
    r.seek(local+26);val localName=r.u16();val localExtra=r.u16();require(localName==nameLen)
    val localRaw=ByteArray(localName);r.readFully(localRaw);require(raw.contentEquals(localRaw))
    val offset=local+30+localName+localExtra;require(offset+compressed<=cd)
    if(aligned&&method==0&&!name.endsWith("/")){
     val align=if(name.startsWith("lib/")&&name.endsWith(".so"))16384 else 4
     require(offset%align==0L){"Final APK alignment failed: "+name.take(100)}
    }
    var entryEnd=offset+compressed
    if(descriptor){
     fun descriptorMatches(at:Long):Boolean{
      if(at+12>cd)return false
      r.seek(at);return r.u32()==expectedCrc&&r.u32()==compressed&&r.u32()==expanded
     }
     r.seek(entryEnd)
     val signed=entryEnd+16<=cd&&r.u32()==0x08074b50L&&descriptorMatches(entryEnd+4)
     val unsigned=descriptorMatches(entryEnd)
     require(signed.xor(unsigned)){"Missing or ambiguous ZIP descriptor"}
     entryEnd+=if(signed)16 else 12
    }
    ranges.add(local to entryEnd);next+=46+nameLen+extra+comment
   }
   for(name in names){cancel();var slash=name.indexOf('/');while(slash>=0){require(name.substring(0,slash) !in regularFiles){"ZIP file/directory collision: "+name.take(120)};slash=name.indexOf('/',slash+1)}}
   require(next==eocd&&(!apk||"AndroidManifest.xml" in regularFiles)){"Not a standalone APK"}
   require(ranges.sortedBy{it.first}.zipWithNext().all{(a,b)->a.second<=b.first}){"Overlapping ZIP entries"}
  }
 }
 fun validate(file:File,aligned:Boolean=false,cancel:()->Unit={},maxArchive:Long=MAX_APK,maxEntry:Long=MAX_ENTRY,maxExpanded:Long=MAX_EXPANDED,apk:Boolean=true):Long{
  structure(file,aligned,maxArchive,maxEntry,apk,cancel)
  return ZipFile(file).use{zip->
   var total=0L;val entries=zip.entries();val b=ByteArray(65536);val seen=HashSet<String>()
   while(entries.hasMoreElements()){
    cancel();val e=entries.nextElement();require(e.size in 0L..maxEntry&&path(e.name)&&seen.add(e.name.removeSuffix("/"))&&seen.size<=MAX_ENTRIES)
    if(apk&&(e.name=="AndroidManifest.xml"||e.name=="resources.arsc"||xml(e.name)))require(e.size<=MAX_BINARY){"Binary resource too large"}
    if(e.isDirectory){require(e.size==0L);continue}
    val crc=CRC32();var actual=0L
    zip.getInputStream(e).use{input->while(true){cancel();val n=input.read(b);if(n<0)break;if(n==0)continue;actual+=n;total+=n;require(actual<=e.size&&total<=maxExpanded){"Expanded APK exceeds limit"};crc.update(b,0,n)}}
    require(actual==e.size&&crc.value==e.crc){"Corrupt ZIP entry"}
   }
   total
  }
 }
 /** DEX and native library contents must survive byte-for-byte; no code modifications. */
 fun codeHashes(file:File,cancel:()->Unit={}):Map<String,String>{
  val hashes=HashMap<String,String>()
  ZipFile(file).use{zip->
   val all=zip.entries();val buffer=ByteArray(65536)
   while(all.hasMoreElements()){
    cancel();val e=all.nextElement()
    if(e.isDirectory||!(e.name.endsWith(".dex",true)||e.name.startsWith("lib/")))continue
    val digest=java.security.MessageDigest.getInstance("SHA-256");var count=0L
    zip.getInputStream(e).use{input->while(true){cancel();val n=input.read(buffer);if(n<0)break;if(n==0)continue;count+=n;require(count<=MAX_ENTRY);digest.update(buffer,0,n)}}
    require(count==e.size);hashes[e.name]=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
   }
  }
  return hashes
 }
}
