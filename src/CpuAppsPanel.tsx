import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,Section,Surface,useUI} from './Design';
import {GameIcon} from './GameIcon';
import {adaptivePollPeriod,visiblePolling} from './VisiblePolling';
import {cpuAppPage,cpuAppPercent,cpuAppSample,cpuAppSource} from './CpuAppsModel';
import type {CpuApp,CpuAppSample} from './CpuAppsModel';
const native=NativeModules.QToolsCpuApps as {readApps():Promise<string>;release():void};
const CpuAppRow=React.memo(function CpuAppRow({app}:{app:CpuApp}){
 const {p}=useUI();
 return <View style={{flexDirection:'row',alignItems:'center',gap:10,paddingVertical:5}}>
  <GameIcon pkg={app.packageName} label={app.label} size={34}/>
  <View style={{flex:1,gap:5}}>
   <Copy style={{fontWeight:'500'}}>{app.label}</Copy>
   <View style={{height:4,borderRadius:4,backgroundColor:p.raised}}><View style={{height:4,borderRadius:4,backgroundColor:p.accent,width:(app.percent+'%') as `${number}%`}}/></View>
  </View>
  <Copy style={{fontVariant:['tabular-nums'],fontWeight:'600'}}>{cpuAppPercent(app.percent)}</Copy>
 </View>;
});
export function CpuAppsPanel(){
 const [sample,setSample]=useState<CpuAppSample|null>(null),[error,setError]=useState(''),[limit,setLimit]=useState(10),[attempt,retry]=useState(0);
 const inFlight=useRef(false);
 useFocusEffect(useCallback(()=>{
  let live=true,active=AppState.currentState==='active',epoch=0,failures=0;
  setSample(null);setError('');setLimit(10);
  const read=async()=>{
   if(!live||!active||inFlight.current)return;
   inFlight.current=true;const token=epoch;
   try{
    const next=cpuAppSample(JSON.parse(await native.readApps()));
    if(live&&active&&token===epoch){failures=0;setSample(next);setError('');}
   }catch(e){if(live&&active&&token===epoch){failures=Math.min(3,failures+1);setSample(null);setError(e instanceof Error?e.message:String(e));}}
   finally{inFlight.current=false;}
  };
  const loop=visiblePolling(read,()=>adaptivePollPeriod(5000,failures,0),active);
  const sub=AppState.addEventListener('change',state=>{
   const next=state==='active';if(next===active)return;
   epoch++;active=next;loop.setActive(active);
   if(!active){native.release();setSample(null);setError('');setLimit(10);}
  });
  return()=>{live=false;epoch++;loop.dispose();sub.remove();native.release();setSample(null);};
 },[attempt]));
 const rows=sample?.rows??[],shown=cpuAppPage(rows,limit);
 return <>
  <Section>CPU usage by apps</Section>
  <Surface style={{gap:10}}>
   <Copy muted style={{fontSize:12}}>{sample?cpuAppSource(sample):'CPU process sampling · 5-second refresh'}</Copy>
   {sample?<>
    {sample.source==='cpuinfo'&&(sample.ageMs>15000||sample.intervalMs>15000)?<Copy muted style={{fontSize:12}}>Historical OS average — not current live usage.</Copy>:null}
    {shown.map((app,i)=><React.Fragment key={app.packageName}>{i>0?<Divider/>:null}<CpuAppRow app={app}/></React.Fragment>)}
    {rows.length===0?<Copy muted>No active apps could be attributed in this sample.</Copy>:null}
    {rows.length>limit?<Action title={`More apps (${rows.length-shown.length} remaining)`} onPress={()=>setLimit(v=>v+20)}/>:null}
    {limit>10?<Action title="Show less" onPress={()=>setLimit(10)}/>:null}
   </>:error?<><Copy muted>{error}</Copy><Action title="Retry" onPress={()=>retry(v=>v+1)}/></>:<Copy muted>Reading app CPU usage…</Copy>}
   <Copy muted style={{fontSize:11}}>Share of total logical-core capacity during the displayed sample. OS accounting is a fallback and may be older. Only identified installed apps are included; totals may differ from the CPU utilization graph.</Copy>
  </Surface>
 </>;
}
