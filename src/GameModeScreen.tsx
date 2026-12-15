import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,Pressable,View,useWindowDimensions} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import Svg,{Rect,Text as SvgText} from 'react-native-svg';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Row,Section,Surface,useUI,ScreenContext} from './Design';
import {useQ} from './Controller';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import {RangeSlider} from './RangeSlider';
import {Chip,ToolConnection,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';
const native=NativeModules.QToolsGameMode;
type Mode='standard'|'performance'|'battery'|'custom';
type Status={uid:number;current:Mode|null;available:Mode[];rawModes:string;configs:string;canMode:boolean;canCustom:boolean;canReset:boolean;pending:boolean;profile:string|null;snapshot:string|null;help?:string;actualFps?:number;actualScale?:number;verified?:boolean;modeVerified?:boolean;configVerified?:boolean};
const modes:Mode[]=['standard','performance','battery','custom'];
const labels:Record<Mode,string>={standard:'Standard',performance:'Performance',battery:'Battery',custom:'Custom'};
const icons:Record<Mode,string>={standard:'games',performance:'zap',battery:'battery',custom:'sliders'};
const caps=[0,30,45,60,90,120],scales=[30,35,40,45,50,55,60,65,70,75,80,85,90,100];
const notes=['FPS override cannot unlock higher in-game FPS.','Scaling reduces game rendering resolution only.','Lower resolution may improve FPS stability.','Performance mode does not overclock hardware.','Some games may ignore these settings.','Restart the game to apply changes.'];
const toScale=(n:number)=>scales[Math.max(0,Math.min(scales.length-1,Math.round(n*(scales.length-1)/100)))]!;
const toSlider=(n:number)=>Math.round(Math.max(0,scales.indexOf(n))*100/(scales.length-1));
export function GameModePage(){
 useToolVisible('GameMode');const q=useQ(),{p,tap,showDialog}=useUI(),window=useWindowDimensions();
 const [selected,setSelected]=useState<PickApp|null>(null),[picker,setPicker]=useState(false),[state,setState]=useState<Status|null>(null),[mode,setMode]=useState<Mode>('standard'),[fps,setFps]=useState(0),[scale,setScale]=useState(100),[busy,setBusy]=useState(false),[drag,setDrag]=useState(false),[details,setDetails]=useState(false),[error,setError]=useState(''),[technical,setTechnical]=useState(false),[notice,setNotice]=useState('');
 const live=useRef(false),working=useRef(false),target=useRef<string|null>(null);
 const provider=q.providerStatus;
 const selectedProvider=provider?.provider??q.connection?.provider;
 const daemon=selectedProvider==='daemon';
 const authorized=!!provider?.connected&&!!provider.authorized&&provider.provider===selectedProvider;
 const readyRef=useRef(authorized);readyRef.current=authorized;
 const providerRef=useRef(selectedProvider);providerRef.current=selectedProvider;
 const read=useCallback(async(pkg:string,loadDraft:boolean)=>{
  if(working.current||!live.current||AppState.currentState!=='active')return;
  working.current=true;setBusy(true);setError('');
  const startedProvider=providerRef.current;
  try{const result=JSON.parse(await native.inspect(pkg)) as Status;
   if(live.current&&target.current===pkg&&providerRef.current===startedProvider){setState(result);if(loadDraft){setMode(result.current??'standard');setFps(typeof result.actualFps==='number'&&caps.includes(result.actualFps)?result.actualFps:0);setScale(typeof result.actualScale==='number'&&scales.includes(result.actualScale)?result.actualScale:100);}}
  }catch(e){if(live.current&&target.current===pkg&&providerRef.current===startedProvider){setState(null);setError(errorText(e));}}
  finally{working.current=false;setBusy(false);}
 },[]);
 useFocusEffect(useCallback(()=>{
  live.current=true;void q.refreshProviderStatus();
  if(readyRef.current&&target.current)void read(target.current,true);
  const sub=AppState.addEventListener('change',s=>{if(s==='active'){void q.refreshProviderStatus();if(readyRef.current&&target.current)void read(target.current,false);}});
  return()=>{live.current=false;sub.remove();};
 },[q.refreshProviderStatus,read]));
 React.useEffect(()=>{setState(null);},[selectedProvider]);
 React.useEffect(()=>{
  if(authorized&&live.current&&target.current&&!working.current)void read(target.current,true);
 },[authorized,selectedProvider,read]);
 function pick(app:PickApp){if(working.current)return;setPicker(false);target.current=app.packageName;setSelected(app);setState(null);setNotice('');setError('');setDetails(false);setTechnical(false);if(authorized)void read(app.packageName,true);}
 async function perform(reset:boolean,launch:boolean){
  const pkg=target.current;
  if(!pkg||working.current||!live.current||!authorized||AppState.currentState!=='active')return;
  working.current=true;setBusy(true);setError('');setNotice('');
  const startedProvider=providerRef.current;
  try{
   const next=JSON.parse(await(reset?native.reset(pkg):native.apply(pkg,mode,fps,scale))) as Status;
   if(live.current&&target.current===pkg&&providerRef.current===startedProvider){
    setState(next);if(reset&&next.verified){setMode('standard');setFps(0);setScale(100);}
    if(!next.verified||next.pending)setError('Command outcome is not verified. Review current configuration before retrying.');
    else{setNotice(reset?'Reset submitted; Standard mode confirmed.':mode==='custom'?'Custom mode and requested limits confirmed by Game Manager.':'Requested mode confirmed.');
     if(launch&&AppState.currentState==='active')await NativeModules.QTools.launchApp(pkg);}
   }
  }catch(e){if(live.current&&target.current===pkg&&providerRef.current===startedProvider){setError(errorText(e)+' · Refresh configuration before retrying.');setState(null);}}
  finally{working.current=false;setBusy(false);}
 }
 const canApply=authorized&&!busy&&!!state?.canMode&&!state.pending&&state.available.includes(mode)&&(mode!=='custom'||state.canCustom);
 const resetAllowed=authorized&&!busy&&!!state?.canReset;
 const w=Math.round(Math.max(window.width,window.height)*window.scale),h=Math.round(Math.min(window.width,window.height)*window.scale);
 return <PageScroll scrollEnabled={!drag}>
  <ScreenContext icon="games">Select a game to review the modes and interventions supported by your device.</ScreenContext>
  <ToolConnection uid={authorized?2000:undefined} daemon={daemon} checking={!provider&&!q.providerStatusError} reason={provider?.reason} detail={provider?.detail||q.providerStatusError} onRefresh={()=>{void q.refreshProviderStatus(true).then(ok=>{if(ok&&target.current&&readyRef.current)void read(target.current,true);});}}/>
  <Surface><Pressable accessibilityRole="button" disabled={busy} onPress={()=>{tap();void q.loadApps();setPicker(true);}} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:50}}>
   {selected?<GameIcon pkg={selected.packageName} label={selected.label} size={48}/>:<Glyph name="games" size={38}/>}
   <View style={{flex:1,gap:3}}><Copy style={{fontWeight:'600'}}>{selected?.label??'Select a game'}</Copy><Copy muted style={{fontSize:12}}>{selected?.packageName??'From your QTools game library'}</Copy></View><Glyph name="next"/>
  </Pressable><Divider/><Row title="Active mode" tail={<Copy style={{color:p.accent}}>{state?.current?labels[state.current]:'-'}</Copy>}/>
  {selected?<Action title="Refresh configuration" disabled={busy||!authorized} onPress={()=>void read(selected.packageName,true)}/>:null}</Surface>
  {q.appsError?<ErrorText text={q.appsError}/>:null}
  <Section>Game mode</Section><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>
   {modes.map(m=>{const enabled=authorized&&!!state?.available.includes(m)&&!!state.canMode&&(m!=='custom'||state.canCustom);return <Pressable key={m} accessibilityRole="button" accessibilityState={{selected:mode===m,disabled:!enabled||busy}} disabled={!enabled||busy} onPress={()=>{tap();setMode(m);}} style={{flexBasis:'45%',flexGrow:1,padding:16,gap:8,borderRadius:12,borderWidth:1,borderColor:mode===m&&enabled?p.accent:p.line,backgroundColor:mode===m&&enabled?p.raised:p.surface,opacity:enabled?1:.45}}><Glyph name={icons[m]} color={mode===m&&enabled?p.accent:p.muted} size={20}/><Copy style={{fontWeight:'600',color:mode===m&&enabled?p.accent:p.ink}}>{labels[m]}</Copy></Pressable>;})}
  </View>
  {mode==='custom'&&state?.canCustom?<Surface><Row title="FPS limit" tail={<Copy style={{color:p.accent}}>{fps?fps+' FPS':'Default'}</Copy>}/>
   <View style={{flexDirection:'row',flexWrap:'wrap',gap:7}}>{caps.map(n=><View key={n} style={{flexBasis:'30%',flexGrow:1}}><Chip title={n?String(n):'Default'} active={fps===n} onPress={()=>{if(!busy)setFps(n);}}/></View>)}</View>
   <Divider/><Row title="Resolution scaling" tail={<Copy style={{color:p.accent,fontWeight:'600',fontSize:21}}>{scale}%</Copy>}/>
   <RangeSlider label="Scale selection" formatValue={n=>toScale(n)+'%'} value={toSlider(scale)} disabled={busy} onDrag={setDrag} onPreview={n=>setScale(toScale(n))} onCommit={n=>setScale(toScale(n))}/>
   <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted style={{fontSize:12}}>30%</Copy><Copy muted style={{fontSize:12}}>100% · disabled</Copy></View>
   <View style={{backgroundColor:p.raised,padding:12,borderRadius:14,gap:8}}><Svg viewBox="0 0 300 130" width="100%" height={130}><Rect x={40} y={8} width={220} height={114} rx={7} fill={p.surface} stroke={p.muted} strokeDasharray="4 4"/><Rect x={150-110*scale/100} y={65-57*scale/100} width={220*scale/100} height={114*scale/100} rx={4} fill={p.accent} fillOpacity={.13} stroke={p.accent}/><SvgText x={150} y={71} fill={p.accent} fontWeight="bold" fontSize={17} textAnchor="middle">{scale}%</SvgText></Svg>
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Copy muted style={{fontSize:12}}>Estimated render size</Copy><Copy style={{fontWeight:'600'}}>{Math.round(w*scale/100)} × {Math.round(h*scale/100)}</Copy></View><View style={{flex:1}}><Copy muted style={{fontSize:12}}>Fewer pixels</Copy><Copy style={{fontWeight:'600',color:p.good}}>{Math.round(100-scale*scale/100)}%</Copy></View></View></View>
  </Surface>:null}
  {state?.pending?<Copy style={{color:p.danger}}>Previous operation uncertain. Review the readback and reset before another edit.</Copy>:null}
  <Action title="Apply configuration" primary disabled={!canApply} onPress={()=>void perform(false,false)}/>
  <Action title="Apply & launch game" icon="play" disabled={!canApply} onPress={()=>void perform(false,true)}/>
  <Action title="Reset to default" disabled={!resetAllowed} onPress={()=>showDialog('Reset game interventions?','QTools will request neutral Custom limits, clear supported Game Mode overrides (including external changes), and select Standard. A raw pre-change snapshot is retained for reference; exact restoration of OEM overrides is not guaranteed.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void perform(true,false)}])}/>
  {busy?<Loading text="Reading or applying Game Mode…"/>:null}{error?<Surface style={{padding:12,gap:6}}><Copy style={{color:p.danger,fontSize:13}}>Game Mode could not complete or verify the request. Refresh configuration and check supported modes.</Copy><Row title={technical?'Hide technical details':'Technical details'} onPress={()=>setTechnical(v=>!v)}/>{technical?<Copy style={{fontSize:12}}>{error.slice(0,8000)}</Copy>:null}</Surface>:null}{notice?<Copy style={{color:p.good,fontSize:13}}>{notice}</Copy>:null}
  {state?<Surface><Row title="Current configuration" subtitle="Firmware readback and original snapshot" onPress={()=>setDetails(v=>!v)}/>{details?<><Copy muted style={{fontSize:12}}>{state.rawModes}</Copy><Copy style={{fontSize:12}}>{state.configs||'No interventions reported'}</Copy>{state.help?<><Divider/><Copy muted style={{fontSize:12}}>Detected command help</Copy><Copy style={{fontSize:12}}>{state.help}</Copy></>:null}{state.snapshot?<><Divider/><Copy muted style={{fontSize:12}}>Original configuration (reference)</Copy><Copy style={{fontSize:12}}>{state.snapshot}</Copy></>:null}</>:null}</Surface>:null}
  <Divider/><Copy muted style={{fontSize:12,fontWeight:'600'}}>Notes</Copy><View style={{gap:4}}>{notes.map(n=><Copy key={n} muted style={{fontSize:12}}>• {n}</Copy>)}</View>
  <ToolAppPicker visible={picker} apps={q.included} title="Select a game" onClose={()=>setPicker(false)} onPick={pick}/>
 </PageScroll>;
}
