package com.qtools.originos
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class PackagePolicyTest {
    @Test fun protectsInstalledIdAfterBootstrap(){
        assertTrue(PackagePolicy.inherentlyProtected("com.qtools"+".originos"))
        assertTrue(PackagePolicy.inherentlyProtected("com.qtools"))
        assertFalse(PackagePolicy.inherentlyProtected("com.example.game"))
    }

    @Test fun protectedNeverDestructive(){
        for(risk in listOf("Critical","Unsafe","Unknown"))for(action in listOf("disable","uninstall","clearData","forceStop"))
            assertNotNull(PackagePolicy.denied(action,risk,true,true,true,emptySet(),risk))
        assertEquals("Critical",PackagePolicy.risk("com.android.systemui",true,false,"Recommended"))
        assertEquals("Critical",PackagePolicy.risk("com.android.providers.settings",true,false,null))
        assertEquals("Unknown",PackagePolicy.risk("com.vendor.unknown",true,false,null))
        assertEquals("Unclassified",PackagePolicy.risk("com.example.user",false,false,null))
    }
    @Test fun riskAndDependencyRecheck(){
        assertNull(PackagePolicy.denied("disable","Recommended",true,true,true,emptySet(),"Recommended"))
        assertNotNull(PackagePolicy.denied("disable","Advanced",true,true,true,emptySet(),"Recommended"))
        assertNull(PackagePolicy.denied("disable","Expert",true,true,true,emptySet(),"Expert"))
        assertNotNull(PackagePolicy.denied("uninstall","Expert",true,true,true,emptySet(),"Expert"))
        assertNotNull(PackagePolicy.denied("uninstall","Recommended",true,true,true,setOf("com.example.dependent"),"Recommended"))
        assertNull(PackagePolicy.denied("restore","Critical",true,false,false,emptySet(),"Critical"))
        assertNull(PackagePolicy.denied("enable","Unsafe",true,true,false,emptySet(),"Unsafe"))
        assertNotNull(PackagePolicy.denied("restore","Recommended",false,false,false,emptySet(),"Recommended"))
        assertFalse(PackagePolicy.validPackage.matches("com.example;rm"))
        assertFalse(PackagePolicy.validPackage.matches("com.example test"))
    }
    private fun record(risk:String,dependencies:List<String> = emptyList(),neededBy:List<String> = emptyList())=
        JSONObject().put("removal",risk).put("description","Fixture").put("dependencies",JSONArray(dependencies)).put("neededBy",JSONArray(neededBy))
    @Test fun mergedDatabaseCannotRelaxBaseline(){
        val base=JSONObject().put("com.example.a",record("Unsafe",listOf("com.example.b"),listOf("com.example.c")))
        val update=JSONObject().put("com.example.a",record("Recommended",listOf("com.example.d"))).put("com.example.new",record("Advanced"))
        val merged=PackagePolicy.merged(base,update)
        assertEquals("Unsafe",merged.getJSONObject("com.example.a").getString("removal"))
        assertEquals("Advanced",merged.getJSONObject("com.example.new").getString("removal"))
        val reverse=PackagePolicy.reverse(merged)
        assertEquals(setOf("com.example.a"),reverse["com.example.b"])
        assertEquals(setOf("com.example.a"),reverse["com.example.d"])
        assertEquals(setOf("com.example.c"),reverse["com.example.a"])
        assertEquals("Unsafe",base.getJSONObject("com.example.a").getString("removal"))
    }
    @Test fun rejectsTruncatedAndInvalidDatabase(){
        try{PackagePolicy.checkDatabase("{}");fail("Truncated database accepted")}catch(_:IllegalArgumentException){}
    }
}
