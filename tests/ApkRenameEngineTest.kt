package com.qtools.originos
import com.reandroid.apk.ApkModule
import com.reandroid.arsc.chunk.xml.AndroidManifestBlock
import org.junit.Assert.*
import org.junit.Test

class ApkRenameEngineTest{
 private val ns="http://schemas.android.com/apk/res/android"
 @Test fun manifestRenameKeepsExecutableClassIdentity(){
  val a=ApkModule();a.setLoadDefaultFramework(false)
  try{
   val m=AndroidManifestBlock();a.setManifest(m);m.setPackageName("com.example.app");m.setVersionCode(1)
   val activity=m.getOrCreateActivity(".MainActivity",false)
   val provider=m.getOrCreateNamedElement(com.reandroid.app.AndroidManifest.PATH_APPLICATION.element("provider"),".FileProvider")
   provider.getOrCreateAndroidAttribute("authorities",com.reandroid.app.AndroidManifest.ID_authorities).setValueAsString("com.example.app.files")
   m.addUsesPermission("com.example.app.permission.READ")
   val result=ApkRenameEngine.rename(a,"com.example.app.clone")
   assertEquals("com.example.app.clone",m.getPackageName())
   assertEquals("com.example.app.MainActivity",activity.searchAttribute(ns,"name").getValueAsString())
   assertTrue(m.getUsesPermissions().contains("com.example.app.clone.permission.READ"))
   assertTrue(result.permissions.isNotEmpty())
   assertEquals("com.example.app.FileProvider",provider.searchAttribute(ns,"name").getValueAsString())
   assertEquals("com.example.app.clone.files",provider.searchAttribute(ns,"authorities").getValueAsString())
   assertEquals(setOf("com.example.app.clone.files"),ApkRenameEngine.declaredAuthorities(a))
  }finally{a.close()}
 }
}
