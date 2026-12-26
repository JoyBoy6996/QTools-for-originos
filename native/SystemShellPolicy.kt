package com.qtools.originos

/** System identity is never obtained or changed here. Only fixed read-only diagnostics
 * are accepted by the independently authenticated system-shell broker. */
internal object SystemShellPolicy {
    const val UID=1000
    const val PORT=49378
    const val NAME="qtools-system-shell"
    const val AUTHORITY=ManualActivationPolicy.PACKAGE+".system-shell-activation"
    val operations=setOf("identity","start","read","cancel","ack","stop")
    fun argv(raw:String):List<String>{
        require(raw.length in 1..256&&raw.none{it=='\n'||it=='\r'||it=='\u0000'}){"Enter a supported diagnostic command"}
        val command=raw.trim().split(Regex("[ \\t]+")).joinToString(" ")
        val allowed=setOf("id","id -u","id -Z","getenforce","getprop ro.product.model",
            "getprop ro.build.version.release","getprop ro.build.version.sdk","uname -a","uptime",
            "wm size","wm density","dumpsys battery","dumpsys thermalservice","dumpsys meminfo",
            "df -h","cat /proc/cpuinfo","cat /proc/meminfo","pm list packages","pm list packages -3",
            "pm list packages -d","ip addr","ip route")
        require(command in allowed){"Unsupported system diagnostic. Use the Android Shell command library."}
        return command.split(" ").let{listOf("/system/bin/"+it.first())+it.drop(1)}
    }
}
