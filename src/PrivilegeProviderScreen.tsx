import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Row,Section,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible} from './ToolCommon';
const bridge=NativeModules.QTools;
type Status={connected:boolean;selected:boolean;uid?:number;protocol?:number;transport?:string;uptimeMs?:number;monitoring?:boolean;error?:string;activationBridge?:'ready'|'offline'|'permission'|'wrong_uid'};
type Operation='start'|'daemon'|'shizuku'|'stop'|'rotate'|'permission'|'forceStop';
const uptime=(ms:number)=>{const n=Math.max(0,Math.floor(ms/1000));return [Math.floor(n/3600),Math.floor(n/60)%60,n%60].map(x=>String(x).padStart(2,'0')).join(':');};
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),{p,showDialog}=useUI(),[state,setState]=useState<Status|null>(null),[busy,setBusy]=useState<Operation|'refresh'|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const live=useRef(false),working=useRef(false);
 const refresh=useCallback(async(silent=false)=>{
  if(working.current||!live.current||AppState.currentState!=='active')return;
  working.current=true;setBusy('refresh');
  try{const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(s);}
  catch(e){if(live.current&&!silent)setError(String(e));}
  finally{working.current=false;setBusy(null);}
 },[]);
 useFocusEffect(useCallback(()=>{
  live.current=true;void refresh();
  const sub=AppState.addEventListener('change',s=>{if(s==='active')void refresh();});
  const timer=setInterval(()=>void refresh(true),5000);
  return()=>{live.current=false;sub.remove();clearInterval(timer);};
 },[refresh]));
 async function action(kind:Operation){
  if(working.current||!live.current)return;
  working.current=true;setBusy(kind);setError('');setNotice('');
  try{
   if(kind==='start'){
    const s=JSON.parse(await bridge.startDaemon()) as Status;
    if(live.current){setState(s);setNotice('Daemon authenticated and selected.');}
   }else if(kind==='permission'){
    await q.requestConnection('shizuku');
   }else if(kind==='stop')setNotice(await bridge.stopDaemon());
   else if(kind==='forceStop')setNotice(await bridge.forceStopDaemons(true));
   else if(kind==='rotate')setNotice(await bridge.rotateDaemonKey());
   else setNotice(await bridge.selectDaemon(kind==='daemon'));
  }catch(e){if(live.current)setError(String(e));}
  finally{
   try{if(live.current){const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(s);}}catch{}
   working.current=false;setBusy(null);
   void q.refreshProviderStatus();
  }
 }
 const selected=state?.selected===true,active=state?.connected===true;
 const blocked=!!busy||q.running||state?.monitoring===true||q.connectionBusy;
 const activation=state?.activationBridge;
 const hint=activation==='permission'?'Grant Shizuku access, then tap Start daemon.':activation==='wrong_uid'?'Restart Shizuku in ADB shell mode (UID 2000), not root mode.':activation==='offline'?'Start Shizuku and return here.':'Shizuku activates the daemon and supports the separate ADB Shell.';
 const shizukuStatus=activation==='ready'?'Connected · UID 2000':activation==='permission'?'Permission required':activation==='wrong_uid'?'ADB shell mode required':activation==='offline'?'Not running':'Checking…';
 const stop=()=>showDialog('Stop QTools Daemon?','Supported tools will disconnect. You can activate again with Shizuku.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void action('stop')}]);
 return <PageScroll>
  <Section>Connection method</Section>
  <Surface><Row title="Shizuku" subtitle={(!state?'':!selected?'Selected · ':'Alternative · ')+shizukuStatus} icon="shield" tail={<Action title={!selected?'Selected':'Select'} disabled={blocked||!state||!selected} onPress={()=>void action('shizuku')}/>}/><Divider/>
  <Row title="QTools Daemon" subtitle={selected?(active?'Selected · Connected':'Selected · Not connected'):(active?'Available · Connected':'Native ADB · Experimental')} icon="cpu" tail={<Action title={selected?'Selected':'Select'} disabled={blocked||selected||!active} onPress={()=>void action('daemon')}/>}/></Surface>
  <Section>Daemon control</Section>
  <Surface style={{gap:12}}>
  <View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:8,height:8,borderRadius:4,backgroundColor:active?p.good:p.muted}}/><Copy style={{fontWeight:'700',fontSize:20,color:active?p.good:p.ink}}>{busy==='start'?'Activating…':!state?'Checking…':active?'Running':'Not running'}</Copy></View>
  <Row title="Privilege" tail={<Copy muted>{active?'ADB Shell':'—'}</Copy>}/>
  <Row title="UID" tail={<Copy muted>{active?state?.uid:'—'}</Copy>}/>
  <Row title="Authentication" tail={<Copy muted>{active?'Verified':'—'}</Copy>}/>
  <Row title="Protocol" tail={<Copy muted>{active?state?.protocol:'—'}</Copy>}/>
  <Row title="Transport" tail={<Copy muted>{active?state?.transport:'Localhost'}</Copy>}/>
  <Row title="Uptime" tail={<Copy muted>{active?uptime(state?.uptimeMs??0):'—'}</Copy>}/>
  {active?<Action title={busy==='stop'?'Stopping…':'Stop daemon'} disabled={blocked} icon="stop" onPress={stop}/>:<Action primary title={busy==='start'?'Activating…':'Start daemon'} disabled={blocked||!state||activation!=='ready'} icon="play" onPress={()=>void action('start')}/>}
  {!active&&activation==='permission'?<Action title="Grant Shizuku permission" disabled={blocked} onPress={()=>void action('permission')}/>:null}
  {!active?<Copy muted style={{fontSize:12}}>{hint}</Copy>:<Copy muted style={{fontSize:12}}>Authenticated native connection. Shizuku is not needed for daemon-supported tools while the process remains active.</Copy>}
  <Action title={busy==='refresh'?'Checking…':'Refresh status'} disabled={!!busy} onPress={()=>void refresh()}/>
  {!active&&state?.error&&state.error!=='No activation key yet'?<Copy muted style={{fontSize:12}}>{state.error}</Copy>:null}</Surface>
  <Section>Daemon recovery</Section><Surface>
  <Copy muted>Use this after an update or if the old daemon cannot connect. Start Shizuku in ADB shell mode first. Only verified QTools daemon processes are targeted.</Copy>
  {active&&activation==='permission'?<Action title="Grant Shizuku permission" disabled={!!busy||q.connectionBusy} onPress={()=>void action('permission')}/>:null}
  <Action title={busy==='forceStop'?'Stopping daemons…':'Force stop all QTools daemons'} disabled={!!busy||q.connectionBusy||activation!=='ready'} icon="stop" onPress={()=>showDialog('Force stop all QTools daemons?','Stops older and current QTools daemon processes, even when authentication fails. Active monitoring or recording will be interrupted. Existing game, package and network changes are not automatically undone. Scene, Shizuku and unrelated processes are not targeted.',[{text:'Cancel',style:'cancel'},{text:'Force stop',style:'destructive',onPress:()=>void action('forceStop')}])}/>
  {activation==='offline'?<Copy muted>Start Shizuku to use recovery without rebooting.</Copy>:activation==='wrong_uid'?<Copy muted>Recovery requires Shizuku in ADB shell mode (UID 2000).</Copy>:null}
  </Surface>
  <Section>Automatic authentication</Section><Surface><Copy>Credentials are managed internally. No manual key, PC, shared file or clipboard is needed.</Copy><Copy muted>Reactivation may be required after reboot or Android process termination. Stop the daemon before upgrading or uninstalling QTools.</Copy></Surface>
  {active?<Surface><Action title="Stop & reset credentials" disabled={blocked} onPress={()=>showDialog('Reset daemon credentials?','This stops the authenticated daemon and clears its key. The next activation generates a new key automatically.',[{text:'Cancel',style:'cancel'},{text:'Reset',onPress:()=>void action('rotate')}])}/></Surface>:null}
  <Section>Supported tools</Section><Surface><Copy>FPS monitor and recording, hardware metrics, Game Mode Editor, App Manager and Network Lock.</Copy><Copy muted>ADB Shell and legacy capture still use Shizuku. Force Refresh Rate is independent. Stop FPS monitoring before switching providers or using Game Mode, App Manager or Network Lock through the daemon.</Copy></Surface>
  {notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}<ErrorText text={error||q.connectionError}/>
 </PageScroll>;
}
