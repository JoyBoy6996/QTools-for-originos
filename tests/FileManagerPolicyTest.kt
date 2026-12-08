package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class FileManagerPolicyTest{
 @Test fun strictPathsAndProtectedScopes(){
  val p=FileManagerPolicy
  for(s in listOf("../x","a/b","a\\b",".","..",""," ","a\u0000b",".qtools-transfer-secret"))assertTrue(runCatching{p.name(s)}.isFailure)
  for(s in listOf("relative","/storage/../data","/storage/./data","/a\u0000b","/a\\b"))assertTrue(runCatching{p.normalize(s)}.isFailure)
  for(s in listOf("../x","/absolute","a/../x","a//x","C:/x","a\\b",".qtools-transfer-id",""))assertTrue(runCatching{p.archiveName(s)}.isFailure)
  assertEquals("a/b.txt",p.archiveName("a/b.txt"));assertEquals("a",p.archiveName("a/"))
  assertTrue(p.canList("/"));assertFalse(p.canRead("/"));assertFalse(p.canChange("/"))
  assertTrue(p.canRead("/system/etc/hosts"));assertFalse(p.canChange("/system/etc/hosts"))
  assertTrue(p.canList(p.TEMP));assertFalse(p.canRead(p.TEMP));assertFalse(p.canRead(p.TEMP+"/credential"));assertTrue(p.canChange(p.WORK+"/a.txt"));assertFalse(p.canChange(p.WORK))
  assertTrue(p.canChange(p.INTERNAL+"/Android/data/com.example/file"));assertFalse(p.canChange(p.INTERNAL+"/Android/data"));assertFalse(p.canChange(p.INTERNAL))
  for(s in listOf(p.INTERNAL+"evil/file","/data/data/com.example/file","/proc/self/mem","/dev/block","/sys/kernel"))assertFalse(p.canRead(s))
  assertTrue(p.within("/a/b","/"));assertEquals(6,p.quick.size)
 }
}
