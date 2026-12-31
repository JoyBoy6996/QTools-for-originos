package com.qtools.originos

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID
import org.json.JSONObject

/** Only public MediaStore or explicitly granted SAF tree destinations. */
internal class DownloadStorage(private val context:Context) {
 private val resolver get()=context.contentResolver
 fun folderValid(value:String):Boolean{
  if(value.isEmpty())return Build.VERSION.SDK_INT>=29
  val uri=Uri.parse(value)
  return uri.scheme=="content"&&DocumentsContract.isTreeUri(uri)&&resolver.persistedUriPermissions.any{it.uri==uri&&it.isWritePermission&&it.isReadPermission}
 }
 private fun document(tree:Uri)=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
 private fun children(tree:Uri):Map<String,Uri>{
  val child=DocumentsContract.buildChildDocumentsUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
  val columns=arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,DocumentsContract.Document.COLUMN_DISPLAY_NAME)
  return resolver.query(child,columns,null,null,null)?.use{c->buildMap{
   while(c.moveToNext())put(c.getString(1),DocumentsContract.buildDocumentUriUsingTree(tree,c.getString(0)))
  }}?:throw IOException("Cannot read selected folder")
 }
 private fun display(uri:Uri):String?=runCatching{resolver.query(uri,arrayOf("_display_name"),null,null,null)?.use{if(it.moveToFirst())it.getString(0) else null}}.getOrNull()
 private fun length(uri:Uri):Long?=runCatching{resolver.query(uri,arrayOf("_size"),null,null,null)?.use{if(it.moveToFirst()&&!it.isNull(0))it.getLong(0) else null}}.getOrNull()
 private fun digest(uri:Uri,check:()->Unit):String{
  val md=MessageDigest.getInstance("SHA-256")
  resolver.openInputStream(uri)?.use{input->val buf=ByteArray(65536);while(true){check();val n=input.read(buf);if(n<0)break;md.update(buf,0,n)}}?:throw IOException("Cannot read saved file")
  return md.digest().joinToString(""){"%02x".format(it)}
 }
 fun copy(files:List<File>,uri:Uri,check:()->Unit):Long{
  var count=0L
  resolver.openOutputStream(uri,"w")?.use{out->files.forEach{file->file.inputStream().use{input->
   val buf=ByteArray(65536);while(true){check();val n=input.read(buf);if(n<0)break;out.write(buf,0,n);count+=n}
  }}}?:throw IOException("Cannot write selected folder")
  return count
 }
 /** Journal callback is synchronous: save the destination before writing and before rename. */
 fun publish(j:JSONObject,files:List<File>,check:()->Unit,journal:(String,String,String)->Unit):Pair<String,String>{
  val folder=j.optString("folder");val name=j.getString("name");val mime=j.optString("mime").ifBlank{"application/octet-stream"}
  require(folderValid(folder)){"Download folder is unavailable; select a folder again"}
  if(folder.isEmpty()){
   require(Build.VERSION.SDK_INT>=29){"Select a folder to save downloads on this Android version"}
   val uri=resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,ContentValues().apply{
    put(MediaStore.MediaColumns.DISPLAY_NAME,name);put(MediaStore.MediaColumns.MIME_TYPE,mime)
    put(MediaStore.MediaColumns.RELATIVE_PATH,Environment.DIRECTORY_DOWNLOADS+"/QTools");put(MediaStore.MediaColumns.IS_PENDING,1)
   })?:throw IOException("Could not create download")
   var released=false
   try{
    journal(uri.toString(),"media",name)
    require(copy(files,uri,check)==j.getLong("size")){"File export incomplete"}
    require(digest(uri,check)==j.getString("sha256")){"Saved file checksum mismatch"}
    require(resolver.update(uri,ContentValues().apply{put(MediaStore.MediaColumns.IS_PENDING,0)},null,null)==1){"Could not publish download"}
    released=true
    return uri.toString() to (display(uri)?:name)
   }finally{if(!released)runCatching{resolver.delete(uri,null,null)}}
  }
  val tree=Uri.parse(folder)
  val existing=children(tree)
  val finalName=DownloadPolicy.uniqueName(name,existing.keys)
  // Uniquely named staging document; no existing destination is opened or truncated.
  val tempName=".qtools-"+UUID.randomUUID()+".partial"
  val temp=DocumentsContract.createDocument(resolver,document(tree),"application/octet-stream",tempName)?:throw IOException("Folder does not support file creation")
  var released=false;var renameAttempted=false
  try{
   journal(temp.toString(),"saf-copy",finalName)
   require(copy(files,temp,check)==j.getLong("size")){"File export incomplete"}
   val expected=j.getString("sha256")
   require(digest(temp,check)==expected){"Saved file checksum mismatch"}
   val finalUnique=DownloadPolicy.uniqueName(finalName,children(tree).keys)
   journal(temp.toString(),"saf-rename",finalUnique)
   renameAttempted=true
   val result=DocumentsContract.renameDocument(resolver,temp,finalUnique)?:throw IOException("Folder does not support safe rename; choose another folder")
   released=true
   // The returned URI can differ from the temporary document URI.
   journal(result.toString(),"saf-final",finalUnique)
   return result.toString() to (display(result)?:finalUnique)
  }finally{if(!released&&!renameAttempted)runCatching{DocumentsContract.deleteDocument(resolver,temp)}}
 }
 /** Never delete a final candidate simply because a crash interrupted the journal. */
 fun recover(j:JSONObject):Pair<String,String>?{
  val raw=j.optString("pending");if(raw.isEmpty())return null
  val uri=Uri.parse(raw);val phase=j.optString("publishPhase")
  val name=j.optString("publishName",j.optString("name"))
  if(phase=="media"||phase.isEmpty()){
   if(Build.VERSION.SDK_INT>=29){
    val pending=resolver.query(uri,arrayOf(MediaStore.MediaColumns.IS_PENDING),null,null,null)?.use{if(it.moveToFirst())it.getInt(0) else null}
    if(pending==0&&length(uri)==j.optLong("size"))return raw to (display(uri)?:name)
    if(pending==1)resolver.delete(uri,null,null)
   }
  }else if(phase=="saf-final"||phase=="saf-rename"){
   val expected=j.optString("sha256")
   val candidate=if(phase=="saf-final")uri else children(Uri.parse(j.getString("folder")))[name]
   if(candidate!=null&&expected.isNotEmpty()&&(length(candidate)==null||length(candidate)==j.optLong("size"))&&digest(candidate,{})==expected){
    if(phase=="saf-final"||candidate==uri)return candidate.toString() to (display(candidate)?:name)
    throw IOException("An interrupted rename needs review; check the selected folder before abandoning export")
   }
   // Delete only a known staging document, never a renamed target.
   if(phase=="saf-rename"&&display(uri)?.startsWith(".qtools-")==true)DocumentsContract.deleteDocument(resolver,uri)
  }else if(phase=="saf-copy"){
   if(display(uri)?.startsWith(".qtools-")==true)DocumentsContract.deleteDocument(resolver,uri)
  }
  return null
 }
 fun delete(uri:String):Boolean{
  val u=Uri.parse(uri)
  return if(DocumentsContract.isDocumentUri(context,u)) DocumentsContract.deleteDocument(resolver,u) else resolver.delete(u,null,null)>0
 }
}
