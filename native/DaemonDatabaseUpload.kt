package com.qtools.originos

/** Single bounded transfer, in memory only; incomplete uploads cannot replace the database. */
internal class DaemonDatabaseUpload(val revision:String,private val size:Int){
    init{require(Regex("[a-f0-9]{40}").matches(revision));require(size in 100..4_000_000)}
    private val out=java.io.ByteArrayOutputStream(minOf(size,32768))
    fun append(offset:Int,chunk:ByteArray){
        require(offset==out.size()&&chunk.size in 1..32768&&chunk.size<=size-offset){"Invalid database chunk"}
        out.write(chunk)
    }
    fun finish():String{
        check(out.size()==size){"Incomplete database upload"}
        return String(out.toByteArray(),Charsets.UTF_8)
    }
}
