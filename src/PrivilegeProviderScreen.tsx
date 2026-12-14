import {accessMessage} from './UIModel';
import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,ErrorText,Row,Surface,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible,errorText} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {qualityStatusPeriod} from './QualityModel';
const bridge=NativeModules.QTools;
type Status={connected:boolean;selected:boolean;uid?:number;protocol?:number;transport?:string;uptimeMs?:number;monitoring?:boolean;error?:string;activationBridge?:'ready'|'offline'|'permission'|'wrong_uid'};
type Operation='start'|'daemon'|'shizuku'|'stop'|'rotate'|'permission'|'forceStop';
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),{p,showDialog,quality}=useUI(),[state,setState]=useState<Status|null>(null),[busy,setBusy]=useState<Operation|'refresh'|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const period=qualityStatusPeriod(quality.efficiencyMode);
 const live=useRef(false),working=useRef(false);
 const refresh=useCallback(async(silent=false)=>{
  if(working.current||!live.current||AppState.currentState!=='active')return;
  working.current=true;setBusy('refresh');
  try{const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(s);}
  catch(e){if(live.current&&!silent)setError(errorText(e));}
  finally{working.current=false;setBusy(null);}
 },[]);
 useFocusEffect(useCallback(()=>{
  live.current=true;
  const loop=visiblePolling(()=>refresh(true),period,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>loop.setActive(s==='active'));
  return()=>{live.current=false;sub.remove();loop.dispose();};
 },[refresh,period]));
 async function action(kind:Operation){
  if(working.current||!live.current)return;
  working.current=true;setBusy(kind);setError('');setNotice('');
  q.invalidateProviderStatus();
  try{
   if(kind==='start'){
    const s=JSON.parse(await bridge.startDaemon()) as Status;
    if(live.current){setState(s);setNotice('Domain started.');}
   }else if(kind==='permission'){
    await q.requestConnection('shizuku');
   }else if(kind==='stop'){await bridge.stopDaemon();setNotice('Stop requested.');}
   else if(kind==='forceStop')setNotice(await bridge.forceStopDaemons(true));
   else if(kind==='rotate')setNotice(await bridge.rotateDaemonKey());
   else setNotice(await bridge.selectDaemon(kind==='daemon'));
  }catch(e){if(live.current)setError(errorText(e));}
  finally{
   q.invalidateProviderStatus();
   try{if(live.current){const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current){setState(s);if(kind==='stop'&&!s.connected)setNotice('Domain stopped.');}}}catch{}
   working.current=false;setBusy(null);
   void q.refreshProviderStatus();
  }
 }
 const selected=state?.selected===true,active=state?.connected===true;
 const blocked=!!busy||q.running||state?.monitoring===true||q.connectionBusy;
 const activation=state?.activationBridge;
 const shizukuStatus=activation==='ready'?'Connected':activation==='permission'?'Permission required':activation==='wrong_uid'?'Use ADB mode':activation==='offline'?'Not running':'Checking…';
 const stop=()=>showDialog('Stop Domain?','Connected tools and transfers may stop. You can start Domain again with Shizuku.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void action('stop')}]);
 const recover=()=>showDialog('Recover Domain?','Stops verified old and current QTools Domain processes, including those that cannot connect. Active monitoring and transfers may stop. Existing game, app and network changes are not undone.',[{text:'Cancel',style:'cancel'},{text:'Recover',style:'destructive',onPress:()=>void action('forceStop')}]);
 const reset=()=>showDialog('Reset Domain?','Stops Domain and resets its connection credentials. Start Domain again to reconnect.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void action('rotate')}]);
 return <PageScroll>
  <ScreenContext icon="shield">Choose how QTools connects to supported device tools. Shizuku is required to start Domain.</ScreenContext>
  <Surface style={{gap:12}}>
   <Row title="QTools Domain" icon="cpu" subtitle={!state?'Checking…':active?(selected?'Active · Selected':'Active'):'Not running'}/>
   {active?<Action title={busy==='stop'?'Stopping…':'Stop Domain'} disabled={blocked} icon="stop" onPress={stop}/>:<Action primary title={busy==='start'?'Starting…':'Start Domain'} disabled={blocked||!state||activation!=='ready'} icon="play" onPress={()=>void action('start')}/>}
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Recovery" disabled={!!busy||q.connectionBusy||activation!=='ready'} onPress={recover}/></View><View style={{flex:1}}><Action title="Reset" disabled={blocked||!active} onPress={reset}/></View></View>
   {active&&!selected?<Action title="Switch to Domain" disabled={blocked} onPress={()=>void action('daemon')}/>:null}
   {activation==='permission'?<Action title="Grant Shizuku permission" disabled={!!busy||q.connectionBusy} onPress={()=>void action('permission')}/>:null}
   {!active&&activation==='offline'?<Copy muted>Start Shizuku first.</Copy>:null}
   {!active&&activation==='wrong_uid'?<Copy muted>Start Shizuku in ADB mode.</Copy>:null}
   {blocked&&(q.running||state?.monitoring)?<Copy muted>Stop monitoring before switching access.</Copy>:null}
  </Surface>
  <Surface><Row title="Shizuku" icon="shield" subtitle={shizukuStatus+(!selected&&state?' · Selected':'')}/><Action title={!selected?'Selected':'Switch to Shizuku'} disabled={blocked||!state||!selected} onPress={()=>void action('shizuku')}/></Surface>
  {notice?<Copy style={{color:p.good}}>{accessMessage(notice)}</Copy>:null}<ErrorText text={error||q.connectionError}/>
 </PageScroll>;
}
