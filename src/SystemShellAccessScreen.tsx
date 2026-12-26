import React,{useCallback,useRef,useState} from 'react';
import {AppState,ToastAndroid} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,ErrorText,Row,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {tools,errorText,useToolVisible} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';

type Status={phase:string;connected:boolean;hasKey:boolean;remainingMs:number};
export function SystemShellAccessPage({navigation}:NativeStackScreenProps<Routes,'SystemShellAccess'>){
 useToolVisible('SystemShellAccess');
 const {p,showDialog}=useUI();
 const [status,setStatus]=useState<Status|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const live=useRef(false),working=useRef(false),epoch=useRef(0);
 const refresh=useCallback(async()=>{
  const id=epoch.current;
  try{const next=JSON.parse(await tools.systemShellStatus()) as Status;if(live.current&&id===epoch.current)setStatus(next);}
  catch(e){if(live.current&&id===epoch.current)setError(errorText(e));}
 },[]);
 useFocusEffect(useCallback(()=>{
  live.current=true;epoch.current++;
  void refresh();
  const loop=visiblePolling(async()=>{if(!working.current)await refresh();},1500,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>{loop.setActive(s==='active');if(s==='active')void refresh();});
  return()=>{live.current=false;epoch.current++;loop.dispose();sub.remove();};
 },[refresh]));
 async function action(kind:'copy'|'cancel'|'stop'){
  if(working.current)return;working.current=true;setBusy(true);setError('');epoch.current++;
  try{
   if(kind==='copy'){await tools.prepareSystemShell();ToastAndroid.show('Activation command copied.',ToastAndroid.SHORT);}
   else if(kind==='cancel')await tools.cancelSystemShellActivation();
   else await tools.stopSystemShell();
  }catch(e){if(live.current)setError(errorText(e));}
  finally{working.current=false;if(live.current){setBusy(false);void refresh();}}
 }
 const activating=status?.phase==='activating',waiting=status?.phase==='waiting';
 const label=status?.connected?'Active':activating?'Verifying…':waiting?'Command ready':status?.phase==='expired'?'Command expired':status?.phase==='failed'?'Activation failed':status?'Inactive':'Checking…';
 return <PageScroll>
  <Surface style={{gap:10}}>
   <Row title="System UID activation" icon="terminal" iconColor={p.accent} subtitle="Android Shell only"/>
   <Row title="Required UID" tail={<Copy>1000</Copy>}/>
   <Row title="Status" tail={<Copy style={{color:status?.connected?p.good:p.muted}}>{label}</Copy>}/>
   {waiting?<Row title="Command expires in" tail={<Copy>{Math.ceil((status?.remainingMs??0)/1000)}s</Copy>}/>:null}
   <Copy muted>Use an existing authorized UID 1000 shell. Regular ADB, root and normal app shells do not satisfy this requirement.</Copy>
   {!status?.connected?<><Copy>{'1. Copy the activation command.\n2. Run it in the authorized system shell.\n3. QTools opens after successful verification, when allowed by Android.'}</Copy>
    <Action primary title={waiting?'Copy new command':'Copy activation command'} disabled={busy||activating||!status} onPress={()=>void action('copy')}/>
    {waiting?<Action title="Cancel command" disabled={busy} onPress={()=>void action('cancel')}/>:null}</>:
    <Action primary title="Open Android Shell" onPress={()=>navigation.navigate('AndroidShell')}/>}
   <Action title="Check connection" disabled={busy||activating} onPress={()=>void refresh()}/>
   <Action title="Stop System Domain" disabled={busy||activating||!status?.hasKey} onPress={()=>showDialog('Stop System Domain?','Android Shell commands will stop. Other QTools tools are unaffected.',[{text:'Cancel',style:'cancel'},{text:'Stop',style:'destructive',onPress:()=>void action('stop')}])}/>
   {status?.hasKey&&!status.connected&&!waiting&&!activating?<Copy muted>If QTools was updated, stop the previous instance before copying a new command.</Copy>:null}
   <Copy muted>System Shell exposes supported diagnostic commands only. Existing UID 2000 Domain and Shizuku settings remain unchanged.</Copy>
  </Surface>
  <ErrorText text={error}/>
 </PageScroll>;
}
