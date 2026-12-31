package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test
class ReportFolderPolicyTest {
    @Test fun arbitraryWritableFolderAndExistingGrant(){
        val auth="com.android.externalstorage.documents"
        for(id in listOf("primary:QTools","primary:Documents/Reports","1234-5678:Reports","primary:Download/QTools"))assertTrue(ReportFolderPolicy.allowed(auth,id))
        for(id in listOf("primary:","primary:Download","primary:Android/data/pkg","primary:Android/obb/pkg","1234-5678:"))assertFalse(ReportFolderPolicy.allowed(auth,id))
        assertTrue(ReportFolderPolicy.allowed("provider.example","opaque:123"))
        assertFalse(ReportFolderPolicy.allowed("","opaque"))
        assertEquals("Internal storage/Documents/Reports",ReportFolderPolicy.location(auth,"primary:Documents/Reports","Reports"))
        assertEquals("Reports",ReportFolderPolicy.location("provider.example","opaque:123","Reports"))
    }
}
