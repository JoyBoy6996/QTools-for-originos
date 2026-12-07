package com.qtools.originos

/** Fixed OEM activities; the legacy combined screen is recovery-only. */
internal object NetworkLockTargets {
    const val PACKAGE="com.vivo.networkstate"
    const val NR="RATLockActivity"
    const val BAND="BandLockActivity"
    const val LEGACY="Cellinfo_Lockrat_Lockband"
    fun flat(activity:String)=PACKAGE+"/"+PACKAGE+"."+activity
    fun launchAllowed(value:String)=value==flat(NR)||value==flat(BAND)
    fun recoveryAllowed(value:String)=launchAllowed(value)||value==flat(LEGACY)
}
