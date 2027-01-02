import {accentColor} from './UIModel';
export type FrameStatistics={low5?:number|null;low1?:number|null;low01?:number|null;p50?:number|null;p95?:number|null;p99?:number|null;p999?:number|null;jitter?:number|null;over33?:number;over50?:number;over100?:number;ranges?:number[];rangeMs?:number[]};
export type Track={points:([number,number,number,number,number]|[number,number,number,number,number,number,number])[];count:number;avg:number;min:number;max:number;first:number;last:number;coveredMs:number;expectedMs?:number;firstAt?:number;lastAt?:number;above90Ms?:number;sources?:string[]};
export type Telemetry={version:number;bucketMs:number;series:Record<string,Track>;metadata?:Record<string,string|number|null>;clusters?:Record<string,string>;energyWh?:number|null;chargingWh?:number|null;consumedMah?:number|null;chargedMah?:number|null;currentCoverageMs?:number;currentDischargeMs?:number;powerTransitionMs?:number;hourlyDrainMethod?:string;currentCapacityConvention?:string;samplingDiagnostics?:Record<string,number>;unavailableMetrics?:Record<string,string>;dischargeMs?:number;powerCoverageMs?:number;averageDischargeW?:number|null;hourlyDrainPct?:number|null;hourlyDrainCoverageMs?:number;receivedBytes?:number|null;sentBytes?:number|null;networkScope?:'device';appNetworkStatus?:'unavailable';appEventScope?:'trackedTarget';failedReads?:number;discardedSamples?:number;appEvents?:{ms:number;packageName:string}[]};
export type FpsDetailRow=[number,number,number,number,number,number,number,number,number,boolean,(string|null)?];
export type SampleStatistics={count:number;minimum?:number|null;maximum?:number|null;jitter?:number|null};
export type ReportSession={id:string;packageName:string;startedAt:number;updatedAt:number;historyStatus:string;stopReason?:string;captureDiagnostics?:Record<string,number>;average?:number|null;minimum?:number|null;maximum?:number|null;low?:number|null;frames?:number;observedMs?:number;recordingElapsedMs?:number;bucketMs?:number;detailVersion?:number;detailThrough?:number;detailStoredThrough?:number;detailLimitMs?:number;fpsDetail?:FpsDetailRow[];sampleStatistics?:SampleStatistics;points?:{ms:number;fps:number;count?:number;observedMs?:number;peakMs?:number;minMs?:number;startMs?:number;endMs?:number}[];frameTimes?:number[];minimumKind?:string;frameStatistics?:FrameStatistics;telemetry?:Telemetry;appStats?:{packageName:string;frames:number;observedMs:number;average:number}[];apps?:string[];note?:string;customName?:string};
export type Point={start:number;end:number;avg:number;min:number;max:number;count:number;sampleStart?:number;sampleEnd?:number;segment?:number;coverageMs?:number;observedMs?:number;sourcePackage?:string};
export type Series={id:string;label:string;unit:string;points:Point[];color:string;min?:number;max?:number;avg?:number;coveredMs?:number;sources?:string[];expectedMs?:number;durationMs?:number;dash?:boolean;cpuAxisMax?:number};
export type Window={start:number;end:number};
export const colors=['#2196F3','#F59E0B','#A855F7','#22C55E','#06B6D4','#EF4444','#2563EB','#EAB308','#737373','#D946EF'];
export const finite=(x:unknown):x is number=>typeof x==='number'&&Number.isFinite(x);
export const elapsed=(s:ReportSession)=>Math.max(1,finite(s.recordingElapsedMs)?s.recordingElapsedMs:finite(s.observedMs)?s.observedMs:0);
export const fmt=(x:unknown,d=1)=>finite(x)?x.toFixed(d):'-';
export const chartTitles={overview:'Combined performance',fps:'FPS timeline',interval:'Frame interval & spikes',recent:'Recent presentation intervals',cpuUsage:'CPU utilization',cpuFrequency:'CPU frequency',coreUsage:'Individual core utilization',coreFrequency:'Individual core frequency',limits:'CPU policy limits',gpu:'GPU frequency & utilization',temperature:'CPU temperature',gpuTemperature:'GPU temperature',batteryTemperature:'Battery temperature',power:'Battery power & charge',electrical:'Battery current & voltage',thermal:'Thermal status',memory:'Memory & swap',network:'Device network activity',storage:'Storage I/O',display:'Display refresh rate'} as const;
export type ReportKind=keyof typeof chartTitles;
const specs:Record<string,[string,string]>={gpuUsage:['GPU utilization','%'],gpuFrequency:['GPU frequency','MHz'],cpuTemperature:['CPU temperature','°C'],gpuTemperature:['GPU temperature','°C'],batteryC:['Battery temperature','°C'],batteryPercent:['Charge level','%'],batteryPowerW:['Signed battery power','W'],batteryMa:['Battery current','mA'],batteryVoltage:['Battery voltage','V'],thermalStatus:['Thermal severity','level'],thermalHeadroom:['Thermal headroom','ratio'],ramUsed:['RAM used','GiB'],ramAvailable:['RAM available','GiB'],swapUsed:['Swap used','GiB'],zramMemory:['ZRAM memory','GiB'],rxKBps:['Receive','kB/s'],txKBps:['Send','kB/s'],diskReadMiBs:['Read','MiB/s'],diskWriteMiBs:['Write','MiB/s'],dashboardDisplayHz:['Display refresh','Hz'],memoryFrequency:['DDR frequency','MHz'],gpuMaxFrequency:['GPU maximum','MHz']};
function trackSeries(s:ReportSession,key:string,label:string,unit:string,color:string):Series|null{
 const t=s.telemetry?.series?.[key],w=s.telemetry?.bucketMs;
 if(!t||!finite(w)||w<=0||!Array.isArray(t.points))return null;
 const factor=unit==="GiB"?1.073741824:unit==="MiB/s"?1.048576:unit==="kB/s"?0.001:1;
 unit=unit==="GiB"?"GB":unit==="MiB/s"||unit==="kB/s"?"MB/s":unit;
 const end=elapsed(s);
 const points=t.points.filter(p=>Array.isArray(p)&&(p.length===5||p.length===7)&&p.every(finite)&&p[0]>=0&&p[0]*w<=end&&p[4]>0&&p[2]<=p[1]&&p[1]<=p[3]).map(p=>({start:p[0]*w,end:Math.min(end,(p[0]+1)*w),avg:p[1]*factor,min:p[2]*factor,max:p[3]*factor,count:p[4],sampleStart:p[5],sampleEnd:p[6]})).sort((a,b)=>a.start-b.start);
 if(!points.length)return null;
 return {id:key,label,unit,color,points,avg:t.avg*factor,min:t.min*factor,max:t.max*factor,coveredMs:t.coveredMs,sources:t.sources,durationMs:end,expectedMs:(key==='diskReadMiBs'||key==='diskWriteMiBs')&&t.expectedMs===1000?5000:t.expectedMs};
}
function metric(s:ReportSession,key:string,i:number):Series|null{const [label,unit]=specs[key]??[key,''];return trackSeries(s,key,label,unit,key==='batteryPowerW'?accentColor('Ice',false):key==='batteryPercent'?accentColor('Mint',false):colors[i%colors.length]);}
export function hasDetailedFps(s:ReportSession):boolean{
 return (s.detailVersion===1||s.detailVersion===2)&&Array.isArray(s.fpsDetail)&&finite(s.detailThrough)&&Number.isInteger(s.detailThrough)&&s.detailThrough>=0&&s.detailThrough<=(s.detailVersion===2?28800:7200)&&s.detailThrough===s.detailStoredThrough&&finite(s.detailLimitMs)&&elapsed(s)<=s.detailLimitMs;
}
export function fpsResolution(s:ReportSession):string{
 return hasDetailedFps(s)?(s.detailVersion===2?'250ms':'1s')+' samples · ≥80% coverage':(s.detailVersion===1||s.detailVersion===2)?'Compact history · detail unavailable or limit exceeded':(finite(s.bucketMs)?s.bucketMs/1000+'s':'Legacy')+' recorded buckets';
}
export function fpsSeries(s:ReportSession,interval=false):Series{
 const w=finite(s.bucketMs)&&s.bucketMs>0?s.bucketMs:1000,end=elapsed(s);
 const detailed=hasDetailedFps(s),detailWidth=s.detailVersion===2?250:1000;
 const points:Point[]=detailed?(s.fpsDetail??[]).flatMap(p=>{
   if(!Array.isArray(p)||(p.length!==10&&p.length!==11)||!p.slice(0,9).every(finite)||!Number.isInteger(p[0])||p[0]<0||p[0]>=7200000/detailWidth||p[0]*detailWidth>=end||p[1]<=0||p[2]<=0||p[3]<=0||p[4]<p[3]||p[5]>p[6]||p[7]<0||p[7]>detailWidth||(!interval&&p[9]!==true))return [];
   const start=p[0]*detailWidth,stop=Math.min(end,start+detailWidth),avg=interval?p[2]/p[1]:p[1]*1000/p[2];
   const sampleStart=Math.max(start,Math.min(stop,p[5])),sampleEnd=Math.max(start,Math.min(stop,p[6]));
   if(sampleEnd<=sampleStart||!finite(avg))return [];
   return [{start,end:stop,avg,min:interval?p[3]:avg,max:interval?p[4]:avg,count:p[1],sampleStart,sampleEnd,coverageMs:p[7],observedMs:p[2],segment:p[8],sourcePackage:typeof p[10]==='string'?p[10]:undefined}];
 }):(s.points??[]).filter(p=>finite(p.ms)&&p.ms>=0&&p.ms<=end&&finite(p.fps)&&p.fps>0).map(p=>{
  const start=finite(p.startMs)?p.startMs:Math.floor(p.ms/w)*w,v=interval?1000/p.fps:p.fps;
  return {start,end:Math.min(end,finite(p.endMs)?p.endMs:start+w),avg:v,min:interval&&finite(p.minMs)&&p.minMs>0?p.minMs:v,max:interval&&finite(p.peakMs)&&p.peakMs>0?p.peakMs:v,count:p.count??1,observedMs:p.observedMs};
 }).filter(p=>p.start>=0&&p.end>p.start);
 points.sort((a,b)=>a.start-b.start);
 const minimum=points.length?Math.min(...points.map(p=>p.min)):undefined,maximum=points.length?Math.max(...points.map(p=>p.max)):undefined;
 return {id:interval?'interval':'fps',label:interval?'Presentation interval':'FPS',unit:interval?'ms':'FPS',color:colors[0],points,avg:interval&&finite(s.average)&&s.average>0?1000/s.average:finite(s.average)?s.average:undefined,min:minimum,max:maximum,coveredMs:s.observedMs,durationMs:end};
}
const nonNull=<T>(x:T|null):x is T=>x!==null;
/** Stable policy colors shared by grouped and individual CPU charts.
 * Match the requested 2+3+2+1 topology by membership, not by policy name.
 * For other topologies only reserve red for a uniquely evidenced singleton prime. */
