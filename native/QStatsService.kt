package com.qstats.originos
class QStatsService : IQStatsService.Stub() {
 override fun layers(): String {
  val process = ProcessBuilder("/system/bin/dumpsys", "SurfaceFlinger", "--list").redirectErrorStream(true).start()
  val output = process.inputStream.bufferedReader().use { it.readText() }
  check(process.waitFor() == 0) { output }
  return output
 }
 override fun destroy() { kotlin.system.exitProcess(0) }
}
