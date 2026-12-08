package com.qtools.originos

/** Bound concurrent parser/signing memory across both editor workspaces. */
internal object ApkEditorGate {
 private val permit=java.util.concurrent.Semaphore(1)
 fun enter()=permit.tryAcquire()
 fun leave(){permit.release()}
}