export function cpuPolicyColors(s:ReportSession):Map<string,string>{
 const t=s.telemetry,tracks=t?.series??{},topology=t?.clusters??{};
 const ids=[...new Set([...Object.keys(topology).filter(k=>/^\d+$/.test(k)),...Object.keys(tracks).flatMap(k=>{const m=/^core(\d+)(?:MHz|Usage|Limit)$/.exec(k);return m?[m[1]]:[];})])].sort((a,b)=>Number(a)-Number(b));
 const groups=new Map<string,string[]>();
 for(const id of ids){const key=topology[id]??'core'+id,members=groups.get(key)??[];members.push(id);groups.set(key,members);}
 const blue=accentColor('Ice',false),purple=accentColor('Violet',false),green=accentColor('Mint',false),red=accentColor('Rose',false);
 const requested=new Map([['0,1',blue],['2,3,4',purple],['5,6',green],['7',red]]);
 if(groups.size===requested.size&&[...groups.values()].every(m=>requested.has(m.join(','))))return new Map([...groups].map(([key,m])=>[key,requested.get(m.join(','))!]));
 const nonPrime=[blue,purple,green,accentColor('Amber',false),'#4265EB','#14B8A6','#F97316','#737373'];
 // A recorded limit/clock alone is not sufficient unless the reported hardware
 // maximum agrees and every policy has evidence; unknown topology stays ungraded.
 const hardwareMax=t?.metadata?.cpuMaxMHz;
 const maxima=[...groups].map(([key,m])=>({key,m,max:Math.max(0,...m.flatMap(id=>[tracks['core'+id+'Limit']?.max,tracks['core'+id+'MHz']?.max]).filter(finite))}));
 const highest=Math.max(0,...maxima.map(v=>v.max)),candidates=maxima.filter(v=>v.max===highest);
 const prime=Object.keys(topology).length>0&&finite(hardwareMax)&&hardwareMax>0&&highest===hardwareMax&&maxima.every(v=>v.max>0)&&candidates.length===1&&candidates[0].m.length===1?candidates[0].key:undefined;
 // Rank other recorded policies only when each has a distinct observed ceiling;
 // otherwise preserve deterministic membership order without claiming a role.
 const other=maxima.filter(v=>v.key!==prime);
 const ranked=other.every(v=>v.max>0)&&new Set(other.map(v=>v.max)).size===other.length
  ? [...other].sort((a,b)=>a.max-b.max):other;
 const assigned=new Map(ranked.map((v,i)=>[v.key,ranked.length===3?[blue,green,purple][i]:nonPrime[i%nonPrime.length]]));
 return new Map([...groups.keys()].map(key=>[key,key===prime?red:assigned.get(key)??blue]));
}
function coreSeries(s:ReportSession,suffix:string,cluster:boolean):Series[]{
 const unit=suffix==='Usage'?'%':'MHz';
 const ids=Object.keys(s.telemetry?.series??{}).filter(k=>new RegExp('^core[0-9]+'+suffix+'$').test(k)).map(k=>Number(k.slice(4,-suffix.length))).sort((a,b)=>a-b);
 const policyColors=cpuPolicyColors(s);
 const all=ids.map(id=>trackSeries(s,'core'+id+suffix,'CPU '+id,unit,policyColors.get(s.telemetry?.clusters?.[String(id)]??'core'+id)??colors[0])).filter(nonNull);
 if(suffix==='MHz'){
  const metadataMax=s.telemetry?.metadata?.cpuMaxMHz;
  let highest=finite(metadataMax)&&metadataMax>0?metadataMax:0;
  for(const [key,t] of Object.entries(s.telemetry?.series??{}))if(/^core\d+(MHz|Limit)$/.test(key)&&finite(t.max))highest=Math.max(highest,t.max);
  for(const row of all)for(const p of row.points)highest=Math.max(highest,p.max);
  for(const row of all)row.cpuAxisMax=highest>0?highest:300;
 }
 if(!cluster)return all;
 const groups=new Map<string,Series[]>();
 for(const a of all){const id=a.id.slice(4,-suffix.length),policy=s.telemetry?.clusters?.[id];if(!policy)continue;const list=groups.get(policy)??[];list.push(a);groups.set(policy,list);}
 return [...groups.entries()].map(([key,list])=>{
  const bins=new Map<number,Point[]>();
  for(const series of list)for(const p of series.points){const b=bins.get(p.start)??[];b.push(p);bins.set(p.start,b);}
  const points=[...bins.entries()].sort((a,b)=>a[0]-b[0]).map(([start,b])=>({start,end:Math.max(...b.map(p=>p.end)),avg:b.reduce((sum,p)=>sum+p.avg,0)/b.length,min:Math.min(...b.map(p=>p.min)),max:Math.max(...b.map(p=>p.max)),count:b.reduce((sum,p)=>sum+p.count,0),sampleStart:Math.min(...b.map(p=>p.sampleStart??p.start)),sampleEnd:Math.max(...b.map(p=>p.sampleEnd??p.end))}));
  const label=Object.entries(s.telemetry?.clusters??{}).filter(([id,policy])=>/^\d+$/.test(id)&&policy===key).map(([id])=>Number(id)).sort((a,b)=>a-b).join(',');
  return {id:key+suffix,label:'CPU '+label,unit,color:policyColors.get(key)??list[0].color,points,min:Math.min(...points.map(p=>p.min)),max:Math.max(...points.map(p=>p.max)),avg:points.reduce((sum,p)=>sum+p.avg,0)/points.length,expectedMs:list[0]?.expectedMs,durationMs:list[0]?.durationMs,cpuAxisMax:list[0]?.cpuAxisMax};
 });
}
export function graphSeries(s:ReportSession,kind:ReportKind):Series[]{
 const keys:Partial<Record<ReportKind,string[]>>={gpu:['gpuFrequency','gpuUsage','gpuMaxFrequency'],temperature:['cpuTemperature'],gpuTemperature:['gpuTemperature'],batteryTemperature:['batteryC'],power:['batteryPowerW','batteryPercent'],electrical:['batteryMa','batteryVoltage'],thermal:['thermalStatus','thermalHeadroom'],memory:['ramUsed','ramAvailable','swapUsed','memoryFrequency','zramMemory'],network:['rxKBps','txKBps'],storage:['diskReadMiBs','diskWriteMiBs'],display:['dashboardDisplayHz']};
 if(kind==='fps'||kind==='interval')return [fpsSeries(s,kind==='interval')];
 if(kind==='overview')return [fpsSeries(s),metric(s,'gpuUsage',2),metric(s,'batteryC',3)].filter(nonNull);
 if(kind==='cpuUsage')return coreSeries(s,'Usage',true);
 if(kind==='cpuFrequency')return coreSeries(s,'MHz',true);
 if(kind==='coreUsage')return coreSeries(s,'Usage',false);
 if(kind==='coreFrequency')return coreSeries(s,'MHz',false);
 if(kind==='limits')return coreSeries(s,'Limit',true);
 if(kind==='recent')return [{id:'recent',label:'Recent intervals',unit:'ms',color:colors[0],points:(s.frameTimes??[]).filter(v=>finite(v)&&v>0).map((v,i)=>({start:i,end:i+1,avg:v,min:v,max:v,count:1}))}];
 return (keys[kind]??[]).map((k,i)=>metric(s,k,i)).filter(nonNull);
}
export function pointAt(series:Series,at:number):Point|undefined{
 let lo=0,hi=series.points.length-1;
 while(lo<=hi){const mid=(lo+hi)>>>1,p=series.points[mid];if(at<p.start)hi=mid-1;else if(at>=p.end&&!(at===p.end&&mid===series.points.length-1))lo=mid+1;else return p.segment!==undefined&&(at<(p.sampleStart??p.start)||at>(p.sampleEnd??p.end))?undefined:p;}
 return undefined;
}
/** The plotted position of a recorded sample or aggregate bucket. */
export function pointPlotTime(p:Point):number{
 return ((p.sampleStart??p.start)+(p.sampleEnd??p.end))/2;
}
/** Cursor lookup only; never inserts values into recorded series or changes strict analysis. */
export function tooltipPointAt(series:Series,at:number):{point:Point;nearest:boolean;sampleAt:number}|undefined{
 if(!finite(at)||at<0||(finite(series.durationMs)&&at>series.durationMs))return undefined;
 const exact=pointAt(series,at);
 if(exact)return {point:exact,nearest:false,sampleAt:pointPlotTime(exact)};
 const pts=series.points;
 let lo=0,hi=pts.length;
 while(lo<hi){const mid=(lo+hi)>>>1;if(pts[mid].start<=at)lo=mid+1;else hi=mid;}
 const before=pts[lo-1],after=pts[lo];
 // Frame windows are measurements over time, not a periodic hardware reading.
 // Only snap inside a partially covered valid window; never bridge an invalid/missing window.
 if(series.unit==='FPS'||series.unit==='ms'){
  if(!before||before.segment===undefined||at<before.start||at>=before.end||!finite(before.sampleStart)||!finite(before.sampleEnd))return undefined;
  const distance=Math.min(Math.abs(at-before.sampleStart),Math.abs(at-before.sampleEnd));
  if(distance>(before.end-before.start)*.2)return undefined;
  return {point:before,nearest:true,sampleAt:pointPlotTime(before)};
 }
 if(!finite(series.expectedMs)||series.expectedMs<=0)return undefined;
 const cadence=series.expectedMs;
 // Normal jitter/late samples share the same continuity policy as the graph.
 // A genuine long outage is not filled; only a close recorded neighbor may be selected.
 const tolerance=before&&after&&connected(before,after,cadence)?cadence*1.25:cadence*.85;
 let best:{point:Point;nearest:boolean;sampleAt:number}|undefined,bestDistance=Infinity;
 for(const p of [before,after]){
  if(!p||p.segment!==undefined||!finite(p.sampleStart)||!finite(p.sampleEnd)||p.sampleStart>p.sampleEnd)continue;
  const distance=Math.min(Math.abs(at-p.sampleStart),Math.abs(at-p.sampleEnd));
  if(distance>tolerance||distance>=bestDistance)continue;
  best={point:p,nearest:true,sampleAt:pointPlotTime(p)};bestDistance=distance;
 }
 return best;
}
export function normalizeWindow(w:Window,total:number,minimum=1000):Window{
 const span=Math.max(Math.min(total,minimum),Math.min(total,w.end-w.start)),start=Math.max(0,Math.min(total-span,w.start));
 return {start,end:start+span};
}
export function zoomWindow(w:Window,total:number,factor:number,center:number,minimum=1000):Window{
 const span=w.end-w.start,next=Math.min(total,Math.max(Math.min(minimum,total),span/factor));
 const ratio=span>0?Math.max(0,Math.min(1,(center-w.start)/span)):.5;
 return normalizeWindow({start:center-next*ratio,end:center+next*(1-ratio)},total,minimum);
}
export function connected(a:Point,b:Point,expectedMs?:number):boolean{
 if(a.segment!==undefined||b.segment!==undefined)return a.segment===b.segment&&b.start<=a.end+1;
 if(finite(expectedMs)&&finite(a.sampleEnd)&&finite(b.sampleStart))return b.sampleStart-a.sampleEnd<=expectedMs*2.5;
 return b.start<=a.end+1;
}
/** Separate true continuity runs before selecting chronological extrema per screen column.
 * FPS links missing windows within the same rendering segment; other series
 * retain continuity runs. Preserve first/last and chronological extrema. */
