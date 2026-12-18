package com.qtools.originos

internal enum class FileSelectionAction { COPY,CUT,ZIP,DELETE,RENAME,OPEN,PROPERTIES,PREVIEW,INSTALL,SELECT_ALL,RESTORE }

internal data class FileSelectionItem(val path:String,val directory:Boolean,val installable:Boolean){
    val isZip get()=!directory&&path.endsWith(".zip",ignoreCase=true)
}

/** Presentation-only policy. Every operation is still validated by the Domain. */
internal object FileSelectionUiPolicy {
    // Match the existing Domain job source limit; the installer has its own separate limit.
    const val MAX_TRANSFER_ITEMS=100
    fun canCreateIn(path:String):Boolean=
        FileManagerPolicy.canList(path)&&FileManagerPolicy.canChange(path.trimEnd('/')+"/qtools-new-item")

    fun available(items:List<FileSelectionItem>,ready:Boolean,destination:String,hasUnselected:Boolean,maxInstallParts:Int):Set<FileSelectionAction>{
        if(!ready||items.isEmpty())return emptySet()
        val readable=items.all{FileManagerPolicy.canRead(it.path)}
        val changeable=items.all{FileManagerPolicy.canChange(it.path)}
        val single=items.singleOrNull()
        val withinTransferLimit=items.size<=MAX_TRANSFER_ITEMS
        return buildSet{
            if(readable&&withinTransferLimit)add(FileSelectionAction.COPY)
            if(readable&&changeable&&withinTransferLimit)add(FileSelectionAction.CUT)
            if(readable&&withinTransferLimit&&canCreateIn(destination))add(FileSelectionAction.ZIP)
            if(changeable&&withinTransferLimit)add(FileSelectionAction.DELETE)
            if(hasUnselected)add(FileSelectionAction.SELECT_ALL)
            if(readable&&items.size<=maxInstallParts&&items.all{!it.directory}&&
                (single?.installable==true||items.all{it.path.endsWith(".apk",ignoreCase=true)}))add(FileSelectionAction.INSTALL)
            if(single!=null){
                if(changeable)add(FileSelectionAction.RENAME)
                if(if(single.directory)FileManagerPolicy.canList(single.path) else readable)add(FileSelectionAction.OPEN)
                add(FileSelectionAction.PROPERTIES)
                if(readable&&!single.directory)add(FileSelectionAction.PREVIEW)
                if(readable&&single.isZip)add(FileSelectionAction.RESTORE)
            }
        }
    }
}
