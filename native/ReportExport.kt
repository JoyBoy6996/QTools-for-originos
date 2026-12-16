package com.qtools.originos

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.util.UUID

/** Local exports. Files are scoped to the export cache and shared via FileProvider. */
internal object ReportExport {
    private fun csv(v:Any?):String {
        val s=if(v==null||v==JSONObject.NULL) "" else v.toString()
        // Avoid spreadsheet formula execution for user notes or labels.
        val safe=if(v is String&&s.trimStart().firstOrNull() in listOf('=','+','-','@','\t','\r','\n')) "'"+s else s
        return "\""+safe.replace("\"","\"\"")+"\""
    }
    fun write(context:Context,item:JSONObject,format:String,presentation:String?=null):File{
        require(format in setOf("json","csv","pdf","png"))
        require(presentation==null||format in setOf("pdf","png"))
        val dir=File(context.cacheDir,"session_exports").apply { mkdirs() }
        dir.listFiles()?.filter { System.currentTimeMillis()-it.lastModified()>24*3600000L }?.forEach { it.delete() }
        val file=File(dir,LocalReports.filename(LocalReports.label(context,item),item.optLong("startedAt"),format))
        try {
            when(format){
                "json"->file.writeText(item.toString(2))
                "csv"->file.bufferedWriter().use { w->
                    fun row(vararg v:Any?){w.appendLine(v.joinToString(","){csv(it)})}
                    row("record_type","metric","start_ms","end_ms","average","minimum","maximum","count","value")
                    for(key in listOf("id","packageName","startedAt","updatedAt","recordingElapsedMs","observedMs","historyStatus","customName","note","average","minimum","maximum","minimumKind","low","frames","detailVersion","detailThrough","detailStoredThrough","detailLimitMs"))row("summary",key,null,null,null,null,null,null,item.opt(key))
                    val transport=item.optJSONObject("transportDiagnostics")
                    if(transport!=null)for(key in transport.keys())row("monitor_diagnostics",key,null,null,null,null,null,null,transport.opt(key))
                    if(item.has("previousHistoryWriteMs"))row("monitor_diagnostics","previousHistoryWriteMs",null,null,null,null,null,null,item.opt("previousHistoryWriteMs"))
                    val stats=item.optJSONObject("frameStatistics")
                    if(stats!=null)for(k in stats.keys())row("frame_statistics",k,null,null,null,null,null,null,stats.opt(k))
                    val sampled=item.optJSONObject("sampleStatistics")
                    if(sampled!=null)for(k in sampled.keys())row("sample_statistics",k,null,null,null,null,null,null,sampled.opt(k))
                    row("metadata","fps_resolution",null,null,null,null,null,null,ReportFpsTimeline.resolution(item))
                    val elapsed=item.optLong("recordingElapsedMs",Long.MAX_VALUE)
                    for(p in ReportFpsTimeline.points(item)){
                        if(p.valid)row("timeline","fps",p.start,p.end,p.fps,null,null,p.count,p.observedMs)
                        row("timeline","frame_interval_ms",p.start,p.end,1000/p.fps,p.minMs,p.peakMs,p.count,null)
                        if(p.coverageMs!=null)row("timeline_quality","coverage_ms",p.start,p.end,p.coverageMs,null,null,p.count,p.valid)
                        if(p.packageName!=null)row("timeline_quality","source_package",p.start,p.end,null,null,null,null,p.packageName)
                    }
                    val telemetry=item.optJSONObject("telemetry")
                    if(telemetry!=null){
                        val width=telemetry.optLong("bucketMs",500)
                        val series=telemetry.optJSONObject("series")?:JSONObject()
                        for(k in series.keys()){
                            val track=series.getJSONObject(k);val samples=track.getJSONArray("points")
                            row("hardware_summary",k,null,null,track.opt("avg"),track.opt("min"),track.opt("max"),track.opt("count"),track.opt("sources"))
                            for(i in 0 until samples.length()){
                                val p=samples.getJSONArray(i);val at=p.getLong(0)*width
                                row("hardware",k,at,minOf(elapsed,at+width),p.getDouble(1),p.getDouble(2),p.getDouble(3),p.getLong(4),null)
                            }
                        }
                        for(k in listOf("energyWh","averageDischargeW","dischargeMs","powerCoverageMs","receivedBytes","sentBytes","metadata","clusters","appEvents","failedReads","discardedSamples"))row("telemetry",k,null,null,null,null,null,null,telemetry.opt(k))
                    }
                    row("metadata","appStats",null,null,null,null,null,null,item.opt("appStats"))
                }
                "pdf"->if(presentation==null)VisualReport.pdf(context,file,item)else SessionVisualReport.write(context,item,format,file,presentation)
                "png"->if(presentation==null)VisualReport.png(context,file,item)else SessionVisualReport.write(context,item,format,file,presentation)
            }
            return file
        }catch(e:Exception){file.delete();throw e}
    }
}
