package com.qtools.originos

import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ApkEditorEngineTest{
 @Test fun manifestRoundTrip(){
  val a=ApkModule();a.setLoadDefaultFramework(false)
  val m=AndroidManifestBlock();a.setManifest(m);m.setPackageName("com.example.demo");m.setVersionCode(1);m.setVersionName("1.0");m.setApplicationLabel("Original");m.setMinSdkVersion(24);m.setTargetSdkVersion(28)
  fun edit(kind:String,value:String){ApkEditorEngine.apply(a,JSONObject().put("kind",kind).put("value",value)){error("No attachment")}}
  edit("label","Modified");edit("versionCode","2");edit("versionName","2.0");edit("permissionAdd","android.permission.INTERNET")
  assertEquals("Modified",m.getApplicationLabelString());assertEquals(2,m.getVersionCode()?.toInt()?:-1)
  assertTrue(m.getUsesPermissions().contains("android.permission.INTERNET"))
  edit("permissionRemove","android.permission.INTERNET");assertFalse(m.getUsesPermissions().contains("android.permission.INTERNET"))
  assertTrue(runCatching{edit("versionCode","0")}.isFailure)
  assertTrue(runCatching{edit("package","bad package")}.isFailure)
  val f=File.createTempFile("apk-editor-fixture",".apk")
  try{ApkEditorEngine.write(a,f);ApkArchivePolicy.validate(f,true);ApkEditorEngine.open(f){assertEquals("Modified",ApkEditorEngine.info(it).getString("label"))}}
  finally{f.delete();a.close()}
 }
 @Test fun longVersionCodeRoundTrip(){
  val a=ApkModule();a.setLoadDefaultFramework(false);val m=AndroidManifestBlock();a.setManifest(m)
  m.setPackageName("com.example.version");m.setApplicationLabel("Version");m.setMinSdkVersion(28);m.setVersionCode(1)
  fun version(value:String){ApkEditorEngine.apply(a,JSONObject().put("kind","versionCode").put("value",value)){error("No attachment")}}
  val f=File.createTempFile("apk-long-version",".apk")
  try{
   version("4294967297")
   val info=ApkEditorEngine.info(a)
   assertEquals(1,info.getInt("versionCode"));assertEquals(1,info.getInt("versionCodeMajor"))
   ApkEditorEngine.write(a,f)
   ApkEditorEngine.open(f){val actual=ApkEditorEngine.info(it);assertEquals(1,actual.getInt("versionCode"));assertEquals(1,actual.getInt("versionCodeMajor"))}
   version("2");assertEquals(0,ApkEditorEngine.info(a).getInt("versionCodeMajor"))
   assertTrue(runCatching{version("9223372036854775808")}.isFailure)
   m.setMinSdkVersion(24);assertTrue(runCatching{version("2147483648")}.isFailure)
  }finally{f.delete();a.close()}
 }
 @Test fun plainResourceRoundTrip(){
  val a=ApkModule();a.setLoadDefaultFramework(false);val m=AndroidManifestBlock();a.setManifest(m)
  m.setPackageName("com.example.demo");m.setVersionCode(1);m.setVersionName("1.0")
  val table=com.reandroid.arsc.chunk.TableBlock();a.setTableBlock(table)
  val pkg=table.newPackage(0x7f,"com.example.demo");val entry=pkg.getOrCreate("","string","app_name");entry.setValueAsString("Before")
  m.setApplicationLabel(entry.getResourceId());a.refreshManifest();a.refreshTable()
  val rows=ApkEditorEngine.browse(a,"resources","","app_name",0).getJSONArray("rows");assertEquals(1,rows.length())
  val row=rows.getJSONObject(0)
  ApkEditorEngine.apply(a,JSONObject().put("kind","resource").put("id",row.getInt("id")).put("config",row.getString("config")).put("value","After")){error("No blob")}
  val f=File.createTempFile("apk-resource",".apk")
  try{
   ApkEditorEngine.write(a,f);ApkArchivePolicy.validate(f,true)
   ApkEditorEngine.open(f){assertEquals("After",ApkEditorEngine.info(it).getString("label"))}
  }finally{f.delete();a.close()}
 }
}
