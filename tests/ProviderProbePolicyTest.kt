package com.qtools.originos
import org.junit.Assert.*
import org.junit.Test

class ProviderProbePolicyTest {
    @Test fun statusFailuresAreNotAllOffline(){
        fun reason(e:Throwable)=ProviderProbePolicy.classify(e).reason
        assertEquals("offline",reason(java.net.ConnectException()))
        assertEquals("offline",reason(java.io.FileNotFoundException()))
        assertEquals("timeout",reason(java.net.SocketTimeoutException()))
        assertEquals("busy",reason(java.util.concurrent.RejectedExecutionException()))
        assertEquals("busy",reason(IllegalStateException("Daemon busy; request was not executed")))
        assertEquals("reactivate",reason(IllegalStateException("APK changed; stop and reactivate daemon")))
        assertEquals("authentication",reason(IllegalStateException("Daemon authentication failed")))
        assertEquals("unknown",reason(IllegalStateException("other")))
    }
}
