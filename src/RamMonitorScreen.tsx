import React,{useCallback,useMemo,useRef,useState} from 'react';
import {AppState,FlatList,NativeModules,Pressable,RefreshControl,View} from 'react-native';
import {useFocusEffect,useNavigation,useRoute} from '@react-navigation/native';
import type {RouteProp} from '@react-navigation/native';
import type {NativeStackNavigationProp} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Surface,useUI} from './Design';
import {useQ} from './Controller';
import {Chip,errorText,ToolInput,useToolVisible} from './ToolCommon';
import {GameIcon} from './GameIcon';
import {sizeText} from './ToolsModel';
import {ramBytes,ramGroups,sameRamProcesses} from './RamModel';
import type {RamBoost,RamFilter,RamGroup,RamProcess,RamSummary,RamDiagnostics,RamCleanMode,RamCandidate,RamCleanRecord,RamCleanerState} from './RamModel';

import {adaptivePollPeriod,visiblePolling} from './VisiblePolling';
import {dashboardPeriod,qualityStatusPeriod} from './QualityModel';
const native=NativeModules.QToolsRamMonitor as {summary():Promise<string>;processes():Promise<string>;quickBoost(consent:boolean):Promise<string>;scan(mode:RamCleanMode):Promise<string>;clean(pkg:string,mode:RamCleanMode,consent:boolean):Promise<string>;cleanerState():Promise<string>;setProtected(pkg:string,value:boolean):Promise<string>;releaseCache():void};
const filters:RamFilter[]=['All','Apps','System'];
const memoryText=(value:number|null,metric:RamGroup['metric'])=>value===null?'Unavailable':sizeText(value)+(metric?' '+metric:'');
export function RamMonitorPage(){
 useToolVisible('RamMonitor');
 const q=useQ(),{p,tap,showDialog,quality}=useUI(),inset=useSafeAreaInsets(),navigation=useNavigation<NativeStackNavigationProp<Routes>>();
 const route=useRoute<RouteProp<Routes,'RamMonitor'>>();
 const [summary,setSummary]=useState<RamSummary|null>(null),[rows,setRows]=useState<RamProcess[]|null>(null),[summaryError,setSummaryError]=useState(''),[processError,setProcessError]=useState(''),[boostError,setBoostError]=useState(''),[result,setResult]=useState<RamBoost|null>(null),[filter,setFilter]=useState<RamFilter>('All'),[search,setSearch]=useState(''),[expanded,setExpanded]=useState<Set<string>>(new Set()),[working,setWorking]=useState<'read'|'boost'|'scan'|'clean'|'protect'|null>(null);
 const memPeriod=dashboardPeriod(quality.efficiencyMode),processPeriod=qualityStatusPeriod(quality.efficiencyMode);
 const live=useRef(false),generation=useRef(0),summaryGeneration=useRef(0),summaryBusy=useRef(false),task=useRef<'read'|'boost'|'scan'|'clean'|null>(null),confirming=useRef(false);
 const [domainReady,setDomainReady]=useState(false);
 const [diagnostics,setDiagnostics]=useState<RamDiagnostics|null>(null),[provider,setProvider]=useState<'daemon'|'shizuku'|null>(null);
 const [cleaner,setCleaner]=useState<RamCleanerState>({apps:[],protected:[]}),[cleanMode,setCleanMode]=useState<RamCleanMode|null>(null),[candidates,setCandidates]=useState<RamCandidate[]>([]),[selected,setSelected]=useState<string[]>([]),[cleanResults,setCleanResults]=useState<RamCleanRecord[]>([]),[showProtected,setShowProtected]=useState(false),[showProcesses,setShowProcesses]=useState(false),[protectQuery,setProtectQuery]=useState(''),[cleanerError,setCleanerError]=useState('');
 const refreshCleaner=useCallback(async()=>{
  try{const data=JSON.parse(await native.cleanerState()) as RamCleanerState;if(live.current)setCleaner(data);}
  catch(e){if(live.current)setCleanerError(errorText(e));}
 },[]);
 const requested=useRef(false);
 const ready=useRef(false);
 function updateReady(next:boolean){ready.current=next;setDomainReady(next);}
 const allowed=useRef(false);allowed.current=!q.running;
 const monitoring=useRef(q.running);monitoring.current=q.running;
 const previousMonitoring=useRef(q.running);
 const lastRows=useRef<RamProcess[]|null>(null),failures=useRef(0),unchanged=useRef(0);
 const visible=()=>live.current&&AppState.currentState==='active';
 const readSummary=useCallback(async function readMemory():Promise<void>{
  if(!live.current||AppState.currentState!=='active'||summaryBusy.current)return;
  summaryBusy.current=true;const token=summaryGeneration.current;
  try{
   const next=JSON.parse(await native.summary()) as RamSummary;
   if(live.current&&token===summaryGeneration.current){setSummary(old=>old?.totalBytes===next.totalBytes&&old.availableBytes===next.availableBytes?old:next);setSummaryError('');}
  }catch(e){if(live.current&&token===summaryGeneration.current){setSummaryError(errorText(e));}}
  finally{summaryBusy.current=false;if(token!==summaryGeneration.current&&live.current&&AppState.currentState==='active')void readMemory();}
 },[]);
 const readProcesses=useCallback(async function readRows():Promise<void>{
  if(!live.current||AppState.currentState!=='active'||!allowed.current||task.current||confirming.current||requested.current)return;
  const token=generation.current;
  task.current='read';
  try{
   const data=JSON.parse(await native.processes()) as {rows:RamProcess[];diagnostics?:RamDiagnostics;provider?:'daemon'|'shizuku'};
   if(!Array.isArray(data.rows))throw Error('Invalid process response');
   if(live.current&&token===generation.current&&allowed.current){
    setDiagnostics(data.diagnostics??null);setProvider(data.provider??null);
    const same=sameRamProcesses(lastRows.current,data.rows);
    failures.current=0;unchanged.current=same?Math.min(2,unchanged.current+1):0;
    if(!same){lastRows.current=data.rows;setRows(data.rows);}updateReady(true);setProcessError('');
   }
  }catch(e){if(live.current&&token===generation.current){lastRows.current=null;failures.current=Math.min(3,failures.current+1);unchanged.current=0;setRows(null);setDiagnostics(null);setProvider(null);updateReady(false);setProcessError(errorText(e));}}
  finally{task.current=null;if(live.current&&token!==generation.current&&allowed.current&&AppState.currentState==='active'&&!requested.current)void readRows();}
 },[]);
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;summaryGeneration.current++;failures.current=0;unchanged.current=0;setProcessError('');setWorking(task.current==='read'?null:task.current);
  void refreshCleaner();
  const releaseRows=()=>{setCleanMode(null);setCandidates([]);setSelected([]);lastRows.current=null;setRows(null);setDiagnostics(null);setProvider(null);setExpanded(new Set());updateReady(false);native.releaseCache();};
  const memLoop=visiblePolling(readSummary,memPeriod,AppState.currentState==='active');
  const procLoop=visiblePolling(async()=>{
   if(monitoring.current||task.current||confirming.current)return;
   if(allowed.current)await readProcesses();
  },()=>adaptivePollPeriod(processPeriod,failures.current,unchanged.current),AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>{
   generation.current++;summaryGeneration.current++;if(state!=='active')releaseRows();else{failures.current=0;unchanged.current=0;}memLoop.setActive(state==='active');procLoop.setActive(state==='active');
  });
  return()=>{live.current=false;confirming.current=false;generation.current++;summaryGeneration.current++;memLoop.dispose();procLoop.dispose();sub.remove();releaseRows();};
 },[readSummary,readProcesses,memPeriod,processPeriod,refreshCleaner]));
 React.useEffect(()=>{
  if(previousMonitoring.current===q.running)return;
  previousMonitoring.current=q.running;
  generation.current++;lastRows.current=null;unchanged.current=0;setRows(null);setDiagnostics(null);setProvider(null);setExpanded(new Set());setProcessError('');setResult(null);setBoostError('');
  updateReady(false);
  if(!q.running)void readProcesses();
 },[q.running,readProcesses]);
 function refresh(){void readSummary();if(task.current)return;failures.current=0;unchanged.current=0;void readProcesses();}
 async function reserve(kind:'boost'|'scan'|'clean'){
  if(requested.current||!visible()||!allowed.current||!ready.current||(task.current&&task.current!=='read'))return false;
  const token=generation.current;requested.current=true;setWorking(kind);
  try{const deadline=Date.now()+15000;while(task.current==='read'&&Date.now()<deadline&&visible()&&token===generation.current)await new Promise<void>(resolve=>setTimeout(resolve,50));
   if(task.current||!visible()||token!==generation.current||!allowed.current||!ready.current){if(visible())setCleanerError('Memory refresh interrupted. Please try again.');setWorking(null);return false;}
   task.current=kind;return true;
  }finally{requested.current=false;}
 }
 function confirmBoost(){
  if(!visible()||!allowed.current||!ready.current||(task.current&&task.current!=='read')||requested.current||confirming.current)return;
  confirming.current=true;
  showDialog('Quick Boost?','Android will kill eligible cached/background processes across the device. Apps may reload and some background work may be interrupted. No apps will be force-stopped, and reclaimed memory may be temporary.',[{text:'Cancel',style:'cancel',onPress:()=>{confirming.current=false;}},{text:'Boost',onPress:()=>{confirming.current=false;void boost();}}]);
 }
 async function boost(){
  if(!await reserve('boost'))return;
  const token=generation.current;
  setResult(null);setCleanResults([]);setBoostError('');
  try{
   const next=JSON.parse(await native.quickBoost(true)) as RamBoost;
   if(live.current&&token===generation.current)setResult(next);
  }catch(e){if(live.current&&token===generation.current){updateReady(false);setBoostError(errorText(e)+' · Refresh memory before retrying.');}}
  finally{
   task.current=null;
   if(live.current){setWorking(null);void readSummary();void readProcesses();void refreshCleaner();}
  }
 }
 async function scan(mode:RamCleanMode){
  if(!await reserve('scan'))return;
  const token=generation.current;setCleanerError('');setBoostError('');setResult(null);setCleanMode(mode);setCandidates([]);setSelected([]);setCleanResults([]);
  try{
   const data=JSON.parse(await native.scan(mode)) as {rows:RamCandidate[];eligibleCount:number};
   if(!Array.isArray(data.rows))throw Error('Invalid cleaning candidates');
   if(visible()&&token===generation.current){setCandidates(data.rows);setSelected(mode==='smart'?data.rows.slice(0,8).map(r=>r.pkg):[]);}
  }catch(e){if(visible()&&token===generation.current)setCleanerError(errorText(e));}
  finally{task.current=null;if(live.current)setWorking(null);}
 }
 async function updateProtected(pkg:string,value:boolean){
  if(!visible()||requested.current||(task.current&&task.current!=='read'))return;
  requested.current=true;setWorking('protect');
  try{
   const list=JSON.parse(await native.setProtected(pkg,value)) as string[];
   if(live.current){setCleaner(old=>({...old,protected:list}));setSelected(old=>old.filter(p=>p!==pkg));setCandidates(old=>old.filter(r=>r.pkg!==pkg));}
  }catch(e){if(live.current)setCleanerError(errorText(e));}
  finally{requested.current=false;if(live.current)setWorking(null);}
 }
 async function runCleaning(mode:RamCleanMode,packages:string[]){
  if(!packages.length||!await reserve('clean'))return;
  const token=generation.current;setCleanerError('');setCleanResults([]);
  try{
   for(const pkg of packages.slice(0,8)){
    if(!visible()||token!==generation.current||!allowed.current)break;
    const data=JSON.parse(await native.clean(pkg,mode,true)) as RamCleanRecord;
    if(visible()&&token===generation.current)setCleanResults(old=>[...old,{...data,at:Date.now(),mode,pkg}]);
   }
  }catch(e){if(visible()&&token===generation.current)setCleanerError(errorText(e)+' · Outcome may be uncertain. Refresh and rescan before retrying.');}
  finally{task.current=null;if(live.current){setWorking(null);setCleanMode(null);setSelected([]);setCandidates([]);void refreshCleaner();void readSummary();void readProcesses();}}
 }
 function confirmCleaning(){
  if(!cleanMode||!selected.length||(task.current&&task.current!=='read')||requested.current||confirming.current||!visible())return;
  const mode=cleanMode,packages=selected.slice(0,8);
  const names=candidates.filter(r=>packages.includes(r.pkg)).map(r=>r.label).join(', ');
  confirming.current=true;
  showDialog(mode==='deep'?'Deep Boost?':'Smart Boost?',(mode==='deep'?'Force-stop can interrupt notifications, jobs and alarms until an app is relaunched. ':'Only validated cached-empty apps will be targeted. ')+'Each app is checked again before the command. Selected: '+names,[{text:'Cancel',style:'cancel',onPress:()=>{confirming.current=false;}},{text:'Clean',onPress:()=>{confirming.current=false;void runCleaning(mode,packages);}}]);
 }
 // Home and tile navigation initiate only a read-only review; the mutation still requires a second explicit confirmation.
 React.useEffect(()=>{
  if(route.params?.boost&&domainReady&&working===null&&!q.running&&visible()&&!requested.current&&(!task.current||task.current==='read')){
   navigation.setParams({boost:false});void scan('smart');
  }
 },[route.params?.boost,domainReady,working,q.running]);
 const groups=useMemo(()=>ramGroups(rows??[],filter,search),[rows,filter,search]);
 const delta=result?result.afterBytes-result.beforeBytes:0;
 const used=summary?Math.max(0,summary.totalBytes-summary.availableBytes):null;
 const meter=(value:number|null,total:number|null)=>value!==null&&total!==null&&Number.isFinite(value)&&Number.isFinite(total)&&total>0&&value>=0&&value<=total?Math.round(value/total*1000)/10:null;
 const ramPercent=meter(used,summary?.totalBytes??null),swapPercent=meter(diagnostics?.swapUsedKiB??null,diagnostics?.swapTotalKiB??null);
 function toggle(key:string){tap();setExpanded(old=>{const next=new Set(old);if(next.has(key))next.delete(key);else next.add(key);return next;});}
 const renderGroup=({item:g}:{item:RamGroup})=><Surface style={{padding:12,gap:8}}>
  <Pressable accessibilityRole="button" accessibilityState={{expanded:expanded.has(g.key)}} onPress={()=>toggle(g.key)} style={{flexDirection:'row',alignItems:'center',gap:10,minHeight:44}}>
   {g.packageName?<GameIcon pkg={g.packageName} label={g.label} size={40}/>:<Glyph name="cpu" size={30}/>}
   <View style={{flex:1,gap:3}}><Copy style={{fontWeight:'600'}}>{g.label}</Copy><Copy muted style={{fontSize:12}}>{g.packageName??('PID '+g.rows[0].pid)}{g.rows.length>1?' · '+g.rows.length+' processes':''}</Copy></View>
   <Copy style={{fontSize:12,fontWeight:'600'}}>{memoryText(g.bytes,g.metric)}</Copy>
   <Glyph name={expanded.has(g.key)?'down':'next'} size={16}/>
  </Pressable>
  {expanded.has(g.key)?<><Divider/>{g.rows.map(r=>{const mem=ramBytes([r]);return <View key={r.pid} style={{flexDirection:'row',alignItems:'center',gap:8,paddingVertical:6}}><View style={{flex:1,gap:3}}><Copy style={{fontSize:12}}>{r.name}</Copy><Copy muted style={{fontSize:12}}>PID {r.pid} · UID {r.uid??'Unavailable'}</Copy></View><Copy style={{fontSize:12}}>{memoryText(mem.bytes,mem.metric)}</Copy></View>;})}</>:null}
 </Surface>;
 return <FlatList data={showProcesses?groups:[]} keyExtractor={g=>g.key} renderItem={renderGroup} keyboardShouldPersistTaps="handled" contentContainerStyle={{padding:20,gap:10,paddingBottom:28+inset.bottom}}
  refreshControl={<RefreshControl refreshing={task.current==='read'&&rows===null} onRefresh={refresh} tintColor={p.accent}/>}
  ListHeaderComponent={<View style={{gap:16}}>
   <Surface style={{padding:16,gap:9}}>
    <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted>RAM usage</Copy><Copy>{ramPercent===null?'—':ramPercent+'%'}</Copy></View>
    <Copy style={{fontSize:23,fontWeight:'600'}}>{used===null?(summaryError?'Unavailable':'Loading…'):sizeText(used)}{summary?' / '+sizeText(summary.totalBytes):''}</Copy>
    {ramPercent!==null?<View accessibilityLabel={'RAM used '+ramPercent+' percent'} style={{height:10,borderRadius:5,overflow:'hidden',backgroundColor:p.raised}}><View style={{height:10,width:ramPercent+'%' as `${number}%`,backgroundColor:p.accent,borderRadius:5}}/></View>:null}
    <Copy muted>{summary?sizeText(summary.availableBytes)+' available':'Memory unavailable'}</Copy>
    <Divider/>
    <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted>Swap usage</Copy><Copy>{swapPercent===null?'—':swapPercent+'%'}</Copy></View>
    {swapPercent!==null?<View accessibilityLabel={'Swap used '+swapPercent+' percent'} style={{height:8,borderRadius:4,overflow:'hidden',backgroundColor:p.raised}}><View style={{height:8,width:swapPercent+'%' as `${number}%`,backgroundColor:p.accent,borderRadius:4}}/></View>:null}
    <Copy muted>{swapPercent===null?'Unavailable':sizeText(diagnostics!.swapUsedKiB!*1024)+' / '+sizeText(diagnostics!.swapTotalKiB!*1024)}</Copy>
    {diagnostics?.zramPhysicalKiB!=null?<Copy muted style={{fontSize:12}}>ZRAM: {sizeText(diagnostics.zramPhysicalKiB*1024)}</Copy>:null}
   </Surface>
   <ErrorText text={summaryError}/>
   <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}>
    <Copy style={{flex:1,fontSize:13,color:domainReady?p.good:p.muted}}>{domainReady?(provider==='shizuku'?'Shizuku connected':'Domain connected'):q.running?'Paused during FPS monitoring':!processError?'Checking provider…':'Provider unavailable'}</Copy>
    {diagnostics?.factor?<Copy muted style={{fontSize:12}}>Memory {diagnostics.factor.toLowerCase()}</Copy>:null}
   </View>
   {!domainReady?<View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Open Access" onPress={()=>navigation.navigate('PrivilegeProvider')}/></View><View style={{flex:1}}><Action title="Retry" disabled={working!==null||q.running} onPress={refresh}/></View></View>:null}
   <Action primary icon="zap" title={working==='boost'?'Boosting RAM…':'Quick Boost'} disabled={!domainReady||q.running||working!==null} onPress={confirmBoost}/>
   {result?<Surface><Copy style={{fontWeight:'600',color:delta>0?p.good:p.ink}}>{delta>0?'Available RAM increased by '+sizeText(delta):delta<0?'Available RAM decreased by '+sizeText(-delta):'No measured RAM increase'}</Copy><Copy muted style={{fontSize:12}}>Before {sizeText(result.beforeBytes)} · After {sizeText(result.afterBytes)}. Observed change, not a guaranteed amount reclaimed.</Copy></Surface>:null}
   <ErrorText text={boostError}/>
   <View style={{flexDirection:'row',gap:8}}>
    <View style={{flex:1}}><Action title="Smart Boost" icon="zap" disabled={!domainReady||q.running||working!==null} onPress={()=>void scan('smart')}/></View>
    <View style={{flex:1}}><Action title="Deep Boost" disabled={!domainReady||q.running||working!==null} onPress={()=>void scan('deep')}/></View>
   </View>
   {working==='scan'?<Loading text="Checking safe cached applications…"/>:null}
   {cleanMode&&working!=='scan'?<Surface>
    <Copy style={{fontWeight:'600'}}>{cleanMode==='smart'?'Smart Boost':'Deep Boost'} · Select up to 8</Copy>
    <Copy muted style={{fontSize:12}}>Only eligible cached user apps are shown. System apps, protected roles, active services and uncertain identities are excluded.</Copy>
    {!candidates.length?<Copy muted>No eligible cached applications found.</Copy>:null}
    {candidates.map(c=><Pressable key={c.pkg} disabled={working==='clean'} accessibilityRole="checkbox" accessibilityState={{checked:selected.includes(c.pkg)}} onPress={()=>setSelected(old=>old.includes(c.pkg)?old.filter(x=>x!==c.pkg):old.length<8?[...old,c.pkg]:old)} style={{paddingVertical:10,flexDirection:'row',gap:10,alignItems:'center'}}>
     <Glyph name={selected.includes(c.pkg)?'check':'plus'} size={18}/>
     <View style={{flex:1}}><Copy>{c.label}</Copy><Copy muted style={{fontSize:11}}>{c.pkg} · {c.rssKiB==null?'RSS unavailable':sizeText(c.rssKiB*1024)+' RSS'}</Copy></View>
    </Pressable>)}
    <Action primary title={working==='clean'?'Cleaning…':'Review '+selected.length+' selected'} disabled={!selected.length||working!==null} onPress={confirmCleaning}/>
    <Action title="Close selection" disabled={working!==null} onPress={()=>{setCleanMode(null);setCandidates([]);setSelected([]);}}/>
   </Surface>:null}
   {cleanResults.length?<Surface><Copy style={{fontWeight:'600'}}>Cleaning results</Copy>{cleanResults.map((r,i)=><Copy key={i} muted>{r.pkg}: {r.status} · {r.message}{typeof r.beforeBytes==='number'&&typeof r.afterBytes==='number'?' · Available RAM '+sizeText(r.beforeBytes)+' → '+sizeText(r.afterBytes):''}</Copy>)}</Surface>:null}
   <ErrorText text={cleanerError}/>
   <Action title={'Protected apps ('+cleaner.protected.length+')'} icon="check" onPress={()=>{setShowProtected(v=>!v);void refreshCleaner();}}/>
   {showProtected?<Surface>
    <Copy muted style={{fontSize:12}}>Protected apps are excluded from Smart and Deep Boost. Android-managed Quick Boost cannot honor this list.</Copy>
    <ToolInput value={protectQuery} onChangeText={setProtectQuery} placeholder="Search installed apps"/>
    {cleaner.apps.filter(a=>[a.label,a.pkg].join(' ').toLowerCase().includes(protectQuery.toLowerCase())).slice(0,40).map(a=><Pressable key={a.pkg} disabled={working!==null} accessibilityRole="checkbox" accessibilityState={{checked:cleaner.protected.includes(a.pkg)}} onPress={()=>void updateProtected(a.pkg,!cleaner.protected.includes(a.pkg))} style={{flexDirection:'row',alignItems:'center',gap:10,minHeight:44}}>
     <Glyph name={cleaner.protected.includes(a.pkg)?'check':'plus'} size={18}/><View style={{flex:1}}><Copy>{a.label}</Copy><Copy muted style={{fontSize:11}}>{a.pkg}</Copy></View>
    </Pressable>)}
    {cleaner.protected.filter(pkg=>!cleaner.apps.some(a=>a.pkg===pkg)).map(pkg=><Action key={pkg} title={'Remove missing app: '+pkg} disabled={working!==null} onPress={()=>void updateProtected(pkg,false)}/>)}
   </Surface>:null}
   <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Pressable accessibilityRole="button" accessibilityState={{expanded:showProcesses}} onPress={()=>setShowProcesses(v=>!v)}><Copy style={{fontSize:18,fontWeight:'600'}}>Running processes {showProcesses?'▾':'›'}</Copy></Pressable><Pressable accessibilityRole="button" accessibilityLabel="Refresh processes" onPress={refresh} style={{minWidth:48,minHeight:48,alignItems:'center',justifyContent:'center'}}><Glyph name="down" size={20}/></Pressable></View>
   {showProcesses?<><View style={{flexDirection:'row',gap:8}}>{filters.map(f=><Chip key={f} title={f} active={filter===f} onPress={()=>setFilter(f)}/>)}</View>
   <ToolInput value={search} onChangeText={setSearch} placeholder="Search name, package or PID"/>
   <Copy muted style={{fontSize:12}}>PSS preferred · RSS fallback</Copy></>:null}
   {q.running?<Copy muted>Stop FPS monitoring to inspect processes or use Quick Boost.</Copy>:!domainReady&&!processError?<Copy muted>Waiting for an authenticated provider process reading.</Copy>:null}
   <ErrorText text={processError}/>
   {task.current==='read'&&rows===null?<Loading text="Reading processes…"/>:null}
   {showProcesses&&rows!==null?<Copy muted style={{fontSize:12}}>{groups.length} entries · {rows.length} detectable processes · RAM ↓</Copy>:null}
  </View>}
  ListEmptyComponent={showProcesses&&rows!==null?<Copy muted>No matching processes.</Copy>:null}/>;
}