export function displayPoints(series:Series,window:Window):Point[]{
 // Missing buckets are not measurements. Preserve real zero values and timestamps.
 return series.points.filter(p=>p.count>0&&p.end>window.start&&p.start<window.end);
}
export function fpsAxisCeiling(peak:number):number{
 const levels=[30,60,90,120,144,165,185];
 return levels.find(v=>v>Math.max(0,peak))??(peak<=185?185:Math.ceil(peak/30)*30);
}
export function renderRuns(series:Series,window:Window,pixels:number,fillMissing=false):Point[][]{
 const runs:Point[][]=[];let run:Point[]=[];let previous:Point|undefined;
 for(const p of displayPoints(series,window)){
  if(p.end<=window.start||p.start>=window.end)continue;
  if(previous&&(series.unit==='FPS'?(previous.segment!==undefined||p.segment!==undefined)&&previous.segment!==p.segment:!connected(previous,p,series.expectedMs))){if(run.length)runs.push(run);run=[];}
  run.push(p);previous=p;
 }
 if(run.length)runs.push(run);
 const span=Math.max(1,window.end-window.start),columns=Math.max(1,Math.floor(pixels));
 return runs.map(points=>{
  const out:Point[]=[];let group:Point[]=[];let last=-1;
  const flush=()=>{if(!group.length)return;
    const indices=new Set([0,group.length-1]);
    for(const [field,low] of [['avg',true],['avg',false],['min',true],['max',false]] as const){
      let best=0;for(let i=1;i<group.length;i++)if(low?group[i][field]<group[best][field]:group[i][field]>group[best][field])best=i;
      indices.add(best);
    }
    for(const i of [...indices].sort((a,b)=>a-b))out.push(group[i]);group=[];
  };
  for(const p of points){const col=Math.min(columns-1,Math.max(0,Math.floor(((p.start+p.end)/2-window.start)*columns/span)));if(col!==last){flush();last=col;}group.push(p);}
  flush();return out;
 });
}
export function domains(series:Series[],window?:Window,fillMissing=false):Record<string,[number,number]>{
 const raw:Record<string,[number,number]>={};
 for(const s of series)for(const p of s.points){
  if((s.unit!=='FPS'&&s.cpuAxisMax===undefined&&window&&(p.end<=window.start||p.start>=window.end))||!finite(p.min)||!finite(p.max))continue;
  const old=raw[s.unit];raw[s.unit]=old?[Math.min(old[0],p.min),Math.max(old[1],p.max)]:[p.min,p.max];
 }
 const map:Record<string,[number,number]>={};
 for(const [unit,[lo,hi]] of Object.entries(raw)){
  if(unit==='FPS')map[unit]=[0,hi];
  else if(unit==='MHz'&&series.some(s=>s.cpuAxisMax!==undefined))map[unit]=[0,series.reduce((max,s)=>Math.max(max,s.cpuAxisMax??0),hi)];
  else if(unit==='°C'||unit==='MHz'){const pad=Math.max(unit==='°C'?2:1,(hi-lo)*.12,Math.abs(hi)*.025);map[unit]=[unit==='MHz'?Math.max(0,lo-pad):lo-pad,hi+pad];}
  else map[unit]=[Math.min(0,lo),Math.max(unit==='%'?100:unit==='FPS'?60:1,hi)];
 }
 return map;
}
export function frameTimeLog(unit:string,hi:number){return unit==='ms'&&hi>200;}
export function chartPosition(value:number,unit:string,ticks:number[]):number{
 const lo=ticks[0],hi=ticks[ticks.length-1];
 const f=(n:number)=>frameTimeLog(unit,hi)?Math.log1p(Math.max(0,n)/10):n;
 return (f(value)-f(lo))/Math.max(1e-9,f(hi)-f(lo));
}
export function chartTicks(unit:string,lo:number,hi:number,cpuFrequency=false):number[]{
 if(frameTimeLog(unit,hi)){const ticks=[0,10,30,100];for(let v=300;v<hi;v*=3.333333333)ticks.push(Math.round(v));if(hi/ticks[ticks.length-1]<1.35&&ticks.length>4)ticks.pop();ticks.push(Math.max(Math.ceil(hi),ticks[ticks.length-1]+1));return ticks;}
 if(unit==='FPS'&&lo===0&&hi<=600){const cap=fpsAxisCeiling(hi),ticks=[0,30,60,90,120,144,165,185].filter(v=>v<=cap);for(let v=210;v<=cap;v+=30)ticks.push(v);if(ticks[ticks.length-1]<cap)ticks.push(cap);return ticks;}
 if(unit==='MHz'&&cpuFrequency&&finite(hi)&&hi>0&&hi<=15000){const ticks=[0];for(let v=300;v<hi;v+=300)ticks.push(v);ticks.push(hi);return ticks;}
 return axisTicks(lo,hi);
}
/** Retain every gridline; omit only a penultimate label that would collide with the exact maximum. */
export function showCpuTickLabel(ticks:number[],index:number,plotHeight:number):boolean{
 const last=ticks.length-1;
 if(index===0||index===last)return true;
 const scale=plotHeight/Math.max(1,ticks[last]-ticks[0]);
 let previous=0;
 for(let i=1;i<=index;i++){
  if((ticks[i]-ticks[previous])*scale>=13&&(ticks[last]-ticks[i])*scale>=13){if(i===index)return true;previous=i;}
 }
 return false;
}
export function analysis(s:ReportSession,socThreshold=90,batteryThreshold=45):string[]{
 const notes:string[]=[],t=s.telemetry?.series??{},f=s.frameStatistics;
 for(const [key,label] of [['cpuTemperature','CPU'],['gpuTemperature','GPU']]){
  const track=t[key];if(track&&track.max>=socThreshold)notes.push(label+' sensor reached '+fmt(track.max)+'°C (threshold '+socThreshold+'°C).'+(socThreshold===90?' Approx. '+fmt((track.above90Ms??0)/1000,1)+'s between adjacent readings both at or above 90°C.':''));
 }
 if(t.batteryC&&t.batteryC.max>=batteryThreshold)notes.push('Battery temperature reached '+fmt(t.batteryC.max)+'°C ('+batteryThreshold+'°C report threshold).');
 if(f&&finite(f.over50)&&f.over50>0)notes.push(f.over50+' measured presentation intervals exceeded 50ms. These are long intervals, not Android deadline-jank counts.');
 const fps=fpsSeries(s);
 const segment=(start:number,end:number)=>fps.points.filter(p=>p.start>=start&&p.end<=end&&p.count>0);
 const early=segment(0,elapsed(s)*.25),late=segment(elapsed(s)*.75,elapsed(s));
 const weighted=(pts:Point[])=>pts.length?pts.reduce((sum,p)=>sum+p.count,0)/pts.reduce((sum,p)=>sum+p.count/p.avg,0):null;
 const a=weighted(early),b=weighted(late);
 if(a!=null&&b!=null&&early.length>=3&&late.length>=3&&b<a*.9)notes.push('Late-session sampled FPS is '+fmt(100*(a-b)/a)+'% lower than early-session sampled FPS. Workload changes may explain the difference.');
 const low=fps.points.filter(p=>finite(s.average)&&p.avg<s.average*.75);
 const gpu=metric(s,'gpuUsage',1);
 if(gpu&&low.length){const matches=low.filter(p=>(pointAt(gpu,(p.start+p.end)/2)?.avg??-1)>=90).length;if(matches)notes.push(matches+' low-FPS bucket(s) coincided with ≥90% measured GPU load. Possible GPU pressure; not proof of causation.');}
 if(s.recordingElapsedMs&&finite(s.observedMs)&&s.observedMs/s.recordingElapsedMs<.8)notes.push('Presentation coverage is below 80%. Treat averages and comparisons cautiously.');
 if(hasDetailedFps(s)){
  const rejected=(s.fpsDetail??[]).filter(row=>Array.isArray(row)&&row[9]!==true&&finite(row[1])&&row[1]>0);
  if(rejected.length) notes.push('Some measured intervals fall in incomplete or mixed-source FPS windows. Full-session averages and frame lows include accepted intervals; the FPS graph only shows windows with sufficient coverage. Inspect the frame interval graph for measured stalls.');
 }
 if((s.captureDiagnostics?.overlapLosses??0)>0)notes.push('Timestamp history rolled over before collection. Missing frames are not estimated.');
 return notes;
}
export function efficiency(s:ReportSession):number|null{
 const t=s.telemetry,d=elapsed(s);
 if(!t||!finite(s.average)||!finite(s.observedMs)||s.observedMs/d<.8||!finite(t.dischargeMs)||t.dischargeMs/d<.8||!finite(t.averageDischargeW)||t.averageDischargeW<=0)return null;
 if(finite(t.chargingWh)&&t.chargingWh>0)return null;
 return s.average/t.averageDischargeW;
}

