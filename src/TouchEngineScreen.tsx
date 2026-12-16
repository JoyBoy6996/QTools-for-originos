import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,NativeModules,requireNativeComponent,View,type ViewProps} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,ThemedSwitch,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {ToolConnection,errorText,useToolVisible} from './ToolCommon';
import {GameIcon} from './GameIcon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';

type Key='DEFAULT'|'GAMES'|'TUNING';
type Feature={supported:boolean;reason?:string;backup?:boolean;pending?:boolean;external?:boolean;journalError?:string};
type State={uid:number;daemon:boolean;vendor:boolean;fingerprint:string;superSupport:boolean;values:Record<Key,string|null>;features:Record<Key,Feature>;games:{pkg:string;label:string;enabled:boolean;custom:boolean}[];capability:number|null;rateStatus:string;rateError:string|null;owned:boolean;remainingMs:number;currentGame:string;last:string;ratePending:boolean;rateBackend:string|null;rateFingerprintMatch:boolean};
const native=NativeModules.QToolsTouchEngine;
const Tester=requireNativeComponent<ViewProps&{phase:'baseline'|'optimized';resetToken:number}>('QToolsTouchTester');
const keys:Key[]=['DEFAULT','GAMES','TUNING'];
const levels=[1,3,5] as const;
const names=['Tap Sensitivity','Swipe Responsiveness','Micro-Control Accuracy'];
const levelNames=['Low','Medium','High'];

