package com.qtools.originos
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/** Read-only standard DEX class definition index. */
internal object ApkDexInspector {
 private val dex=Regex("classes([2-9]|[1-9][0-9]+)?\\.dex")
 fun isDex(name:String)=dex.matches(name)
 private fun RandomAccessFile.u32():Long=readUnsignedByte().toLong() or (readUnsignedByte().toLong() shl 8) or (readUnsignedByte().toLong() shl 16) or (readUnsignedByte().toLong() shl 24)
 private fun RandomAccessFile.at(offset:Long):Long{require(offset in 0..length()-4);seek(offset);return u32()}
 private fun RandomAccessFile.table(count:Long,offset:Long,width:Long){require(count>=0&&offset>=0&&count<=length()/width&&offset<=length()-count*width){"Invalid DEX table"}}
 fun classes(file:File,cancel:()->Unit,emit:(String)->Unit){
  RandomAccessFile(file,"r").use{r->
   require(r.length()>=112){"Truncated DEX"}
   val magic=ByteArray(8);r.readFully(magic)
   require(magic[0]==100.toByte()&&magic[1]==101.toByte()&&magic[2]==120.toByte()&&magic[3]==10.toByte()&&magic[7]==0.toByte()&&String(magic,4,3,Charsets.US_ASCII) in setOf("035","037","038","039","040")){"Unsupported DEX format"}
   require(r.at(32)==r.length()&&r.at(36)==112L&&r.at(40)==0x12345678L){"Invalid DEX header"}
   val strings=r.at(56);val stringOff=r.at(60);val types=r.at(64);val typeOff=r.at(68);val defs=r.at(96);val defOff=r.at(100)
   r.table(strings,stringOff,4);r.table(types,typeOff,4);r.table(defs,defOff,32);require(defs<=500000)
   for(i in 0 until defs){
    cancel();val type=r.at(defOff+i*32);require(type<types)
    val string=r.at(typeOff+type*4);require(string<strings);val start=r.at(stringOff+string*4);require(start in 0 until r.length())
    r.seek(start);var terminated=false;var utf16Length=0L
    repeat(5){i->if(!terminated){val b=r.readUnsignedByte();utf16Length=utf16Length or ((b and 127).toLong() shl (7*i));if(b and 128==0)terminated=true}}
    require(terminated&&utf16Length in 3..2048){"Invalid DEX string length"}
    val out=java.io.ByteArrayOutputStream();while(true){val b=r.readUnsignedByte();if(b==0)break;require(out.size()<2048){"DEX descriptor too long"};out.write(b)}
    val bytes=out.toByteArray();require(bytes.size>=3&&bytes.first()==76.toByte()&&bytes.last()==59.toByte()){"Invalid DEX class descriptor"}
    val encoded=ByteArray(bytes.size+2);encoded[0]=(bytes.size ushr 8).toByte();encoded[1]=bytes.size.toByte();bytes.copyInto(encoded,2)
    val descriptor=java.io.DataInputStream(encoded.inputStream()).readUTF()
    require(descriptor.length.toLong()==utf16Length&&descriptor.startsWith("L")&&descriptor.endsWith(";")){"Invalid DEX descriptor length"}
    emit(descriptor)
   }
  }
 }
 fun unique(files:List<File>,scratch:File,cancel:()->Unit){
  val seen=HashSet<String>();var descriptorBytes=0L
  for(f in files)ZipFile(f).use{zip->
   val all=zip.entries();while(all.hasMoreElements()){
    cancel();val e=all.nextElement();if(!isDex(e.name))continue
    val temp=File.createTempFile("dex-index-",".tmp",scratch)
    try{
     zip.getInputStream(e).use{src->temp.outputStream().use{ApkArchivePolicy.copy(src,it,ApkArchivePolicy.MAX_ENTRY,cancel)}}
     classes(temp,cancel){key->
      require(seen.add(key)){"Duplicate executable class in "+e.name+" ("+f.name+")"}
      descriptorBytes+=key.length
      require(seen.size<=500000&&descriptorBytes<=32*ApkArchivePolicy.MIB){"DEX class index exceeds memory budget"}
     }
    }finally{temp.delete()}
   }
  }
 }
}
