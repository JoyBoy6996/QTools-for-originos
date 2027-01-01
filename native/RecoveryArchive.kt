package com.qtools.originos

import java.io.File
import java.util.UUID
import android.util.AtomicFile

/** Explicitly abandon active recovery without deleting the original bytes.
 * Archives are private, never loaded as current journals, and never applied automatically. */
internal object RecoveryArchive {
    private fun files(file:AtomicFile)=listOf(file.baseFile,File(file.baseFile.path+".bak"),File(file.baseFile.path+".new"))
    fun archive(file:AtomicFile){
        val originals=files(file).filter{it.exists()}
        check(originals.isNotEmpty()){"No backup to archive"}
        val dir=File(file.baseFile.parentFile,"archived-tweak-recovery/"+UUID.randomUUID())
        check(dir.mkdirs()){"Could not create backup archive"}
        for(source in originals){
            require(source.isFile&&source.length() in 0..1048576){"Invalid backup archive size"}
            val bytes=source.readBytes()
            val target=File(dir,source.name)
            val out=AtomicFile(target)
            val stream=out.startWrite()
            try{stream.write(bytes);out.finishWrite(stream)}catch(e:Exception){out.failWrite(stream);throw e}
            check(out.readFully().contentEquals(bytes)){"Backup archive verification failed"}
        }
        file.delete()
        check(files(file).none{it.exists()}){"Backup archive saved, but active record could not be cleared"}
    }
}
