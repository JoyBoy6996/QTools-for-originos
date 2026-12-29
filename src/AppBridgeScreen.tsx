import React,{useEffect,useMemo,useRef,useState} from 'react';
import {Animated,AppState,Easing,Image,NativeModules,Pressable,View} from 'react-native';
import {Action,Copy,Divider,FloatingPanel,Glyph,Loading,Row,Section,Surface,useUI} from './Design';
import {Text,TextInput} from './Fonts';

import {bridgeRows,filterBridgeRows,type Candidate,type Session,type Filter,type AppRow} from './AppBridgeUiModel';

type Inspection={mode:'discovery_only';ownerProfile:boolean;managerInstalled:boolean;total:number;compatibleTotal?:number;truncated:boolean;apps:Candidate[]};
type BridgeEvent={packageName:string;time:number;message:string};
type Status={active:boolean;mode:string;observer?:string;uptimeMs?:number;sessions:Session[];events?:BridgeEvent[]};
const filters:readonly Filter[]=['All apps','Authorized','Available'];
const states:Record<string,string>={
 unsupported_profile:'Unsupported profile',disabled_app:'App disabled',ambiguous_uid:'Shared or unverified UID',
 missing_api_permission:'Missing API declaration',missing_provider:'Missing client provider',invalid_provider:'Unsupported provider',
 identity_unavailable:'App identity unavailable',unknown:'Inspect app again',
};
const parseStatus=(raw:string):Status=>{const next:Status=JSON.parse(raw);if(typeof next.active!=='boolean'||!Array.isArray(next.sessions))throw Error('Invalid Bridge status');return next;};
const parseInspection=(raw:string):Inspection=>{const next:Inspection=JSON.parse(raw);if(next.mode!=='discovery_only'||!Array.isArray(next.apps))throw Error('Invalid app inspection');return next;};
const iconKey=(app:Candidate)=>app.packageName+':'+(app.consentToken||'');
const duration=(ms:number)=>{const sec=Math.max(0,Math.floor(ms/1000));return Math.floor(sec/3600)+'h '+Math.floor(sec%3600/60)+'m '+sec%60+'s';};
const native=NativeModules.QToolsAppBridge;
const observerLabel=(mode?:string)=>mode==='process_start'?'Process events':mode==='activity_or_uid'?'Activity / UID events':'Scan fallback';

