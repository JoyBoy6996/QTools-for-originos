import {diagnosticEvent} from './DiagnosticsClient';
import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,Pressable,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,Glyph,Loading,Row,Section,Surface,useUI} from './Design';
import {useQ} from './Controller';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import {ToolConnection,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';

type Mode='speed-profile'|'speed'|'verify';
type App={pkg:string;label:string};
type Inspection={pkg:string;statuses:{abi:string;filter:string}[];available:boolean};
type State={busy:boolean;current:string;note:string;pending?:{pkg:string;provider:string};result?:{pkg:string;state:string;detail:string}};
const profiles:Mode[]=['speed-profile','speed','verify'];
const labels:Record<Mode,string>={'speed-profile':'Speed Profile',speed:'Speed',verify:'Verify'};
const descriptions:Record<Mode,string>={'speed-profile':'Recommended · Profile-guided optimization.',speed:'Extensive compilation · Higher storage use.',verify:'DEX verification · Minimal optimization.'};
const native=NativeModules.QToolsAppCompiler as {
 inventory():Promise<string>;state():Promise<string>;capabilities():Promise<string>;inspect(pkg:string):Promise<string>;
 start(pkg:string,mode:Mode|'reset',consent:boolean):Promise<string>;cancel():Promise<boolean>;recover():Promise<string>
};
export function AppCompilerPage(){
 useToolVisible('AppCompiler');
 const q=useQ(),{p,tap,showDialog}=useUI();
 const [apps,setApps]=useState<PickApp[]>([]),[picker,setPicker]=useState(false),[selected,setSelected]=useState<PickApp|null>(null),[mode,setMode]=useState<Mode>('speed-profile'),[inspection,setInspection]=useState<Inspection|null>(null);
 const [state,setState]=useState<State>({busy:false,current:'',note:''}),[working,setWorking]=useState<'read'|'apply'|'recover'|null>(null),[error,setError]=useState(''),[notice,setNotice]=useState(''),[technical,setTechnical]=useState(false),[supported,setSupported]=useState(false);
 const provider=q.providerStatus,selectedProvider=provider?.provider??q.connection?.provider,daemon=selectedProvider==='daemon';
 const authorized=!!provider?.connected&&!!provider.authorized&&provider.provider===selectedProvider;
 const live=useRef(false),generation=useRef(0),task=useRef(false),reading=useRef(false),target=useRef<string|null>(null),pendingInspect=useRef<string|null>(null),ready=useRef(authorized),providerRef=useRef(selectedProvider);
 ready.current=authorized;providerRef.current=selectedProvider;
 const visible=()=>live.current&&AppState.currentState==='active';
 const refresh=useCallback(async()=>{if(!visible()||reading.current)return;reading.current=true;try{const next=JSON.parse(await native.state()) as State;if(visible())setState(next);}catch(e){if(visible())setError(errorText(e));}finally{reading.current=false;}},[]);
 const inspect=useCallback(async(pkg:string,clearError=true)=>{
  if(!visible()||!ready.current)return;
  if(task.current){pendingInspect.current=pkg;return;}
  pendingInspect.current=null;
  const token=generation.current,started=providerRef.current;task.current=true;setWorking('read');if(clearError)setError('');setInspection(null);setSupported(false);
  try{
   const cap=JSON.parse(await native.capabilities()) as {supported:boolean;provider:string};
   if(!visible()||token!==generation.current||started!==providerRef.current)return;
   setSupported(cap.supported);
   if(!cap.supported)throw Error('ART commands are unsupported on this firmware.');
   const data=JSON.parse(await native.inspect(pkg)) as Inspection;
   if(visible()&&token===generation.current&&pkg===target.current&&started===providerRef.current){
    setInspection(data);
    const filters=[...new Set(data.statuses.map(s=>s.filter))];
    const actual=filters.length===1?profiles.find(v=>v===filters[0]):undefined;
    setMode(actual??'speed-profile');
   }
  }catch(e){if(visible()&&token===generation.current)setError(errorText(e));}
  finally{task.current=false;setWorking(null);void refresh();}
 },[refresh]);
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;void q.refreshProviderStatus().then(ok=>{if(ok&&target.current&&ready.current&&visible())void inspect(target.current);});void refresh();
  const sub=AppState.addEventListener('change',s=>{if(s==='active'){void q.refreshProviderStatus();void refresh();if(target.current&&ready.current)void inspect(target.current);}else{generation.current++;void native.cancel().catch(()=>{});}});
  return()=>{live.current=false;generation.current++;sub.remove();void native.cancel().catch(()=>{});};
 },[q.refreshProviderStatus,inspect,refresh]));
 React.useEffect(()=>{generation.current++;setInspection(null);setSupported(false);if(authorized&&target.current&&visible())void inspect(target.current);},[authorized,selectedProvider,inspect]);
 React.useEffect(()=>{const pkg=pendingInspect.current;if(working===null&&pkg&&authorized&&pkg===target.current&&visible()&&!task.current)void inspect(pkg,false);},[working,authorized,selectedProvider,inspect]);
 React.useEffect(()=>{if(working!=='apply'&&working!=='recover'&&!state.busy)return;const timer=setInterval(()=>void refresh(),700);return()=>clearInterval(timer);},[working,state.busy,refresh]);
 async function openPicker(){
  if(task.current||state.busy)return;task.current=true;setWorking('read');setError('');
  try{const list=JSON.parse(await native.inventory()) as App[];if(visible()){setApps(list.map(a=>({packageName:a.pkg,label:a.label})));setPicker(true);}}
  catch(e){if(visible())setError(errorText(e));}finally{task.current=false;setWorking(null);}
 }
 function pick(app:PickApp){if(task.current)return;generation.current++;target.current=app.packageName;setSelected(app);setPicker(false);setInspection(null);setNotice('');setError('');setMode('speed-profile');if(ready.current)void inspect(app.packageName);}
 async function perform(chosen:Mode|'reset'){
  const pkg=target.current;if(!pkg||!visible()||!ready.current||task.current||!supported||state.pending)return;
  const token=generation.current;task.current=true;setWorking('apply');setNotice('');setError('');
  try{
   const result=JSON.parse(await native.start(pkg,chosen,true)) as {state:string;detail?:string;after?:Inspection};
   diagnosticEvent('AppCompiler','operation',result.state==='cancelled'?'cancelled':['performed','skipped','reset'].includes(result.state)?'success':result.state==='failed'?'failure':'unverified');
   if(visible()&&token===generation.current){
    const text:Record<string,string>={performed:'Compilation completed.',skipped:'Already optimized.',reset:'Compilation reset.',cancelled:'Compilation cancelled.',failed:'Compilation failed.',unknown:'Outcome unverified. Recover before retrying.'};
    if(result.after?.statuses)setInspection({...result.after,pkg});
    if(['performed','skipped','reset','cancelled'].includes(result.state))setNotice(text[result.state]!);
    else setError(result.detail||text[result.state]||'Outcome unavailable.');
   }
  }catch(e){diagnosticEvent('AppCompiler','operation','failure');if(visible()&&token===generation.current)setError(errorText(e));}
  finally{task.current=false;setWorking(null);void refresh();if(visible()&&token===generation.current&&target.current===pkg&&ready.current)void inspect(pkg,false);}
 }
 async function recover(){
  if(task.current||!authorized)return;task.current=true;setWorking('recover');setError('');
  try{await native.recover();if(visible())setNotice('Recovery reviewed.');}catch(e){if(visible())setError(errorText(e));}
  finally{task.current=false;setWorking(null);void refresh();}
 }
 const busy=working!==null||state.busy,canApply=authorized&&!!selected&&supported&&!!inspection&&!busy&&!state.pending&&!q.running;
 const actual=[...new Set(inspection?.statuses.map(s=>labels[s.filter as Mode]??s.filter)??[])];
 function confirm(chosen:Mode|'reset'){
  if(!canApply)return;
  if(chosen==='speed-profile'||chosen==='verify'){void perform(chosen);return;}
  showDialog(chosen==='reset'?'Reset compilation?':'Apply Speed?',chosen==='reset'?'Clear local ART compilation and profiles. This is not an exact restoration.':'Extensive compilation may take longer and use substantial storage.',[{text:'Cancel',style:'cancel'},{text:chosen==='reset'?'Reset':'Apply',style:chosen==='reset'?'destructive':'default',onPress:()=>void perform(chosen)}]);
 }
 return <PageScroll>
  <ToolConnection uid={authorized?2000:undefined} daemon={daemon} checking={!provider&&!q.providerStatusError} reason={provider?.reason} detail={provider?.detail||q.providerStatusError} onRefresh={()=>{void q.refreshProviderStatus(true).then(ok=>{if(ok&&target.current)void inspect(target.current);});}}/>
  <Surface><Pressable accessibilityRole="button" disabled={busy} onPress={()=>{tap();void openPicker();}} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:50}}>
   {selected?<GameIcon pkg={selected.packageName} label={selected.label} size={48}/>:<Glyph name="package" size={38}/>}
   <View style={{flex:1,minWidth:0,gap:3}}><Copy style={{fontWeight:'600'}}>{selected?.label??'Select an application'}</Copy><Copy muted style={{fontSize:12}}>{selected?.packageName??'Installed user apps'}</Copy></View><Glyph name="next"/>
  </Pressable><Divider/><Row title="Current profile" tail={<Copy style={{color:p.accent}}>{actual.length?actual.join(' / '):'—'}</Copy>}/></Surface>
  <Section>Compilation profile</Section>
  <View style={{flexDirection:'row',gap:6}}>
   {profiles.map(m=><Pressable key={m} accessibilityRole="button" accessibilityState={{selected:mode===m,disabled:!canApply}} disabled={!canApply} onPress={()=>{tap();setMode(m);}} style={{flex:1,minWidth:0,minHeight:48,borderRadius:12,backgroundColor:mode===m?p.raised:p.surface,paddingHorizontal:4,paddingVertical:10,alignItems:'center',justifyContent:'center',opacity:canApply?1:.55}}><Copy style={{fontSize:13,textAlign:'center',fontWeight:'600',color:mode===m?p.accent:p.ink}}>{labels[m]}</Copy></Pressable>)}
  </View>
  <Copy muted style={{fontSize:12}}>{descriptions[mode]}</Copy>
  <Action title="Apply" primary disabled={!canApply} onPress={()=>confirm(mode)}/>
  <Action title="Reset compilation" disabled={!canApply} onPress={()=>confirm('reset')}/>
  {working==='read'?<Loading text="Reading application…"/>:null}
  {working==='apply'||working==='recover'||(state.busy&&!!state.current)?<Surface><Loading text={state.note||'Working…'}/><Action title="Cancel" onPress={()=>void native.cancel()}/></Surface>:null}
  {state.pending&&!busy?<Surface><Copy>Unfinished compilation</Copy><Copy muted>Recover with the original provider. A reboot may be required if the outcome is unknown.</Copy><Action title="Recover" disabled={!authorized||q.running} onPress={()=>void recover()}/></Surface>:null}
  {notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}
  {error?<Surface><Copy style={{color:p.danger}}>Unable to complete or verify the request.</Copy><Row title={technical?'Hide technical details':'Technical details'} onPress={()=>setTechnical(v=>!v)}/>{technical?<Copy style={{fontSize:12}}>{error}</Copy>:null}{selected?<Action title="Refresh profile" disabled={busy||!authorized} onPress={()=>void inspect(selected.packageName)}/>:null}</Surface>:null}
  <ToolAppPicker visible={picker} apps={apps} onClose={()=>setPicker(false)} onPick={pick}/>
 </PageScroll>;
}
