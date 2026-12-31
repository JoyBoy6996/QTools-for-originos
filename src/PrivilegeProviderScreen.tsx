import React,{useCallback,useRef,useState} from 'react';
import {AppState,Linking,NativeModules,PermissionsAndroid,Platform,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible,errorText} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {qualityStatusPeriod} from './QualityModel';
import {diagnosticEvent} from './DiagnosticsClient';
import {domainSetupStep} from './DomainSetupModel';

const bridge=NativeModules.QTools,wireless=NativeModules.QToolsWirelessAdb;
type Status={connected:boolean;updatePending?:boolean;monitoring?:boolean;uid?:number;protocol?:number;reason?:string;error?:string;hadKey?:boolean};
type WirelessStatus={supported:boolean;developer:boolean;debugging:boolean;developerPage?:'developer'|'deviceInfo';saved:boolean;running:boolean;phase:string;message:string;notifications:boolean;wifi?:boolean|null};
type Operation='activate'|'recover'|'reset'|'stop'|'pair'|'cancel'|'resetPairing'|'debug'|'settings';
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),{p,showDialog,quality}=useUI();
 const [domain,setDomain]=useState<Status|null>(null),[adb,setAdb]=useState<WirelessStatus|null>(null);
 const [busy,setBusy]=useState<Operation|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [help,setHelp]=useState(false),[intent,setIntent]=useState<'recover'|'reset'|null>(null),[failed,setFailed]=useState(false),[shutdown,setShutdown]=useState(false);
 const live=useRef(false),generation=useRef(0),working=useRef(false),probing=useRef(false);
 const read=useCallback(async()=>{
  if(!live.current||working.current||probing.current||AppState.currentState!=='active')return;
  const token=generation.current;
  probing.current=true;
  try{
   const [d,a]=await Promise.all([bridge.daemonStatus(),wireless.status()]);
   if(!live.current||token!==generation.current)return;
   const status=JSON.parse(d) as Status,settings=JSON.parse(a) as WirelessStatus;
   setDomain(status);setAdb(settings);
   if(status.connected){setFailed(false);}
  }catch(e){if(live.current&&token===generation.current)setError(errorText(e));}
  finally{probing.current=false;}
 },[]);
 const period=qualityStatusPeriod(quality.efficiencyMode);
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;
  const loop=visiblePolling(()=>read(),period,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>{if(s==='active')void read();loop.setActive(s==='active');});
  void read();
  return()=>{live.current=false;generation.current++;sub.remove();loop.dispose();};
 },[read,period]));
 const execute=async(kind:Operation,work:()=>Promise<void>)=>{
  if(working.current||!live.current)return;
  working.current=true;generation.current++;setBusy(kind);setError('');setNotice('');
  q.invalidateProviderStatus();
  try{await work();}
  catch(e){if(live.current){setError(errorText(e));if(kind==='activate'||kind==='recover'||kind==='reset')setFailed(true);}
   if(kind==='activate')diagnosticEvent('PrivilegeProvider','activation','failure');}
  finally{working.current=false;if(live.current){setBusy(null);void read();void q.refreshProviderStatus();}}
 };
 const open=(step:number)=>void execute('settings',async()=>{await wireless.openSettings(step);});
 const pair=()=>void execute('pair',async()=>{
  if(Platform.OS==='android'&&Number(Platform.Version)>=33){
   const granted=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
   if(granted!==PermissionsAndroid.RESULTS.GRANTED)throw Error('Allow QTools notifications to enter the pairing code.');
  }
  const status=JSON.parse(await wireless.status()) as WirelessStatus;
  if(!status.notifications)throw Error('Enable QTools notifications in Android app settings.');
  if(!status.running)await wireless.beginPairing();
  await wireless.openSettings(2);
 });
 const confirm=(title:string,message:string,work:()=>void)=>showDialog(title,message,[{text:'Cancel',style:'cancel'},{text:'Continue',onPress:work}]);
 const activate=()=>void execute('activate',async()=>{
  const next=JSON.parse(await bridge.startWirelessDaemon()) as Status;
  if(!next.connected)throw Error('Domain authentication could not be confirmed.');
  if(live.current){setDomain(next);setFailed(false);setIntent(null);setNotice('Domain connected.');}
  diagnosticEvent('PrivilegeProvider','activation','success');
 });
 const repair=(kind:'recover'|'reset')=>{
  setHelp(true);
  if(!adb?.supported||!adb.developer||!adb.debugging||!adb.saved){
   setIntent(kind);setNotice('Complete the steps below to '+(kind==='reset'?'reset':'recover')+' Domain.');return;
  }
  confirm(kind==='reset'?'Reset Domain?':'Recover Domain?',kind==='reset'?'Stop existing Domain processes and clear the Domain credential. Pairing, preferences and reports are kept.':'Stop unresponsive Domain processes. Finish monitoring and active tools first.',()=>void execute(kind,async()=>{
   const result=kind==='reset'?await bridge.resetWirelessDomain(true):await bridge.recoverWirelessDaemon(true);
   if(live.current){setIntent(null);setFailed(false);setNotice(String(result));setDomain(previous=>previous?{...previous,connected:false}:previous);}
   if(kind==='recover'){
    const next=JSON.parse(await bridge.startWirelessDaemon()) as Status;
    if(!next.connected)throw Error('Domain recovery could not be verified.');
    if(live.current){setDomain(next);setNotice('Domain recovered.');}
   }
  }));
 };
 const active=domain?.connected===true,step=domainSetupStep(intent?null:domain,adb),pairing=!!adb?.running||adb?.phase==='starting',blocked=!!busy||pairing||!!domain?.updatePending;
 const names=['Developer Options','Wireless Debugging','Pair device','Activate Domain'];
 const icons=['Settings','wifi','link','shield'];
 const status=(ok:boolean)=> <Copy style={{color:ok?p.good:p.muted,fontSize:12}}>{ok?'Enabled':'Disabled'}</Copy>;
 return <PageScroll padding={16}>
  <Surface style={{alignItems:'center',padding:22,gap:8}}>
   <View style={{width:68,height:68,borderRadius:34,backgroundColor:(active?p.good:failed?p.danger:p.accent)+'22',alignItems:'center',justifyContent:'center'}}><Glyph name="shield" size={36} color={active?p.good:failed?p.danger:p.accent}/></View>
   <Copy style={{fontSize:22,fontWeight:'600',textAlign:'center'}}>{active?'Domain active':domain?.updatePending?'Updating Domain…':failed?'Connection failed':!domain||!adb?'Checking access…':adb.saved?'Welcome back':'Activate QTools'}</Copy>
   <Copy muted style={{textAlign:'center',fontSize:13}}>{active?'QTools is ready to use.':domain?.updatePending?'Wait for the existing Domain to update.':failed?'Retry or recover your Domain.':adb?.saved?'Your saved device pairing is ready.':'Set up Wireless Debugging. No root or PC needed.'}</Copy>
  </Surface>
  {error?<ErrorText text={error}/>:null}{notice?<Copy style={{color:p.good,fontSize:13}}>{notice}</Copy>:null}
  {active&&!intent?<Surface>
    <Row title="Developer Options" icon="Settings" tail={adb?status(adb.developer):undefined}/><Divider/>
    <Row title="Wireless Debugging" icon="wifi" tail={adb?status(adb.debugging):undefined}/><Divider/>
    <Row title="Device pairing" icon="link" tail={<Copy muted>{adb?.saved?'Paired':'Not paired'}</Copy>}/><Divider/>
    <Row title="Domain" icon="shield" tail={<Copy style={{color:p.good}}>Connected</Copy>}/>
    {adb&&(adb.developer||adb.debugging)?<Action title="Turn off debugging" disabled={blocked||!!domain?.monitoring} onPress={()=>confirm('Turn off debugging?','Domain will remain connected if Android permits it. You may need to enable debugging again after reboot.',()=>void execute('debug',async()=>{
     const result=JSON.parse(await bridge.disableDebugging('both',true));
     if(live.current){setShutdown(!result.complete);setNotice(result.complete?'Debugging disabled. Domain active.':'Check the settings below.');if(!result.connected)setFailed(true);}
    }))}/>:null}
    {shutdown&&adb?<><Copy muted>Android did not confirm all debugging settings. Turn them off in Settings and return to verify Domain.</Copy>{adb.debugging?<Action title="Open Wireless Debugging" onPress={()=>void execute('settings',async()=>{await wireless.openShutdownSettings(2);})}/>:adb.developer?<Action title="Open Developer Options" onPress={()=>void execute('settings',async()=>{await wireless.openShutdownSettings(1);})}/>:null}</>:null}
    <Action title="Stop Domain" icon="stop" iconColor={p.danger} disabled={blocked||!!domain?.monitoring} onPress={()=>confirm('Stop Domain?','Domain-dependent tools will be unavailable until reactivation.',()=>void execute('stop',async()=>{setNotice(await bridge.stopDaemon());}))}/>
  </Surface>:domain&&adb&&!adb.supported?<Surface><Copy>Wireless Debugging requires Android 11 or newer and the owner profile.</Copy></Surface>:domain&&adb&&!domain.updatePending?<><View style={{flexDirection:'row',gap:5}}>{names.map((name,i)=><View key={name} style={{flex:1,height:4,borderRadius:4,backgroundColor:i<step?p.good:i===step?p.accent:p.raised}}/>)}</View>
   {names.map((name,i)=><Surface key={name} style={{gap:9,padding:13}}>
    <Row title={(i+1)+'. '+name} icon={i<step?'check':icons[i]} iconColor={i<step?p.good:i===step?p.accent:p.muted} subtitle={i<step?'Completed':i===step?'Action required':'Waiting'}/>
    {i===step?<><Divider/>
      {i===0?<><Copy muted>Enable Developer Options. If unavailable, open Device Info, tap Build Number or Software Version 7 times, then return.</Copy><Action primary title={adb.developerPage==='deviceInfo'?'Open Device Info':'Open Developer Options'} disabled={blocked} onPress={()=>open(1)}/>{adb.developerPage!=='deviceInfo'?<Action title="Open Device Info" disabled={blocked} onPress={()=>open(3)}/>:null}</>:null}
      {i===1?<><Copy muted>{adb.wifi===false?'Connect to a trusted Wi-Fi network first, then enable Wireless Debugging.':'Turn on Wireless Debugging, then return to QTools.'}</Copy><Action primary title="Open Wireless Debugging" disabled={blocked} onPress={()=>open(2)}/></>:null}
      {i===2?<><Copy muted>Tap Pair device, then tap Pair device with pairing code in Wireless Debugging. Enter the six-digit code in the QTools notification.</Copy>
        {pairing?<><Copy>{adb.message||'Waiting for Android pairing code…'}</Copy><Action primary title="Open pairing settings" disabled={!!busy} onPress={()=>open(2)}/><Action title="Cancel pairing" disabled={!!busy} onPress={()=>void execute('cancel',async()=>{await wireless.cancelPairing();})}/></>:<Action primary title={busy==='pair'?'Preparing…':'Pair device'} disabled={blocked} onPress={pair}/>}
        {!adb.notifications?<Action title="Notification settings" onPress={()=>void Linking.openSettings()}/>:null}
        {!pairing&&['error','timeout','cancelled'].includes(adb.phase)?<Copy muted>{adb.message}</Copy>:null}
      </>:null}
      {i===3?<><Copy muted>{intent?'Wireless Debugging is ready for '+intent+'.':'Pairing saved. QTools will verify the existing connection before starting Domain.'}</Copy><Action primary title={busy?'Please wait…':intent==='recover'?'Recover Domain':intent==='reset'?'Reset Domain':failed?'Retry activation':'Activate Domain'} disabled={blocked||!!domain.monitoring} onPress={()=>intent?repair(intent):activate()}/></>:null}
     </>:null}
   </Surface>)}
  </>:null}
  {intent?<Action title="Cancel recovery setup" disabled={!!busy} onPress={()=>{setIntent(null);setNotice('');}}/>:null}
  <Surface style={{padding:13,gap:9}}>
   <Row title="Troubleshooting" icon="wrench" onPress={()=>setHelp(v=>!v)} tail={<Glyph name={help?'up':'down'} color={p.muted}/>}/>
   {help||failed||domain?.reason==='authentication'||!!intent?<>
    <Divider/><Row title="Check connection" icon="refresh" disabled={!!busy} onPress={()=>void read()}/>
    <Divider/><Row title="Recover Domain" subtitle="Repair an unresponsive Domain" icon="wrench" disabled={blocked||!!domain?.monitoring||!adb?.supported} onPress={()=>repair('recover')}/>
    <Divider/><Row title="Reset Domain" subtitle="Clear Domain credentials; keep pairing" icon="reset" iconColor={p.danger} disabled={blocked||!!domain?.monitoring||!adb?.supported} onPress={()=>repair('reset')}/>
    <Divider/><Row title="Reset device pairing" subtitle="Forget the saved pairing and pair again" icon="wifi" disabled={blocked||!adb?.saved} onPress={()=>confirm('Reset pairing?','Forget QTools in Android Wireless Debugging to revoke the previous authorization.',()=>void execute('resetPairing',async()=>{await wireless.resetPairing();setNotice('Pairing removed. Forget QTools in Wireless Debugging before pairing again.');}))}/>
    {domain?.error&&!active?<Copy muted style={{fontSize:12}}>{domain.error}</Copy>:null}
   </>:null}
  </Surface>
 </PageScroll>;
}