function FilterPill({value,onChange}:{value:Filter;onChange:(value:Filter)=>void}){
 const {p,reduce,tap}=useUI(),[width,setWidth]=useState(0);
 const position=useRef(new Animated.Value(filters.indexOf(value))).current;
 const translateX=useMemo(()=>Animated.multiply(position,width/filters.length),[position,width]);
 useEffect(()=>{
  position.stopAnimation();
  const target=filters.indexOf(value);
  if(reduce){position.setValue(target);return;}
  const motion=Animated.timing(position,{toValue:target,duration:220,easing:Easing.out(Easing.cubic),useNativeDriver:true});
  motion.start();return()=>motion.stop();
 },[value,reduce,position]);
 return <View accessibilityRole="tablist" style={{backgroundColor:p.surface,borderRadius:999,padding:5}}>
  <View onLayout={e=>setWidth(e.nativeEvent.layout.width)} style={{flexDirection:'row',alignItems:'stretch'}}>
   {width>0?<Animated.View pointerEvents="none" style={{position:'absolute',top:0,bottom:0,left:0,width:width/filters.length,transform:[{translateX}],backgroundColor:p.raised,borderRadius:999}}/>:null}
   {filters.map(f=><Pressable accessibilityRole="tab" accessibilityState={{selected:value===f}} key={f} onPress={()=>{tap();onChange(f);}} style={{flex:1,minWidth:0,minHeight:44,paddingHorizontal:3,paddingVertical:9,alignItems:'center',justifyContent:'center'}}>
    <Text style={{fontSize:13,lineHeight:17,fontWeight:value===f?'600':'500',color:value===f?p.accent:p.muted,textAlign:'center'}}>{f}</Text>
   </Pressable>)}
  </View>
 </View>;
}
function AppIcon({app,uri,size=44}:{app:Candidate;uri?:string|null;size?:number}){
 const {p}=useUI();
 return <View style={{width:size,height:size,borderRadius:12,backgroundColor:p.raised,alignItems:'center',justifyContent:'center',flexShrink:0,overflow:'hidden'}}>
  {uri?<Image source={{uri}} resizeMode="contain" accessibilityLabel={app.label+" icon"} accessibilityIgnoresInvertColors style={{width:size-6,height:size-6}}/>:<Glyph name="package" size={size/2} color={p.accent}/>}
 </View>;
}
function SmallAction({title,onPress,primary,disabled}:{title:string;onPress:()=>void;primary?:boolean;disabled?:boolean}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="button" accessibilityState={{disabled:!!disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({minHeight:44,maxWidth:'45%',flexShrink:0,borderRadius:999,backgroundColor:primary?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1,paddingHorizontal:13,paddingVertical:8,alignItems:'center',justifyContent:'center'})}>
  <Text style={{fontSize:13,fontWeight:'600',textAlign:'center',color:primary?p.onAccent:p.ink}}>{title}</Text>
 </Pressable>;
}

export function AppBridgeScreen({domainState,diagnostics=false,onDiagnostics}:{domainState:string;diagnostics?:boolean;onDiagnostics:()=>void}){
 const {p,showDialog}=useUI();
 const [report,setReport]=useState<Inspection|null>(null),[status,setStatus]=useState<Status|null>(null);
 const [busy,setBusy]=useState<string|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [inspectionError,setInspectionError]=useState(false);
 const [filter,setFilter]=useState<Filter>('All apps'),[query,setQuery]=useState(''),[managed,setManaged]=useState<string|null>(null);
 const [icons,setIcons]=useState<Record<string,string|null>>({});
 const iconCache=useRef<Record<string,string|null>>({});
 const live=useRef(true),pending=useRef(false),polling=useRef<Promise<void>|null>(null),nextInspect=useRef(0);
 const domainReady=domainState==='Connected · API v13';
 useEffect(()=>{live.current=true;return()=>{live.current=false;};},[]);
 async function readStatus(){const next=parseStatus(await native.control('status',''));if(live.current)setStatus(next);return next;}
 async function discover(){const next=parseInspection(await native.inspect());if(live.current){setReport(next);setInspectionError(false);}nextInspect.current=Date.now()+20000;return next;}
 useEffect(()=>{
  let cancelled=false;
  if(!domainReady)setStatus(null);
  const refresh=(force=false)=>{
   if(cancelled||pending.current||polling.current||AppState.currentState!=='active')return;
   const task=(async()=>{
    if(domainReady){
     try{const next=parseStatus(await native.control('status',''));if(!cancelled&&live.current)setStatus(next);}
     catch{if(!cancelled&&live.current)setStatus(null);}
    }
    if(force||Date.now()>=nextInspect.current){
     try{const next=parseInspection(await native.inspect());if(!cancelled&&live.current){setReport(next);setInspectionError(false);}nextInspect.current=Date.now()+20000;}
     catch{if(!cancelled&&live.current)setInspectionError(true);nextInspect.current=Date.now()+5000;}
    }
   })();
   polling.current=task;
   void task.finally(()=>{if(polling.current===task)polling.current=null;});
  };
  const listener=AppState.addEventListener('change',next=>{if(next==='active')refresh(true);});
  const timer=setInterval(refresh,1500);
  refresh(true);
  return()=>{cancelled=true;clearInterval(timer);listener.remove();};
 },[domainReady]);

 const rows=useMemo(()=>bridgeRows(report?.apps||[],status?.active?status.sessions:[]),[report,status]);
 const visible=useMemo(()=>filterBridgeRows(rows,filter,query),[rows,query,filter]);
 const visibleKey=visible.map(iconKey).join('|');
 useEffect(()=>{
  let cancelled=false,index=0;
  const valid=new Set(rows.map(iconKey));
  let changed=false;
  for(const key of Object.keys(iconCache.current))if(!valid.has(key)){delete iconCache.current[key];changed=true;}
  if(changed)setIcons({...iconCache.current});
  const apps=visible.filter(a=>!(iconKey(a) in iconCache.current));
  async function worker(){
   while(!cancelled&&index<apps.length){
    const app=apps[index++],key=iconKey(app);
    try{const uri:string=await NativeModules.QTools.appIcon(app.packageName);if(!cancelled&&uri.startsWith('data:image/png;base64,'))iconCache.current[key]=uri;}
    catch{if(!cancelled)iconCache.current[key]=null;}
    if(!cancelled){if(!(key in iconCache.current))iconCache.current[key]=null;setIcons({...iconCache.current});}
   }
  }
  for(let i=0;i<Math.min(4,apps.length);i++)void worker();
  return()=>{cancelled=true;};
 },[visibleKey]);

 async function run(action:string,value='',app?:AppRow){
  if(pending.current||!live.current)return;
  pending.current=true;setBusy(action);setError('');setNotice('');
  try{
   if(polling.current)await polling.current;
   if(!live.current)return;
   if(action==='copy'){
    const events=status?.events||[];
    await NativeModules.QToolsUtilities.copyText(events.map(e=>new Date(e.time).toISOString()+' '+e.packageName+' '+e.message).join('\n'));
    if(live.current)setNotice('Logs copied');
    return;
   }
   if(action==='authorize'||action==='open'||action==='reconnect'){
    if(!app)throw Error('Select an application');
    if(action==='authorize'){
     if(!app.consentToken)throw Error('Could not verify app identity');
     await native.control('authorize',app.packageName+':'+app.consentToken);
    }else if(action==='reconnect'||!app.connected){
     await native.control('connect',app.packageName);
    }
    const deadline=Date.now()+6000;
    let attached=false;
    do{
     const next=await readStatus();
     if(!next.active)throw Error('Bridge stopped');
     const sessions=next.sessions.filter(s=>s.packageName===app.packageName);
     if(!sessions.some(s=>s.authorized===true||(s.authorized===undefined&&(s.state==='allowed'||s.state==='authorized_disconnected'))))throw Error('Access changed. Approve the application again.');
     attached=sessions.some(s=>s.state==='allowed'&&s.authorized===true);
     if(attached||!app.canLaunch||action==='reconnect')break;
     await new Promise<void>(resolve=>setTimeout(resolve,250));
    }while(live.current&&AppState.currentState==='active'&&Date.now()<deadline);
    if(!live.current)return;
    if(action!=='reconnect'&&app.canLaunch&&attached&&AppState.currentState==='active'){
     await native.openClient(app.packageName,app.consentToken||'');
     setNotice('Application opened');
    }else setNotice(attached?'Application connected':'Authorized. Waiting for the application to connect.');
    return;
   }
   const result=await native.control(action,value);
   await readStatus();
   if(action==='start')await discover();
   if(live.current)setNotice(result);
  }catch(e){
   if(live.current)setError(e instanceof Error?e.message:'Bridge request failed');
   if(action!=='copy'){
    try{await readStatus();}catch{if(live.current)setStatus(null);}
    if(action==='authorize')try{await discover();}catch{}
   }
  }finally{pending.current=false;if(live.current)setBusy(null);}
 }
 const confirm=(app:AppRow)=>showDialog('Connect '+app.label+'?',app.label+' ('+app.packageName+') can run commands and call Android system services as shell UID 2000. Allow only apps you trust. This approval applies to this verified installation until revoked or Bridge stops. Completed changes and detached processes may not be reversible.',[
  {text:'Cancel',style:'cancel'},{text:app.canLaunch?'Allow & open':'Allow & connect',onPress:()=>void run('authorize','',app)}
 ]);
 const selected=rows.find(a=>a.packageName===managed);
 const connectedCount=rows.filter(a=>a.authorized).length,compatibleCount=report?.compatibleTotal??report?.apps.filter(a=>a.state==='candidate').length;
 const active=status?.active===true,blocked=report?.managerInstalled===true||report?.ownerProfile===false;
 const disabled=!!busy||!domainReady;
 const feedback=<>{error?<Copy style={{color:p.danger,fontSize:13}}>{error}</Copy>:null}{notice?<Copy muted style={{fontSize:13}}>{notice}</Copy>:null}</>;
 if(diagnostics)return <>
  <Surface>
   <Row title="Bridge status" tail={<Copy style={{color:active?p.good:p.muted}}>{active?'Active':'Inactive'}</Copy>}/>
   <Row title="Uptime" tail={<Copy muted>{active&&status?.uptimeMs!=null?duration(status.uptimeMs):'—'}</Copy>}/>
   <Row title="Reconnect mode" tail={<Copy muted>{active?observerLabel(status?.observer):'—'}</Copy>}/>
   <Row title="Active client processes" tail={<Copy muted>{status?.sessions.filter(s=>s.pid!=null).length||0}</Copy>}/>
   <Row title="Authorized apps" tail={<Copy muted>{connectedCount}</Copy>}/>
   <Row title="API" tail={<Copy muted>v13 · UserService unsupported</Copy>}/>
   <Row title="Official Shizuku" tail={<Copy muted>{report?.managerInstalled?'Installed':'Not detected'}</Copy>}/>
   <Row title="Owner profile" tail={<Copy muted>{report?.ownerProfile===false?'Unsupported':'Required'}</Copy>}/>
   {feedback}
  </Surface>
  <Surface>
   <Row title="Activity log" subtitle="Recent events for this Bridge session"/>
   <View style={{flexDirection:'row',gap:8}}>
    <View style={{flex:1}}><Action title="Copy logs" icon="copy" disabled={!!busy||!(status?.events?.length)} onPress={()=>void run('copy')}/></View>
    <View style={{flex:1}}><Action title="Clear logs" icon="trash" disabled={disabled||!active||!(status?.events?.length)} onPress={()=>void run('clear')}/></View>
   </View>
   {!status?.events?.length?<Copy muted>No activity recorded.</Copy>:status.events.slice().reverse().map((e,i)=><React.Fragment key={e.time+'-'+i}><Divider/><Copy style={{fontWeight:'500'}}>{e.packageName}</Copy><Copy muted style={{fontSize:13}}>{new Date(e.time).toLocaleTimeString()} · {e.message}</Copy></React.Fragment>)}
  </Surface>
 </>;
 return <>
  <Surface style={{gap:16,borderRadius:24}}>
   <View style={{flexDirection:'row',alignItems:'center',gap:12}}>
    <View style={{width:52,height:52,borderRadius:14,backgroundColor:p.accent+'22',alignItems:'center',justifyContent:'center'}}><Glyph name="shield" size={30} color={p.accent}/></View>
    <View style={{flex:1,minWidth:0,gap:4}}><Copy style={{fontSize:21,fontWeight:'600'}}>{active?'Bridge active':domainReady?(status?'Bridge inactive':'Checking Bridge…'):'Domain unavailable'}</Copy><Copy muted style={{fontSize:13}}>{domainReady?'Connected to QTools Domain':'Activate QTools Domain first'}</Copy></View>
    {active?<Glyph name="check" color={p.good} size={23}/>:null}
   </View>
   <Divider/>
   <View style={{flexDirection:'row',gap:12}}>
    <View style={{flex:1,gap:3}}><Copy style={{fontSize:27,color:p.accent,fontWeight:'600'}}>{compatibleCount??'—'}</Copy><Copy muted style={{fontSize:13}}>Compatible apps</Copy></View>
    <View style={{width:1,backgroundColor:p.line}}/>
    <View style={{flex:1,gap:3}}><Copy style={{fontSize:27,color:p.good,fontWeight:'600'}}>{connectedCount}</Copy><Copy muted style={{fontSize:13}}>Authorized apps</Copy></View>
   </View>
   <Action primary={!active} title={busy==='start'?'Starting…':busy==='stop'?'Stopping…':active?'Stop Bridge':'Start Bridge'} disabled={disabled||(!active&&blocked)} onPress={()=>void run(active?'stop':'start')}/>
   {blocked?<Copy muted>{report?.managerInstalled?'Official Shizuku is installed. Use its manager instead.':'The owner profile is required.'}</Copy>:null}
   {feedback}
  </Surface>
  <Section>Applications</Section>
  <View style={{flexDirection:'row',alignItems:'center',gap:10,backgroundColor:p.surface,borderRadius:999,paddingHorizontal:16,minHeight:48}}>
   <Glyph name="search" color={p.muted}/><TextInput accessibilityLabel="Search applications" value={query} onChangeText={setQuery} placeholder="Search applications" placeholderTextColor={p.muted} autoCapitalize="none" autoCorrect={false} style={{flex:1,minWidth:0,color:p.ink,fontSize:14,paddingVertical:10}}/>
   {query?<Pressable accessibilityRole="button" accessibilityLabel="Clear search" onPress={()=>setQuery('')} style={{minWidth:36,minHeight:44,justifyContent:'center',alignItems:'center'}}><Glyph name="close" color={p.muted}/></Pressable>:null}
  </View>
  <FilterPill value={filter} onChange={setFilter}/>
  {!report?<Surface>{inspectionError?<Copy muted>Could not inspect applications. Retrying automatically…</Copy>:<Loading text="Finding compatible apps…"/>}</Surface>:<Surface style={{gap:10,borderRadius:24}}>
   {visible.length===0?<Copy muted>{query?'No matching applications.':filter==='Authorized'?'No authorized applications.':'No compatible applications found.'}</Copy>:visible.map((app,i)=><React.Fragment key={app.packageName}>
    {i>0?<Divider/>:null}
    <View style={{flexDirection:'row',alignItems:'center',gap:10,minHeight:58}}>
     <AppIcon app={app} uri={icons[iconKey(app)]}/>
     <View style={{flex:1,minWidth:0,gap:3}}><Text numberOfLines={2} style={{fontSize:15,fontWeight:'600',color:p.ink}}>{app.label}</Text><Text style={{fontSize:12,color:app.authorized?p.good:p.muted}}>{app.authorized?(app.connected?'Authorized · Connected':app.connecting?'Authorized · Connecting…':'Authorized · Disconnected'):app.state==='candidate'?'Available':states[app.state]||'Unsupported'}</Text></View>
     <SmallAction title={app.authorized?'Manage':app.connecting?'Connecting…':'Connect'} primary={!app.authorized} disabled={disabled||!active||(!app.authorized&&(blocked||app.state!=='candidate'||app.connecting))} onPress={()=>app.authorized?setManaged(app.packageName):confirm(app)}/>
    </View>
   </React.Fragment>)}
   {report.truncated?<Copy muted style={{fontSize:12}}>Showing the first {report.apps.length} apps.</Copy>:null}
  </Surface>}
  <Surface><Row title="Diagnostics" subtitle="Connection history and errors" icon="history" iconColor={p.accent} onPress={onDiagnostics}/></Surface>
  {selected&&selected.authorized?<FloatingPanel opaque title="Application access" onDismiss={()=>setManaged(null)}>
   <View style={{flexDirection:'row',gap:12,alignItems:'center'}}><AppIcon app={selected} uri={icons[iconKey(selected)]} size={52}/><View style={{flex:1,minWidth:0,gap:4}}><Copy style={{fontSize:19,fontWeight:'600'}}>{selected.label}</Copy><Copy muted style={{fontSize:12}}>{selected.packageName}</Copy><Copy style={{color:p.good,fontSize:12}}>Authorized</Copy></View></View>
   <Divider/>
   <Row title="Connection" tail={<Copy muted>{selected.connected?'Connected':'Disconnected'}</Copy>}/>
   <Row title="Automatic reconnect" tail={<Copy style={{color:p.good}}>Enabled</Copy>}/>
   <Row title="Access level" tail={<Copy muted>Shell</Copy>}/>
   {selected.canLaunch?<Action primary title="Open application" disabled={disabled||!active||!selected.consentToken} onPress={()=>{setManaged(null);void run('open','',selected);}}/>:null}
   <Action title="Reconnect" disabled={disabled||!active} onPress={()=>{setManaged(null);void run('reconnect','',selected);}}/>
   <Pressable accessibilityRole="button" disabled={disabled||!selected.grantId} onPress={()=>{setManaged(null);void run('deny',selected.grantId||'');}} style={{minHeight:48,borderRadius:999,backgroundColor:p.danger+'18',alignItems:'center',justifyContent:'center',opacity:disabled ? .45 : 1}}><Copy style={{color:p.danger,fontWeight:'600'}}>Revoke access</Copy></Pressable>
  </FloatingPanel>:null}
 </>;
}