export function transferMiB(bytes:unknown):string{
 return finite(bytes)&&bytes>=0?fmt(bytes/1e6,2)+' MB':'-';
}
export function energyDelta(a:unknown,b:unknown):string{
 return finite(a)&&finite(b)&&a>=0&&b>=0?fmt(b-a,3)+' Wh':'-';
}

/** Approved primary report presentation. Stored telemetry and definitions are unchanged. */
export const primaryKinds:ReportKind[]=['overview','interval','cpuUsage','cpuFrequency','power','temperature'];
export const secondaryKinds:ReportKind[]=['gpu','limits','gpuTemperature','batteryTemperature','electrical','thermal','memory','network','storage','display','recent'];
export const compactTitles:Partial<Record<ReportKind,string>>={overview:'FPS',interval:'Frame time (ms)',cpuUsage:'CPU usage (%)',cpuFrequency:'CPU frequency (MHz)',power:'Power (W)',temperature:'CPU temperature (°C)'};
export type SummaryValue={label:string;value:string;unit:string};
export function reportSummary(s:ReportSession):SummaryValue[]{
 const t=s.telemetry?.series,stat=s.frameStatistics,sampled=s.sampleStatistics;
 const unit=sampled?'1s FPS':s.minimumKind==='interval'?'Interval FPS':'FPS';
 return [{label:'MAX',value:fmt(sampled?sampled.maximum:s.maximum),unit},
 {label:'MIN',value:fmt(sampled?sampled.minimum:s.minimum),unit},
 {label:'AVG',value:fmt(s.average),unit:'FPS'},
 {label:'JITTER',value:fmt(sampled?sampled.jitter:stat?.jitter),unit:sampled?'1s FPS %':'Interval %'},
 {label:'5% LOW',value:fmt(stat?.low5),unit:'FPS'},
 {label:'AVG',value:fmt(t?.cpuTemperature?.avg),unit:'CPU °C'},
 {label:'MAX',value:fmt(t?.batteryC?.max),unit:'Battery °C'},
 {label:'AVG',value:fmt(s.telemetry?.averageDischargeW,2),unit:'Discharge W'}];
}
export function clusterReportKind(kind:ReportKind):ReportKind{return kind==='coreUsage'?'cpuUsage':kind==='coreFrequency'?'cpuFrequency':kind;}
export function compactSeries(s:ReportSession,kind:ReportKind):Series[]{
 kind=clusterReportKind(kind);
 let rows=graphSeries(s,kind).filter(v=>v.points.length);
 if(kind==='temperature')rows=rows.filter(v=>v.id==='cpuTemperature');
 const fixed:Record<string,string>={fps:'#2196F3',interval:'#06B6D4',gpuUsage:'#A855F7',batteryC:'#F97316',batteryPowerW:accentColor('Ice',false),batteryPercent:accentColor('Mint',false),cpuTemperature:'#F97316'};
 const clusters=['#A855F7','#06B6D4','#14B8A6','#F97316','#2563EB','#EF4444','#EAB308'];
 const cpuChart=['cpuUsage','cpuFrequency','coreUsage','coreFrequency','limits'].includes(kind);
 return rows.map((v,i)=>{
   const styled={...v,color:fixed[v.id]??(cpuChart||kind==='overview'&&v.unit==='%'?v.color:clusters[i%clusters.length]),label:v.id==='batteryC'&&kind==='overview'?'Battery temp':v.label};
   // Present discharge as positive and charge as negative; keep signed source data intact.
   return v.id==='batteryPowerW'?{...styled,label:'Battery draw',points:v.points.map(p=>({...p,avg:-p.avg,min:-p.max,max:-p.min})),min:finite(v.max)?-v.max:undefined,max:finite(v.min)?-v.min:undefined,avg:finite(v.avg)?-v.avg:undefined}:styled;
 });
}
export function thermalHeadline(s:ReportSession):string|null{
 const tracks=s.telemetry?.series;
 const candidates=[{label:'CPU',track:tracks?.cpuTemperature,threshold:90},{label:'GPU',track:tracks?.gpuTemperature,threshold:90},{label:'Battery',track:tracks?.batteryC,threshold:45}];
 const high=candidates.filter(v=>v.track&&finite(v.track.max)&&v.track.max>=v.threshold);
 if(!high.length)return null;
 return high.map(v=>v.label+' '+fmt(v.track?.max)+'°C'+(v.label!=='Battery'&&finite(v.track?.above90Ms)?' · ≥90°C ~'+fmt((v.track?.above90Ms??0)/1000,0)+'s':'')).join(' · ');
}
export function axisTicks(lo:number,hi:number):number[]{
 if(!finite(lo)||!finite(hi)||hi<=lo)return [0,1];
 const raw=(hi-lo)/4,pow=Math.pow(10,Math.floor(Math.log10(raw))),ratio=raw/pow;
 const step=(ratio<=1?1:ratio<=2?2:ratio<=2.5?2.5:ratio<=5?5:10)*pow;
 const start=Math.floor(lo/step)*step,end=Math.ceil(hi/step)*step;
 return Array.from({length:Math.min(12,Math.round((end-start)/step)+1)},(_,i)=>Number((start+i*step).toPrecision(10)));
}

