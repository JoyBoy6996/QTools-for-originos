import {diagnosticEvent} from './DiagnosticsClient';
import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,Pressable,View,ToastAndroid} from 'react-native';
import {Text,TextInput} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,ThemedSwitch,Glyph,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import {errorText,useToolVisible,ToolIcon} from './ToolCommon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';
import type {Routes} from './Routes';

const native=NativeModules.QToolsFrameEngine;
const devicePresets=[[45,90],[60,120]] as const;
const experimentalPresets=[[30,60],[30,90],[30,120],[60,90],[72,144]] as const;
type Profile={pkg:string;fg:boolean;sr:boolean;source:number;target:number;custom?:boolean};
type Config={enabled:boolean;boot:boolean;thermal:boolean;hot:number;cool:number;profiles:Profile[]};
type Status={state:string;foregroundReason?:string;message?:string;settled?:boolean;package?:string|null;pid?:number|null;temperature?:number|null;thermalPaused?:boolean;transport?:string;requests?:Record<string,string|null>;outputVerified?:boolean;repairs?:number;lastFailure?:string;lastRequest?:{package?:string;pid?:number;at?:number;requests?:Record<string,string|null>}};
type Snapshot={config:Config;pending:boolean;notificationsAllowed?:boolean|null;provider:'daemon'|'shizuku';status:Status};
type Edit={op:'enabled'|'boot'|'thermal'|'hot'|'cool';value:boolean|number}|{op:'add'|'remove';pkg:string}|{op:'fi'|'sr';pkg:string;value:boolean}|{op:'preset'|'customPreset';pkg:string;source:number;target:number};

const temperature=(v:number|null|undefined)=>v==null?'Unavailable':(v/10).toFixed(1)+'°C';
const provider=(s:Snapshot)=>'QTools Domain';
const summary=(a:Profile)=>(a.fg?a.source+' → '+a.target+' FPS'+(a.custom?' · Custom':''):'FI off')+' · SR '+(a.sr?'on':'off');
function statusLabel(s:Snapshot){
 if(!s.config.enabled)return s.pending?'Restoring settings':'Disabled';
 if(!s.config.profiles.some(a=>a.fg||a.sr))return 'Enabled · no active profiles';
 switch(s.status.state){
  case 'requested':return 'Request active';
  case 'thermal':return 'Thermal pause';
  case 'conflict':case 'error':return 'Request error';
  case 'recovery':return 'Restoring settings';
  case 'retry':return 'Recovering request';
  default:return 'Enabled · waiting';
 }
}
function useFrame(inventory=false){
 useToolVisible('FrameEngine');
 const [snap,setSnap]=useState<Snapshot|null>(null),[apps,setApps]=useState<PickApp[]>([]),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const active=useRef(false),loading=useRef(false),working=useRef(false),generation=useRef(0),inventoryReady=useRef(false);
 const refresh=useCallback(async()=>{
  if(!active.current||working.current||loading.current)return;
  loading.current=true;const g=generation.current;
  try{
   const s=JSON.parse(await native.status()) as Snapshot;
   if(!active.current||g!==generation.current)return;
   setSnap(s);
   if(inventory&&!inventoryReady.current){
    const a=JSON.parse(await native.installedApps()) as PickApp[];
    if(active.current&&g===generation.current){setApps(a);inventoryReady.current=true;}
   }
  }catch(e){if(active.current&&g===generation.current)setError(errorText(e));}
  finally{loading.current=false;}
 },[inventory]);
 useFocusEffect(useCallback(()=>{
  active.current=true;generation.current++;setBusy(working.current);inventoryReady.current=false;void refresh();
  const timer=setInterval(()=>{if(AppState.currentState==='active')void refresh();},1500);
  const sub=AppState.addEventListener('change',state=>{if(state==='active'){inventoryReady.current=false;void refresh();}});
  return()=>{active.current=false;generation.current++;clearInterval(timer);sub.remove();};
 },[refresh]));
 const edit=async(action:Edit):Promise<boolean>=>{
  if(working.current||!active.current)return false;
  working.current=true;generation.current++;const g=generation.current;setBusy(true);setError('');
  try{
   const raw=action.op==='enabled'&&action.value===false?await native.stop():await native.edit(JSON.stringify(action));
   const next=JSON.parse(raw) as Snapshot;
   diagnosticEvent('FrameEngine','operation',next.pending?'unverified':'success');
   if(active.current&&g===generation.current){setSnap(next);return true;}
   return false;
  }catch(e){diagnosticEvent('FrameEngine','operation','failure');if(active.current&&g===generation.current)setError(errorText(e));return false;}
  finally{working.current=false;if(active.current){setBusy(false);void refresh();}}
 };
 return {snap,apps,busy,error,refresh,edit,label:(pkg:string)=>apps.find(a=>a.packageName===pkg)?.label??pkg};
}
type FrameState=ReturnType<typeof useFrame>;
function FramePortNote(){return <Copy muted style={{fontSize:11,textAlign:'center'}}>Ported from SolCube with experimental presets</Copy>;}
function Waiting({f,attribution=false}:{f:FrameState;attribution?:boolean}){
 return <PageScroll>{attribution?<FramePortNote/>:null}{f.error?<><ErrorText text={f.error}/><Action title="Retry" onPress={()=>void f.refresh()}/></>:<Loading/>}</PageScroll>;
}
function Saved({busy,error}:{busy:boolean;error:string}){
 return <Copy muted style={{fontSize:12,textAlign:'center'}}>{busy?'Saving changes…':error?'Check the error above':'Changes saved automatically'}</Copy>;
}
function Remove({f,pkg,after}:{f:FrameState;pkg:string;after?:()=>void}){
 const {showDialog}=useUI();
 const confirm=()=>showDialog('Remove application?','Its FI and SR requests will be restored automatically. Other profiles and the master switch stay unchanged.',[
  {text:'Cancel',style:'cancel'},{text:'Remove',style:'destructive',onPress:async()=>{if(await f.edit({op:'remove',pkg}))after?.();}}
 ]);
 return <ToolIcon icon="trash" label={'Remove '+f.label(pkg)} danger disabled={f.busy} onPress={confirm}/>;
}

