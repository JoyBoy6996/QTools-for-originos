import React,{useCallback,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Section,Surface,ThemedSwitch,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {Chip,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';
import {visiblePolling} from './VisiblePolling';

const native=NativeModules.QToolsScreenRecorder;
type Config={resolution:'game'|'phone';fps:number;codec:'avc'|'hevc';bitrate:number;audio:'none'|'mic'|'internal'|'both';pkg:string;thermal:number;performance:boolean};
type Status={phase:string;message:string;dimensions:string;elapsed:number;config:string|null;overlay:boolean};
type Video={id:string;name:string;bytes:number;duration:number};
const initial:Config={resolution:'phone',fps:60,codec:'avc',bitrate:0,audio:'none',pkg:'',thermal:0,performance:false};
const clock=(ms:number)=>{const s=Math.max(0,Math.floor(ms/1000));return String(Math.floor(s/60)).padStart(2,'0')+':'+String(s%60).padStart(2,'0');};
export function ScreenRecorderPage(){
 useToolVisible('ScreenRecorder');
 const {p,showDialog}=useUI(),[config,setConfig]=useState<Config>(initial),[status,setStatus]=useState<Status|null>(null),[videos,setVideos]=useState<Video[]>([]),[apps,setApps]=useState<PickApp[]>([]),[picker,setPicker]=useState(false),[label,setLabel]=useState(''),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const update=useCallback(async()=>{const next=JSON.parse(await native.status()) as Status;setStatus(next);if(next.config)setConfig(JSON.parse(next.config) as Config);},[]);
 const history=useCallback(async()=>setVideos(JSON.parse(await native.history()) as Video[]),[]);
 useFocusEffect(useCallback(()=>{
  let alive=true,lastPhase='';
  const poll=visiblePolling(async()=>{try{
   const next=JSON.parse(await native.status()) as Status;
   if(!alive)return;setStatus(next);if(next.config)setConfig(JSON.parse(next.config) as Config);
   if(next.phase!==lastPhase){lastPhase=next.phase;const list=JSON.parse(await native.history()) as Video[];if(alive)setVideos(list);}
  }catch(e){if(alive)setError(errorText(e));}},1000,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>poll.setActive(s==='active'));
  return()=>{alive=false;poll.dispose();sub.remove();};
 },[]));
 const active=!!status&&status.phase!=='off',locked=active||busy||!status;
 const change=<K extends keyof Config,>(key:K,value:Config[K])=>setConfig(c=>({...c,[key]:value}));
 async function run(work:()=>Promise<unknown>){if(busy)return;setBusy(true);setError('');try{await work();await update();}catch(e){setError(errorText(e));}finally{setBusy(false);}}
 const options=<T extends string|number,>(values:readonly T[],value:T,onChange:(value:T)=>void,labelFor:(v:T)=>string)=><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{values.map(v=><Chip key={v} title={labelFor(v)} active={v===value} disabled={locked} onPress={()=>onChange(v)}/>)}</View>;
 return <PageScroll>
  <Surface style={{gap:12}}>
   <View style={{flexDirection:'row',alignItems:'center',gap:12}}><View style={{width:48,height:48,alignItems:'center',justifyContent:'center',backgroundColor:p.raised,borderRadius:14}}><Glyph name="video" size={26} color={p.accent}/></View><View style={{flex:1}}><Copy style={{fontSize:19,fontWeight:'600'}}>Screen Recorder</Copy><Copy muted>{status?.phase==='off'?'Inactive':status?.phase==='ready'?'Overlay ready':status?.phase??'Checking…'}</Copy></View></View>
   {active?<View style={{alignItems:'center',gap:4}}><Copy style={{fontSize:32,fontWeight:'600'}}>{clock(status?.elapsed??0)}</Copy>{status?.dimensions?<Copy muted>{status.dimensions}</Copy>:null}</View>:null}
   <Action title={active?'Turn off recorder':status&&!status.overlay?'Grant overlay permission':'Turn on recorder'} primary={!active} disabled={busy||!status||status.phase==='saving'||(!active&&config.resolution==='game'&&!config.pkg)} onPress={()=>void run(async()=>{if(active)await native.disable();else await native.enable(JSON.stringify(config));})}/>
   {active&&config.pkg?<Action title={'Open '+(label||config.pkg)} onPress={()=>void run(()=>native.launch(config.pkg))} disabled={busy||status?.phase!=='ready'}/>:null}
   <Copy muted style={{fontSize:13}}>Drag the timer to move the overlay. Tap the red circle to record; choose the game in Android’s capture dialog for the cleanest video.</Copy>
   {!!status?.message&&<Copy style={{fontSize:13,color:p.accent}}>{status.message}</Copy>}
   <ErrorText text={error}/>
  </Surface>
  <Section>Video</Section>
  <Surface>
   <Copy style={{fontWeight:'600'}}>Resolution</Copy>
   {options(['game','phone'] as const,config.resolution,v=>change('resolution',v),v=>v==='game'?'Game Native':'Phone Native')}
   <Copy muted style={{fontSize:12}}>Game Native uses a detected game output buffer (Access Domain required), not the internal 3D render size. Phone Native uses the largest supported display mode.</Copy>
   <Row title={label||config.pkg||'Select game'} subtitle="Required for Game Native" icon="video" disabled={locked} onPress={()=>void run(async()=>{setApps(JSON.parse(await native.apps()) as PickApp[]);setPicker(true);})}/>
   <Divider/><Copy style={{fontWeight:'600'}}>Frame rate</Copy>
   {options([30,60,90,120],config.fps,v=>change('fps',v),v=>v+' FPS')}
   <Copy muted style={{fontSize:12}}>Target rate; unsupported encoder combinations are rejected when starting.</Copy>
   <Divider/><Copy style={{fontWeight:'600'}}>Codec</Copy>
   {options(['avc','hevc'] as const,config.codec,v=>change('codec',v),v=>v==='avc'?'H.264':'H.265')}
   <Divider/><Copy style={{fontWeight:'600'}}>Bitrate</Copy>
   {options([0,8,12,20,30,50],config.bitrate,v=>change('bitrate',v),v=>v===0?'Auto':v+' Mbps')}
  </Surface>
  <Section>Audio & performance</Section>
  <Surface>
   <Copy style={{fontWeight:'600'}}>Audio source</Copy>
   {options(['none','internal','mic','both'] as const,config.audio,v=>change('audio',v),v=>({none:'None',internal:'Internal',mic:'Microphone',both:'Both'}[v]))}
   <Copy muted style={{fontSize:12}}>Internal audio works only for apps that permit playback capture.</Copy>
   <Divider/><Row title="Record performance session" subtitle="Requires an already running FPS Monitor; will not replace an active session" tail={<ThemedSwitch accessibilityLabel="Record performance session" value={config.performance} disabled={locked} onValueChange={v=>{if(!locked)change('performance',v);}}/>}/>
   <Divider/><Copy style={{fontWeight:'600'}}>Thermal protection</Copy>
   {options([0,3,4],config.thermal,v=>change('thermal',v),v=>v===0?'Off':v===3?'Severe':'Critical')}
  </Surface>
  <Section>Recordings</Section>
  <Surface>
   <Copy muted style={{fontSize:13}}>Movies/QTools · MP4</Copy>
   {videos.length===0?<Copy muted>No recordings yet.</Copy>:videos.map(v=><View key={v.id}><Row title={v.name} subtitle={clock(v.duration)+' · '+(v.bytes/1e6).toFixed(1)+' MB'} icon="video" onPress={()=>void run(()=>native.open(v.id))}/><Action title="Delete" disabled={busy} onPress={()=>showDialog('Delete recording?',v.name,[{text:'Cancel',style:'cancel'},{text:'Delete',onPress:()=>void run(async()=>{await native.delete(v.id);await history();})}])}/><Divider/></View>)}
  </Surface>
  <ToolAppPicker visible={picker} apps={apps} onClose={()=>setPicker(false)} onPick={a=>{change('pkg',a.packageName);setLabel(a.label);setPicker(false);}}/>
 </PageScroll>;
}
