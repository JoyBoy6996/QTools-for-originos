import React,{useCallback,useMemo,useRef,useState} from 'react';
import {AppState,FlatList,NativeModules,Pressable,RefreshControl,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Surface,useUI,ScreenContext} from './Design';
import {useQ} from './Controller';
import {Chip,errorText,ToolConnection,ToolInput,useToolVisible} from './ToolCommon';
import {GameIcon} from './GameIcon';
import {sizeText} from './ToolsModel';
import {ramBytes,ramGroups,sameRamProcesses} from './RamModel';
import type {RamBoost,RamFilter,RamGroup,RamProcess,RamSummary} from './RamModel';

import {adaptivePollPeriod,visiblePolling} from './VisiblePolling';
import {dashboardPeriod,qualityStatusPeriod} from './QualityModel';
const native=NativeModules.QToolsRamMonitor as {summary():Promise<string>;processes():Promise<string>;quickBoost(consent:boolean):Promise<string>;releaseCache():void};
const filters:RamFilter[]=['All','Apps','System'];
const memoryText=(value:number|null,metric:RamGroup['metric'])=>value===null?'Unavailable':sizeText(value)+(metric?' '+metric:'');
export function RamMonitorPage(){
 useToolVisible('RamMonitor');
 const q=useQ(),{p,tap,showDialog,quality}=useUI(),inset=useSafeAreaInsets();
 const [summary,setSummary]=useState<RamSummary|null>(null),[rows,setRows]=useState<RamProcess[]|null>(null),[summaryError,setSummaryError]=useState(''),[processError,setProcessError]=useState(''),[boostError,setBoostError]=useState(''),[result,setResult]=useState<RamBoost|null>(null),[filter,setFilter]=useState<RamFilter>('All'),[search,setSearch]=useState(''),[expanded,setExpanded]=useState<Set<string>>(new Set()),[working,setWorking]=useState<'read'|'boost'|null>(null);
 const memPeriod=dashboardPeriod(quality.efficiencyMode),processPeriod=qualityStatusPeriod(quality.efficiencyMode);
 const live=useRef(false),generation=useRef(0),summaryGeneration=useRef(0),summaryBusy=useRef(false),task=useRef<'read'|'boost'|null>(null),confirming=useRef(false);
 const selected=q.providerStatus?.provider??q.connection?.provider;
 const authorized=!!q.providerStatus?.connected&&!!q.providerStatus.authorized&&q.providerStatus.provider===selected;
 const provider=useRef(selected);provider.current=selected;
 const allowed=useRef(false);allowed.current=authorized&&!q.running;
 const monitoring=useRef(q.running);monitoring.current=q.running;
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
  if(!live.current||AppState.currentState!=='active'||!allowed.current||task.current||confirming.current)return;
  const token=generation.current,startProvider=provider.current;
  task.current='read';setWorking('read');
  try{
   const data=JSON.parse(await native.processes()) as {rows:RamProcess[]};
   if(!Array.isArray(data.rows))throw Error('Invalid process response');
   if(live.current&&token===generation.current&&provider.current===startProvider&&allowed.current){
    const same=sameRamProcesses(lastRows.current,data.rows);
    failures.current=0;unchanged.current=same?Math.min(2,unchanged.current+1):0;
    if(!same){lastRows.current=data.rows;setRows(data.rows);}setProcessError('');
   }
  }catch(e){if(live.current&&token===generation.current&&provider.current===startProvider){lastRows.current=null;failures.current=Math.min(3,failures.current+1);unchanged.current=0;setRows(null);setProcessError(errorText(e));await q.refreshProviderStatus();}}
  finally{task.current=null;if(live.current){setWorking(null);if(token!==generation.current&&allowed.current&&AppState.currentState==='active')void readRows();}}
 },[q.refreshProviderStatus]);
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;summaryGeneration.current++;failures.current=0;unchanged.current=0;setWorking(task.current);
  const releaseRows=()=>{lastRows.current=null;setRows(null);setExpanded(new Set());native.releaseCache();};
  const memLoop=visiblePolling(readSummary,memPeriod,AppState.currentState==='active');
  const procLoop=visiblePolling(async()=>{
   if(monitoring.current||task.current||confirming.current)return;
   if(allowed.current)await readProcesses();
   else {const ok=await q.refreshProviderStatus();failures.current=ok?0:Math.min(3,failures.current+1);}
  },()=>adaptivePollPeriod(processPeriod,failures.current,unchanged.current),AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>{
   generation.current++;summaryGeneration.current++;if(state!=='active')releaseRows();else{failures.current=0;unchanged.current=0;}memLoop.setActive(state==='active');procLoop.setActive(state==='active');
  });
  return()=>{live.current=false;confirming.current=false;generation.current++;summaryGeneration.current++;memLoop.dispose();procLoop.dispose();sub.remove();releaseRows();};
 },[q.refreshProviderStatus,readSummary,readProcesses,memPeriod,processPeriod]));
 React.useEffect(()=>{
  generation.current++;lastRows.current=null;unchanged.current=0;setRows(null);setExpanded(new Set());setProcessError('');setResult(null);setBoostError('');
  if(authorized&&!q.running)void readProcesses();
 },[selected,authorized,q.running,readProcesses]);
 function refresh(){void readSummary();if(task.current)return;failures.current=0;unchanged.current=0;void q.refreshProviderStatus(true).then(ok=>{if(ok&&visible()&&allowed.current)void readProcesses();});}
 function confirmBoost(){
  if(!visible()||!allowed.current||task.current||confirming.current)return;
  confirming.current=true;
  showDialog('Quick Boost?','Android will kill eligible cached/background processes across the device. Apps may reload and some background work may be interrupted. No apps will be force-stopped, and reclaimed memory may be temporary.',[{text:'Cancel',style:'cancel',onPress:()=>{confirming.current=false;}},{text:'Boost',onPress:()=>{confirming.current=false;void boost();}}]);
 }
 async function boost(){
  if(!visible()||!allowed.current||task.current)return;
  const token=generation.current,startProvider=provider.current;
  task.current='boost';setWorking('boost');setResult(null);setBoostError('');
  try{
   const next=JSON.parse(await native.quickBoost(true)) as RamBoost;
   if(live.current&&token===generation.current&&provider.current===startProvider)setResult(next);
  }catch(e){if(live.current&&token===generation.current&&provider.current===startProvider)setBoostError(errorText(e)+' · Refresh memory before retrying.');}
  finally{
   task.current=null;
   if(live.current){setWorking(null);void readSummary();void readProcesses();}
  }
 }
 const groups=useMemo(()=>ramGroups(rows??[],filter,search),[rows,filter,search]);
 const delta=result?result.afterBytes-result.beforeBytes:0;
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
 return <FlatList data={groups} keyExtractor={g=>g.key} renderItem={renderGroup} keyboardShouldPersistTaps="handled" contentContainerStyle={{padding:20,gap:10,paddingBottom:28+inset.bottom}}
  refreshControl={<RefreshControl refreshing={working==='read'&&rows===null} onRefresh={refresh} tintColor={p.accent}/>}
  ListHeaderComponent={<View style={{gap:16}}>
   <ScreenContext icon="memory">Inspect memory and running processes. Quick Boost affects eligible background processes.</ScreenContext>
   <View style={{flexDirection:'row',gap:10}}>
    <View style={{flex:1}}><Surface><Copy muted>Total RAM</Copy><Copy style={{fontSize:21,fontWeight:'600'}}>{summary?sizeText(summary.totalBytes):summaryError?'Unavailable':'Loading…'}</Copy></Surface></View>
    <View style={{flex:1}}><Surface><Copy muted>Available RAM</Copy><Copy style={{fontSize:21,fontWeight:'600',color:p.good}}>{summary?sizeText(summary.availableBytes):summaryError?'Unavailable':'Loading…'}</Copy></Surface></View>
   </View>
   <ErrorText text={summaryError}/>
   <ToolConnection uid={authorized?2000:undefined} daemon={selected==='daemon'} checking={!q.providerStatus&&!q.providerStatusError} reason={q.providerStatus?.reason} detail={q.providerStatus?.detail||q.providerStatusError} onRefresh={refresh}/>
   <Action primary icon="zap" title={working==='boost'?'Boosting RAM…':'Quick Boost'} disabled={!authorized||q.running||working!==null} onPress={confirmBoost}/>
   {result?<Surface><Copy style={{fontWeight:'600',color:delta>0?p.good:p.ink}}>{delta>0?'Available RAM increased by '+sizeText(delta):delta<0?'Available RAM decreased by '+sizeText(-delta):'No measured RAM increase'}</Copy><Copy muted style={{fontSize:12}}>Before {sizeText(result.beforeBytes)} · After {sizeText(result.afterBytes)}. Observed change, not a guaranteed amount reclaimed.</Copy></Surface>:null}
   <ErrorText text={boostError}/>
   <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy style={{fontSize:18,fontWeight:'600'}}>Running processes</Copy><Pressable accessibilityRole="button" accessibilityLabel="Refresh processes" onPress={refresh} style={{minWidth:48,minHeight:48,alignItems:'center',justifyContent:'center'}}><Glyph name="down" size={20}/></Pressable></View>
   <View style={{flexDirection:'row',gap:8}}>{filters.map(f=><Chip key={f} title={f} active={filter===f} onPress={()=>setFilter(f)}/>)}</View>
   <ToolInput value={search} onChangeText={setSearch} placeholder="Search name, package or PID"/>
   <Copy muted style={{fontSize:12}}>Apps = user-installed; System = system and unmapped processes. PSS preferred, RSS fallback (includes shared pages); order uses the displayed estimate. Firmware may restrict readings.</Copy>
   {q.running?<Copy muted>Stop FPS monitoring to inspect processes or use Quick Boost.</Copy>:!authorized?<Copy muted>{q.providerStatus?'Connect the selected access method for the process list.':'Checking selected access method…'}</Copy>:null}
   <ErrorText text={processError}/>
   {working==='read'&&rows===null?<Loading text="Reading processes…"/>:null}
   {rows!==null?<Copy muted style={{fontSize:12}}>{groups.length} entries · {rows.length} detectable processes · RAM ↓</Copy>:null}
  </View>}
  ListEmptyComponent={rows!==null?<Copy muted>No matching processes.</Copy>:null}/>;
}