export function defaultHidden(series:Series[],exclusive:boolean):string[]{
 if(!exclusive)return [];
 const preferred=series.some(s=>s.unit==='°C')?'°C':'%';
 return series.filter(s=>s.unit!=='FPS'&&s.unit!==preferred).map(s=>s.id);
}
export function toggleSeries(series:Series[],hidden:string[],id:string,exclusive:boolean):string[]{
 if(!hidden.includes(id))return [...hidden,id];
 const unit=series.find(s=>s.id===id)?.unit;
 const next=hidden.filter(k=>k!==id);
 if(exclusive&&unit&&unit!=='FPS'){
  for(const s of series)if(s.unit!=='FPS'&&s.unit!==unit&&!next.includes(s.id))next.push(s.id);
 }
 return next;
}
export function summaryStatusColor(status:SummaryStatus,light:boolean,muted:string):string{
 return status==='green'?reportColor('#B2D780',light,muted):status==='orange'?reportColor('#F5D17F',light,muted):status==='red'?reportColor('#E56680',light,muted):muted;
}
/** Metric identity uses the same theme accents; missing readings remain neutral.
 * Performance grades stay in sessionSummary and its overall status heading. */
export function summaryCircleColors(metric:SummaryCircle,light:boolean,muted:string):{ring:string;value:string}{
 const accent=metric.label==='Avg FPS'?'Rose':metric.label==='5% Low'?'Amber':metric.label==='Jitter'?'Mint':null;
 const color=accent&&metric.value!=='-'?accentColor(accent,light):muted;
 return {ring:color,value:color};
}
export function reportColor(color:string,light:boolean,ink:string):string{
 if(!light)return color;
 for(const accent of ['Ice','Violet','Mint','Rose','Amber'] as const){
  if(color.toUpperCase()===accentColor(accent,false))return accentColor(accent,true);
 }
 const darker:Record<string,string>={'#2196F3':'#1565C0','#22C55E':'#15803D','#A855F7':'#7E22CE','#F97316':'#C2410C','#EAB308':'#854D0E','#06B6D4':'#0E7490','#2563EB':'#1D4ED8','#EF4444':'#B91C1C','#14B8A6':'#0F766E','#F59E0B':'#B45309','#737373':'#525252','#D946EF':'#A21CAF','#EEEEEE':ink,'#83CDEC':'#197998','#83B9F5':'#2564A2','#E9A252':'#9A5410','#B28BE0':'#7546AD','#22D3EE':'#087B8C','#18A4A9':'#086E73','#FB923C':'#B5540B','#DF83B8':'#A63C7A','#E79B50':'#A85C13','#419AEF':'#1B65A7','#83D0EF':'#167C9A','#8B9FF7':'#4958AB','#C6A65B':'#80651B','#B2D780':'#487C29','#F5D17F':'#94651C','#E56680':'#AF3855','#82B6F2':'#2564A2','#4265EB':'#1D4ED8'};
 return darker[color.toUpperCase()]??color;
}
export function displayDelta(a:unknown,b:unknown,d=1):string{
 if(!finite(a)||!finite(b))return '-';
 const v=b-a;return (v>0?'+':'')+fmt(v,d);
}

