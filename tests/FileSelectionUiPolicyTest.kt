package com.qtools.originos

import org.junit.Assert.*
import org.junit.Test

class FileSelectionUiPolicyTest {
    private val root=FileManagerPolicy.INTERNAL
    private fun item(name:String,dir:Boolean=false,installable:Boolean=false)=FileSelectionItem("$root/$name",dir,installable)
    private fun actions(vararg items:FileSelectionItem,ready:Boolean=true,destination:String=root,hasUnselected:Boolean=true,maxParts:Int=128)=
        FileSelectionUiPolicy.available(items.toList(),ready,destination,hasUnselected,maxParts)
    @Test fun singleFileShowsSupportedActions(){
        assertEquals(setOf(FileSelectionAction.COPY,FileSelectionAction.CUT,FileSelectionAction.ZIP,FileSelectionAction.DELETE,
            FileSelectionAction.RENAME,FileSelectionAction.OPEN,FileSelectionAction.PROPERTIES,FileSelectionAction.PREVIEW,FileSelectionAction.SELECT_ALL),actions(item("file.txt")))
    }
    @Test fun mixedSelectionKeepsBatchActionsOnly(){
        assertEquals(setOf(FileSelectionAction.COPY,FileSelectionAction.CUT,FileSelectionAction.ZIP,FileSelectionAction.DELETE,FileSelectionAction.SELECT_ALL),
            actions(item("file.txt"),item("Folder",true),item("app.apk",installable=true)))
    }
    @Test fun archiveAndContainerAreNotConfusedWithFolders(){
        assertTrue(FileSelectionAction.RESTORE in actions(item("archive.zip")))
        assertFalse(FileSelectionAction.RESTORE in actions(item("archive.zip",true)))
        assertFalse(FileSelectionAction.PREVIEW in actions(item("archive.zip",true)))
        assertTrue(FileSelectionAction.INSTALL in actions(item("app.apks",installable=true)))
        assertFalse(FileSelectionAction.INSTALL in actions(item("app.apk",true,true)))
    }
    @Test fun apkSetsRequireOnlyApkFilesWithinLimit(){
        val base=item("base.apk",installable=true)
        val split=item("split.APK",installable=true)
        assertTrue(FileSelectionAction.INSTALL in actions(base,split))
        assertFalse(FileSelectionAction.INSTALL in actions(base,split,maxParts=1))
        assertFalse(FileSelectionAction.INSTALL in actions(base,item("app.xapk",installable=true)))
        assertFalse(FileSelectionAction.INSTALL in actions(base,item("other.apk",true,true)))
    }
    @Test fun readOnlyAndProtectedItemsDoNotExposeMutation(){
        val system=FileSelectionItem("/system/build.prop",false,false)
        val readOnly=actions(system,destination="/system")
        assertTrue(FileSelectionAction.COPY in readOnly)
        assertTrue(FileSelectionAction.PREVIEW in readOnly)
        assertFalse(FileSelectionAction.ZIP in readOnly)
        assertFalse(FileSelectionAction.CUT in readOnly)
        assertFalse(FileSelectionAction.DELETE in readOnly)
        assertFalse(FileSelectionAction.RENAME in readOnly)
        val protected=actions(item("Android",true),item("file.txt"))
        assertFalse(FileSelectionAction.DELETE in protected)
        assertFalse(FileSelectionAction.CUT in protected)
        assertTrue(FileSelectionAction.ZIP in protected)
        assertFalse(FileSelectionUiPolicy.canCreateIn("/system"))
        assertTrue(FileSelectionUiPolicy.canCreateIn(root))
    }
    @Test fun transferLimitDoesNotDisableSupportedApkSetInstall(){
        val items=(1..101).map{item("part-$it.apk",installable=true)}.toTypedArray()
        assertEquals(setOf(FileSelectionAction.INSTALL,FileSelectionAction.SELECT_ALL),actions(*items))
    }
    @Test fun unavailableOrStaleSelectionsCannotAct(){
        assertTrue(actions().isEmpty())
        assertTrue(actions(item("file.txt"),ready=false).isEmpty())
        assertFalse(FileSelectionAction.SELECT_ALL in actions(item("file.txt"),hasUnselected=false))
    }
}
