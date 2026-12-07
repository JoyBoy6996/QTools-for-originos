import React,{useState,useRef,useCallback} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {errorText,useToolVisible} from './ToolCommon';
const native=NativeModules.QToolsNetworkLock;
type Status={owner:boolean;shizuku:boolean;provider?:'daemon'|'shizuku';connected?:boolean;monitoring?:boolean;secure:boolean;version:string|null;rat:boolean;band:boolean;recovery:boolean;busy:boolean};
type Result={requested?:boolean;trigger?:string;error?:string;cleanup?:'RESTORED'|'CHANGED_EXTERNALLY'|'FAILED';recovery:boolean};
export function NetworkLockPage({navigation}:NativeStackScreenProps<Routes,'NetworkLock'>){
 useToolVisible('NetworkLock');const {p,showDialog}=useUI();
 const [status,setStatus]=useState<Status|null>(null),[busy,setBusy]=useState(false),[notice,setNotice]=useState(''),[error,setError]=useState('');
 const live=useRef(false),locked=useRef(false),reading=useRef(false);
 const refresh=useCallback(async()=>{if(reading.current||!live.current||AppState.currentState!=='active')return;reading.current=true;try{const next=JSON.parse(await native.status()) as Status;if(live.current)setStatus(next);}catch(e){if(live.current){setStatus(null);setError(errorText(e));}}finally{reading.current=false;}},[]);
 useFocusEffect(useCallback(()=>{live.current=true;void refresh();const sub=AppState.addEventListener('change',state=>{if(state==='active')void refresh();});const timer=setInterval(()=>void refresh(),2000);return()=>{live.current=false;sub.remove();clearInterval(timer);};},[refresh]));
 async function run(target:'rat'|'band'|'recover'){
  if(locked.current||!live.current||AppState.currentState!=='active')return;
  locked.current=true;setBusy(true);setError('');setNotice('');
  try{
   const result=JSON.parse(await (target==='recover'?native.recover(true):native.launch(target,true))) as Result;
   if(result.cleanup==='FAILED'||result.recovery)setError('Assistant restoration requires attention. Restore before opening another screen.');
   else if(result.cleanup==='CHANGED_EXTERNALLY'){setNotice('Assistant changed externally. Your newer setting was preserved.');if(result.error)setError('Launch failed: '+result.error);}
   else if(target==='recover')setNotice('Original assistant restored.');
   else if(result.error)setError('Launch failed: '+result.error);
   else if(result.requested)setNotice('Launch requested via '+result.trigger+'. Confirm the correct Vivo screen opened. Assistant restored.');
   if(result.error&&result.cleanup==='FAILED')setError('Launch error: '+result.error+' · Assistant recovery required.');
  }catch(e){setError(errorText(e));}
  finally{locked.current=false;setBusy(false);void refresh();}
 }
 const working=busy||!!status?.busy;
 const daemon=status?.provider==='daemon';
 const connected=status?.connected??status?.shizuku??false;
 const canOpen=!!status?.owner&&connected&&!status.recovery&&!working&&!status.monitoring;
 return <PageScroll>
  <Surface><View style={{flexDirection:'row',alignItems:'center',gap:10}}><Glyph name="network" size={28}/><View style={{flex:1}}><Copy style={{fontWeight:'700',fontSize:19}}>Network Lock</Copy><Copy muted style={{fontSize:12}}>Vivo / iQOO native controls</Copy></View></View>
  <Divider/><Row title={daemon?'QTools Daemon':'Shizuku'} subtitle={!status?'Checking…':connected?'Connected · UID 2000':daemon?'Activate daemon in Settings':'Wireless debugging authorization required'} tail={<Action title="Providers" disabled={working} onPress={()=>navigation.navigate('PrivilegeProvider')}/>}/>
  {status?.monitoring?<Copy muted>Stop FPS monitoring before opening Network Lock.</Copy>:null}
  <Row title="NetworkState" subtitle={status?.version??(status?'Package unavailable':'Checking…')}/>
  <Row title="Secure settings" subtitle={status?.secure?'Granted · may persist after launch':'Granted when you tap a lock option'}/>
  {status&&!status.owner?<Copy style={{color:p.warning}}>Only Android 9+ owner user is supported.</Copy>:null}</Surface>
  <Copy muted style={{fontSize:12}}>Tap to open directly. QTools temporarily changes and restores the system assistant. Network changes may interrupt mobile data, calls, SMS and emergency service.</Copy>
  <Surface><Row title="NR Lock" icon="network" subtitle={'com.vivo.networkstate.RATLockActivity'+(status&&!status.rat?' · Unavailable on this firmware':'')} disabled={!canOpen||!status?.rat} onPress={()=>void run('rat')}/><Divider/><Row title="Band Lock" icon="sliders" subtitle={'com.vivo.networkstate.BandLockActivity'+(status&&!status.band?' · Unavailable on this firmware':'')} disabled={!canOpen||!status?.band} onPress={()=>void run('band')}/></Surface>
  <Surface><Row title="Assistant recovery" icon="shield" subtitle={status?.busy?'Assistant transaction in progress':status?.recovery?'Recovery required — launches blocked':status?'No pending recovery':'Checking…'} tail={<Glyph name={status?.recovery?'info':'check'} color={status?.recovery?p.danger:p.good}/>}/>
  {status?.recovery&&!status.busy?<Action title="Restore previous assistant" disabled={working} onPress={()=>showDialog('Restore assistant?','Restore only the assistant value saved before the launch. A newer external assistant choice is preserved.',[{text:'Cancel',style:'cancel'},{text:'Restore',onPress:()=>void run('recover')}])}/>:null}
  <Action title="Refresh status" disabled={working} onPress={()=>void refresh()}/></Surface>
  {working?<Copy muted>Request in progress…</Copy>:null}<ErrorText text={error}/>{notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}
  <Copy muted style={{fontSize:12}}>Experimental and firmware-dependent. A request is not proof of actual display. Undo any network locks in the Vivo interface. To remove QTools’ secure-settings permission, use authorized ADB after resolving any pending recovery; see the project documentation.</Copy>
 </PageScroll>;
}
