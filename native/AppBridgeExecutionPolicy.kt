package com.qtools.originos

/** Deliberately bounded process contract for the first real on-device test. */
internal object AppBridgeExecutionPolicy {
    fun diagnostic(command:List<String>,env:List<String>?,directory:String?):List<String>? {
        if(!env.isNullOrEmpty()||directory !in setOf(null,"","/","/data/local/tmp"))return null
        val input=when {
            command.size==1->command[0]
            command.size==3&&command[0] in setOf("sh","/system/bin/sh")&&command[1]=="-c"->command[2]
            command==listOf("getprop","ro.build.version.sdk")->"getprop ro.build.version.sdk"
            command==listOf("/system/bin/getprop","ro.build.version.sdk")->"getprop ro.build.version.sdk"
            else->return null
        }
        return when(input){
            "id","/system/bin/id"->listOf("/system/bin/id")
            "getprop ro.build.version.sdk"->listOf("/system/bin/getprop","ro.build.version.sdk")
            else->null
        }
    }
}