export function FrameEnginePage({navigation}:NativeStackScreenProps<Routes,'FrameEngine'>){
 const f=useFrame(true),{p,showDialog}=useUI(),[picker,setPicker]=useState(false);
 if(!f.snap)return <Waiting f={f} attribution/>;
 const s=f.snap,c=s.config;
 const enable=(value:boolean)=>{
  if(!value){void f.edit({op:'enabled',value:false});return;}
  showDialog('Enable native graphics enhancements?','Experimental requests may be ignored or increase heat and power use. QTools measures app-layer FPS, not final interpolated output. Authorized shell access is required.',[
   {text:'Cancel',style:'cancel'},{text:'Enable',onPress:()=>void f.edit({op:'enabled',value:true})}
  ]);
 };
 return <PageScroll>
  <FramePortNote/>
  <Surface style={{gap:12}}>
   <Row title="Frame Interpolation & Super Resolution" tail={<ThemedSwitch accessibilityLabel="Frame Interpolation & Super Resolution" value={c.enabled} disabled={f.busy} onValueChange={enable}/>}/>
   <View style={{flexDirection:'row',alignItems:'center',gap:7}}><View style={{height:7,width:7,borderRadius:4,backgroundColor:s.status.state==='requested'&&c.enabled?p.good:s.status.state==='conflict'||s.status.state==='error'?p.warning:p.muted}}/><Copy style={{fontSize:13,fontWeight:'600'}}>{statusLabel(s)}</Copy></View>
   <Divider/><View style={{flexDirection:'row',gap:14}}><View style={{flex:1,gap:4}}><Copy muted style={{fontSize:12}}>Access</Copy><Copy>{provider(s)}</Copy></View><View style={{flex:1,gap:4}}><Copy muted style={{fontSize:12}}>Battery temperature</Copy><Copy>{temperature(s.status.temperature)}</Copy></View></View>
   {!c.enabled&&s.pending?<Action title="Retry restoration" disabled={f.busy} onPress={()=>void f.edit({op:'enabled',value:false})}/>:null}
  </Surface>
  <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Section>Applications</Section><Copy muted>{c.profiles.length} added</Copy></View>
  <Surface style={{gap:8}}>
   {c.profiles.length===0?<Copy muted>No applications added. Select an installed user app or game.</Copy>:c.profiles.map((a,i)=><React.Fragment key={a.pkg}>
    {i>0?<Divider/>:null}<View style={{flexDirection:'row',alignItems:'center',gap:10}}>
     <GameIcon pkg={a.pkg} label={f.label(a.pkg)} size={44}/>
     <View style={{flex:1,minWidth:0}}><Row title={f.label(a.pkg)} subtitle={summary(a)} disabled={f.busy} onPress={()=>navigation.navigate('FrameProfile',{pkg:a.pkg})}/></View>
     <Remove f={f} pkg={a.pkg}/>
    </View>
   </React.Fragment>)}
  </Surface>
  <Action title="Add application" icon="plus" disabled={f.busy||c.profiles.length>=100} onPress={()=>setPicker(true)}/>
  <ToolAppPicker visible={picker} apps={f.apps.filter(a=>!c.profiles.some(x=>x.pkg===a.packageName))} onClose={()=>setPicker(false)} onPick={a=>{setPicker(false);void f.edit({op:'add',pkg:a.packageName}).then(ok=>{if(ok)navigation.navigate('FrameProfile',{pkg:a.packageName});});}}/>
  <Section>Preferences</Section>
  <Surface>
   <Row title="Thermal protection" icon="thermal" subtitle={c.thermal?'Pause '+c.hot/10+'°C · Resume '+c.cool/10+'°C':'Disabled'} disabled={f.busy} onPress={()=>navigation.navigate('FrameThermal')}/>
   <Divider/><Row title="Resume after reboot" icon="refresh" subtitle="Waits for authorized access" tail={<ThemedSwitch accessibilityLabel="Resume after reboot" value={c.boot} disabled={f.busy} onValueChange={value=>void f.edit({op:'boot',value})}/>}/>
   <Divider/><Row title="Diagnostics" icon="FPS" subtitle="Engine status and requests" disabled={f.busy} onPress={()=>navigation.navigate('FrameDiagnostics')}/>
  </Surface>
  <ErrorText text={f.error}/><Saved busy={f.busy} error={f.error}/>
  <Copy muted style={{textAlign:'center',fontSize:12}}>Experimental · Native OriginOS enhancements</Copy>
 </PageScroll>;
}
const MIN_FPS=10,MAX_FPS=144;
function parseCustom(source:string,target:string):{source:number;target:number}|null{
 if(!/^\d{1,3}$/.test(source)||!/^\d{1,3}$/.test(target))return null;
 const s=Number(source),t=Number(target);
 return s>=MIN_FPS&&t<=MAX_FPS&&t>s?{source:s,target:t}:null;
}
function PresetButton({title,selected,disabled,onPress,custom=false}:{title:string;selected:boolean;disabled:boolean;onPress:()=>void;custom?:boolean}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="radio" accessibilityState={{checked:selected,disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={{width:'48%',minHeight:48,alignItems:'center',justifyContent:'center',flexDirection:'row',gap:5,paddingHorizontal:6,borderRadius:10,backgroundColor:selected?p.accent:p.raised,opacity:disabled ? .65 : 1}}>
  {custom?<Glyph name="sliders" size={16} color={selected?p.onAccent:p.ink}/>:null}<Copy style={{fontWeight:'600',textAlign:'center',flexShrink:1,color:selected?p.onAccent:p.ink}}>{title}</Copy>
 </Pressable>;
}
function PresetEditor({f,a}:{f:FrameState;a:Profile}){
 const {p}=useUI();
 const [open,setOpen]=useState(!!a.custom),[source,setSource]=useState(a.custom?String(a.source):'20'),[target,setTarget]=useState(a.custom?String(a.target):'40');
 const parsed=parseCustom(source,target);
 const selected=(s:number,t:number)=>!open&&!a.custom&&a.source===s&&a.target===t;
 const choose=async(s:number,t:number)=>{if(await f.edit({op:'preset',pkg:a.pkg,source:s,target:t}))setOpen(false);};
 const apply=async()=>{if(parsed)await f.edit({op:'customPreset',pkg:a.pkg,...parsed});};
 const fields=[{label:'Source FPS',value:source,change:setSource},{label:'Target FPS',value:target,change:setTarget}];
 return <>
  <Divider/><Section>Device presets</Section>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{devicePresets.map(([s,t])=><PresetButton key={s+':'+t} title={s+' → '+t+' FPS'} selected={selected(s,t)} disabled={f.busy} onPress={()=>void choose(s,t)}/>)}</View>
  <Section>Experimental presets</Section>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>
   {experimentalPresets.map(([s,t])=><PresetButton key={s+':'+t} title={s+' → '+t+' FPS'} selected={selected(s,t)} disabled={f.busy} onPress={()=>void choose(s,t)}/>)}
   <PresetButton title="Custom" custom selected={open} disabled={f.busy} onPress={()=>setOpen(true)}/>
  </View>
  {open?<><Divider/><Section>Custom preset</Section>
   <View style={{flexDirection:'row',gap:12}}>
    {fields.map(field=><View key={field.label} style={{flex:1,minWidth:0,gap:6}}>
     <Copy muted style={{fontSize:13}}>{field.label}</Copy>
     <TextInput accessibilityLabel={field.label} value={field.value} onChangeText={field.change} editable={!f.busy} keyboardType="number-pad" maxLength={3} selectTextOnFocus placeholder="FPS" placeholderTextColor={p.muted} style={{minHeight:52,borderWidth:1,borderColor:p.line,borderRadius:10,paddingHorizontal:12,color:p.ink,backgroundColor:p.raised,fontSize:20,fontWeight:'600'}}/>
    </View>)}
   </View>
   <View style={{backgroundColor:p.raised,borderRadius:12,padding:16,alignItems:'center',gap:6}}>
    <Copy style={{fontSize:26,fontWeight:'600',fontVariant:['tabular-nums']}}>{source||'—'} → {target||'—'}</Copy>
    <Copy muted>{parsed?Number((parsed.target/parsed.source).toFixed(2))+'× interpolation':'Invalid FPS combination'}</Copy>
   </View>
   {!parsed?<Copy style={{fontSize:12,color:p.danger}}>Enter whole numbers from 10 to 144 FPS. Target must exceed source.</Copy>:null}
   <Action title="Apply custom preset" primary disabled={f.busy||!parsed} onPress={()=>void apply()}/>
   <View style={{flexDirection:'row',alignItems:'flex-start',gap:8}}><Glyph name="info" size={16}/><Copy muted style={{flex:1,fontSize:12}}>Custom presets are experimental. Firmware and hardware support are not guaranteed.</Copy></View>
  </>:null}
  <Divider/><View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center',gap:8}}><Copy muted style={{flex:1,fontSize:12}}>Configured preset{a.custom?' · Custom':''}</Copy><Copy style={{color:p.good,fontWeight:'600'}}>{a.source} → {a.target} FPS</Copy></View>
  <Copy muted style={{fontSize:12}}>Configured output is a request, not a measured FPS value.</Copy>
 </>;
}
export function FrameProfilePage({route,navigation}:NativeStackScreenProps<Routes,'FrameProfile'>){
 const f=useFrame(true),{p,showDialog}=useUI();
 if(!f.snap)return <Waiting f={f}/>;
 const a=f.snap.config.profiles.find(x=>x.pkg===route.params.pkg);
 if(!a)return <PageScroll><Copy muted>This profile has been removed.</Copy><Action title="Back to applications" onPress={()=>navigation.goBack()}/></PageScroll>;
 return <PageScroll>
  <View style={{alignItems:'center',padding:12,gap:8}}><GameIcon pkg={a.pkg} label={f.label(a.pkg)} size={72}/><Copy style={{fontSize:21,fontWeight:'600',textAlign:'center'}}>{f.label(a.pkg)}</Copy><Copy muted style={{textAlign:'center',fontSize:12}}>{a.pkg}</Copy></View>
  <Surface>
   <Row title="Frame Interpolation" subtitle="Native frame interpolation" tail={<ThemedSwitch accessibilityLabel="Frame Interpolation" value={a.fg} disabled={f.busy} onValueChange={value=>void f.edit({op:'fi',pkg:a.pkg,value})}/>}/>
   {a.fg?<PresetEditor key={a.pkg} f={f} a={a}/>:null}
  </Surface>
  <Surface><Row title="Super Resolution" subtitle="Native image enhancement" tail={<ThemedSwitch accessibilityLabel="Super Resolution" value={a.sr} disabled={f.busy} onValueChange={value=>void f.edit({op:'sr',pkg:a.pkg,value})}/>}/></Surface>
  <Pressable accessibilityRole="button" disabled={f.busy} onPress={()=>showDialog('Remove application?','The profile and its enhancements will be removed. Other profiles remain enabled.',[{text:'Cancel',style:'cancel'},{text:'Remove',style:'destructive',onPress:async()=>{if(await f.edit({op:'remove',pkg:a.pkg}))navigation.goBack();}}])} style={{minHeight:48,backgroundColor:p.surface,borderRadius:12,justifyContent:'center',alignItems:'center',opacity:f.busy ? .5 : 1}}><Copy style={{color:p.danger,fontWeight:'600'}}>Remove application</Copy></Pressable>
  <ErrorText text={f.error}/><Saved busy={f.busy} error={f.error}/>
 </PageScroll>;
}
/** Accessible tap-to-adjust stepped temperature track. A single tap commits once. */
function TempTrack({label,value,min,max,busy,onChange}:{label:string;value:number;min:number;max:number;busy:boolean;onChange:(v:number)=>void}){
 const {p,tap}=useUI(),width=useRef(1);
 const update=(v:number)=>{const n=Math.max(min,Math.min(max,Math.round(v/10)*10));if(!busy&&n!==value){tap();onChange(n);}};
 const fraction=max===min?1:Math.max(0,Math.min(1,(value-min)/(max-min)));
 return <View style={{gap:8}}>
  <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy>{label}</Copy><Copy style={{fontSize:18,fontWeight:'600'}}>{value/10}°C</Copy></View>
  <Pressable accessible accessibilityRole="adjustable" accessibilityLabel={label} accessibilityValue={{min:min/10,max:max/10,now:value/10,text:value/10+' degrees Celsius'}} accessibilityState={{disabled:busy}} accessibilityActions={[{name:'increment'},{name:'decrement'}]} onAccessibilityAction={e=>update(value+(e.nativeEvent.actionName==='increment'?10:-10))} disabled={busy} onLayout={e=>{width.current=Math.max(1,e.nativeEvent.layout.width);}} onPress={e=>update(min+(max-min)*e.nativeEvent.locationX/width.current)} style={{minHeight:48,justifyContent:'center'}}>
   <View pointerEvents="none" style={{height:6,borderRadius:3,backgroundColor:p.line}}><View style={{width:(fraction*100)+'%' as `${number}%`,height:6,borderRadius:3,backgroundColor:p.accent}}/><View style={{position:'absolute',left:(fraction*100)+'%' as `${number}%`,marginLeft:-9,top:-6,width:18,height:18,borderRadius:9,backgroundColor:p.accent}}/></View>
  </Pressable>
  <View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center'}}><ToolIcon icon="down" label={'Decrease '+label} disabled={busy||value<=min} onPress={()=>update(value-10)}/><Copy muted style={{fontSize:12}}>{min/10}–{max/10}°C</Copy><ToolIcon icon="up" label={'Increase '+label} disabled={busy||value>=max} onPress={()=>update(value+10)}/></View>
 </View>;
}
export function FrameThermalPage(){
 const f=useFrame(),{showDialog}=useUI();
 if(!f.snap)return <Waiting f={f}/>;
 const c=f.snap.config;
 const toggle=(value:boolean)=>{
  if(value){void f.edit({op:'thermal',value});return;}
  showDialog('Disable thermal protection?','FI & SR will no longer pause based on battery temperature. Android and firmware protections are unchanged.',[{text:'Cancel',style:'cancel'},{text:'Disable',style:'destructive',onPress:()=>void f.edit({op:'thermal',value:false})}]);
 };
 return <PageScroll><Surface>
  <Row title="Thermal protection" subtitle="Automatic enhancement control" tail={<ThemedSwitch accessibilityLabel="Thermal protection" value={c.thermal} disabled={f.busy} onValueChange={toggle}/>}/>
  <Divider/><Copy muted>Current battery temperature</Copy><Copy style={{fontSize:26,fontWeight:'600'}}>{temperature(f.snap.status.temperature)}</Copy>
  {c.thermal?<><Divider/><TempTrack label="Pause temperature" value={c.hot} min={380} max={450} busy={f.busy} onChange={value=>void f.edit({op:'hot',value})}/><TempTrack label="Resume temperature" value={c.cool} min={300} max={c.hot-10} busy={f.busy} onChange={value=>void f.edit({op:'cool',value})}/><Copy muted>FI and SR pause at {c.hot/10}°C and resume at {c.cool/10}°C. Unavailable temperature also pauses requests.</Copy></>:<Copy muted>Temperature-based pausing is disabled.</Copy>}
 </Surface><ErrorText text={f.error}/><Saved busy={f.busy} error={f.error}/></PageScroll>;
}
function Values({values}:{values:Record<string,string|null>}){
 const {p}=useUI();
 return <>{Object.entries(values).map(([key,value],i)=><React.Fragment key={key}>{i>0?<Divider/>:null}<Copy muted style={{fontSize:12}}>{key}</Copy><Text selectable style={{fontSize:13,color:p.ink}}>{value??'Absent'}</Text></React.Fragment>)}</>;
}
export function FrameDiagnosticsPage(){
 const f=useFrame(true),{p}=useUI(),[copyError,setCopyError]=useState('');
 if(!f.snap)return <Waiting f={f}/>;
 const s=f.snap,state=s.status,a=s.config.profiles.find(x=>x.pkg===state.package);
 const copy=async()=>{try{setCopyError('');await NativeModules.QToolsUtilities.copyText(JSON.stringify({provider:provider(s),enabled:s.config.enabled,pending:s.pending,notificationsAllowed:s.notificationsAllowed,status:state},null,2));ToastAndroid.show('Diagnostics copied',ToastAndroid.SHORT);}catch(e){setCopyError(errorText(e));}};
 return <PageScroll>
  <Surface>
   <Row title="Engine status" tail={<Copy style={{color:state.state==='requested'?p.good:p.muted,fontSize:13}}>{statusLabel(s)}</Copy>}/>
   <Divider/><Row title="Application" subtitle={state.package?f.label(state.package):'—'}/><Row title="Process ID" subtitle={state.pid==null?'—':String(state.pid)}/>
   <Row title="Access" subtitle={provider(s)}/><Row title="Notifications" subtitle={s.notificationsAllowed===false?'Blocked in Android notification settings':s.notificationsAllowed===true?'Allowed':'Unknown'}/><Row title="Settings transport" subtitle={state.transport??'Not connected'}/>
   <Row title="Frame Interpolation" subtitle={a?.fg?a.source+' → '+a.target+' FPS request':'—'}/><Row title="Super Resolution" subtitle={a?.sr?'Configured':'—'}/>
   <Row title="Battery temperature" subtitle={temperature(state.temperature)}/><Row title="Automatic recoveries" subtitle={String(state.repairs??0)}/>
   {state.foregroundReason?<Row title="Foreground detection" subtitle={state.foregroundReason}/>:null}{state.message?<Copy muted>{state.message}</Copy>:null}{state.lastFailure?<><Divider/><Copy style={{fontWeight:'600'}}>Last request failure</Copy><Copy>{state.lastFailure}</Copy></>:null}
  </Surface>
  <Section>Vendor requests</Section><Surface>{Object.keys(state.requests??{}).length?<Values values={state.requests??{}}/>:<Copy muted>No active request readbacks.</Copy>}</Surface>
  {state.lastRequest?.package?<><Section>Last verified request (historical)</Section><Surface><Copy muted>{f.label(state.lastRequest.package)} · PID {state.lastRequest.pid??'—'} · {state.lastRequest.at?new Date(state.lastRequest.at).toLocaleTimeString():'—'}</Copy><Values values={state.lastRequest.requests??{}}/></Surface></>:null}
  <Action title="Copy diagnostics" icon="copy" onPress={()=>void copy()}/><ErrorText text={copyError||f.error}/>
  <Copy muted>Readback confirms stored vendor requests only. Actual generated frames and super-resolution output are unverified. QTools FPS remains app-layer FPS.</Copy>
 </PageScroll>;
}