/** Descriptive FPS tier, not a detected game cap or a performance grade. */
function insight(avg:number|null,low:number|null,minimum:number|null,peak:number|null,coverage:number|null){
 const tiers=[30,40,45,60,90,120,144,165];
 const near=avg===null?undefined:tiers.find(v=>Math.abs(avg-v)<=v*.05);
 const title=avg===null?'FPS unavailable':near===undefined?'Measured FPS':'Near '+near+' FPS';
 const parts=[];
 if(avg===null)parts.push('No valid average FPS.');
 else if(minimum!==null&&minimum<avg*.75)parts.push('Lowest plotted FPS: '+minimum.toFixed(1)+'.');
 else if(low!==null)parts.push('5% low: '+low.toFixed(1)+' FPS.');
 else parts.push('Recorded average FPS; stability data unavailable.');
 if(peak!==null)parts.push('CPU peaked at '+peak.toFixed(1)+'°C.');
 if(coverage!==null&&coverage<.8)parts.push('Limited FPS coverage (<80%).');
 return {title,description:parts.join(' '),lowWarning:avg!==null&&low!==null&&low<avg*.8};
}
/** Measured discharge only, never extrapolated to an hourly rate or the unsampled period. */
export function measuredBatteryDrop(s:ReportSession):number|null{
 const t=s.telemetry,d=s.recordingElapsedMs,v=t?.consumedMah,c=t?.currentCoverageMs;
 return finite(d)&&d>0&&finite(c)&&c>0&&c<=d&&finite(v)&&v>=0?v:null;
}
export type SummaryStatus='green'|'orange'|'red'|'neutral';
export type SummaryCircle={label:string;value:string;unit:string;status:SummaryStatus};
const fpsCaps=[30,45,60,90,120,144] as const;

