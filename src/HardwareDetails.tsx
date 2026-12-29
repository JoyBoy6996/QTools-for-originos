import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import Svg,{Path,Circle,Line} from 'react-native-svg';
import {useUI,Copy,Surface,Section,Row,Action,Divider,Loading,ErrorText} from './Design';
import {PageScroll} from './HistoryScreen';
import type {Routes,HardwareGroup} from './Routes';
import {useQ} from './Controller';
import {hardwarePeriod} from './QualityModel';
import {CpuAppsPanel} from './CpuAppsPanel';
import {duration,numberText,percent,gibToGb,hardwareWarning} from './UIModel';
import {appendHardware,finite,validCores,seriesValues,sparkPath,Core,HardwarePoint,HardwareSample,Series,Sensor} from './HardwareModel';
type Field=[label:string,key:string,unit:string,digits?:number];
const groupNames:Record<HardwareGroup,string>={processor:'Processor & graphics',memory:'Memory',storage:'Storage',battery:'Battery & thermal',display:'Display & system',network:'Network'};
const fields:Record<HardwareGroup,Field[]>={
 processor:[['CPU utilization','cpuUsage','%',1],['CPU cores','cpuCores','',0],['Highest readable core','cpuFrequency',' MHz',0],['CPU temperature (hottest named sensor)','cpuTemperature',' °C'],['GPU frequency','gpuFrequency',' MHz',0],['GPU maximum frequency','gpuMaxFrequency',' MHz',0],['GPU minimum frequency','gpuMinFrequency',' MHz',0],['GPU utilization','gpuUsage','%'],['GPU temperature (hottest named sensor)','gpuTemperature',' °C']],
 memory:[['Installed RAM','ramInstalledGB',' GB',0],['RAM used','ramUsed',' GiB',2],['Usable RAM','ramTotal',' GiB',2],['Kernel-visible RAM','ramPhysical',' GiB',2],['Available RAM','ramAvailable',' GiB',2],['Cached RAM','ramCached',' GiB',2],['Buffers','ramBuffers',' GiB',2],['Reclaimable slab','ramReclaimable',' GiB',2],['Active memory','ramActive',' GiB',2],['Inactive memory','ramInactive',' GiB',2],['Swap total','swapTotal',' GiB',2],['Swap used','swapUsed',' GiB',2],['Swap free','swapFree',' GiB',2],['ZRAM original data','zramOriginal',' GiB',2],['ZRAM compressed data','zramCompressed',' GiB',2],['ZRAM actual memory','zramMemory',' GiB',2],['Memory pressure (some, avg10)','memoryPressure','%'],['Low memory warning','ramLow',''],['Low memory threshold','ramThreshold',' GiB',2],['RAM technology','ramType',''],['DDR controller frequency','memoryFrequency',' MHz',0]],
 storage:[['Total device storage','storageInstalledGB',' GB',0],['Data volume capacity','storageTotal',' GiB',2],['Used / reserved','storageUsed',' GiB',2],['Available','storageAvailable',' GiB',2],['File system','fileSystem',''],['Data block device','dataDevice',''],['Backing device','storageBackingDevice',''],['Storage model','storageModel',''],['Storage vendor','storageVendor',''],['Storage technology','storageTechnology',''],['Backing device capacity','storageBackingGiB',' GiB',2],['UFS specification code','storageSpecCode',''],['Read activity','diskReadMiBs',' MiB/s',2],['Write activity','diskWriteMiBs',' MiB/s',2],['UFS lifetime code A','storageLifeA',''],['UFS lifetime code B','storageLifeB',''],['UFS pre-EOL code','storagePreEol','']],
 battery:[['Charge level','batteryPercent','%',0],['Charge cycles','batteryCycles','',0],['Capacity health estimate','batteryHealthPercent','%'],['Full charge capacity','batteryFullMah',' mAh',0],['Design capacity','batteryDesignMah',' mAh',0],['Remaining charge counter','batteryChargeMah',' mAh',0],['Reported battery supply','batterySupply',''],['Temperature','batteryC',' °C'],['Voltage','batteryVoltage',' V',2],['Design maximum voltage','batteryMaxVoltage',' V',2],['Current','batteryMa',' mA',0],['Average current','batteryCurrentAverageMa',' mA',0],['Battery-side power (signed)','batteryPowerW',' W',2],['Battery condition','batteryHealth',''],['Charge status','batteryStatus',''],['Technology','batteryTechnology',''],['Thermal severity','thermalStatus',''],['Thermal headroom (1 = severe)','thermalHeadroom','',2],['CPU temperature','cpuTemperature',' °C'],['GPU temperature','gpuTemperature',' °C']],
 display:[['Refresh rate','dashboardDisplayHz',' Hz',0],['Resolution','resolution',''],['Uptime','uptimeSeconds',''],['Device model','device',''],['SoC','soc',''],['Android version','os','']],
 network:[['Connection','connection',''],['Receive','rxKBps',' kB/s'],['Send','txKBps',' kB/s']]
};
const thermal=(v:unknown)=>finite(v)&&Number.isInteger(v)&&v>=0&&v<=6?['None','Light','Moderate','Severe','Critical','Emergency','Shutdown'][v]:'Unavailable';
function shown(v:unknown,key:string,unit:string,digits=1){
 if(v==null)return '-';
 if(key==='thermalStatus')return thermal(v);
 if(key==='uptimeSeconds')return finite(v)?duration(v*1000):'-';
 return finite(v)?numberText(unit===' GiB'?gibToGb(v):unit===' MiB/s'?v*1.048576:unit===' kB/s'?v*0.001:v,digits)+(unit===' GiB'?' GB':unit===' MiB/s'||unit===' kB/s'?' MB/s':unit):typeof v==='boolean'?(v?'Yes':'No'):typeof v==='string'?v:'-';
}
function useHardware(group:HardwareGroup,period:number){
 const [sample,setSample]=useState<HardwareSample|null>(null),[series,setSeries]=useState<Series>({}),[error,setError]=useState(''),[loading,setLoading]=useState(true),[attempt,retry]=useState(0);
 const generation=useRef(0),inFlight=useRef(false);
 useFocusEffect(useCallback(()=>{
   const token=++generation.current;let timer:ReturnType<typeof setTimeout>|undefined,active=AppState.currentState==='active',epoch=0;
   setSample(null);setSeries({});setError('');setLoading(true);
   const schedule=(ms:number)=>{if(generation.current===token&&active){if(timer)clearTimeout(timer);timer=setTimeout(()=>void read(),ms);}};
   async function read(){
     if(generation.current!==token||!active)return;
     if(inFlight.current){schedule(100);return;}
     inFlight.current=true;const start=Date.now(),requestEpoch=epoch;
     try{
       const raw=JSON.parse(await NativeModules.QTools.hardwareDetails(group)) as HardwareSample;
       if(generation.current!==token||!active||requestEpoch!==epoch)return;
       if(!raw||!raw.values||!finite(raw.sampledAt))throw Error('Invalid hardware response');
       setSample(raw);setSeries(old=>appendHardware(old,raw.sampledAt,seriesValues(group,raw.values),period));setError('');
     }catch(e){if(generation.current===token&&active&&requestEpoch===epoch){setError(String(e));setSample(null);setSeries({});}}
     finally{inFlight.current=false;if(generation.current===token&&active){if(requestEpoch===epoch)setLoading(false);schedule(requestEpoch===epoch?Math.max(50,period-(Date.now()-start)):0);}}
   }
   const sub=AppState.addEventListener('change',state=>{
     epoch++;active=state==='active';
     if(timer)clearTimeout(timer);
     if(active){setSample(null);setSeries({});setLoading(true);schedule(0);}
   });
   if(active)void read();
   return()=>{generation.current++;active=false;if(timer)clearTimeout(timer);sub.remove();};
 },[group,attempt,period]));
 return {sample,series,error,loading,retry:()=>retry(v=>v+1)};
}
const Spark=React.memo(function Spark({points,min,max,end}:{points:HardwarePoint[];min?:number;max?:number;end:number}){
 const {p}=useUI();
 const valid=points.map(v=>v.value).filter(finite);
 if(!valid.length)return <View style={{height:42,justifyContent:'center'}}><Copy muted style={{fontSize:12}}>-</Copy></View>;
 const lo=Math.min(min??0,...valid),hi=Math.max(max??0,lo+1,...valid);
 const {d,dots}=sparkPath(points,lo,hi,end);
 return <Svg width="100%" height={42} viewBox="0 0 160 42" accessibilityLabel="30 second measured history">
   <Line x1={2} x2={158} y1={40} y2={40} stroke={p.line} strokeWidth={1}/>
   {lo<0&&hi>0?<Line x1={2} x2={158} y1={2+(1-(0-lo)/(hi-lo))*38} y2={2+(1-(0-lo)/(hi-lo))*38} stroke={p.line}/>:null}
   {d?<Path d={d} stroke={p.accent} strokeWidth={1.6} fill="none" strokeLinecap="round" strokeLinejoin="round"/>:null}
   {dots.map((dot,i)=><Circle key={i} cx={dot.x} cy={dot.y} r={2} fill={p.accent}/>)}
 </Svg>;
});
function CoreTile({core,points,end}:{core:Core;points:HardwarePoint[];end:number}){
 const usage=core.online!==false&&finite(core.usage)&&core.usage>=0&&core.usage<=100?numberText(core.usage,0)+'%':'-';
 return <Surface style={{flexBasis:'47%',flexGrow:1,padding:12,gap:6}}>
 <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}>
  <Copy muted style={{fontSize:12,flexShrink:1}}>CPU {core.id}</Copy>
  <View accessible accessibilityLabel={'CPU '+core.id+' usage: '+(usage==='-'?'Unavailable':usage)}><Copy style={{fontSize:12,fontWeight:'600',fontVariant:['tabular-nums']}}>{usage}</Copy></View>
 </View>
 <Copy style={{fontSize:22,fontWeight:'600',fontVariant:['tabular-nums']}}>{core.online===false?'Offline':finite(core.mhz)?numberText(core.mhz,0)+' MHz':'-'}</Copy>
 <Spark points={points} max={core.maxMHz??undefined} end={end}/>
 <Copy muted style={{fontSize:11}}>Min {finite(core.minMHz)?numberText(core.minMHz,0):'-'} · Max {finite(core.maxMHz)?numberText(core.maxMHz,0):'-'} MHz</Copy>
 </Surface>;
}
function MetricGraph({label,value,unit,points,end,min,max,digits=1}:{label:string;value:unknown;unit:string;points:HardwarePoint[];end:number;min?:number;max?:number;digits?:number}){
 const {p}=useUI();
 return <Surface style={{flexBasis:'47%',flexGrow:1,padding:12,gap:6}}>
 <Copy muted style={{fontSize:12}}>{label}</Copy><Copy style={{fontSize:23,fontWeight:'600',color:p.accent,fontVariant:['tabular-nums']}}>{finite(value)?shown(value,"",unit,digits):'-'}</Copy>
 <Spark points={points} min={min} max={max} end={end}/>
 </Surface>;
}
function Usage({label,used,total,installed}:{label:string;used:unknown;total:unknown;installed?:unknown}){
 const {p}=useUI();const pct=percent(used,total);
 const available=finite(total)&&finite(used)?gibToGb(total-used):null;
 const marketed=finite(installed)&&installed>0&&(available===null||installed>=available)?installed:null;
 const isStorage=label==="Data volume";
 const shownUsed=isStorage&&marketed!==null&&available!==null?marketed-available:finite(used)?gibToGb(used):null;
 const shownPct=isStorage&&marketed!==null&&shownUsed!==null?100*shownUsed/marketed:pct;
 return <Surface><Copy muted>{label}</Copy><Copy style={{fontSize:29,fontWeight:'600'}}>{numberText(shownUsed,2)} / {marketed!==null?numberText(marketed,0):finite(total)?numberText(gibToGb(total),2):'-'} GB</Copy>
 {marketed!==null&&finite(total)&&!isStorage?<Copy muted>{numberText(gibToGb(total),2)} GB usable</Copy>:null}
 {shownPct!=null?<><Copy muted>{numberText(shownPct,1)}% {marketed!==null&&!isStorage?"of usable RAM":"used"}</Copy><View style={{height:7,borderRadius:8,backgroundColor:p.raised}}><View style={{height:7,borderRadius:8,backgroundColor:hardwareWarning(shownPct,isStorage?available:null)?(p.light?"#B91C1C":"#EF5350"):p.accent,width:(shownPct+'%') as `${number}%`}}/></View></>:null}</Surface>;
}
export function HardwareDetails({route,navigation}:NativeStackScreenProps<Routes,'Hardware'>){
 const group=route.params.group,{setTab}=useQ();
 useFocusEffect(useCallback(()=>{setTab('Hardware');},[setTab]));
 useEffect(()=>{navigation.setOptions({title:groupNames[group]});},[navigation,group]);
 const {quality}=useUI(),period=hardwarePeriod(quality.efficiencyMode,group);
 const {sample,series,error,loading,retry}=useHardware(group,period);
 const [showThermal,setShowThermal]=useState(false);
 useEffect(()=>{setShowThermal(false);},[group]);
 const values:Record<string,unknown>=sample?.values??{};
 const end=sample?.sampledAt??0,cores=validCores(values.cores);
 const graphAvailable=(key:string)=>finite(values[key])||sample?.status[key]==='Waiting for samples'||(series[key]??[]).some(point=>finite(point.value));
 const duplicateKeys=new Set(group==="battery"?["batteryPercent","batteryCycles","batteryHealthPercent","batteryStatus",...["batteryMa","batteryPowerW","batteryVoltage","batteryC"].filter(graphAvailable)]:group==="processor"?["cpuCores",...["cpuUsage","gpuFrequency","gpuUsage"].filter(graphAvailable)]:[]);
 const available=fields[group].filter(([,key])=>!duplicateKeys.has(key)).filter(([,key])=>finite(values[key])||typeof values[key]==='boolean'||(typeof values[key]==='string'&&String(values[key]).trim()!==''));
 const sensors=Array.isArray(values.thermalSensors)?(values.thermalSensors as Sensor[]).filter(s=>s&&finite(s.c)).slice(0,160):[];
 function graph(label:string,key:string,unit:string,opts:{min?:number;max?:number;digits?:number}={}){
   if(!graphAvailable(key))return null;
   return <MetricGraph key={key} label={label} value={values[key]} unit={unit} points={series[key]??[]} end={end} {...opts}/>;
 }
 return <PageScroll>
 {loading&&!sample?<Loading text="-"/>:null}
 <ErrorText text={error}/>{error?<Action title="Retry" onPress={retry}/>:null}
 {sample?<>
 {group==='processor'?<>
 <Surface><Copy muted>Processor</Copy><Copy style={{fontSize:23,fontWeight:'600'}}>{typeof values.soc==='string'?values.soc:'CPU'}</Copy>{cores.length?<Copy muted>{cores.length+' detected cores'}</Copy>:null}
 {graph("CPU utilization","cpuUsage","%",{max:100})}</Surface>
 <CpuAppsPanel/>
 {cores.length?<Section>Live core frequencies</Section>:null}
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{cores.map(c=><CoreTile key={c.id} core={c} points={series['core'+c.id]??[]} end={end}/>)}</View>
 {graphAvailable("gpuFrequency")||graphAvailable("gpuUsage")?<Section>GPU</Section>:null}<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{graph('Frequency','gpuFrequency',' MHz',{digits:0,max:finite(values.gpuMaxFrequency)?values.gpuMaxFrequency:undefined})}{graph('Utilization','gpuUsage','%',{max:100})}</View>
 </>:null}
 {group==='memory'?<><Usage label="Memory" used={values.ramUsed} total={values.ramTotal} installed={values.ramInstalledGB}/><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{graph('RAM used','ramUsed',' GiB',{digits:2,max:finite(values.ramTotal)?values.ramTotal:undefined})}{graph('Swap used','swapUsed',' GiB',{digits:2,max:finite(values.swapTotal)?values.swapTotal:undefined})}</View></>:null}
 {group==='storage'?<><Usage label="Data volume" used={values.storageUsed} total={values.storageTotal} installed={values.storageInstalledGB}/>{graphAvailable("diskReadMiBs")||graphAvailable("diskWriteMiBs")?<Section>Live disk I/O</Section>:null}<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{graph('Read','diskReadMiBs',' MiB/s',{digits:2})}{graph('Write','diskWriteMiBs',' MiB/s',{digits:2})}</View></>:null}
 {group==='battery'?<><Surface><Copy muted>Charge level</Copy><Copy style={{fontSize:40,fontWeight:'600'}}>{finite(values.batteryPercent)?numberText(values.batteryPercent,0)+'%':'-'}</Copy><Copy muted>{typeof values.batteryStatus==='string'?values.batteryStatus:'-'}</Copy>
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}><View style={{flex:1,minWidth:100}}><Copy muted>Cycles</Copy><Copy style={{fontSize:23,fontWeight:'600'}}>{finite(values.batteryCycles)?numberText(values.batteryCycles,0):'-'}</Copy></View><View style={{flex:1,minWidth:100}}><Copy muted>Capacity health</Copy><Copy style={{fontSize:23,fontWeight:'600'}}>{finite(values.batteryHealthPercent)?numberText(values.batteryHealthPercent)+'%':'-'}</Copy></View></View></Surface>
 {["batteryMa","batteryPowerW","batteryVoltage","batteryC"].some(graphAvailable)?<Section>Live battery readings</Section>:null}<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{graph('Current','batteryMa',' mA',{digits:0})}{graph('Battery power','batteryPowerW',' W',{digits:2})}{graph('Voltage','batteryVoltage',' V',{digits:2})}{graph('Temperature','batteryC',' °C')}</View></>:null}
 {group==='network'?<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{graph('Receive','rxKBps',' kB/s')}{graph('Send','txKBps',' kB/s')}</View>:null}
 {available.length?<><Section>Details</Section><Surface>
 {available.map(([label,key,unit,digits],i)=><React.Fragment key={key}>{i>0?<Divider/>:null}<Row title={label} tail={<Copy style={{fontWeight:'600',flexShrink:1,maxWidth:'52%',textAlign:'right'}}>{shown(values[key],key,unit,digits)}</Copy>}/></React.Fragment>)}</Surface></>:null}
 {sensors.length?<Surface><Row title="Thermal sensors" subtitle={sensors.length+' readable sensors'} onPress={()=>setShowThermal(v=>!v)} icon="thermal"/>{showThermal?sensors.map((s,i)=><Row key={s.name+':'+i} title={s.name} subtitle={s.kind} tail={<Copy>{numberText(s.c)} °C</Copy>}/>):null}</Surface>:null}
 </>:null}
 </PageScroll>;
}
