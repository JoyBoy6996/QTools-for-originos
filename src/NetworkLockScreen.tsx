import {diagnosticEvent} from './DiagnosticsClient';
import React,{useState,useRef,useCallback} from 'react';
import {AppState,NativeModules} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,ErrorText,Row,Surface,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {errorText,useToolVisible} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {qualityStatusPeriod} from './QualityModel';
const native=NativeModules.QToolsNetworkLock;
type Status={owner:boolean;shizuku:boolean;provider?:'daemon'|'shizuku';connected?:boolean;monitoring?:boolean;secure:boolean;version:string|null;rat:boolean;band:boolean;recovery:boolean;busy:boolean};
type Result={requested?:boolean;trigger?:string;error?:string;cleanup?:'RESTORED'|'CHANGED_EXTERNALLY'|'FAILED';recovery:boolean};
export function NetworkLockPage({navigation}:NativeStackScreenProps<Routes,'NetworkLock'>){
 useToolVisible('NetworkLock');const {p,showDialog,quality}=useUI();const period=qualityStatusPeriod(quality.efficiencyMode);
 const [status,setStatus]=useState<Status|null>(null),[busy,setBusy]=useState(false),[notice,setNotice]=useState(''),[error,setError]=useState('');
 const live=useRef(false),locked=useRef(false),reading=useRef(false);
 const refresh=useCallback(async()=>{if(reading.current||!live.current||AppState.currentState!=='active')return;reading.current=true;try{const next=JSON.parse(await native.status()) as Status;if(live.current)setStatus(next);}catch(e){if(live.current){setStatus(null);setError(errorText(e));}}finally{reading.current=false;}},[]);
 useFocusEffect(useCallback(()=>{live.current=true;const loop=visiblePolling(refresh,period,AppState.currentState==='active');const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));return()=>{live.current=false;sub.remove();loop.dispose();};},[refresh,period]));
 async function run(target:'rat'|'band'|'recover'){
  if(locked.current||!live.current||AppState.currentState!=='active')return;
  locked.current=true;setBusy(true);setError('');setNotice('');
  try{
   const result=JSON.parse(await (target==='recover'?native.recover(true):native.launch(target,true))) as Result;
   diagnosticEvent('NetworkLock','operation',result.cleanup==='FAILED'||result.recovery||result.error?'failure':target==='recover'?'success':'unverified');
   if(result.cleanup==='FAILED'||result.recovery)setError('Assistant restoration requires attention. Restore before opening another screen.');
   else if(result.cleanup==='CHANGED_EXTERNALLY'){setNotice('Assistant changed externally. Your newer setting was preserved.');if(result.error)setError('Launch failed: '+result.error);}
   else if(target==='recover')setNotice('Original assistant restored.');
   else if(result.error)setError('Launch failed: '+result.error);
   else if(result.requested)setNotice('Check that the network screen opened.');
   if(result.error&&result.cleanup==='FAILED')setError('Launch error: '+result.error+' · Assistant recovery required.');
  }catch(e){diagnosticEvent('NetworkLock','operation','failure');setError(errorText(e));}
  finally{locked.current=false;setBusy(false);void refresh();}
 }
 const working=busy||!!status?.busy;
 const connected=status?.connected??status?.shizuku??false;
 const canOpen=!!status?.owner&&connected&&!status.recovery&&!working&&!status.monitoring;
 function open(target:'rat'|'band'){if(canOpen&&(target==='rat'?status?.rat:status?.band))void run(target);}
 return <PageScroll>
  <ScreenContext icon="network">Network changes may interrupt calls, mobile data, SMS and emergency service. QTools temporarily changes and restores the system assistant.</ScreenContext>
  <Surface style={{borderRadius:999,paddingHorizontal:22,paddingVertical:6}}><Row title="NR Lock" subtitle="Open network mode controls" icon="network" disabled={!canOpen||!status?.rat} onPress={()=>open('rat')}/></Surface>
  <Surface style={{borderRadius:999,paddingHorizontal:22,paddingVertical:6}}><Row title="Band Lock" subtitle="Open band controls" icon="sliders" disabled={!canOpen||!status?.band} onPress={()=>open('band')}/></Surface>
  {status?.recovery?<Surface><Action title="Recovery" disabled={working||!connected} onPress={()=>showDialog('Restore assistant?','Restore the assistant saved before launch. A newer external choice is preserved.',[{text:'Cancel',style:'cancel'},{text:'Restore',onPress:()=>void run('recover')}])}/></Surface>:null}
  {status&&!connected?<Action title="Connect access" disabled={working} onPress={()=>navigation.navigate('PrivilegeProvider')}/>:null}
  {status?.monitoring?<Copy muted>Stop FPS monitoring first.</Copy>:null}
  {status&&!status.owner?<Copy style={{color:p.warning}}>Only the device owner is supported.</Copy>:null}
  {status&&connected&&(!status.rat||!status.band)?<Copy muted>Some options are unavailable on this device.</Copy>:null}
  {working?<Copy muted>Opening…</Copy>:null}<ErrorText text={error}/>{notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}
 </PageScroll>;
}