/** Infer a standard cap from the maximum valid one-second FPS sample only.
 * A recorded maximum is evidence, not proof of the configured game limit. */
export function inferFpsCap(s:ReportSession):number|null{
 const stats=s.sampleStatistics,maximum=stats?.maximum;
 if(!stats||!Number.isInteger(stats.count)||stats.count<1||!finite(maximum)||maximum<=0)return null;
 // Infer from session-wide measured FPS, regardless of application history.
 // In multi-app sessions this describes the observed session peak, not a per-app cap.
 const match=fpsCaps.find(cap=>Math.abs(maximum-cap)<=(cap>=120?3:2));
 return match??null;
}

/** Scale the approved 120 FPS thresholds, rounding each down to a whole FPS. */
export function fpsColorThresholds(cap:number){
 return {avgGreen:Math.floor(cap*117/120),avgOrange:Math.floor(cap*110/120),
  lowGreen:Math.floor(cap*110/120),lowOrange:Math.floor(cap*100/120)};
}
function fpsStatus(value:number|null,green:number,orange:number):SummaryStatus{
 return value===null?'neutral':value>=green?'green':value>=orange?'orange':'red';
}
function jitterStatus(value:number|null):SummaryStatus{
 return value===null?'neutral':value<3?'green':value<=5?'orange':'red';
}