export function TouchEnginePage(){
 useToolVisible('TouchEngine');
 const q=useQ(),{showDialog}=useUI();
 const [state,setState]=useState<State|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [diagnostics,setDiagnostics]=useState(false),[policy,setPolicy]=useState(''),[phase,setPhase]=useState<'baseline'|'optimized'>('baseline'),[resetToken,setResetToken]=useState(0);
 const [gameLimit,setGameLimit]=useState(20);
 const [picker,setPicker]=useState(false),[apps,setApps]=useState<PickApp[]>([]);
 const selected=q.providerStatus?.provider??q.connection?.provider;
 const authorized=!!q.providerStatus?.connected&&!!q.providerStatus?.authorized&&q.providerStatus.provider===selected&&q.providerStatus.uid===2000;
 const live=useRef(false),working=useRef(false),provider=useRef(selected),auth=useRef(authorized);
 provider.current=selected;auth.current=authorized;
 const refreshProvider=q.refreshProviderStatus;
 const execute=useCallback(async(action:()=>Promise<string>,message='',isRead=false,isPolicy=false)=>{
  if(working.current||!live.current||AppState.currentState!=='active'||!auth.current)return;
  working.current=true;setBusy(true);setError('');setNotice('');
  const backend=provider.current;
  const valid=()=>live.current&&provider.current===backend;
  function accept(raw:string){
   const next=JSON.parse(raw) as State;
   if(next.uid!==2000||next.daemon!==(backend==='daemon')||!next.features||!next.values||!Array.isArray(next.games))throw Error('Invalid Touch Engine response');
   if(valid())setState(next);
  }
  try{
   const raw=await action();
   if(isPolicy){if(valid())setPolicy(JSON.stringify(JSON.parse(raw).policy,null,2));}
   else accept(raw);
   if(valid())setNotice(message);
  }catch(e){
   if(valid()){
    setError(errorText(e));setState(null);
    if(!isRead&&!isPolicy&&auth.current&&AppState.currentState==='active'){
     try{accept(await native.status());}catch{void refreshProvider(true);}
    }else if(isRead)void refreshProvider(true);
   }
  }finally{working.current=false;if(live.current)setBusy(false);}
 },[refreshProvider]);
 const read=useCallback(()=>execute(()=>native.status(),'',true),[execute]);
 const refresh=useCallback(()=>{void refreshProvider(true).then(ok=>{if(ok)void read();});},[refreshProvider,read]);
 useFocusEffect(useCallback(()=>{
  live.current=true;setBusy(working.current);void refreshProvider();if(auth.current)void read();
  const sub=AppState.addEventListener('change',s=>{if(s==='active'){void refreshProvider();if(auth.current)void read();}});
  return()=>{live.current=false;sub.remove();};
 },[refreshProvider,read]));
 useEffect(()=>{setState(null);setPolicy('');setNotice('');if(authorized&&live.current)void read();},[selected,authorized,read]);
 // One refresh at the expected session expiry, not a polling or reapply loop.
 useEffect(()=>{
  if(!state?.owned||state.remainingMs<=0)return;
  const t=setTimeout(()=>{void read();},state.remainingMs+1500);
  return()=>clearTimeout(t);
 },[state,read]);
 const available=authorized&&!!state&&state.daemon===(selected==='daemon')&&!busy;
 const backendName=selected==='daemon'?'Domain':'Shizuku';
 const allowed=(key:Key)=>available&&!!state?.features[key]?.supported&&!state.features[key].pending&&!state.features[key].external&&!state.features[key].journalError;
 function edit(key:Key,data:Record<string,unknown>){
  if(!allowed(key)||!state)return;
  void execute(()=>native.apply(JSON.stringify({...data,expected:state.values[key]})),'Stored setting readback confirmed. Touch response depends on firmware.');
 }
 async function openPicker(){
  if(!allowed('GAMES')||working.current||!state)return;
  const before=provider.current;
  const existing=new Set(state.games.map(g=>g.pkg));
  working.current=true;setBusy(true);setError('');
  try{
   const list=JSON.parse(await native.installedApps()) as PickApp[];
   if(!Array.isArray(list))throw Error('Invalid app list');
   if(live.current&&provider.current===before&&auth.current){setApps(list.filter(a=>!existing.has(a.packageName)));setPicker(true);}
  }catch(e){if(live.current)setError(errorText(e));}
  finally{working.current=false;if(live.current)setBusy(false);}
 }
 function addGame(app:PickApp){
  setPicker(false);
  showDialog('Add '+app.label+'?','Creates a custom Super Touch preference, initially disabled. OriginOS may ignore apps that are not eligible.',[
   {text:'Cancel',style:'cancel'},{text:'Add',onPress:()=>edit('GAMES',{action:'addGame',pkg:app.packageName})}
  ]);
 }
 function removeGame(pkg:string,label:string){
  showDialog('Remove '+label+'?','Only the QTools-added entry will be removed. Original GameCube entries are kept.',[
   {text:'Cancel',style:'cancel'},{text:'Remove',onPress:()=>edit('GAMES',{action:'removeGame',pkg})}
  ]);
 }
 function restore(key:Key|'all'){
  showDialog('Restore original touch settings?','Only Touch Engine backups are used. External changes will not be overwritten.',[
   {text:'Cancel',style:'cancel'},{text:'Restore',onPress:()=>void execute(()=>native.restore(key),'Original settings restored where ownership was verified.')}
  ]);
 }
 function issue(key:Key){
  const f=state?.features[key];if(!f)return null;
  const message=f.journalError??(f.pending?'Incomplete edit. Review and restore the saved value.':f.external?'Setting changed externally. Original backup retained.':!f.supported?f.reason??'Unsupported setting':null);
  return message?<Copy muted style={{fontSize:12,lineHeight:18}}>{message}</Copy>:null;
 }
 function restoreRow(key:Key){return state?.features[key]?.backup?<Action title="Restore original" disabled={!available||!!state.features[key].journalError} onPress={()=>restore(key)}/>:null;}
 function start(){
  showDialog('Start high-rate session?','A supported mode will be requested for 60 seconds. Close games first. Higher power use is possible. This does not guarantee a higher hardware sampling frequency. If the shell process dies, manual recovery may be needed.',[
   {text:'Cancel',style:'cancel'},{text:'Start',onPress:()=>void execute(()=>native.rate('start'),'High-rate request sent; service state is shown below.')}
  ]);
 }
 function recover(){
  showDialog('Request mode 0?','Use only to recover a Touch Engine session you started. Close all games first. This may override current OEM policy; hardware mode cannot be read back.',[
   {text:'Cancel',style:'cancel'},{text:'Reset',onPress:()=>void execute(()=>native.rate('recover'),'Recovery reset requested and service status checked.')}
  ]);
 }
 const rateSupported=state?.capability===1||state?.capability===2;
 const canStart=available&&rateSupported&&state?.rateStatus==='0'&&!state.ratePending&&!state.owned&&!state.currentGame;
 const canStop=available&&!!state?.owned&&!state.currentGame;
 const canRecover=available&&!!state?.ratePending&&!state.owned&&state.rateBackend===backendName&&state.rateFingerprintMatch&&rateSupported&&state.rateStatus==='1'&&!state.currentGame;
 const profile=state?.values.TUNING?.split(',')??[];
 return <PageScroll>
  <ToolConnection uid={authorized?2000:undefined} daemon={selected==='daemon'} checking={busy&&!state} reason={q.providerStatus?.reason} detail={q.providerStatus?.detail||q.providerStatusError} onRefresh={refresh}/>
  <Action title="Refresh touch settings" icon="refresh" disabled={!authorized||busy} onPress={()=>void read()}/>
  {busy?<Loading text="Reading or applying touch settings…"/>:null}
  <ErrorText text={error}/>
  {notice?<Copy muted>{notice}</Copy>:null}
  <ToolAppPicker visible={picker&&available} apps={apps} title="Add Super Touch game" onClose={()=>setPicker(false)} onPick={addGame}/>
  <Section>Super Touch Control</Section>
  <Surface>
   <Row title="Default for eligible games" subtitle="Applies only when no game-specific choice exists." icon="sliders" tail={<ThemedSwitch accessibilityLabel="Super Touch default" value={state?.values.DEFAULT==='1'} disabled={!allowed('DEFAULT')} onValueChange={enabled=>edit('DEFAULT',{action:'default',enabled})}/>}/>
   {issue('DEFAULT')}{restoreRow('DEFAULT')}<Divider/>
   <Copy muted>Game preferences</Copy>
   {state?.games.length===0?<Copy muted>No configured games. Add an installed app below.</Copy>:null}
   {state?.games.slice(0,gameLimit).map(g=><View key={g.pkg} style={{flexDirection:'row',alignItems:'center',gap:8}}>
    <GameIcon pkg={g.pkg} label={g.label} size={36}/><View style={{flex:1,minWidth:0}}><Copy>{g.label}</Copy><Copy muted style={{fontSize:11}}>{g.pkg}{g.custom?' · Custom':''}</Copy></View>
    <ThemedSwitch accessibilityLabel={'Super Touch for '+g.label} value={g.enabled} disabled={!allowed('GAMES')} onValueChange={enabled=>edit('GAMES',{action:'game',pkg:g.pkg,enabled})}/>
    {g.custom?<Action title="Remove" disabled={!allowed('GAMES')} onPress={()=>removeGame(g.pkg,g.label)}/>:null}
   </View>)}
   {state&&state.games.length>gameLimit?<Action title="Show more games" onPress={()=>setGameLimit(n=>n+20)}/>:null}
   <Action title="Add games" icon="plus" disabled={!allowed('GAMES')} onPress={()=>void openPicker()}/>
   {issue('GAMES')}{restoreRow('GAMES')}
   <Copy muted style={{fontSize:12}}>Game-specific choices override the default. Custom entries are stored preferences; actual Super Touch eligibility is controlled by OriginOS. Reopen the game to let GameCube recalculate its policy.</Copy>
  </Surface>
  <Section>Touch Sampling Rate</Section>
  <Surface>
   <Row title="High-rate session" subtitle="60-second manual request; hardware frequency unverified" icon="sliders"/>
   <Copy>Reported capability: {state?.capability??'Unavailable'}</Copy>
   <Copy>Service status: {state?.rateStatus==='1'?'High-rate requested':state?.rateStatus==='0'?'Inactive':'Unknown'}</Copy>
   {state?.owned?<Copy muted>{state.remainingMs>0?'Session active · automatic reset scheduled':'Recovery required · automatic reset incomplete'}</Copy>:null}
   {state?.ratePending&&state.rateBackend!==backendName?<Copy muted>Return to {state.rateBackend} to recover the previous session.</Copy>:null}
   {state?.ratePending&&!state.rateFingerprintMatch?<Copy muted>Firmware changed. Manual recovery is required.</Copy>:null}
   {state?.currentGame?<Copy muted>Close the reported game before starting or resetting a session.</Copy>:null}
   {state?.rateStatus==='1'&&!state.ratePending&&!state.owned?<Copy muted>Existing OEM or external mode is active; Touch Engine will not reset it.</Copy>:null}
   {state?.rateError?<Copy muted style={{fontSize:12}}>{state.rateError}</Copy>:null}
   <Action title="Start 60-second high-rate session" primary disabled={!canStart} onPress={start}/>
   <Action title="Stop session" disabled={!canStop} onPress={()=>void execute(()=>native.rate('stop'),'Reset requested and service status checked.')}/>
   {state?.ratePending&&!state.owned?<Action title="Recover previous session" disabled={!canRecover} onPress={recover}/>:null}
   <Copy muted style={{fontSize:12}}>OEM policies can override a request. No boot reapply or background command loop.</Copy>
  </Surface>
  <Section>Touch Tuning</Section>
  <Surface>
   {names.map((name,i)=><View key={name} style={{gap:8}}>
    {i>0?<Divider/>:null}<Copy style={{fontWeight:'600'}}>{name}</Copy>
    <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{levels.map((level,n)=><View key={level} style={{flex:1,minWidth:72}}>
     <Action title={levelNames[n]} primary={profile[i+1]===String(level)&&!!state?.features.TUNING.supported} disabled={!allowed('TUNING')} onPress={()=>edit('TUNING',{action:'tune',field:i+1,level})}/>
    </View>)}</View>
   </View>)}
   {issue('TUNING')}{restoreRow('TUNING')}
   <Copy muted style={{fontSize:12}}>Only compatible 1 / 3 / 5 profiles are edited; display selection is preserved. GameCube may overwrite the profile when switching games.</Copy>
  </Surface>
  <Section>Touch Tester</Section>
  <Surface>
   <Copy muted>Works without privileged access. Compare five continuous single-finger swipes before and during a session, at similar temperature, refresh rate and speed.</Copy>
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Baseline" primary={phase==='baseline'} onPress={()=>setPhase('baseline')}/></View><View style={{flex:1}}><Action title="Optimized" primary={phase==='optimized'} onPress={()=>setPhase('optimized')}/></View></View>
   <Tester phase={phase} resetToken={resetToken} style={{height:220,width:'100%'}}/>
   <Action title="Clear measurements" onPress={()=>setResetToken(v=>v+1)}/>
   <Copy muted style={{fontSize:12}}>App-delivered MOVE samples include batched history. They are not panel scan frequency, display Hz, FPS or finger-to-photon latency.</Copy>
  </Surface>
  <Section>Diagnostics &amp; Recovery</Section>
  <Surface>
   <Row title="Touch diagnostics" subtitle={state?.last??'Read device and service capabilities'} onPress={()=>setDiagnostics(v=>!v)}/>
   {diagnostics?<View style={{gap:8}}>
    <Copy muted>Provider: {backendName} · UID {state?.uid??'—'}</Copy>
    <Copy muted>Fingerprint: {state?.fingerprint??'—'}</Copy>
    <Copy muted>Super Touch capability: {state?.superSupport?'Available':state?'Unavailable':'Unknown'}</Copy>
    <Copy muted>Stored touch profile: {state?.values.TUNING??'Absent / unknown'}</Copy>
    <Action title="Read OEM policy" disabled={!available||!state?.vendor} onPress={()=>void execute(()=>native.policy(),'',false,true)}/>
    {policy?<Copy muted style={{fontSize:11}}>{policy}</Copy>:null}
   </View>:null}
   <Action title="Restore all Touch Engine settings" icon="reset" disabled={!available||!keys.some(k=>state?.features[k]?.backup)} onPress={()=>restore('all')}/>
   <Copy muted style={{fontSize:12}}>Settings backups survive app restarts. A forced process kill can prevent session cleanup. Reconnect the original provider, inspect status and use recovery if needed.</Copy>
  </Surface>
 </PageScroll>;
}
