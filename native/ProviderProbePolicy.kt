package com.qtools.originos

/** Only classify read-only status failures; never weaken authentication or retry mutations. */
internal object ProviderProbePolicy {
    data class Failure(val reason:String,val detail:String)
    fun classify(error:Throwable):Failure {
        val message=error.message.orEmpty()
        return when {
            message.contains("APK changed",true) -> Failure("reactivate","QTools was updated. Stop and start Domain in Access.")
            message.contains("authentication failed",true)||message.contains("identity mismatch",true)||message.contains("version mismatch",true) -> Failure("authentication","Domain identity or authentication could not be verified. Check Access.")
            error is java.io.FileNotFoundException -> Failure("offline","No Domain activation key. Start Domain in Access.")
            error is java.util.concurrent.RejectedExecutionException||message.contains("busy",true)||message.contains("in progress",true) -> Failure("busy","Domain is busy. Retry the connection.")
            error is java.net.SocketTimeoutException||error is java.util.concurrent.TimeoutException||message.contains("deadline",true)||message.contains("timed out",true) -> Failure("timeout","Domain did not respond in time. Retrying is safe.")
            error is java.net.ConnectException -> Failure("offline","Domain is not accepting connections. Check Access.")
            else -> Failure("unknown","Domain status could not be verified. Retry or check Access.")
        }
    }
}