/** Sample-count-weighted mean of recorded online-core frequency readings.
 * Not a peak, policy limit, or an imputed frequency for unobserved cores. */
export function averageCpuFrequency(s:ReportSession):number|null{
 let count=0,sum=0;
 for(const [key,t] of Object.entries(s.telemetry?.series??{})){
  if(!/^core\d+MHz$/.test(key)||!finite(t?.avg)||t.avg<=0||!Number.isSafeInteger(t.count)||t.count<=0)continue;
  count+=t.count;sum+=t.avg*t.count;
 }
 return count>0&&finite(sum)&&finite(count)?sum/count:null;
}

export function sessionSummary(s:ReportSession){
 const n=(v:unknown)=>finite(v)?v:null;
 const positive=(v:unknown)=>finite(v)&&v>0?v:null;
 const nonnegative=(v:unknown)=>finite(v)&&v>=0?v:null;
 const avg=positive(s.average),stats=s.sampleStatistics,frame=s.frameStatistics,t=s.telemetry?.series;
 const low=positive(frame?.low5);
 const sampleJitter=stats&&Number.isInteger(stats.count)&&stats.count>=2?nonnegative(stats.jitter):null;
 const jitter=sampleJitter??nonnegative(frame?.jitter);
 const cap=inferFpsCap(s),limits=cap===null?null:fpsColorThresholds(cap);
 const circles:SummaryCircle[]=[
  {label:'Avg FPS',value:fmt(avg),unit:'FPS',status:limits?fpsStatus(avg,limits.avgGreen,limits.avgOrange):'neutral'},
  {label:'5% Low',value:fmt(low),unit:'FPS',status:limits?fpsStatus(low,limits.lowGreen,limits.lowOrange):'neutral'},
  {label:'Jitter',value:jitter===null?'-':fmt(jitter)+'%',unit:sampleJitter!==null?'1s FPS jitter':'Frame interval jitter',status:jitterStatus(jitter)}
 ];
 const points=fpsSeries(s).points;
 const minimum=points.reduce<number|null>((min,p)=>min===null||p.avg<min?p.avg:min,null);
 const coverage=finite(s.observedMs)&&s.observedMs>=0&&finite(s.recordingElapsedMs)&&s.recordingElapsedMs>0?s.observedMs/s.recordingElapsedMs:null;
 const result=insight(avg,low,minimum,n(t?.cpuTemperature?.max),coverage);
 const statuses=circles.map(c=>c.status);
 // Do not claim excellent stability with incomplete data or an unknown cap.
 const status:SummaryStatus=cap===null||avg===null?'neutral':statuses.includes('red')?'red':statuses.includes('neutral')||coverage===null||coverage<.8?'neutral':statuses.includes('orange')?'orange':'green';
 const title=status==='green'?'Excellent stability':status==='orange'?'Good performance':status==='red'?'Needs optimization':result.title;
 const fpsUnit=stats?'1s FPS':s.minimumKind==='interval'?'Interval FPS':'FPS';
 const sampledExtrema=stats&&Number.isInteger(stats.count)&&stats.count>0;
 const minFps=positive(stats?(sampledExtrema?stats.minimum:null):s.minimum);
 const maxFps=positive(stats?(sampledExtrema?stats.maximum:null):s.maximum);
 const metric=(label:string,value:unknown,unit:string,d=1)=>({label,value:fmt(value,d),unit});
 const cpuUsage=t?.cpuUsage;
 const usage=cpuUsage&&finite(cpuUsage.count)&&cpuUsage.count>0&&finite(cpuUsage.avg)&&cpuUsage.avg>=0&&cpuUsage.avg<=100?cpuUsage.avg:null;
 return {...result,title,status,cap,circles,average:fmt(avg),hasAverage:avg!==null,
  performance:[metric('Min FPS',minFps,fpsUnit),metric('Max FPS',maxFps,fpsUnit),metric('CPU usage',usage,'% · Avg'),metric('CPU freq.',averageCpuFrequency(s),'MHz · Avg',0)],
  thermal:[metric('CPU avg',t?.cpuTemperature?.avg,'°C'),metric('Battery max',t?.batteryC?.max,'°C'),metric('Avg discharge',s.telemetry?.averageDischargeW,'W',2),metric('Battery drop',measuredBatteryDrop(s),'mAh',2)]};
}
