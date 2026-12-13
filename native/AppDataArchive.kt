// Manifest format adapted from rushiranpise/Shizuku-Next @ acf26ca97515449a6d831fd1ae352090fa12d4a7 (Apache-2.0).
package com.qtools.originos
import java.io.File
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

/** Upstream-compatible external app data archive. All filesystem mutations stay in Domain. */
internal object AppDataArchive {
    private const val FORMAT = "shizuku-next-app-data"
    private const val VERSION = 1
    const val MANIFEST = "manifest.json"
    private const val MAX_MANIFEST = 64 * 1024
    private val KEYS = setOf("data","obb")
    data class Manifest(val packageName:String,val sections:List<String>)
    fun packageName(value:String):String {
        require(value.length in 1..180&&value.contains('.')&&PackagePolicy.validPackage.matches(value)&&!PackagePolicy.inherentlyProtected(value)){"Invalid or protected package"}
        return value
    }
    fun fileName(packageName: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        return "shizuku-next-${packageName(packageName)}-data-$stamp.zip"
    }
    fun parseManifest(text:String):Manifest {
        val root=JSONObject(text)
        require(root.optString("format")==FORMAT&&root.optInt("version",-1)==VERSION){"Unsupported app data archive"}
        val pkg=packageName(root.getString("package"))
        val array=root.getJSONArray("sections")
        val sections=ArrayList<String>()
        for(index in 0 until array.length()){
            val key=array.getString(index)
            require(key in KEYS&&key !in sections){"Invalid archive section"}
            sections.add(key)
        }
        require(sections.isNotEmpty()){"No sections in app data archive"}
        return Manifest(pkg,sections)
    }
    fun readManifest(file:File):Manifest=ZipFile(file).use{zip->
        val entry=zip.getEntry(MANIFEST)?:error("Missing app data manifest")
        require(!entry.isDirectory&&entry.size in 1..MAX_MANIFEST.toLong()){"Invalid app data manifest size"}
        val data=zip.getInputStream(entry).use{input->
            val out=ByteArrayOutputStream()
            val b=ByteArray(4096)
            while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=MAX_MANIFEST);out.write(b,0,n)}
            out.toByteArray()
        }
        val manifest=parseManifest(String(data,Charsets.UTF_8))
        val entries=zip.entries();var manifests=0;var count=0
        while(entries.hasMoreElements()){
            val item=entries.nextElement()
            require(++count<=50000){"Archive entry budget exceeded"}
            val name=FileManagerPolicy.archiveName(item.name)
            if(name==MANIFEST)require(++manifests==1){"Duplicate manifest"}
            else require(name.substringBefore('/') in manifest.sections){"Unexpected archive section"}
        }
        manifest
    }
    fun writeManifest(zip:ZipOutputStream,packageName:String,sections:List<String>){
        val manifest=JSONObject().put("format",FORMAT).put("version",VERSION)
            .put("package",packageName(packageName))
            .put("exportedAt",SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ",Locale.US).format(Date()))
            .put("sections",JSONArray(sections))
        zip.putNextEntry(ZipEntry(MANIFEST))
        zip.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }
}
