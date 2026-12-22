import type {ReportSession,ReportKind,Window} from './ReportModel';
import {chartTitles,compactTitles,primaryKinds,graphSeries,compactSeries,elapsed,fmt,finite,fpsResolution,sessionSummary,summaryStatusColor,summaryCircleColors,reportColor,thermalHeadline,defaultHidden,domains,chartTicks,renderRuns,showCpuTickLabel} from './ReportModel';
import type {QualityPreferences} from './QualityModel';
import {rememberedHidden} from './QualityModel';
import {duration} from './UIModel';

export type ReportTheme={light:boolean;bg:string;surface:string;raised:string;ink:string;muted:string;line:string;warning:string};
export function sessionHeading(item:ReportSession,game:string,label:string,customName:string,summary=sessionSummary(item)){
 const meta=item.telemetry?.metadata,version=meta?.appVersion;
 return {title:label+(!customName&&version?' '+version:''),subtitle:customName?game+(version?' '+version:''):'',
  details:[new Date(item.startedAt).toLocaleDateString(),new Date(item.startedAt).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'}),duration(item.recordingElapsedMs??item.observedMs),meta?.device].filter(v=>v!=null&&v!=='').join(' · '),
  status:[item.historyStatus==='interrupted'?'Interrupted':item.historyStatus==='recording'?'Recording':'Completed',meta?.soc,meta?.android?'Android '+meta.android:''].filter(Boolean).join(' · '),
  cap:summary.cap===null?'FPS cap unavailable':summary.cap+' FPS inferred cap'};
}
export function sessionChart(item:ReportSession,kind:ReportKind,individualCpu:boolean,compact=true){
 const coreKind=kind==='cpuUsage'?'coreUsage':kind==='cpuFrequency'?'coreFrequency':null;
 const hasCores=coreKind!==null&&compactSeries(item,coreKind).length>0;
 const individual=individualCpu&&hasCores,actual=individual&&coreKind?coreKind:kind;
 const series=compact?compactSeries(item,actual):graphSeries(item,actual);
 const track=item.telemetry?.series,temp=track?.cpuTemperature,power=track?.batteryPowerW;
 const peakRecorded=Boolean(item.fpsDetail?.length)||item.points?.some(p=>finite(p.peakMs)&&p.peakMs>0);
 const footer=kind==='overview'||kind==='fps'?undefined:kind==='interval'?(peakRecorded?'MAX ':'MAX AVG ')+fmt(series[0]?.points.length?Math.max(...series[0].points.map(p=>p.max)):null)+' ms':kind==='temperature'&&temp?'MAX '+fmt(temp.max)+'°   MIN '+fmt(temp.min)+'°   AVG '+fmt(temp.avg)+'°':kind==='power'&&power?'MAX '+fmt(-power.min,2)+' W   MIN '+fmt(-power.max,2)+' W   AVG '+fmt(-power.avg,2)+' W':undefined;
 return {actual,series,individual,hasCores,title:compactTitles[kind]??chartTitles[kind],footer,peakRecorded:Boolean(peakRecorded)};
}
export function chartTimeLabel(v:number,span:number){
 if(span<10000)return (v/1000).toFixed(span<2000?2:1)+'s';
 const s=Math.max(0,Math.round(v/1000)),m=Math.floor(s/60);
 return m?m+'m'+String(s%60).padStart(2,'0')+'s':s+'s';
}
export function timeTicks(start:number,end:number,width:number,fontScale=1,indices=false){
 const span=Math.max(1,end-start);
 const label=(v:number)=>indices?String(Math.round(v)):span<60_000?chartTimeLabel(v,span):v%60_000===0?Math.round(v/60_000)+'m':Math.floor(v/60_000)+':'+String(Math.floor(v/1000)%60).padStart(2,'0');
 for(let count=Math.min(9,Math.max(2,Math.floor(width/56)+1));count>=2;count--){
  const ticks=Array.from({length:count},(_,i)=>({at:start+span*i/(count-1),label:label(start+span*i/(count-1))}));
  const widths=ticks.map(t=>t.label.length*7*Math.max(1,fontScale));
  const step=width/(count-1);
  if(ticks.every((t,i)=>i===0||t.label!==ticks[i-1].label&&step>=((i===1?widths[i-1]:widths[i-1]/2)+(i===count-1?widths[i]:widths[i]/2)+12)))return ticks;
 }
 return [{at:start,label:label(start)}];
}
/** Same plot geometry as the interactive compact chart. Values are normalized only for drawing. */
export function compactPlotHeight(cpuFrequency:boolean,tickCount:number){return Math.max(212,cpuFrequency?47+Math.max(0,tickCount-1)*16:0);}
export function plotMargins(cpuFrequency:boolean,dual:boolean){return {left:cpuFrequency?48:38,right:dual?37:12,top:19,bottom:28};}
const round=(n:number)=>Math.round(n*10000)/10000;
const clamp=(n:number)=>Math.max(0,Math.min(1,n));

export function buildReportPresentation(item:ReportSession,game:string,label:string,customName:string,note:string,theme:ReportTheme,quality:QualityPreferences,width:number,fontScale:number,fontId='system'){
 const w=Math.round(Math.max(280,Math.min(600,width))),scale=Math.max(0.85,Math.min(2,fontScale));
 const summary=sessionSummary(item),window:Window={start:0,end:elapsed(item)},span=Math.max(1,window.end);
 const charts=primaryKinds.filter(k=>compactSeries(item,k).length>0).map(kind=>{
  const chart=sessionChart(item,kind,quality.individualCpu);
  const exclusive=kind==='overview',hidden=rememberedHidden(chart.series,quality.hiddenSeries[chart.actual],defaultHidden(chart.series,exclusive),exclusive);
  const active=chart.series.filter(s=>s.points.length&&!hidden.includes(s.id));
  const cpu=active.some(s=>s.cpuAxisMax!==undefined),fixed=new Set(active.filter(s=>s.unit==='FPS'||s.cpuAxisMax!==undefined).map(s=>s.unit));
  const raw={...domains(active.filter(s=>fixed.has(s.unit))),...domains(active.filter(s=>!fixed.has(s.unit)),window,true)};
  const scales=Object.fromEntries(Object.entries(raw).map(([u,[lo,hi]])=>[u,chartTicks(u,lo,hi,cpu)]));
  const units=Object.keys(scales),height=compactPlotHeight(cpu,scales.MHz?.length??0),m=plotMargins(cpu,units.length>1);
  const pw=Math.max(1,w-66-m.left-m.right),ph=height-m.top-m.bottom;
  const y=(v:number,u:string)=>{const t=scales[u]??[0,1];return round(clamp(1-(v-t[0])/Math.max(1e-9,t[t.length-1]-t[0])));};
  const x=(v:number)=>round(clamp(v/span));
  const axes=units.map((unit,index)=>({unit,ticks:(scales[unit]??[]).map((value,i)=>({at:y(value,unit),label:index===0&&cpu&&unit==='MHz'&&!showCpuTickLabel(scales[unit],i,ph)?'':String(index===0&&cpu&&unit==='MHz'?Number(value.toFixed(3)):Number(value.toPrecision(4)))}))}));
  const rendered=active.map(s=>({id:s.id,color:reportColor(s.color,theme.light,theme.ink),range:kind!=='fps'&&kind!=='overview'&&kind!=='recent'||exclusive&&s.unit!=='FPS',base:y(0,s.unit),runs:renderRuns(s,window,pw,true).map(run=>run.map(point=>[
   x(((point.sampleStart??point.start)+(point.sampleEnd??point.end))/2),y(point.avg,s.unit),y(point.min,s.unit),y(point.max,s.unit),x(point.start),x(point.end)]))}));
  return {title:chart.title,footer:chart.footer??'',height,m,axes,spikes:kind==='interval',labels:timeTicks(0,span,pw,scale).map(t=>t.label),rendered,legend:chart.series.filter(s=>s.points.length).map(s=>({label:s.label,color:reportColor(s.color,theme.light,theme.ink),visible:!hidden.includes(s.id)})),fpsNote:active.some(s=>s.unit==='FPS')?'Missing samples appear as zero; statistics use measured values only.':'',otherScales:units.slice(2).map(u=>u+' '+scales[u][0]+'–'+scales[u][scales[u].length-1]).join(' · ')};
 });
 return {version:1,sessionId:item.id,startedAt:item.startedAt,width:w,fontScale:scale,fontId,theme:{bg:theme.bg,surface:theme.surface,raised:theme.raised,ink:theme.ink,muted:theme.muted,line:theme.line,warning:theme.warning},
  heading:sessionHeading(item,game,label,customName,summary),warning:thermalHeadline(item)??'',note,
  summary:{...summary,color:summaryStatusColor(summary.status,theme.light,theme.muted),circles:summary.circles.map(m=>{const c=summaryCircleColors(m,theme.light,theme.muted);return {...m,color:c.ring,valueColor:c.value};})},charts};
}
