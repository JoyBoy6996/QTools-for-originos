package com.qtools.originos

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Storage Access Framework only: no all-files permission, no raw shared-storage paths. */
internal object LocalReports {
    private const val AUTH="com.android.externalstorage.documents"
    private const val KEY="report_tree"
    fun mime(format:String)=when(format){"pdf"->"application/pdf";"png"->"image/png";"csv"->"text/csv";"json"->"application/json";else->error("Unsupported report format")}
    fun validTree(uri:Uri):Boolean=try {
        uri.authority==AUTH && DocumentsContract.isTreeUri(uri) && DocumentsContract.getTreeDocumentId(uri).equals("primary:QTools",ignoreCase=true)
    }catch(_:Exception){false}
    private fun prefs(c:Context)=c.getSharedPreferences("qtools_ui",Context.MODE_PRIVATE)
    fun tree(c:Context):Uri? {
        val uri=prefs(c).getString(KEY,null)?.let(Uri::parse)?:return null
        return uri.takeIf { validTree(it)&&c.contentResolver.persistedUriPermissions.any { p->p.uri==it&&p.isReadPermission&&p.isWritePermission } }
    }
    fun remember(c:Context,uri:Uri,flags:Int){
        require(validTree(uri)){"Select the QTools folder directly inside internal storage. Create it if needed."}
        val grant=flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        require(grant==(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)){"Read and write folder access is required."}
        c.contentResolver.takePersistableUriPermission(uri,grant)
        val old=prefs(c).getString(KEY,null)?.let(Uri::parse)
        check(prefs(c).edit().putString(KEY,uri.toString()).commit()){"Could not remember folder"}
        if(old!=null&&old!=uri)try{c.contentResolver.releasePersistableUriPermission(old,grant)}catch(_:Exception){}
    }
    fun filename(name:String,startedAt:Long,format:String,nonce:String=UUID.randomUUID().toString().take(8)):String{
        mime(format)
        val clean=name.trim().replace(Regex("[^\\p{L}\\p{N}_-]+"),"_").trim('_','-').take(48).ifBlank{"QTools"}
        val stamp=SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(Date(startedAt))
        return clean+"_"+stamp+"_"+nonce+"."+format
    }
    fun label(c:Context,item:JSONObject):String {
        val custom=item.optString("customName","").trim()
        if(custom.isNotEmpty()&&custom!="null")return custom
        val pkg=item.optString("packageName","QTools")
        return try{c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg,0)).toString()}catch(_:Exception){pkg}
    }
    fun save(c:Context,tree:Uri,file:File,item:JSONObject,format:String):String{
        require(validTree(tree)){"Select QTools in internal storage"}
        val resolver=c.contentResolver
        val parent=DocumentsContract.buildDocumentUriUsingTree(tree,DocumentsContract.getTreeDocumentId(tree))
        val name=filename(label(c,item),item.optLong("startedAt"),format)
        val doc=DocumentsContract.createDocument(resolver,parent,mime(format),name)?:error("Unable to create report. Check folder access and free space.")
        try {
            val out=resolver.openOutputStream(doc,"w")?:error("Unable to open report for writing")
            val bytes=out.use{dest->file.inputStream().use{src->src.copyTo(dest)}}
            check(bytes==file.length()){"Report copy incomplete"}
            val actual=try{resolver.query(doc,arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),null,null,null)?.use{cur->if(cur.moveToFirst())cur.getString(0)else null}?:name}catch(_:Exception){name}
            return JSONObject().put("uri",doc.toString()).put("name",actual).put("mime",mime(format)).put("path","Internal storage/QTools/"+actual).toString()
        }catch(e:Exception){try{DocumentsContract.deleteDocument(resolver,doc)}catch(_:Exception){};throw e}
    }
    fun openIntent(c:Context,raw:String,format:String):Intent{
        val root=tree(c)?:error("Folder access was revoked. Save again.")
        val uri=Uri.parse(raw)
        require(uri.authority==AUTH && DocumentsContract.isDocumentUri(c,uri) && DocumentsContract.getTreeDocumentId(uri)==DocumentsContract.getTreeDocumentId(root))
        val rootId=DocumentsContract.getTreeDocumentId(root)
        require(DocumentsContract.getDocumentId(uri).startsWith(rootId+"/")){"Not a saved QTools report"}
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime(format)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
}
