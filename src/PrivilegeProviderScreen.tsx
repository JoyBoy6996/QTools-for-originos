import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,Text} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Row,Section,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible} from './ToolCommon';
const bridge=NativeModules.QTools;
type Status={connected:boolean;selected:boolean;uid?:number;protocol?:number;uptimeMs?:number;monitoring?:boolean;error?:string};
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),{p,showDialog}=useUI(),[state,setState]=useState<Status|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const live=useRef(false),working=useRef(false);
 const refresh=useCallback(async()=>{
  if(working.current||!live.current)return;
  working.current=true;setBusy(true);
  try{const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current){setState(s);setError('');}}catch(e){if(live.current)setError(String(e));}
  finally{working.current=false;setBusy(false);}
 },[]);
 useFocusEffect(useCallback(()=>{live.current=true;void refresh();const sub=AppState.addEventListener('change',s=>{if(s==='active')void refresh();});return()=>{live.current=false;sub.remove();};},[refresh]));
 async function action(kind:'key'|'daemon'|'shizuku'|'stop'|'rotate'){
  if(working.current)return;working.current=true;setBusy(true);setError('');setNotice('');
  try{
   if(kind==='key')await bridge.showDaemonKey();
   else if(kind==='stop')setNotice(await bridge.stopDaemon());
   else if(kind==='rotate')setNotice(await bridge.rotateDaemonKey());
   else setNotice(await bridge.selectDaemon(kind==='daemon'));
   const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(s);
  }catch(e){if(live.current)setError(String(e));}
  finally{working.current=false;setBusy(false);}
 }
 const selected=state?.selected===true,active=state?.connected===true;
 return <PageScroll>
  <Section>Connection method</Section>
  <Surface><Row title="Shizuku" subtitle={!state?'Checking selection…':!selected?'Selected · Existing provider':'Available as alternative'} icon="shield" tail={<Action title={!selected?'Selected':'Select'} disabled={busy||!state||!selected||q.running} onPress={()=>void action('shizuku')}/>}/><Divider/>
  <Row title="QTools Daemon" subtitle={selected?'Selected · Experimental':'Native ADB · Experimental'} icon="cpu" tail={<Action title={selected?'Selected':'Select'} disabled={busy||selected||!active||q.running} onPress={()=>void action('daemon')}/>}/></Surface>
  <Section>Native daemon</Section>
  <Surface><Copy style={{color:active?p.good:p.muted,fontWeight:'700'}}>{active?'Authenticated · Active':'Not verified / inactive'}</Copy>
  <Row title="Shell UID" tail={<Copy muted>{active?state?.uid:'—'}</Copy>}/>
  <Row title="Protocol" tail={<Copy muted>{active?state?.protocol:'—'}</Copy>}/>
  <Row title="Uptime" tail={<Copy muted>{active?Math.floor((state?.uptimeMs??0)/1000)+' s':'—'}</Copy>}/>
  <Action title={busy?'Checking…':'Refresh status'} disabled={busy} onPress={()=>void refresh()}/>
  <Action title="Show private activation key" disabled={busy} onPress={()=>void action('key')}/>
  <Action title="Stop daemon" disabled={busy||q.running||state?.monitoring===true} onPress={()=>showDialog('Stop QTools Daemon?','Supported tools will disconnect. You can reactivate through your authorized ADB terminal.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void action('stop')}])}/>
  {active?<Action title="Stop & rotate activation key" disabled={busy||q.running||state?.monitoring===true} onPress={()=>showDialog('Rotate activation key?','Stop the daemon and invalidate its old key. You will need to activate again.',[{text:'Cancel',style:'cancel'},{text:'Rotate key',onPress:()=>void action('rotate')}])}/>:null}
  {!active&&state?.error?<Copy muted style={{fontSize:12}}>{state.error}</Copy>:null}</Surface>
  <Section>Activation</Section><Surface><Copy>Use a trusted PC with authorized ADB. In the QTools repository, run:</Copy>
  <Text selectable style={{color:p.accent,fontSize:12}}>bash scripts/start-qtools-daemon.sh</Text>
  <Copy muted>Enter the private activation key when prompted. Refresh status after launch. No root, no automatic restart. Stop the daemon before updating or uninstalling QTools; reboot if cleanup is uncertain.</Copy></Surface>
  <Section>Supported tools</Section><Surface><Copy>FPS monitor and recording, hardware metrics, Game Mode Editor.</Copy><Copy muted>App Manager, ADB Shell and Network Lock still use Shizuku. Force Refresh Rate is independent. Stop FPS monitoring before switching providers or using Game Mode through the daemon.</Copy></Surface>
  {notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}<ErrorText text={error}/>
 </PageScroll>;
}
