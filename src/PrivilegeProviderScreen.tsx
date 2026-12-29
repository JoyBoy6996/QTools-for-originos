import {diagnosticEvent} from './DiagnosticsClient';
import {accessMessage} from './UIModel';
import React,{useCallback,useEffect,useLayoutEffect,useRef,useState} from 'react';
import {AppState,BackHandler,Image,Linking,Modal,NativeModules,PermissionsAndroid,Platform,Pressable,ScrollView,ToastAndroid,View} from 'react-native';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI,ModalFrame,Section} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible,errorText} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {AppBridgeScreen} from './AppBridgeScreen';
import {qualityStatusPeriod} from './QualityModel';
const bridge=NativeModules.QTools;
const wireless: {status:()=>Promise<string>;beginPairing:()=>Promise<boolean>;cancelPairing:()=>Promise<boolean>;openSettings:(step:number)=>Promise<boolean>;openShutdownSettings:(step:number)=>Promise<boolean>;resetPairing:()=>Promise<boolean>}=NativeModules.QToolsWirelessAdb;
type CommandStatus={phase:string;message:string;remainingMs:number;mode?:'computer'|'android'};
type Status={commandActivation?:CommandStatus;connected:boolean;selected:boolean;updatePending?:boolean;continuityEnabled?:boolean;uid?:number;protocol?:number;transport?:string;appBridge?:string;uptimeMs?:number;monitoring?:boolean;error?:string;activationBridge?:'ready'|'offline'|'permission'|'wrong_uid'};
type WirelessStatus={supported:boolean;developer:boolean;debugging:boolean;developerPage?:'developer'|'deviceInfo';saved:boolean;running:boolean;phase:string;message:string;notifications:boolean};
type DebugTarget='developer'|'wireless'|'both';
type DebugSnapshot={developer:boolean;debugging:boolean;connected:boolean};
type DebugResult=DebugSnapshot&{complete:boolean;detail?:string};
type Shutdown={target:DebugTarget;detail:string};
type Operation='disableDeveloper'|'disableWireless'|'disableBoth'|'start'|'wirelessStart'|'wirelessRecover'|'daemon'|'shizuku'|'stop'|'rotate'|'permission'|'forceStop'|'resetPairing';
type Setup='pair'|'activate'|'recover'|'inspect';
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),navigation=useNavigation(),{p,showDialog,quality,reduce}=useUI(),[state,setState]=useState<Status|null>(null),[adb,setAdb]=useState<WirelessStatus|null>(null),[busy,setBusy]=useState<Operation|'refresh'|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [subpage,setSubpage]=useState<'dashboard'|'troubleshoot'|'pairing'|'provider'|'shizuku'|'details'|'appBridge'|'appBridgeDiagnostics'>('dashboard');
 const [shizukuParent,setShizukuParent]=useState<'dashboard'|'provider'>('dashboard');
 const [setup,setSetup]=useState<Setup|null>(null),[setupBusy,setSetupBusy]=useState(false),[modalShown,setModalShown]=useState(false);
 const [shutdown,setShutdown]=useState<Shutdown|null>(null),[shutdownSnapshot,setShutdownSnapshot]=useState<DebugSnapshot|null>(null),[shutdownLaunching,setShutdownLaunching]=useState(false);
 const [manualOpen,setManualOpen]=useState(false),[manualMode,setManualMode]=useState<'computer'|'android'>('android'),[manualBusy,setManualBusy]=useState(false),[manualError,setManualError]=useState('');
 const selected=state?.selected===true,active=state?.connected===true;
 const period=qualityStatusPeriod(quality.efficiencyMode);
 const live=useRef(false),working=useRef(false),openedStep=useRef(0),setupLaunching=useRef(false),seenPairing=useRef(false),manualSuccessSeen=useRef(false),manualAttempt=useRef(false),shutdownEpoch=useRef(0);
 const refreshWireless=useCallback(async()=>{
  const next=JSON.parse(await wireless.status()) as WirelessStatus;
  if(live.current)setAdb(next);
  return next;
 },[]);
 const refresh=useCallback(async(silent=false)=>{
  if(working.current||!live.current||AppState.currentState!=='active')return;
  working.current=true;setBusy('refresh');const epoch=shutdownEpoch.current;
  try{
   const [domain,wirelessResult]=await Promise.allSettled([bridge.daemonStatus().then((raw:string)=>JSON.parse(raw) as Status),refreshWireless()]);
   if(live.current&&domain.status==='fulfilled'){
    setState(domain.value);
    if(wirelessResult.status==='fulfilled'&&epoch===shutdownEpoch.current&&AppState.currentState==='active')setShutdownSnapshot({developer:wirelessResult.value.developer,debugging:wirelessResult.value.debugging,connected:domain.value.connected});
   }
   if(domain.status==='rejected')throw domain.reason;
   if(wirelessResult.status==='rejected')throw wirelessResult.reason;
  }
  catch(e){if(live.current&&!silent)setError(errorText(e));}
  finally{working.current=false;if(live.current)setBusy(null);}
 },[refreshWireless]);
 useFocusEffect(useCallback(()=>{
  live.current=true;
  const loop=visiblePolling(()=>refresh(true),period,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>{
   if(s==='active')void refreshWireless().catch(()=>{});
   else{shutdownEpoch.current++;setShutdownSnapshot(null);}
   loop.setActive(s==='active');
  });
  return()=>{live.current=false;shutdownEpoch.current++;sub.remove();loop.dispose();};
 },[refresh,refreshWireless,period]));
 async function action(kind:Operation){
  if(working.current||!live.current)return;
  working.current=true;setBusy(kind);setError('');setNotice('');
  q.invalidateProviderStatus();
  let startConfirmed=false;
  const activation=kind==='start'||kind==='wirelessStart';let activationReported=false;
  try{
   if(kind==='start'||kind==='wirelessStart'){
    if(kind==='start'){
     let status=JSON.parse(await bridge.daemonStatus()) as Status;
     if(live.current)setState(status);
     if(status.updatePending)throw Error('Domain update pending. Refresh status before activating.');
     if(status.monitoring)throw Error('Stop monitoring before activating.');
     if(!status.connected&&status.activationBridge==='permission'){
      const granted=await bridge.authorizeDomainActivation();
      if(!granted)throw Error('Shizuku permission was not granted. Allow access and try again.');
      // Permission Activity may be finishing when the callback is delivered.
      for(let i=0;i<20&&live.current&&AppState.currentState!=='active';i++)await new Promise<void>(resolve=>setTimeout(()=>resolve(),100));
      if(!live.current||AppState.currentState!=='active')throw Error('Return to Access and start Domain again.');
      status=JSON.parse(await bridge.daemonStatus()) as Status;
      if(live.current)setState(status);
     }
     if(!live.current||AppState.currentState!=='active')return;
     if(status.updatePending||status.monitoring)throw Error('Domain is busy. Refresh status before activating.');
     if(!status.connected){
      if(status.activationBridge==='offline')throw Error('Start Shizuku in ADB mode, then return to Access.');
      if(status.activationBridge==='wrong_uid')throw Error('Shizuku must be running in ADB shell mode, not root mode.');
      if(status.activationBridge!=='ready')throw Error('Shizuku authorization could not be verified. Refresh and try again.');
     }
    }
    const s=JSON.parse(kind==='wirelessStart'?await bridge.startWirelessDaemon():await bridge.startDaemon()) as Status;
    if(live.current){
     setState(s);
     if(s.connected!==true)throw Error('Domain connection could not be verified. Refresh status before retrying.');
     startConfirmed=true;
     diagnosticEvent('PrivilegeProvider','activation','success');activationReported=true;
     if(kind==='wirelessStart')ToastAndroid.show('Domain connected successfully.',ToastAndroid.SHORT);
      setNotice('Domain active.');setSubpage('dashboard');
    }
   }else if(kind==='disableDeveloper'||kind==='disableWireless'||kind==='disableBoth'){
    const target:DebugTarget=kind==='disableBoth'?'both':kind==='disableDeveloper'?'developer':'wireless';
    const result=JSON.parse(await bridge.disableDebugging(target,true)) as DebugResult;
    if(live.current){
     setAdb(previous=>previous?{...previous,developer:result.developer,debugging:result.debugging}:previous);
     if(!result.connected)setError('Domain could not be verified after changing debugging settings. Check Access before retrying.');
     else if(result.complete)setNotice((target==='both'?'Both debugging settings':target==='developer'?'Developer Options':'Wireless Debugging')+' turned off. Domain active.');
     else{
      shutdownEpoch.current++;
      setShutdownSnapshot({developer:result.developer,debugging:result.debugging,connected:result.connected});
      setShutdown({target,detail:result.detail||'Android did not confirm the requested settings change.'});
     }
    }
   }else if(kind==='permission'){
    await q.requestConnection('shizuku');
   }else if(kind==='stop'){await bridge.stopDaemon();setNotice('Stop requested.');}
   else if(kind==='wirelessRecover')setNotice(await bridge.recoverWirelessDaemon(true));
   else if(kind==='forceStop')setNotice(await bridge.forceStopDaemons(true));
   else if(kind==='rotate')setNotice(await bridge.rotateDaemonKey());
   else if(kind==='resetPairing'){await wireless.resetPairing();setNotice('Local pairing credentials removed. Forget QTools in Android Wireless Debugging to revoke the saved host authorization.');}
   else {setNotice(await bridge.selectDaemon(kind==='daemon'));if(kind==='daemon'||kind==='shizuku')diagnosticEvent('PrivilegeProvider','provider',kind==='daemon'?'domain':'shizuku');}
  }catch(e){if(activation&&!activationReported)diagnosticEvent('PrivilegeProvider','activation','failure');if(live.current){
   const message=errorText(e).replace(/^MONITOR:\s*/, '');
   if(kind==='disableDeveloper'||kind==='disableWireless'||kind==='disableBoth'){
    shutdownEpoch.current++;setShutdownSnapshot(null);
    setShutdown({target:kind==='disableBoth'?'both':kind==='disableDeveloper'?'developer':'wireless',detail:message});
   }else{
    setError(message);
    if(kind==='wirelessStart'||kind==='wirelessRecover')ToastAndroid.show('Wireless ADB connection failed. See Access for details.',ToastAndroid.LONG);
   }
  }}
  finally{
   q.invalidateProviderStatus();
   try{if(live.current){
    const epoch=shutdownEpoch.current;
    const [domain,wirelessResult]=await Promise.allSettled([bridge.daemonStatus().then((raw:string)=>JSON.parse(raw) as Status),refreshWireless()]);
    if(live.current&&domain.status==='fulfilled'){
     const s=domain.value;setState(s);if(kind==='stop'&&!s.connected)setNotice('Domain stopped.');
     if(startConfirmed&&!s.connected){setNotice('');setError('Domain connection could not be verified. Refresh status before retrying.');}
     if(wirelessResult.status==='fulfilled'&&epoch===shutdownEpoch.current&&AppState.currentState==='active')setShutdownSnapshot({developer:wirelessResult.value.developer,debugging:wirelessResult.value.debugging,connected:s.connected});
    }
   }}catch{}
   working.current=false;if(live.current)setBusy(null);
   void q.refreshProviderStatus();
  }
 }
 const backToParent=useCallback(()=>{
  setSubpage(subpage==='appBridgeDiagnostics'?'appBridge':subpage==='details'?'troubleshoot':subpage==='shizuku'?shizukuParent:'dashboard');
  setError('');
 },[subpage,shizukuParent]);
 useLayoutEffect(()=>{navigation.setOptions({title:subpage==='appBridge'?'App Bridge':subpage==='appBridgeDiagnostics'?'Bridge diagnostics':'Access Domain',headerLeft:subpage==='dashboard'?undefined:()=> <Pressable accessibilityLabel="Back" accessibilityRole="button" onPress={backToParent} style={{minWidth:48,minHeight:48,justifyContent:'center'}}><Glyph name="back" color={p.ink} size={24}/></Pressable>});},[navigation,subpage,backToParent,p.ink]);
 useFocusEffect(useCallback(()=>{if(subpage==='dashboard')return;const back=BackHandler.addEventListener('hardwareBackPress',()=>{backToParent();return true;});return()=>back.remove();},[subpage,backToParent]));
 async function openStep(step:number){
  if(setupLaunching.current)return;
  setupLaunching.current=true;setSetupBusy(true);
  try{openedStep.current=step;await wireless.openSettings(step);}
  catch(e){setError(errorText(e));}
  finally{setupLaunching.current=false;if(live.current)setSetupBusy(false);}
 }
 async function beginSetup(mode:Setup){
  if(setupLaunching.current||!live.current||working.current)return;
  setupLaunching.current=true;setSetupBusy(true);setError('');setNotice('');if(!setup)setModalShown(false);openedStep.current=0;seenPairing.current=false;
  try{
   let next=await refreshWireless();
   if(!next.supported)throw Error('Wireless ADB requires Android 11 or newer and the Android owner profile.');
   if(mode==='pair'){
    setSetup('pair');
    if(Platform.OS==='android'&&Number(Platform.Version)>=33&&!await PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS)){
     const granted=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
     if(granted!==PermissionsAndroid.RESULTS.GRANTED)throw Error('Allow notifications in QTools app settings to enter the pairing code.');
    }
    next=await refreshWireless();
    if(!next.notifications)throw Error('Enable QTools Wireless ADB pairing notifications in Android app settings.');
    await wireless.beginPairing();await refreshWireless();setSetup(mode);
   }else{
    if(mode!=='inspect'&&!next.saved)throw Error('Pair Wireless ADB first.');
    setSetup(mode);
   }
   // Wait until the two-step modal is shown before navigating.
  }catch(e){setError(errorText(e));if(mode==='pair'){try{const latest=await refreshWireless();setSetup(latest.running?'pair':'inspect');}catch{setSetup('pair');}}}
  finally{setupLaunching.current=false;if(live.current)setSetupBusy(false);}
 }
 async function cancelSetup(){
  if(setupLaunching.current)return;
  if(setup==='pair'||adb?.running)try{await wireless.cancelPairing();}catch(e){setError(errorText(e));}
  setSetup(null);setModalShown(false);openedStep.current=0;seenPairing.current=false;
  void refreshWireless().catch(()=>{});
 }
 useEffect(()=>{
  if(!setup||!adb||!modalShown||setupBusy||AppState.currentState!=='active'||!live.current)return;
  if(setup==='pair'){
   if(adb.running)seenPairing.current=true;
   if(adb.saved&&adb.phase==='paired'&&!adb.running){openedStep.current=2;seenPairing.current=false;setSetup(active?'inspect':'activate');setNotice('');ToastAndroid.show('Successfully paired.',ToastAndroid.SHORT);return;}
   if(!adb.running&&(seenPairing.current||['error','timeout','cancelled'].includes(adb.phase))){openedStep.current=2;seenPairing.current=false;setSetup('inspect');if(adb.message)setError(adb.message);return;}
  }
  if(setup==='inspect')return;
  // Only open Android Settings from a foreground, user-initiated setup. Android
  // prohibits silently launching another Activity while its Settings UI is foreground.
  if(openedStep.current===0){
   if(!adb.developer)void openStep(1);
   else if(!adb.debugging||setup==='pair')void openStep(2);
  }else if(adb.developer&&(openedStep.current===1||openedStep.current===3))void openStep(2);
 },[setup,adb,setupBusy,modalShown,active]);
 const commandState=state?.commandActivation;
 const manualActivating=commandState?.phase==='activating';
 useEffect(()=>{
  if(commandState?.phase==='active'&&active&&selected){
   if(!manualSuccessSeen.current){
    manualSuccessSeen.current=true;
    if(manualAttempt.current){manualAttempt.current=false;diagnosticEvent('PrivilegeProvider','activation','success');}
    setManualOpen(false);setManualError('');setSubpage('dashboard');setNotice('Domain active.');q.invalidateProviderStatus();void q.refreshProviderStatus();
   }
  }else {manualSuccessSeen.current=false;if(manualAttempt.current&&['failed','expired'].includes(commandState?.phase??'')){manualAttempt.current=false;diagnosticEvent('PrivilegeProvider','activation','failure');}}
 },[commandState?.phase,active,selected]);
 async function copyActivationCommand(){
  if(manualBusy||manualActivating)return;
  setManualBusy(true);setManualError('');
  try{
   await bridge.prepareCommandActivation(manualMode);manualAttempt.current=true;
   if(live.current)ToastAndroid.show('Activation command copied.',ToastAndroid.SHORT);
   try{const next=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(next);}catch{}
  }catch(e){if(live.current)setManualError(errorText(e));}
  finally{if(live.current)setManualBusy(false);}
 }
 function dismissManual(){if(!manualBusy){setManualOpen(false);setManualError('');}}
 async function cancelManual(){
  if(manualBusy)return;
  setManualBusy(true);
  try{
   if(!manualActivating)await bridge.cancelCommandActivation();manualAttempt.current=false;
   setManualOpen(false);setManualError('');
  }catch(e){setManualError(errorText(e));}
  finally{setManualBusy(false);}
 }
 const blocked=!!busy||q.running||state?.monitoring===true||q.connectionBusy||setupBusy||!!setup||manualOpen||manualActivating||shutdown!==null||adb?.running===true;
 const activation=state?.activationBridge;
 const shizukuStatus=activation==='ready'?'Connected':activation==='permission'?'Permission required':activation==='wrong_uid'?'Use ADB mode':activation==='offline'?'Not running':'Checking…';
 const adbStatus=!adb?'Checking…':!adb.supported?'Unavailable':adb.running?(adb.phase==='pairing'?'Pairing…':adb.phase==='code'?'Enter code in notification':'Setting up…'):adb.saved?'Paired':'Not paired';
 const stop=()=>showDialog('Stop Domain?','Connected tools and transfers may stop. Reactivate Domain with Wireless ADB or Shizuku.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void action('stop')}]);
 const startWireless=()=>{
  if(!adb?.supported)return;
  if(!adb.saved){void beginSetup('pair');return;}
  if(adb.developer&&adb.debugging)void action('wirelessStart');else void beginSetup('activate');
 };
 const recover=(viaWireless:boolean)=>showDialog('Recover Domain?','Stops verified old and current QTools Domain processes, including those that cannot connect. Active monitoring and transfers may stop. Existing game, app and network changes are not undone.',[{text:'Cancel',style:'cancel'},{text:'Recover',style:'destructive',onPress:()=>{
  if(viaWireless){if(adb?.developer&&adb.debugging)void action('wirelessRecover');else void beginSetup('recover');}
  else void action('forceStop');
 }}]);
 const reset=()=>showDialog('Reset Domain?','Stops Domain and resets its connection credentials. This does not remove Wireless ADB pairing.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void action('rotate')}]);
 const recovery=()=>{
  if(adb?.saved&&activation==='ready'){
   showDialog('Recovery','Choose the access method.',[
    {text:'Wireless ADB',icon:'wifi',onPress:()=>recover(true)},
    {text:'Shizuku',icon:'shield',onPress:()=>recover(false)},
    {text:'Cancel',style:'cancel'}
   ],'menu');
  }else recover(adb?.saved===true);
 };
 const completeSetup=()=>{
  if(!adb?.saved||!adb.developer||!adb.debugging||adb.running||working.current)return;
  const mode=setup;
  setSetup(null);setModalShown(false);openedStep.current=0;
  void action(mode==='recover'?'wirelessRecover':'wirelessStart');
 };
 const disable=(target:DebugTarget)=>{
  const title=target==='both'?'Turn off both?':target==='developer'?'Turn off Developer Options?':'Turn off Wireless Debugging?';
  const kind:Operation=target==='both'?'disableBoth':target==='developer'?'disableDeveloper':'disableWireless';
  showDialog(title,'This can disconnect other debugging tools. QTools will verify that Domain stays active.',[{text:'Cancel',style:'cancel'},{text:'Turn off',onPress:()=>void action(kind)}]);
 };
 const shutdownDone=!!shutdown&&!!shutdownSnapshot&&shutdownSnapshot.connected&&
  (shutdown.target==='wireless'||!shutdownSnapshot.developer)&&(shutdown.target==='developer'||!shutdownSnapshot.debugging);
 const dismissShutdown=()=>{
  if(shutdownLaunching)return;
  if(shutdownDone)setNotice('Requested debugging settings are off. Domain active.');
  setShutdown(null);setError('');
 };
 async function openShutdownStep(step:number){
  if(shutdownLaunching||!shutdownSnapshot?.connected||!shutdown)return;
  if(step===1&&(shutdown.target==='wireless'||(shutdown.target==='both'&&shutdownSnapshot.debugging)))return;
  if(step===2&&shutdown.target==='developer')return;
  shutdownEpoch.current++;setShutdownSnapshot(null);setShutdownLaunching(true);setError('');
  try{await wireless.openShutdownSettings(step);}
  catch(e){setError(errorText(e));}
  finally{setShutdownLaunching(false);if(AppState.currentState==='active')void refresh(true);}
 }
 const commandPending=commandState?.phase==='waiting';
 const commandLabel=commandPending?'Command ready':manualActivating?'Activating…':'Computer or Android shell';
 const openManual=()=>{if(commandPending&&commandState?.mode)setManualMode(commandState.mode);setManualError('');setManualOpen(true);};
 const showDebugging=active&&adb?.supported===true;
 const statusText=!state?'Checking…':active?'● Active':state.updatePending?'Update pending':'● Inactive';
 const statusColor=!state||state.updatePending?p.muted:active?p.good:p.danger;
 const debugBusy=busy==='disableBoth'||busy==='disableDeveloper'||busy==='disableWireless';
 const accessReady=selected?active:q.providerStatus?.provider==='shizuku'&&q.providerStatus.connected&&q.providerStatus.authorized;
 const readyTitle=accessReady?selected?'Domain active':'Shizuku connected':state?.updatePending?'Updating Domain':!state?'Checking access…':adb?.saved?'Domain inactive':'Activate QTools';
 const pageTitle={dashboard:'Access Domain',troubleshoot:'Troubleshooting',pairing:'Wireless pairing',provider:'Access provider',shizuku:'Shizuku',details:'Connection details',appBridge:'App Bridge',appBridgeDiagnostics:'Bridge diagnostics'}[subpage];
 const switchProvider=(kind:'daemon'|'shizuku')=>{void action(kind);};
 return <PageScroll>
  {subpage!=='dashboard'&&subpage!=='appBridge'&&subpage!=='appBridgeDiagnostics'?<Surface><Row title={pageTitle} icon="shield" iconColor={p.accent}/></Surface>:null}
  {subpage==='dashboard'?<>
   <Surface style={{alignItems:'center',paddingVertical:24,gap:10}}>
    <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={{width:72,height:72,borderRadius:16}}/>
    <Copy style={{fontSize:24,fontWeight:'600',textAlign:'center'}}>{readyTitle}</Copy>
    <Copy style={{color:accessReady?p.good:p.muted,fontWeight:'600'}}>{accessReady?'● Connected':state?'○ Not active':'Checking…'}</Copy>
    <Copy muted style={{textAlign:'center'}}>{accessReady?'Your device is ready.':adb?.saved?'Reactivate using your saved pairing.':'Unlock advanced system tools without root.'}</Copy>
    {state?.updatePending?<Copy muted>{state.error||'Waiting for automatic Domain update.'}</Copy>:null}
    {active&&state?.continuityEnabled===false?<Copy muted>Update continuity unavailable. Recovery may be required after updating.</Copy>:null}
    {blocked&&(q.running||state?.monitoring)?<Copy muted>Stop monitoring before switching access.</Copy>:null}
   </Surface>
   {!active?<><Surface style={{gap:10,borderWidth:1,borderColor:p.accent}}>
    <Row title="Wireless ADB" icon="wifi" iconColor={p.accent} subtitle={adb?.saved?'Pairing saved':'Recommended · No PC needed'}/>
    <Action primary title={adb?.saved?'Reactivate Domain':'Get started'} disabled={blocked||!state||state.updatePending||!adb?.supported} onPress={startWireless}/>
    {!adb?.supported&&adb?<Copy muted>Wireless ADB requires Android 11+ and the owner profile.</Copy>:null}
   </Surface><Section>Other activation methods</Section><Surface>
    <Row title="Shizuku" icon="shield" iconColor={p.accent} subtitle="Activate using Shizuku" disabled={blocked||!state} onPress={()=>{setShizukuParent('dashboard');setSubpage('shizuku');}}/>
    <Divider/><Row title="Manual activation" icon="terminal" iconColor={p.accent} subtitle={commandLabel} disabled={blocked||!state||state.updatePending===true} onPress={openManual}/>
   </Surface></>:null}
   <Section>Connection</Section><Surface>
    <Row title="Access provider" icon="shield" iconColor={p.accent} subtitle={selected?'QTools Domain':'Shizuku'} disabled={blocked||!state} onPress={()=>setSubpage('provider')}/>
    <Divider/><Row title="Wireless pairing" icon="wifi" iconColor={p.accent} subtitle={adbStatus} disabled={blocked||!adb?.supported} onPress={()=>setSubpage('pairing')}/>
   </Surface>
   {showDebugging&&adb?<><Section>Debugging</Section><Surface style={{gap:6}}>
    <Row title="Developer Options" icon="Settings" iconColor={p.accent} subtitle={adb.developer?'Tap to turn off':undefined} tail={<Copy style={{color:adb.developer?p.good:p.muted}}>{adb.developer?'On':'Off'}</Copy>} onPress={adb.developer?()=>disable('developer'):undefined} disabled={blocked}/>
    <Divider/><Row title="Wireless Debugging" icon="wifi" iconColor={p.accent} subtitle={adb.debugging?'Tap to turn off':undefined} tail={<Copy style={{color:adb.debugging?p.good:p.muted}}>{adb.debugging?'On':'Off'}</Copy>} onPress={adb.debugging?()=>disable('wireless'):undefined} disabled={blocked}/>
    {adb.developer&&adb.debugging?<Action title={debugBusy?'Turning off…':'Turn off both'} disabled={blocked} onPress={()=>disable('both')}/>:null}
   </Surface></>:null}
   {active?<Action title={busy==='stop'?'Stopping…':'Stop Domain'} disabled={blocked} icon="stop" iconColor={p.accent} onPress={stop}/>:null}
   <Surface><Row title="App Bridge" icon="shield" iconColor={p.accent} subtitle="Experimental client access" onPress={()=>setSubpage('appBridge')}/></Surface>
   <Surface><Row title="Troubleshooting" icon="refresh" iconColor={p.accent} onPress={()=>setSubpage('troubleshoot')}/></Surface>
  </>:null}
  {(subpage==='appBridge'||subpage==='appBridgeDiagnostics')?<AppBridgeScreen domainState={!active?'Inactive':state?.appBridge==='shell_v13'?'Connected · API v13':'Connected · Update required'} diagnostics={subpage==='appBridgeDiagnostics'} onDiagnostics={()=>setSubpage('appBridgeDiagnostics')}/>:null}
  {subpage==='provider'?<Surface>
   <Row title="QTools Domain" icon="shield" iconColor={p.accent} subtitle={active?'Available':'Activate Domain first'} tail={selected?<Glyph name="check" color={p.good}/>:null} disabled={blocked||!active} onPress={()=>switchProvider('daemon')}/>
   <Divider/><Row title="Shizuku" icon="shield" iconColor={p.accent} subtitle={shizukuStatus} tail={!selected?<Glyph name="check" color={p.good}/>:null} disabled={blocked} onPress={()=>{if(activation==='ready')switchProvider('shizuku');else{setShizukuParent('provider');setSubpage('shizuku');}}}/>
   <Copy muted>Direct Shizuku access may not support every Domain-only tool.</Copy>
  </Surface>:null}
  {subpage==='shizuku'?<Surface style={{gap:12}}>
   <Row title="Shizuku service" icon="shield" iconColor={p.accent} tail={<Copy muted>{shizukuStatus}</Copy>}/>
   <Row title="ADB shell access" icon="terminal" iconColor={p.accent} tail={<Copy muted>{activation==='ready'?'Verified':activation==='wrong_uid'?'Use ADB mode':'Required'}</Copy>}/>
   {activation==='offline'||activation==='wrong_uid'?<Action primary title="Open Shizuku" onPress={()=>void bridge.launchApp('moe.shizuku.privileged.api').catch(()=>setError('Open Shizuku from your launcher, start it in ADB mode, then return.'))}/>:null}
   {activation==='permission'?<Action primary title="Grant Shizuku permission" disabled={blocked} onPress={()=>void action('permission')}/>:null}
   <Action title="Check connection" disabled={!!busy} onPress={()=>void refresh(false)}/>
   {!active?<Action primary title="Activate Domain" disabled={blocked||(activation!=='ready'&&activation!=='permission')||state?.updatePending} onPress={()=>void action('start')}/>:null}
   <Action title="Use Shizuku directly" disabled={blocked||activation!=='ready'} onPress={()=>switchProvider('shizuku')}/>
   <Copy muted>Domain runs independently after successful activation.</Copy>
  </Surface>:null}
  {subpage==='pairing'?<Surface>
   <Row title="Saved pairing" icon="wifi" iconColor={p.accent} tail={<Copy muted>{adbStatus}</Copy>}/>
   <Action primary title={adb?.saved?'Pair again':'Pair device'} disabled={blocked||!adb?.supported} onPress={()=>void beginSetup('pair')}/>
   <Action title="Open Wireless Debugging" disabled={blocked} onPress={()=>void openStep(2)}/>
   {adb?.saved?<Action title="Reset pairing" disabled={blocked} onPress={()=>showDialog('Reset local pairing?','Forget QTools in Android Wireless Debugging to revoke the old authorization.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void action('resetPairing')}])}/>:null}
  </Surface>:null}
  {subpage==='troubleshoot'?<Surface>
   <Row title="Check connection" icon="refresh" iconColor={p.accent} disabled={!!busy} onPress={()=>void refresh(false)}/>
   <Divider/><Row title="Recover Domain" icon="wrench" iconColor={p.accent} subtitle="Stop stuck Domain processes" disabled={!!busy||q.connectionBusy||!!setup||setupBusy||manualActivating||manualOpen||shutdown!==null||adb?.running} onPress={()=>{if(!adb?.saved&&activation!=='ready'){setError('Set up Wireless ADB or Shizuku first.');return;}recovery();}}/>
   <Divider/><Row title="Reset Domain" icon="reset" iconColor={p.accent} subtitle="Stop Domain and clear its credentials" disabled={blocked||!active} onPress={reset}/>
   <Divider/><Row title="Connection details" icon="info" iconColor={p.accent} onPress={()=>setSubpage('details')}/>
  </Surface>:null}
  {subpage==='details'?<Surface>
   <Row title="QTools Domain" tail={<Copy muted>{statusText}</Copy>}/><Divider/>
   <Row title="Selected provider" tail={<Copy muted>{selected?'Domain':'Shizuku'}</Copy>}/><Divider/>
   <Row title="UID" tail={<Copy muted>{state?.uid??'-'}</Copy>}/><Divider/>
   <Row title="Protocol" tail={<Copy muted>{state?.protocol??'-'}</Copy>}/><Divider/>
   <Row title="Transport" tail={<Copy muted>{state?.transport??'-'}</Copy>}/>
   {state?.error?<Copy muted>{accessMessage(state.error)}</Copy>:null}
  </Surface>:null}
  {!active&&commandState&&['failed','expired','activating'].includes(commandState.phase)?<Copy style={{color:commandState.phase==='activating'?p.muted:p.danger}}>{commandState.message}</Copy>:null}
  {notice?<Copy style={{color:p.good}}>{accessMessage(notice)}</Copy>:null}
  <ErrorText text={error||(!active?q.connectionError:undefined)}/>
  <Modal transparent visible={shutdown!==null} animationType={reduce?'none':'fade'} onRequestClose={dismissShutdown}>
   {shutdown?<ModalFrame><ScrollView style={{flexShrink:1}} bounces={false}><Surface style={{gap:12}}>
    <Row title="Turn off debugging" icon="Settings" iconColor={p.accent}/>
    {!shutdownDone?<Copy muted style={{fontSize:12}}>{shutdown.detail}</Copy>:null}
    {shutdown.target!=='developer'?<>
     <Row title={shutdown.target==='both'?'1. Wireless Debugging':'Wireless Debugging'} tail={<Copy style={{color:shutdownSnapshot?.debugging===false?p.good:p.muted}}>{!shutdownSnapshot?'Checking…':shutdownSnapshot.debugging?'On':'Off'}</Copy>}/>
     {shutdownSnapshot?.debugging===true?<Action primary title="Open Wireless Debugging" disabled={shutdownLaunching||!!busy||!shutdownSnapshot.connected} onPress={()=>void openShutdownStep(2)}/>:null}
    </>:null}
    {shutdown.target==='both'?<Divider/>:null}
    {shutdown.target!=='wireless'?<>
     <Row title={shutdown.target==='both'?'2. Developer Options':'Developer Options'} tail={<Copy style={{color:shutdownSnapshot?.developer===false?p.good:p.muted}}>{!shutdownSnapshot?'Checking…':shutdownSnapshot.developer?'On':'Off'}</Copy>}/>
     {shutdownSnapshot?.developer===true?<Action primary title="Open Developer Options" disabled={shutdownLaunching||!!busy||!shutdownSnapshot.connected||(shutdown.target==='both'&&shutdownSnapshot.debugging)} onPress={()=>void openShutdownStep(1)}/>:null}
    </>:null}
    <Divider/><Row title="QTools Domain" icon="cpu" iconColor={p.accent} tail={<Copy style={{color:!shutdownSnapshot?p.muted:shutdownSnapshot.connected?p.good:p.danger}}>{!shutdownSnapshot?'Checking…':shutdownSnapshot.connected?'● Active':'● Inactive'}</Copy>}/>
    {shutdownSnapshot?.connected===false?<ErrorText text="Domain is no longer active. Close and reactivate Domain before continuing."/>:null}
    {!shutdownSnapshot?<Action title="Check again" disabled={shutdownLaunching||!!busy} onPress={()=>void refresh(false)}/>:null}
    <ErrorText text={error}/>
    <Action title={shutdownDone?'Done':'Close'} disabled={shutdownLaunching} onPress={dismissShutdown}/>
   </Surface></ScrollView></ModalFrame>:null}
  </Modal>
  <Modal transparent visible={manualOpen} animationType={reduce?'none':'fade'} onRequestClose={dismissManual}>
   {manualOpen?<ModalFrame sheet onDismiss={dismissManual}><ScrollView style={{flexShrink:1}} bounces={false}><Surface style={{gap:12}}>
    <Row title="Activate Domain" icon="terminal" iconColor={p.accent}/>
    <View style={{flexDirection:'row',gap:8}}>
     <View style={{flex:1}}><Action title="Computer ADB" primary={manualMode==='computer'} disabled={manualBusy||manualActivating} onPress={()=>{setManualMode('computer');}}/></View>
     <View style={{flex:1}}><Action title="Android Shell" primary={manualMode==='android'} disabled={manualBusy||manualActivating} onPress={()=>{setManualMode('android');}}/></View>
    </View>
    <Copy muted>{manualMode==='computer'?"Run the copied command in your computer's ADB terminal.":'Run the copied command in an authorized Shizuku or Android shell.'}</Copy>
    <Action primary icon="copy" title={manualBusy?'Preparing…':'Copy command'} disabled={manualBusy||manualActivating} onPress={()=>void copyActivationCommand()}/>
    {commandState?.phase==='waiting'?<Copy muted>{commandState.mode==='computer'?'Computer ADB':'Android shell'} command · {Math.ceil(commandState.remainingMs/1000)}s left</Copy>:null}
    {commandState&&['activating','failed','expired'].includes(commandState.phase)?<Copy muted>{commandState.message}</Copy>:null}
    <Copy muted style={{fontSize:12}}>QTools opens after verified activation.</Copy>
    <ErrorText text={manualError}/><Action title="Close" disabled={manualBusy} onPress={dismissManual}/>{commandState?.phase==='waiting'?<Action title="Cancel command" disabled={manualBusy} onPress={()=>void cancelManual()}/>:null}
   </Surface></ScrollView></ModalFrame>:null}
  </Modal>
  <Modal transparent visible={setup!==null} animationType={reduce?'none':'fade'} onShow={()=>setModalShown(true)} onRequestClose={()=>void cancelSetup()}>
   {setup?<ModalFrame><ScrollView style={{flexShrink:1}} bounces={false}><Surface style={{gap:12}}>
    <View style={{flexDirection:'row',alignItems:'center',gap:10}}><Glyph name="wifi" size={25} color={p.accent}/><Copy style={{fontSize:20,fontWeight:'600',flex:1}}>Wireless ADB</Copy></View>
     <Row title="1. Enable Developer Options" tail={<Glyph name={adb?.developer?'check':'Settings'} color={adb?.developer?p.good:p.accent}/>}/>
     {!adb?.developer?<><Action primary title={adb?.developerPage==='deviceInfo'?'Open Device Info':'Open Developer Options'} disabled={setupBusy} onPress={()=>void openStep(1)}/>{adb?.developerPage==='developer'?<Action title="Open Device Info" disabled={setupBusy} onPress={()=>void openStep(3)}/>:null}</>:null}
     <Divider/><Row title="2. Enable Wireless Debugging" tail={<Glyph name={adb?.debugging&&adb.developer?'check':adb?.developer?'wifi':'shield'} color={adb?.debugging&&adb.developer?p.good:p.accent}/>}/>
     {adb?.developer&&(!adb.debugging||setup==='pair')?<Action primary title="Open Wireless Debugging" disabled={setupBusy} onPress={()=>void openStep(2)}/>:null}
     {adb?.developer&&adb.debugging?<><Divider/><Row title="Pairing" tail={<Copy style={{color:adb.saved&&!adb.running?p.good:p.muted}}>{adb.running?'Pairing…':adb.saved?'Paired':'Not paired'}</Copy>}/>
      {adb.running?<Copy muted style={{fontSize:12}}>{adb.message||'Open the pairing code dialog and enter the code in the notification.'}</Copy>:null}
      {!adb.running&&!adb.saved?<Action primary title="Pair device" disabled={setupBusy||!!busy} onPress={()=>void beginSetup('pair')}/>:null}
      {adb.saved&&!adb.running&&(!active||setup==='recover')?<Action primary title={setup==='recover'?'Recover Domain':'Start Domain'} disabled={setupBusy||!!busy} onPress={completeSetup}/>:null}
     </>:null}

     {!adb?.saved&&!adb?.notifications?<Action title="Notification settings" onPress={()=>void Linking.openSettings().catch(e=>setError(errorText(e)))}/>:null}
    <ErrorText text={error}/><Action title="Cancel" disabled={setupBusy} onPress={()=>void cancelSetup()}/>
   </Surface></ScrollView></ModalFrame>:null}
  </Modal>
 </PageScroll>;
}
