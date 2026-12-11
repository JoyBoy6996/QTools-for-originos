import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,ThemedSwitch,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import {Chip,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';

const native=NativeModules.QToolsFrameEngine;
const ratios=[[30,60],[30,90],[30,120],[45,90],[60,90],[60,120],[72,144]] as const;
type Profile={pkg:string;fg:boolean;sr:boolean;source:number;target:number;backend:'SOLCUBE'|'NATIVE_106'};
type Config={enabled:boolean;boot:boolean;thermal:boolean;hot:number;cool:number;profiles:Profile[]};
type Status={state:string;message?:string;settled?:boolean;package?:string|null;pid?:number|null;temperature?:number|null;thermalPaused?:boolean;transport?:string;requests?:Record<string,string|null>;outputVerified?:boolean;repairs?:number;lastFailure?:string;lastRequest?:{package?:string;pid?:number;at?:number;requests?:Record<string,string|null>}};
type Snapshot={config:Config;pending:boolean;provider:'daemon'|'shizuku';status:Status};
const known=(p:Profile)=>p.source===45&&p.target===90||p.source===60&&p.target===120;
export function FrameEnginePage(){
 useToolVisible('FrameEngine');const {p,showDialog}=useUI();
 const [snap,setSnap]=useState<Snapshot|null>(null),[draft,setDraft]=useState<Config|null>(null),[apps,setApps]=useState<PickApp[]>([]),[picker,setPicker]=useState(false),[expanded,setExpanded]=useState<string|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const active=useRef(false),loading=useRef(false),working=useRef(false),generation=useRef(0),inventoryReady=useRef(false);
 const refresh=useCallback(async(initial=false)=>{
  if(!active.current||working.current||loading.current)return;loading.current=true;const g=generation.current;
  try{const s=JSON.parse(await native.status()) as Snapshot;if(!active.current||g!==generation.current)return;setSnap(s);
   setDraft(old=>initial||old===null?s.config:{...old,enabled:s.config.enabled});
   if(initial||!inventoryReady.current){const a=JSON.parse(await native.installedApps()) as PickApp[];if(active.current&&g===generation.current){setApps(a);inventoryReady.current=true;}}
  }catch(e){if(active.current&&g===generation.current)setError(errorText(e));}
  finally{loading.current=false;}
 },[]);
 useFocusEffect(useCallback(()=>{
  active.current=true;generation.current++;inventoryReady.current=false;void refresh(true);
  const timer=setInterval(()=>{if(AppState.currentState==='active')void refresh();},1500);
  const sub=AppState.addEventListener('change',state=>{if(state==='active')void refresh();});
  return()=>{active.current=false;generation.current++;clearInterval(timer);sub.remove();};
 },[refresh]));
 const save=async(cfg:Config,stop=false)=>{
  if(working.current)return;working.current=true;generation.current++;setBusy(true);setError('');
  try{const next=JSON.parse(await (stop?native.stop():native.save(JSON.stringify(cfg)))) as Snapshot;
   setSnap(next);setDraft(next.config);
  }catch(e){setError(errorText(e));}finally{working.current=false;setBusy(false);}
 };
 if(!draft||!snap)return <PageScroll>{error?<><ErrorText text={error}/><Action title="Retry" onPress={()=>void refresh(true)}/></>:<Loading/>}</PageScroll>;
 const label=(pkg:string)=>apps.find(a=>a.packageName===pkg)?.label??pkg;
 const patch=(pkg:string,change:Partial<Profile>)=>setDraft(old=>old?{...old,profiles:old.profiles.map(x=>x.pkg===pkg?{...x,...change}:x)}:old);
 const config=(change:Partial<Config>)=>setDraft(old=>old?{...old,...change}:old);
 const changed=JSON.stringify(draft)!==JSON.stringify(snap.config);
 const setEnabled=(enabled:boolean)=>{
  if(!enabled){void save({...draft,enabled:false},true);return;}
  showDialog('Enable Frame Interpolation & Super Resolution?','Experimental native graphics requests may be ignored, affect battery life, heat or visual stability. QTools measures app-layer FPS, not final interpolated output. The selected privilege provider must be authorized.',[
   {text:'Cancel',style:'cancel'},{text:'Enable',onPress:()=>void save({...draft,enabled:true})}
  ]);
 };
 const setThermal=(enabled:boolean)=>{
  if(enabled){config({thermal:true});return;}
  showDialog('Disable thermal protection?','Graphics enhancement may increase heat and power consumption. Android and firmware protections remain unchanged, but Frame Interpolation & Super Resolution will no longer pause based on battery temperature.',[
   {text:'Cancel',style:'cancel'},{text:'Disable',style:'destructive',onPress:()=>config({thermal:false})}
  ]);
 };
 const editTemp=(key:'hot'|'cool',delta:number)=>{
  if(key==='hot'){const hot=Math.max(380,Math.min(450,draft.hot+delta));config({hot,cool:Math.min(draft.cool,hot-10)});}
  else config({cool:Math.max(300,Math.min(draft.hot-10,draft.cool+delta))});
 };
 const state=snap.status;
 return <PageScroll>
  <ScreenContext icon="layers">Experimental OriginOS frame interpolation and super resolution for manually selected user apps and games.</ScreenContext>
  <Surface style={{gap:10}}>
   <Row title="Frame Interpolation & Super Resolution" subtitle={snap.config.enabled?'Enabled · follows foreground profile':'Disabled'} tail={<ThemedSwitch accessibilityLabel="Frame Interpolation & Super Resolution" value={snap.config.enabled} disabled={busy} onValueChange={setEnabled}/>}/>
   <Divider/><Copy style={{color:state.state==='requested'?p.good:state.state==='error'||state.state==='conflict'||state.state==='recovery'?p.warning:p.muted,fontWeight:'600'}}>{state.state.replace(/_/g,' ')}</Copy>
   <Copy muted>{state.message||'No active request'}</Copy>
   <Copy muted>Provider: {snap.provider==='daemon'?'QTools Domain':'Shizuku'}{snap.pending?' · recovery tracked':''}</Copy>
   {snap.config.enabled||snap.pending?<Action title="Stop / restore settings" disabled={busy} onPress={()=>void save({...draft,enabled:false},true)}/>:null}
  </Surface>
  <Section>Application profiles</Section>
  {draft.profiles.length===0?<Surface><Copy muted>No applications added. Select an installed user app or game.</Copy></Surface>:null}
  {draft.profiles.map(a=><Surface key={a.pkg} style={{gap:10}}>
   <Row title={label(a.pkg)} subtitle={a.pkg} onPress={()=>setExpanded(expanded===a.pkg?null:a.pkg)} tail={<GameIcon pkg={a.pkg} label={label(a.pkg)} size={36}/>}/>
   <Copy muted>{a.fg?a.source+' → '+a.target+' FPS request':'FG off'} · {a.sr?'SR on':'SR off'}</Copy>
   {expanded===a.pkg?<><Divider/>
    <Row title="Frame Interpolation" tail={<ThemedSwitch accessibilityLabel={'Frame Interpolation '+label(a.pkg)} value={a.fg} disabled={busy} onValueChange={fg=>patch(a.pkg,{fg})}/>}/>
    {a.fg?<><Copy muted>Source → target FPS</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>
     {ratios.map(([source,target])=><Chip key={source+':'+target} title={source+' → '+target} active={a.source===source&&a.target===target} onPress={()=>{if(!busy)patch(a.pkg,{source,target,backend:'SOLCUBE'});}}/>)}
    </View><Copy muted>{a.backend==='NATIVE_106'?'Observed BGMI native request':known(a)?'Device preset; output unverified':'Experimental ratio; hardware support unverified'}</Copy>
    {a.pkg==='com.pubg.imobile'&&a.source===72&&a.target===144?<Row title="Native mode 106" subtitle="Observed on I2405 · experimental" tail={<ThemedSwitch accessibilityLabel="Native mode 106" value={a.backend==='NATIVE_106'} disabled={busy} onValueChange={v=>patch(a.pkg,{backend:v?'NATIVE_106':'SOLCUBE'})}/>}/>:null}</>:null}
    <Divider/><Row title="Super Resolution" subtitle="Global vendor switch follows this foreground app" tail={<ThemedSwitch accessibilityLabel={'Super Resolution '+label(a.pkg)} value={a.sr} disabled={busy} onValueChange={sr=>patch(a.pkg,{sr})}/>}/>
    <Action title="Remove profile" disabled={busy} onPress={()=>{config({profiles:draft.profiles.filter(x=>x.pkg!==a.pkg)});setExpanded(null);}}/>
   </>:null}
  </Surface>)}
  <Action title="Add application" icon="plus" disabled={busy||draft.profiles.length>=100} onPress={()=>setPicker(true)}/>
  <ToolAppPicker visible={picker} apps={apps.filter(a=>!draft.profiles.some(x=>x.pkg===a.packageName))} onClose={()=>setPicker(false)} onPick={a=>{config({profiles:[...draft.profiles,{pkg:a.packageName,fg:true,sr:false,source:60,target:120,backend:'SOLCUBE'}]});setExpanded(a.packageName);setPicker(false);}}/>
  <Section>Preferences</Section>
  <Surface style={{gap:8}}>
   <Row title="Thermal protection" subtitle="Battery temperature; pauses both effects" tail={<ThemedSwitch accessibilityLabel="Thermal protection" value={draft.thermal} disabled={busy} onValueChange={setThermal}/>}/>
   {draft.thermal?<>{(['hot','cool'] as const).map(key=><View key={key} style={{gap:6}}>
    <Copy muted>{key==='hot'?'Pause':'Resume'} at {(draft[key]/10).toFixed(1)}°C</Copy>
    <View style={{flexDirection:'row',gap:8}}><Action title="−1°C" disabled={busy} onPress={()=>editTemp(key,-10)}/><Action title="+1°C" disabled={busy} onPress={()=>editTemp(key,10)}/></View>
   </View>)}</>:null}
   <Divider/><Row title="Resume after reboot" subtitle="Waits for the selected privilege provider" tail={<ThemedSwitch accessibilityLabel="Resume after reboot" value={draft.boot} disabled={busy} onValueChange={boot=>config({boot})}/>}/>
  </Surface>
  <Action title={changed?'Save profiles and preferences':'Saved'} primary disabled={!changed||busy} onPress={()=>void save(draft)}/>
  <ErrorText text={error}/>
  <Section>Diagnostics</Section>
  <Surface style={{gap:8}}>
   <Row title="Foreground app" subtitle={state.package?label(state.package):'—'}/>
   <Row title="Process ID" subtitle={state.pid==null?'—':String(state.pid)}/>
   <Row title="Battery temperature" subtitle={state.temperature==null?'Unavailable':(state.temperature/10).toFixed(1)+'°C'}/>
   <Row title="Settings transport" subtitle={state.transport??'Not connected'}/>
   {Object.entries(state.requests??{}).map(([key,value])=><View key={key} style={{gap:3}}><Copy muted>{key}</Copy><Copy>{value??'Absent'}</Copy></View>)}
   <Row title="Vendor reset recoveries" subtitle={String(state.repairs??0)}/>
   {state.lastFailure?<><Divider/><Copy style={{fontWeight:"600"}}>Last request failure</Copy><Copy>{state.lastFailure}</Copy></>:null}
   {state.lastRequest?.package?<><Divider/><Copy style={{fontWeight:'600'}}>Last verified request (historical)</Copy>
    <Copy muted>{label(state.lastRequest.package)} · PID {state.lastRequest.pid??'—'} · {state.lastRequest.at?new Date(state.lastRequest.at).toLocaleTimeString():'—'}</Copy>
    {Object.entries(state.lastRequest.requests??{}).map(([key,value])=><View key={key} style={{gap:3}}><Copy muted>{key}</Copy><Copy>{value??'Absent'}</Copy></View>)}
   </>:null}
   <Divider/><Copy muted>Readback confirms only stored vendor requests. Actual generated frames and super-resolution output are unverified. QTools FPS remains app-layer FPS.</Copy>
  </Surface>
 </PageScroll>;
}
