package com.qtools.originos

/** Stable Android build identity: the device component, never the OTA revision.
 * Journals are private to the installation/user; this additionally rejects other models. */
internal object DeviceCompatibility {
    fun deviceKey(fingerprint:String?):String? {
        if(fingerprint.isNullOrBlank()||!fingerprint.contains(':'))return null
        val prefix=fingerprint.substringBefore(':').split('/')
        if(prefix.size!=3||prefix.any{!it.matches(Regex("[A-Za-z0-9_.-]{1,100}"))})return null
        return prefix[0].lowercase()+"/"+prefix[2].lowercase()
    }
    fun sameDevice(saved:String?,current:String?):Boolean {
        val key=deviceKey(saved)?:return false
        return key==deviceKey(current)
    }
}
