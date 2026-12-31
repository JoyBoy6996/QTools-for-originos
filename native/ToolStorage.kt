package com.qtools.originos

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

internal class ToolStorage(private val context:Context){
    private val resolver=context.contentResolver
    private val root:Uri get()=LocalReports.tree(context)?:error("Choose a writable export folder first")
    private fun rootDoc(tree:Uri)=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
    private fun folder(tree:Uri,parent:Uri,name:String):Uri{
        val children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getDocumentId(parent))
        val projection=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME,DocumentsContract.Document.COLUMN_MIME_TYPE)
        resolver.query(children,projection,null,null,null)?.use{c->
            while(c.moveToNext())if(c.getString(1)==name){
                require(c.getString(2)==DocumentsContract.Document.MIME_TYPE_DIR){"A file already uses folder name "+name}
                return DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0))
            }
        }
        return DocumentsContract.createDocument(resolver,parent,DocumentsContract.Document.MIME_TYPE_DIR,name)?:error("Unable to create folder")
    }
    private fun stamp()=SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date())+"_"+UUID.randomUUID().toString().take(8)
    private fun create(parent:Uri,mime:String,name:String)=DocumentsContract.createDocument(resolver,parent,mime,name)?:error("Unable to create file; check storage access")
    private fun delete(uri:Uri){try{DocumentsContract.deleteDocument(resolver,uri)}catch(_:Exception){}}
    private fun write(uri:Uri,bytes:ByteArray){
        resolver.openOutputStream(uri,"w")?.use{it.write(bytes)}?:error("Cannot write file")
    }
    private fun verify(uri:Uri):Pair<Long,String>{
        val md=MessageDigest.getInstance("SHA-256");var size=0L
        resolver.openInputStream(uri)?.use{src->val b=ByteArray(65536);while(true){val n=src.read(b);if(n<0)break;size+=n;md.update(b,0,n)}}?:error("Cannot verify file")
        return size to md.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    }
    fun text(kind:String,content:String):String{
        require(kind=="Shell Logs"||kind=="App Reports");val bytes=content.toByteArray(Charsets.UTF_8);require(bytes.size<=2_500_000){"Export exceeds size limit"}
        val tree=root;val dir=folder(tree,rootDoc(tree),kind);val name=(if(kind=="Shell Logs")"Shell_"else "Apps_")+stamp()+".txt"
        val doc=create(dir,"text/plain",name)
        try{write(doc,bytes);check(verify(doc).first==bytes.size.toLong()){"Export incomplete"};return LocalReports.location(context,tree)+"/"+LocalReports.name(context,dir,kind)+"/"+LocalReports.name(context,doc,name)}
        catch(e:Exception){delete(doc);throw e}
    }
    fun backup(service:IPackageService,pkg:String,user:Int,stillSame:()->Boolean):String{
        val tree=root;val parent=folder(tree,rootDoc(tree),"APK Backups")
        val parts=JSONArray(service.apkParts(pkg,user));require(parts.length() in 1..128)
        val name=pkg.take(100)+"_"+stamp();val dir=create(parent,DocumentsContract.Document.MIME_TYPE_DIR,name)
        val created=mutableListOf<Uri>()
        try{
            val manifest=JSONArray()
            for(i in 0 until parts.length()){
                val part=parts.getJSONObject(i);val filename=part.getString("name")
                require(filename.matches(Regex("[A-Za-z0-9_.-]+\\.apk"))&&!filename.contains("..")){"Invalid APK filename"}
                val doc=create(dir,"application/vnd.android.package-archive",filename);created.add(doc)
                val result=resolver.openFileDescriptor(doc,"w")?.use{fd->JSONObject(service.copyApk(pkg,user,i,fd))}?:error("Cannot open APK destination")
                require(result.getString("name")==filename&&result.getLong("bytes")==part.getLong("bytes")){"Package changed during backup"}
                val (size,sha)=verify(doc);check(size==result.getLong("bytes")&&sha==result.getString("sha256")){"APK verification failed"}
                manifest.put(result)
            }
            check(service.apkParts(pkg,user)==parts.toString()&&stillSame()){"Installed APK set or version changed during backup"}
            val doc=create(dir,"application/json","manifest.json");created.add(doc)
            write(doc,JSONObject().put("package",pkg).put("user",user).put("parts",manifest).put("complete",true).put("note","APK files only; no private application data").toString(2).toByteArray())
            return LocalReports.location(context,tree)+"/"+LocalReports.name(context,parent,"APK Backups")+"/"+LocalReports.name(context,dir,name)
        }catch(e:Exception){created.forEach{delete(it)};delete(dir);throw IllegalStateException("Backup incomplete; partial files removed where possible. "+(e.message?:""),e)}
    }
}
