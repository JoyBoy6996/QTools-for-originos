import {accessMessage} from './UIModel';
import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,Linking,Modal,NativeModules,PermissionsAndroid,Platform,ScrollView,ToastAndroid,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI,ScreenContext,ModalFrame} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {useToolVisible,errorText} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {qualityStatusPeriod} from './QualityModel';
const bridge=NativeModules.QTools;
const wireless: {status:()=>Promise<string>;beginPairing:()=>Promise<boolean>;cancelPairing:()=>Promise<boolean>;openSettings:(step:number)=>Promise<boolean>;resetPairing:()=>Promise<boolean>}=NativeModules.QToolsWirelessAdb;
type CommandStatus={phase:string;message:string;remainingMs:number};
type Status={commandActivation?:CommandStatus;connected:boolean;selected:boolean;updatePending?:boolean;continuityEnabled?:boolean;uid?:number;protocol?:number;transport?:string;uptimeMs?:number;monitoring?:boolean;error?:string;activationBridge?:'ready'|'offline'|'permission'|'wrong_uid';cleanupRequested?:boolean;cleanupComplete?:boolean};
type WirelessStatus={supported:boolean;developer:boolean;debugging:boolean;developerPage?:'developer'|'deviceInfo';saved:boolean;running:boolean;phase:string;message:string;notifications:boolean};
type Operation='start'|'wirelessStart'|'wirelessRecover'|'daemon'|'shizuku'|'stop'|'rotate'|'permission'|'forceStop'|'resetPairing';
type Setup='pair'|'activate'|'recover';
export function PrivilegeProviderPage(){
 useToolVisible('PrivilegeProvider');
 const q=useQ(),{p,showDialog,quality,reduce}=useUI(),[state,setState]=useState<Status|null>(null),[adb,setAdb]=useState<WirelessStatus|null>(null),[busy,setBusy]=useState<Operation|'refresh'|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [setup,setSetup]=useState<Setup|null>(null),[setupBusy,setSetupBusy]=useState(false),[modalShown,setModalShown]=useState(false);
 const [manualOpen,setManualOpen]=useState(false),[manualMode,setManualMode]=useState<'computer'|'android'>('computer'),[manualCommand,setManualCommand]=useState(''),[manualBusy,setManualBusy]=useState(false),[manualError,setManualError]=useState('');
 const period=qualityStatusPeriod(quality.efficiencyMode);
 const live=useRef(false),working=useRef(false),openedStep=useRef(0),setupLaunching=useRef(false),seenPairing=useRef(false);
 const refreshWireless=useCallback(async()=>{
  const next=JSON.parse(await wireless.status()) as WirelessStatus;
  if(live.current)setAdb(next);
  return next;
 },[]);
 const refresh=useCallback(async(silent=false)=>{
  if(working.current||!live.current||AppState.currentState!=='active')return;
  working.current=true;setBusy('refresh');
  try{await refreshWireless();const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(s);}
  catch(e){if(live.current&&!silent)setError(errorText(e));}
  finally{working.current=false;if(live.current)setBusy(null);}
 },[refreshWireless]);
 useFocusEffect(useCallback(()=>{
  live.current=true;
  const loop=visiblePolling(()=>refresh(true),period,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',s=>{
   if(s==='active')void refreshWireless().catch(()=>{});
   loop.setActive(s==='active');
  });
  return()=>{live.current=false;sub.remove();loop.dispose();};
 },[refresh,refreshWireless,period]));
 async function action(kind:Operation){
  if(working.current||!live.current)return;
  working.current=true;setBusy(kind);setError('');setNotice('');
  q.invalidateProviderStatus();
  try{
   if(kind==='start'||kind==='wirelessStart'){
    const s=JSON.parse(kind==='wirelessStart'?await bridge.startWirelessDaemon(true):await bridge.startDaemon()) as Status;
    if(live.current){
     setState(s);
     if(kind==='wirelessStart')ToastAndroid.show('Domain connected successfully.',ToastAndroid.SHORT);
      setNotice(kind==='wirelessStart'?(s.cleanupRequested?(s.cleanupComplete?'Domain active · debugging disabled · ADB disconnected.':'Domain active. ADB disconnected, but Android did not confirm both debugging settings are off. Disable them manually and verify Domain.'):'Domain active · ADB disconnected.'):'Domain started.');
    }
   }else if(kind==='permission'){
    await q.requestConnection('shizuku');
   }else if(kind==='stop'){await bridge.stopDaemon();setNotice('Stop requested.');}
   else if(kind==='wirelessRecover')setNotice(await bridge.recoverWirelessDaemon(true));
   else if(kind==='forceStop')setNotice(await bridge.forceStopDaemons(true));
   else if(kind==='rotate')setNotice(await bridge.rotateDaemonKey());
   else if(kind==='resetPairing'){await wireless.resetPairing();setNotice('Local pairing credentials removed. Forget QTools in Android Wireless Debugging to revoke the saved host authorization.');}
   else setNotice(await bridge.selectDaemon(kind==='daemon'));
  }catch(e){if(live.current){const message=errorText(e);const wirelessFailure=kind==='wirelessStart'||kind==='wirelessRecover';setError(wirelessFailure?message.replace(/^MONITOR:\s*/, ''):message);if(wirelessFailure)ToastAndroid.show('Wireless ADB connection failed. See Access for details.',ToastAndroid.LONG);}}
  finally{
   q.invalidateProviderStatus();
   try{if(live.current){await refreshWireless();const s=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current){setState(s);if(kind==='stop'&&!s.connected)setNotice('Domain stopped.');}}}catch{}
   working.current=false;if(live.current)setBusy(null);
   void q.refreshProviderStatus();
  }
 }
 async function openStep(step:number){
  if(setupLaunching.current)return;
  setupLaunching.current=true;setSetupBusy(true);
  try{openedStep.current=step;await wireless.openSettings(step);}
  catch(e){setError(errorText(e));}
  finally{setupLaunching.current=false;if(live.current)setSetupBusy(false);}
 }
 async function beginSetup(mode:Setup){
  if(setupLaunching.current||!live.current||working.current)return;
  setupLaunching.current=true;setSetupBusy(true);setError('');setNotice('');setModalShown(false);openedStep.current=0;seenPairing.current=false;
  try{
   let next=await refreshWireless();
   if(!next.supported)throw Error('Wireless ADB requires Android 11 or newer and the Android owner profile.');
   if(mode==='pair'){
    if(Platform.OS==='android'&&Number(Platform.Version)>=33&&!await PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS)){
     const granted=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
     if(granted!==PermissionsAndroid.RESULTS.GRANTED)throw Error('Allow notifications in QTools app settings to enter the pairing code.');
    }
    next=await refreshWireless();
    if(!next.notifications)throw Error('Enable QTools Wireless ADB pairing notifications in Android app settings.');
    await wireless.beginPairing();await refreshWireless();setSetup(mode);
   }else{
    if(!next.saved)throw Error('Pair Wireless ADB first.');
    setSetup(mode);
   }
   // Wait until the two-step modal is shown before navigating.
  }catch(e){setError(errorText(e));}
  finally{setupLaunching.current=false;if(live.current)setSetupBusy(false);}
 }
 async function cancelSetup(){
  if(setupLaunching.current)return;
  if(setup==='pair')try{await wireless.cancelPairing();}catch(e){setError(errorText(e));}
  setSetup(null);setModalShown(false);openedStep.current=0;seenPairing.current=false;
  void refreshWireless().catch(()=>{});
 }
 useEffect(()=>{
  if(!setup||!adb||!modalShown||setupBusy||AppState.currentState!=='active'||!live.current)return;
  if(setup==='pair'){
   if(adb.running)seenPairing.current=true;
   if(adb.saved&&adb.phase==='paired'&&!adb.running){setSetup(null);setModalShown(false);setNotice('Successfully paired. Tap Start Domain.');ToastAndroid.show('Successfully paired.',ToastAndroid.SHORT);return;}
   if(!adb.running&&(seenPairing.current||['error','timeout','cancelled'].includes(adb.phase))){setSetup(null);setModalShown(false);if(adb.message)setNotice(adb.message);return;}
  }
  // Only open Android Settings from a foreground, user-initiated setup. Android
  // prohibits silently launching another Activity while its Settings UI is foreground.
  if(openedStep.current===0){
   if(!adb.developer)void openStep(1);
   else if(!adb.debugging||setup==='pair')void openStep(2);
  }else if(adb.developer&&(openedStep.current===1||openedStep.current===3))void openStep(2);
 },[setup,adb,setupBusy,modalShown]);
 const selected=state?.selected===true,active=state?.connected===true;
 const commandState=state?.commandActivation;
 const manualActivating=commandState?.phase==='activating';
 useEffect(()=>{
  if(manualOpen&&commandState?.phase==='active'&&active&&selected){
   setManualOpen(false);setManualCommand('');setManualError('');setNotice('Domain activated successfully.');q.invalidateProviderStatus();void q.refreshProviderStatus();
  }else if(manualOpen&&['expired','failed','idle'].includes(commandState?.phase||'')&&!manualBusy){
   setManualCommand('');
  }
 },[manualOpen,commandState?.phase,active,selected,manualBusy]);
 async function copyActivationCommand(){
  if(manualBusy||manualActivating)return;
  setManualBusy(true);setManualError('');
  try{
   const command=await bridge.prepareCommandActivation(manualMode) as string;
   if(live.current){setManualCommand(command);ToastAndroid.show('Activation command copied.',ToastAndroid.SHORT);}
   try{const next=JSON.parse(await bridge.daemonStatus()) as Status;if(live.current)setState(next);}catch{}
  }catch(e){if(live.current)setManualError(errorText(e));}
  finally{if(live.current)setManualBusy(false);}
 }
 async function closeManual(){
  if(manualBusy)return;
  setManualBusy(true);
  try{
   if(!manualActivating)await bridge.cancelCommandActivation();
   setManualOpen(false);setManualCommand('');setManualError('');
  }catch(e){setManualError(errorText(e));}
  finally{setManualBusy(false);}
 }
 const blocked=!!busy||q.running||state?.monitoring===true||q.connectionBusy||setupBusy||!!setup||manualOpen||adb?.running===true;
 const activation=state?.activationBridge;
 const shizukuStatus=activation==='ready'?'Connected':activation==='permission'?'Permission required':activation==='wrong_uid'?'Use ADB mode':activation==='offline'?'Not running':'Checking…';
 const adbStatus=!adb?'Checking…':!adb.supported?'Not supported on this device':adb.running?(adb.phase==='pairing'?'Pairing…':adb.phase==='code'?'Enter code in notification':'Setup in progress'):adb.saved?'Paired credentials saved · Disconnected':'Not paired';
 const stop=()=>showDialog('Stop Domain?','Connected tools and transfers may stop. Reactivate Domain with Wireless ADB or Shizuku.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void action('stop')}]);
 const start=()=>{
  if(!adb?.saved){void beginSetup('pair');return;}
  showDialog('Start Domain?','QTools will use local Wireless ADB temporarily. After verifying Domain, it will attempt to turn off Developer Options and Wireless Debugging. This can affect other debugging tools.',[{text:'Cancel',style:'cancel'},{text:'Start and disable debugging',onPress:()=>{
   if(adb.developer&&adb.debugging)void action('wirelessStart');else void beginSetup('activate');
  }}]);
 };
 const recover=(viaWireless:boolean)=>showDialog('Recover Domain?','Stops verified old and current QTools Domain processes, including those that cannot connect. Active monitoring and transfers may stop. Existing game, app and network changes are not undone.',[{text:'Cancel',style:'cancel'},{text:'Recover',style:'destructive',onPress:()=>{
  if(viaWireless){if(adb?.developer&&adb.debugging)void action('wirelessRecover');else void beginSetup('recover');}
  else void action('forceStop');
 }}]);
 const reset=()=>showDialog('Reset Domain?','Stops Domain and resets its connection credentials. This does not remove Wireless ADB pairing.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void action('rotate')}]);
 const manage=()=>showDialog('Manage pairing','Saved ADB credentials are separate from Domain credentials. Android may revoke pairing independently.',[
  {text:'Open Wireless Debugging',icon:'wifi',onPress:()=>void openStep(2)},
  {text:'Pair again',icon:'wifi',onPress:()=>void beginSetup('pair')},
  {text:'Reset local pairing',style:'destructive',icon:'trash',onPress:()=>showDialog('Reset local pairing?','QTools will remove its saved ADB identity. To revoke the old host authorization in Android, also open Wireless Debugging → Paired devices and forget QTools.',[{text:'Cancel',style:'cancel'},{text:'Reset',style:'destructive',onPress:()=>void action('resetPairing')}])},
  {text:'Cancel',style:'cancel'}
 ],'menu');
 return <PageScroll>
  <ScreenContext icon="shield">Choose how QTools connects to supported device tools. Wireless ADB is a temporary activation method; Shizuku remains an alternative.</ScreenContext>
  <Surface style={{gap:12}}>
   <Row title="QTools Domain" icon="cpu" subtitle={!state?'Checking…':active?(selected?'Active · Selected':'Active'):state.updatePending?(busy==='refresh'?'Updating Domain…':'Update pending'):'Not running'}/>
   {active?<Action title={busy==='stop'?'Stopping…':'Stop Domain'} disabled={blocked} icon="stop" onPress={stop}/>:<Action primary title={busy==='start'||busy==='wirelessStart'?'Starting…':'Start Domain'} disabled={blocked||!state||state.updatePending||!adb||(!adb.supported&&activation!=='ready')} icon="play" onPress={()=>adb?.supported?start():void action('start')}/>}
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Recovery" disabled={!!busy||q.connectionBusy||!!setup||adb?.running||(!adb?.saved&&activation!=='ready')} onPress={()=>recover(adb?.saved===true)}/></View><View style={{flex:1}}><Action title="Reset" disabled={blocked||!active} onPress={reset}/></View></View>
   {state?.updatePending?<Copy muted>{state.error||'Waiting for automatic Domain update.'}</Copy>:null}
   {active&&state?.continuityEnabled===false?<Copy muted>Update continuity unavailable. Recovery may be required after installing a new APK.</Copy>:null}
   {active&&!selected?<Action title="Switch to Domain" disabled={blocked} onPress={()=>void action('daemon')}/>:null}
   {blocked&&(q.running||state?.monitoring)?<Copy muted>Stop monitoring before switching access.</Copy>:null}
  </Surface>
  <Surface style={{gap:10}}>
   <Row title="Wireless ADB" icon="wifi" subtitle={adbStatus}/>
   {adb?.supported?<><Divider/><Row title="Developer Options" tail={<Copy style={{color:adb.developer?p.good:p.muted,fontSize:13}}>{adb.developer?'Enabled':'Disabled'}</Copy>}/><Row title="Wireless Debugging" tail={<Copy style={{color:adb.debugging?p.good:p.muted,fontSize:13}}>{adb.debugging?'Enabled':'Disabled'}</Copy>}/>
   <Action title={adb.running?'Cancel pairing':adb.saved?'Manage pairing':'Pair device'} disabled={!!busy||setupBusy||q.running||!!setup} onPress={()=>adb.running?void wireless.cancelPairing().then(()=>refreshWireless()).catch((e:unknown)=>setError(errorText(e))):adb.saved?manage():void beginSetup('pair')}/>
   {adb.message&&adb.phase!=='idle'?<Copy muted style={{fontSize:12}}>{adb.message}</Copy>:null}
   {!adb.notifications?<Action title="Notification settings" onPress={()=>void Linking.openSettings().catch(e=>setError(errorText(e)))}/>:null}
   <Copy muted style={{fontSize:12}}>Used only during pairing, activation and recovery. No permanent ADB connection.</Copy></>:<Copy muted>Available on Android 11+ in the owner profile.</Copy>}
  </Surface>
  <Surface style={{gap:10}}>
   <Row title="Command Activation" icon="terminal" subtitle="Computer ADB or Android Shell"/>
   <Action title="Copy activation command" icon="copy" disabled={blocked||!state||state.updatePending===true||active&&selected} onPress={()=>{setManualCommand('');setManualError('');setManualOpen(true);}}/>
  </Surface>
  <Surface><Row title="Shizuku" icon="shield" subtitle={shizukuStatus+(!selected&&state?' · Selected':' · Alternative provider')}/>
   {activation==='permission'?<Action title="Grant Shizuku permission" disabled={!!busy||q.connectionBusy||!!setup} onPress={()=>void action('permission')}/>:null}
   {!active&&activation==='ready'?<Action title="Start Domain with Shizuku" disabled={blocked} onPress={()=>void action('start')}/>:null}
   {activation==='ready'&&adb?.saved?<Action title="Recover with Shizuku" disabled={!!busy||q.connectionBusy||!!setup||adb.running} onPress={()=>recover(false)}/>:null}
   <Action title={!selected?'Selected':'Switch to Shizuku'} disabled={blocked||!state||!selected} onPress={()=>void action('shizuku')}/>
  </Surface>
  {notice?<Copy style={{color:p.good}}>{accessMessage(notice)}</Copy>:null}<ErrorText text={error||q.connectionError}/>
  <Modal transparent visible={manualOpen} animationType={reduce?'none':'fade'} onRequestClose={()=>void closeManual()}>
   {manualOpen?<ModalFrame><ScrollView style={{flexShrink:1}} bounces={false}><Surface style={{gap:12}}>
    <Row title="Command Activation" icon="terminal"/>
    <View style={{flexDirection:'row',gap:8}}>
     <View style={{flex:1}}><Action title="Computer ADB" primary={manualMode==='computer'} disabled={manualBusy||manualActivating} onPress={()=>{setManualMode('computer');setManualCommand('');}}/></View>
     <View style={{flex:1}}><Action title="Android Shell" primary={manualMode==='android'} disabled={manualBusy||manualActivating} onPress={()=>{setManualMode('android');setManualCommand('');}}/></View>
    </View>
    <Copy muted>{manualMode==='computer'?'Run the copied command in an authorized computer ADB terminal.':'Run the copied command in Shizuku Shell, LADB or another authorized shell.'}</Copy>
    <Action primary icon="copy" title={manualBusy?'Preparing…':'Copy command'} disabled={manualBusy||manualActivating} onPress={()=>void copyActivationCommand()}/>
    {manualCommand?<Surface style={{gap:6}}>
     <Copy muted style={{fontSize:12}}>Copied command · expires in 3 minutes</Copy>
     <Copy style={{fontFamily:'monospace',fontSize:11}}>{manualCommand}</Copy>
    </Surface>:null}
    {commandState&&['waiting','activating','failed','expired'].includes(commandState.phase)?<Copy muted>{commandState.message}</Copy>:null}
    <Copy muted style={{fontSize:12}}>After activation, QTools opens automatically. No manual port or pairing code entry.</Copy>
    <ErrorText text={manualError}/><Action title={manualActivating?'Close':'Cancel'} disabled={manualBusy} onPress={()=>void closeManual()}/>
   </Surface></ScrollView></ModalFrame>:null}
  </Modal>
  <Modal transparent visible={setup!==null} animationType={reduce?'none':'fade'} onShow={()=>setModalShown(true)} onRequestClose={()=>void cancelSetup()}>
   {setup?<ModalFrame><Surface style={{gap:12}}>
    <View style={{flexDirection:'row',alignItems:'center',gap:10}}><Glyph name="wifi" size={25} color={p.accent}/><Copy style={{fontSize:20,fontWeight:'600',flex:1}}>Wireless ADB setup</Copy></View>
    <Row title="1. Enable Developer Options" tail={<Glyph name={adb?.developer?'check':'Settings'} color={adb?.developer?p.good:p.accent}/>}/>
    {!adb?.developer?<><Action primary title={adb?.developerPage==='deviceInfo'?'Open Device Info':'Open Developer Options'} disabled={setupBusy} onPress={()=>void openStep(1)}/>{adb?.developerPage==='developer'?<Action title="Open Device Info" disabled={setupBusy} onPress={()=>void openStep(3)}/>:null}</>:null}
    <Divider/><Row title="2. Enable Wireless Debugging" tail={<Glyph name={adb?.debugging&&adb.developer?'check':adb?.developer?'wifi':'shield'} color={adb?.debugging&&adb.developer?p.good:p.muted}/>}/>
    {adb?.developer&&(!adb.debugging||setup==='pair')?<Action primary title="Open Wireless Debugging" disabled={setupBusy} onPress={()=>void openStep(2)}/>:null}
    {adb?.developer&&adb.debugging?setup==='pair'?null:<Action primary title={setup==='activate'?'Start Domain':'Recover Domain'} disabled={setupBusy||!!busy} onPress={()=>{const mode=setup;setSetup(null);setModalShown(false);void action(mode==='activate'?'wirelessStart':'wirelessRecover');}}/>:null}
    <ErrorText text={error}/><Action title="Cancel" disabled={setupBusy} onPress={()=>void cancelSetup()}/>
   </Surface></ModalFrame>:null}
  </Modal>
 </PageScroll>;
}
