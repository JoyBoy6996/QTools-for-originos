package com.qtools.originos
import org.json.JSONObject
import org.json.JSONArray
import java.util.TreeMap

/** Only samples at/before a confirmed recording watermark become persistent. */
internal class SessionTelemetry(private val capacity:Int=240,private val recordingCadence:Boolean=false){
    private data class Bucket(var n:Long=0,var sum:Double=0.0,var min:Double=Double.POSITIVE_INFINITY,var max:Double=Double.NEGATIVE_INFINITY,var firstAt:Long=Long.MAX_VALUE,var lastAt:Long=-1){
        fun add(v:Double,at:Long){n++;sum+=v;min=minOf(min,v);max=maxOf(max,v);firstAt=minOf(firstAt,at);lastAt=maxOf(lastAt,at)}
        fun merge(v:Bucket){n+=v.n;sum+=v.sum;min=minOf(min,v.min);max=maxOf(max,v.max);firstAt=minOf(firstAt,v.firstAt);lastAt=maxOf(lastAt,v.lastAt)}
    }
    private data class Sample(val at:Long,val values:Map<String,Double>,val sources:Map<String,String>)
    private data class Track(val bins:TreeMap<Long,Bucket> = TreeMap(),val total:Bucket=Bucket(),var first:Double?=null,var last:Double?=null,var lastAt:Long=-1,var covered:Long=0,var above90:Long=0,val sources:MutableSet<String> = linkedSetOf())
    private val tracks=linkedMapOf<String,Track>()
    private val pending=ArrayDeque<Sample>()
    private val clusters=linkedMapOf<Int,String>()
    private var id=""
    private var start=0L
    private var watermark=0L
    private var active=false
    private var width=500L
    private var energy=0.0
    private var chargingEnergy=0.0
    private var dischargeTime=0L
    private var powerTime=0L
    private var failures=0L
    private var dropped=0L
    private val lastQueued=mutableMapOf<String,Long>()
    // First known failure is retained only if it falls inside the confirmed session.
    private val missing=linkedMapOf<String,Pair<Long,String>>()
    private val missingKeys=setOf("cpuUsage","gpuUsage","gpuFrequency","gpuMaxFrequency","cpuTemperature","gpuTemperature","ramUsed","ramAvailable","swapUsed","zramMemory","memoryFrequency","ramType","storageTotal","storageModel","storageTechnology","diskReadMiBs","diskWriteMiBs","batteryMa","batteryPowerW","batteryC","batteryFullMah","batteryDesignMah","batteryHealthPercent","batteryCycles","thermalStatus","thermalHeadroom","dashboardDisplayHz","rxKBps","txKBps")
    private data class ElectricalSample(val at:Long,val value:Double,val source:String)
    private var previousPower:ElectricalSample?=null
    private var previousCurrent:ElectricalSample?=null
    private var consumedMah=0.0
    private var chargedMah=0.0
    private var currentCoverageMs=0L
    private var powerTransitionMs=0L
    private var electricalDischargeMs=0L
    private var batchCount=0L
    private var batchTotalMs=0L
    private var batchMaxMs=0L
    private val hourlyDrain=HourlyDrain()
    private var metadata=JSONObject()
    private var events=JSONArray()
    private var lastApp=""
    private var rxTotal=0.0;private var txTotal=0.0
    private var rxPairs=0;private var txPairs=0
    init{require(capacity>=2)}
    @Synchronized fun currentId():String?=id.takeIf { active&&it.isNotBlank() }
    @Synchronized fun begin(recordId:String,startMs:Long,meta:JSONObject){
        if(id==recordId)return
        id=recordId;start=startMs;watermark=0;active=true;width=500
        tracks.clear();pending.clear();clusters.clear();lastQueued.clear();missing.clear();energy=0.0;chargingEnergy=0.0;dischargeTime=0;powerTime=0;failures=0;dropped=0;previousPower=null;previousCurrent=null;consumedMah=0.0;chargedMah=0.0;currentCoverageMs=0L;powerTransitionMs=0L;electricalDischargeMs=0L;batchCount=0L;batchTotalMs=0L;batchMaxMs=0L;hourlyDrain.reset()
        metadata=JSONObject(meta.toString());events=JSONArray();lastApp="";rxTotal=0.0;txTotal=0.0;rxPairs=0;txPairs=0
    }
    @Synchronized fun updateMetadata(recordId:String,meta:JSONObject){if(id==recordId&&active)for(k in meta.keys())metadata.put(k,meta.get(k))}
    private fun period(key:String):Long=if(recordingCadence)PerformanceCadence.period(key) else when { key=="thermalHeadroom"->10000L; key.endsWith("Temperature")||key=="batteryC"||key=="thermalStatus"->2000L;key.endsWith("Usage")||key.startsWith("battery")->1000L;key in setOf("ramUsed","ramAvailable","swapUsed","zramMemory","dashboardDisplayHz","rxKBps","txKBps","diskReadMiBs","diskWriteMiBs","memoryFrequency","rxBytes","txBytes")->2000L;else->500L }
    @Synchronized fun noteBatch(recordId:String,durationMs:Long){
        if(id!=recordId||!active||durationMs<0)return
        batchCount++;batchTotalMs+=durationMs;batchMaxMs=maxOf(batchMaxMs,durationMs)
    }
    @Synchronized fun fail(recordId:String){if(id==recordId&&active)failures++}
    @Synchronized fun sample(recordId:String,at:Long,raw:JSONObject){
        if(!active||recordId!=id||at<start)return
        val values=raw.optJSONObject("values")?:return
        for(k in listOf("ramTotal","storageTotal","ramInstalledGB","storageInstalledGB","batteryCycles","batteryFullMah","batteryDesignMah","batteryHealthPercent","ramType","storageTechnology","storageModel"))if(!metadata.has(k)&&!values.isNull(k))metadata.put(k,values.get(k))
        val status=raw.optJSONObject("status")
        if(status!=null)for(k in missingKeys){
            if(values.isNull(k)&&!status.isNull(k)&&k !in missing){
                val reason=status.optString(k).take(120)
                if(reason.isNotBlank())missing[k]=(at-start) to reason
            }
        }
        val sources=raw.optJSONObject("sources")?:JSONObject()
        val times=raw.optJSONObject("fieldSampledAt")
        val buckets=TreeMap<Long,MutableMap<String,Double>>()
        val provenance=mutableMapOf<String,String>()
        fun add(key:String,value:Double?,source:String){
            val period=period(key)
            val sampled=times?.optLong(key,at)?:at
            if(sampled<start||sampled>at)return
            // CPU readings retain their acquisition timestamp; reject old cached counters.
            if((key=="cpuUsage"||key.matches(Regex("core\\d+(Usage|MHz|Limit)")))&&at-sampled>7000L)return
            if(value!=null&&value.isFinite()&&kotlin.math.abs(value)<=9e15&&sampled-(lastQueued[key]?:Long.MIN_VALUE/2)>=period*0.85){
                buckets.getOrPut(sampled){linkedMapOf()}[key]=value
                provenance[key]=source.take(100);lastQueued[key]=sampled
            }
        }
        for(key in listOf("cpuUsage","gpuUsage","gpuFrequency","gpuMaxFrequency","cpuTemperature","gpuTemperature","ramUsed","ramAvailable","swapUsed","batteryPercent","batteryC","batteryMa","batteryVoltage","batteryPowerW","batteryDrainRatePctH","thermalStatus","thermalHeadroom","dashboardDisplayHz","rxKBps","txKBps","diskReadMiBs","diskWriteMiBs","memoryFrequency","rxBytes","txBytes","zramMemory")){
            add(key,values.optDouble(key,Double.NaN).takeIf { it.isFinite() },sources.optString(key,"Unknown"))
        }
        val cores=values.optJSONArray("cores")
        if(cores!=null){
            for(i in 0 until minOf(cores.length(),32)){
                val core=cores.optJSONObject(i)?:continue;val n=core.optInt("id",-1)
                if(n !in 0..255)continue
                val policy=core.optString("policy","").takeIf { it.matches(Regex("policy\\d+")) }
                if(policy!=null&&!clusters.containsKey(n))clusters[n]=policy
                val maxMHz=core.optDouble("maxMHz",Double.NaN)
                if(maxMHz.isFinite()&&maxMHz>0&&maxMHz>metadata.optDouble("cpuMaxMHz",0.0))metadata.put("cpuMaxMHz",maxMHz)
                if(core.opt("online")==false)continue
                add("core"+n+"MHz",core.optDouble("mhz",Double.NaN),core.optString("source","Unknown"))
                add("core"+n+"Usage",core.optDouble("usage",Double.NaN),"CPU counters")
                add("core"+n+"Limit",core.optDouble("scalingMaxMHz",Double.NaN),"Scaling policy maximum")
            }
        }
        for((sampled,valuesAt) in buckets){
            val s=Sample(sampled-start,valuesAt,provenance.filterKeys{it in valuesAt})
            if(s.at<=watermark)accept(s)
            else if(pending.size<32)pending.addLast(s) else dropped++
        }
    }
    @Synchronized fun advance(recordId:String,elapsed:Long,terminal:Boolean,foreground:String=""){
        if(id==recordId&&active&&foreground.isNotBlank()&&foreground!=lastApp){
            lastApp=foreground
            if(events.length()<512)events.put(JSONObject().put("ms",elapsed.coerceAtLeast(0)).put("packageName",foreground.take(200)))
        }
        if(id!=recordId||!active)return
        watermark=maxOf(watermark,elapsed.coerceAtLeast(0))
        coarsen(watermark)
        val confirmed=pending.filter{it.at<=watermark}.sortedBy{it.at}
        pending.removeAll{it.at<=watermark}
        confirmed.forEach(::accept)
        if(terminal){dropped+=pending.size;pending.clear();active=false}
    }
    private fun coarsen(at:Long){
        while(at/width>=capacity){
            for(t in tracks.values){
                val merged=TreeMap<Long,Bucket>()
                for((i,b) in t.bins)merged.getOrPut(i/2){Bucket()}.merge(b)
                t.bins.clear();t.bins.putAll(merged)
            }
            width*=2
        }
    }
    private fun accept(s:Sample){
        coarsen(s.at)
        for((key,value) in s.values){
            if(key=="batteryDrainRatePctH"){
                hourlyDrain.add(s.at,value,if(recordingCadence)PerformanceCadence.POWER_MAX_GAP_MS else 2500L)
                continue
            }
            if(key !in tracks&&tracks.size>=120)continue
            val t=tracks.getOrPut(key){Track()}
            if(s.at<=t.lastAt)continue
            val dt=s.at-t.lastAt
            if((key=="rxBytes"||key=="txBytes")&&t.last!=null&&dt in 1..(if(recordingCadence)PerformanceCadence.NETWORK_MAX_GAP_MS else 5000L)&&value>=t.last!!){
                if(key=="rxBytes"){rxTotal+=value-t.last!!;rxPairs++}else{txTotal+=value-t.last!!;txPairs++}
            }
            if(t.lastAt>=0&&dt in 1..(period(key)*2)){
                t.covered+=dt
                if((key=="cpuTemperature"||key=="gpuTemperature")&&(t.last?:0.0)>=90&&value>=90)t.above90+=dt
            }
            t.bins.getOrPut(s.at/width){Bucket()}.add(value,s.at)
            t.total.add(value,s.at)
            if(t.first==null)t.first=value
            t.last=value;t.lastAt=s.at
            s.sources[key]?.let { if(t.sources.size<8)t.sources.add(it) }
            if(key=="batteryPowerW"||key=="batteryMa"){
                val sample=ElectricalSample(s.at,value,s.sources[key]?:"Unknown")
                val old=if(key=="batteryPowerW")previousPower else previousCurrent
                val maxGap=if(recordingCadence)PerformanceCadence.POWER_MAX_GAP_MS else 2500L
                if(old!=null&&sample.source==old.source&&sample.at-old.at in 1..maxGap){
                    val delta=sample.at-old.at
                    val discharge=old.value<=0&&value<=0
                    val charge=old.value>=0&&value>=0
                    // Do not infer a zero-crossing time between sparse samples.
                    if(discharge||charge){
                        val area=(old.value+value)/2*delta/3600000
                        if(key=="batteryPowerW"){
                            powerTime+=delta
                            if(discharge&&area<0){energy-=area;dischargeTime+=delta}
                            else if(charge&&area>0)chargingEnergy+=area
                        }else{
                            currentCoverageMs+=delta
                            if(discharge&&area<0){consumedMah-=area;electricalDischargeMs+=delta}
                            else if(charge&&area>0)chargedMah+=area
                        }
                    }else if(key=="batteryPowerW")powerTransitionMs+=delta
                }
                if(key=="batteryPowerW")previousPower=sample else previousCurrent=sample
            }
        }
        if(tracks.values.sumOf { it.bins.size }>18000)coarsen(width*capacity)
    }
    /** Release only after the terminal session transaction succeeds. */
    @Synchronized fun releaseSaved(recordId:String){
        if(id!=recordId||active)return
        tracks.clear();pending.clear();clusters.clear();lastQueued.clear();missing.clear()
        metadata=JSONObject();events=JSONArray();previousPower=null;previousCurrent=null;hourlyDrain.reset();id=""
    }
    @Synchronized fun snapshot(recordId:String):JSONObject?{
        if(id!=recordId)return null
        fun round(v:Double)=kotlin.math.round(v*1000)/1000
        val data=JSONObject()
        for((key,t) in tracks){
            if(t.total.n==0L||key=="rxBytes"||key=="txBytes")continue
            val points=JSONArray()
            for((i,b) in t.bins)points.put(JSONArray(listOf(i,round(b.sum/b.n),round(b.min),round(b.max),b.n,b.firstAt,b.lastAt)))
            data.put(key,JSONObject().put("points",points).put("count",t.total.n).put("avg",round(t.total.sum/t.total.n))
                .put("min",round(t.total.min)).put("max",round(t.total.max)).put("first",t.first).put("last",t.last)
                .put("coveredMs",t.covered).put("above90Ms",t.above90).put("expectedMs",period(key)).put("firstAt",t.total.firstAt).put("lastAt",t.total.lastAt).put("sources",JSONArray(t.sources)))
        }
        val unavailable=JSONObject()
        for((key,entry) in missing)if(entry.first<=watermark&&!data.has(key)&&metadata.isNull(key))unavailable.put(key,entry.second)
        return JSONObject().put("version",2).put("bucketMs",width).put("series",data).put("metadata",metadata).put("unavailableMetrics",unavailable)
            .put("clusters",JSONObject(clusters.mapKeys { it.key.toString() })).put("failedReads",failures).put("discardedSamples",dropped).put("appEvents",events)
            .put("receivedBytes",if(rxPairs>0)rxTotal else JSONObject.NULL).put("sentBytes",if(txPairs>0)txTotal else JSONObject.NULL)
            .put("networkScope","device").put("appNetworkStatus","unavailable").put("appEventScope","trackedTarget")
            .put("energyWh",if(dischargeTime>0)energy else JSONObject.NULL).put("chargingWh",if(powerTime>0)chargingEnergy else JSONObject.NULL)
            .put("dischargeMs",dischargeTime).put("powerCoverageMs",powerTime).put("powerTransitionMs",powerTransitionMs)
            .put("consumedMah",if(currentCoverageMs>0)consumedMah else JSONObject.NULL).put("chargedMah",if(currentCoverageMs>0)chargedMah else JSONObject.NULL)
            .put("currentCoverageMs",currentCoverageMs).put("currentDischargeMs",electricalDischargeMs).put("currentCapacityConvention","reported_current")
            .put("samplingDiagnostics",JSONObject().put("batchCount",batchCount).put("meanBatchMs",if(batchCount>0)batchTotalMs.toDouble()/batchCount else 0.0).put("maxBatchMs",batchMaxMs))
            .put("averageDischargeW",if(dischargeTime>0)energy*3600000/dischargeTime else JSONObject.NULL)
            .put("hourlyDrainPct",hourlyDrain.estimate(watermark)?:JSONObject.NULL).put("hourlyDrainCoverageMs",hourlyDrain.coveredMs)
            .put("hourlyDrainMethod",if(hourlyDrain.coveredMs>0)"verified_same_supply" else "unavailable")
    }
}
