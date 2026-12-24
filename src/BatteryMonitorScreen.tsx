import {diagnosticEvent} from './DiagnosticsClient';
import React,{useEffect,useState,useRef,useCallback} from 'react';
import {AppState,NativeModules,View,Pressable,FlatList,ScrollView,BackHandler,PermissionsAndroid,Platform,StyleSheet} from 'react-native';
import {useIsFocused,useNavigation} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {useUI,Copy,Action,Divider,Glyph,ThemedSwitch,Surface} from './Design';
import {GameIcon} from './GameIcon';
import {visiblePolling} from './VisiblePolling';
import {BatterySnapshot,BatteryHistory,BatterySession,SessionAppRow,appStateRows,appStateDuration,appStateMah,finite,shortDuration} from './BatteryModel';

const native=NativeModules.QToolsBatteryMonitor;
type Page='home'|'history'|'session';
const pct=(x:unknown)=>finite(x)?x+'%':'—';
const stamp=(x:number)=>new Date(x).toLocaleString();
const status=(s:BatterySession)=>(s.state==='active'?'Recording':s.state==='interrupted'?'Incomplete · tracking gap':s.state==='stopped'?'Stopped':s.state==='imported'?'Imported':'Completed')+((s.gapCount??0)>0?' · '+s.gapCount+' '+(s.gapCount===1?'gap':'gaps'):'');
function Summary({body}:{body:string}){
 const {p}=useUI();
 return <View>{body.split('\n').filter(line=>line&&line!=='Current QTools session').map((line,i)=>{
  const colon=line.indexOf(': '),label=colon>=0?line.slice(0,colon):line,value=colon>=0?line.slice(colon+2):'';
  return <View key={i} style={{minHeight:36,paddingVertical:8,borderTopWidth:i?StyleSheet.hairlineWidth:0,borderColor:p.line,flexDirection:'row',alignItems:'center',gap:12}}>
    <Copy muted style={{fontSize:13,flex:1}}>{label}</Copy>
    {value?<Copy style={{fontSize:14,fontVariant:['tabular-nums'],textAlign:'right',maxWidth:'60%'}}>{value}</Copy>:null}
  </View>;
 })}</View>;
}
function LinkRow({label,subtitle,icon,onPress}:{label:string;subtitle:string;icon:string;onPress:()=>void}){
 const {p}=useUI();
 return <Pressable accessibilityRole="button" onPress={onPress} style={{minHeight:64,flexDirection:'row',alignItems:'center',gap:12,paddingVertical:12}}>
   <Glyph name={icon} color={p.muted} size={20}/><View style={{flex:1,gap:4}}><Copy>{label}</Copy><Copy muted style={{fontSize:12}}>{subtitle}</Copy></View><Glyph name="next" size={16} color={p.muted}/>
 </Pressable>;
}
function AppStateDetail({row}:{row:SessionAppRow}){
 const {p}=useUI(),states=appStateRows(row.states);
 const hasData=states.some(s=>s.mah!==null||s.ms!==null);
 return <View style={{paddingBottom:14,paddingTop:4,gap:8}}>
  {hasData?<><View style={{flexDirection:'row',gap:8}}><Copy muted style={{flex:1,fontSize:12}}>Process state</Copy><Copy muted style={{width:76,textAlign:'right',fontSize:12}}>Battery</Copy><Copy muted style={{width:80,textAlign:'right',fontSize:12}}>Time</Copy></View>
   {states.map(s=><View key={s.key} style={{flexDirection:'row',alignItems:'center',gap:8,minHeight:32}}>
    <Copy style={{flex:1,fontSize:13}}>{s.label}</Copy>
    <Copy style={{width:76,textAlign:'right',fontSize:12,fontVariant:['tabular-nums']}}>{appStateMah(s.mah)}</Copy>
    <Copy style={{width:80,textAlign:'right',fontSize:12,fontVariant:['tabular-nums']}}>{appStateDuration(s.ms)}</Copy>
   </View>)}
   {finite(row.states?.otherMah)&&!row.states?.inconsistent?<View style={{flexDirection:'row',gap:8,alignItems:'center',minHeight:32}}><Copy muted style={{flex:1,fontSize:13}}>Other / unattributed</Copy><Copy style={{width:76,textAlign:'right',fontSize:12,fontVariant:['tabular-nums']}}>{appStateMah(row.states?.otherMah)}</Copy><Copy muted style={{width:80,textAlign:'right'}}>—</Copy></View>:null}
  </>:<Copy muted>Process-state breakdown unavailable for this session.</Copy>}
  {row.states?.inconsistent?<Copy muted style={{fontSize:12}}>Android revised its estimates; the battery breakdown does not reconcile with the app total.</Copy>:null}
  <Copy muted style={{fontSize:12}}>Android process-state estimates. Missing values are shown as —. Foreground time is not necessarily screen viewing time.</Copy>
 </View>;
}
function AppUsage({session}:{session:BatterySession}){
 const {p}=useUI(),[expanded,setExpanded]=useState(false),[message,setMessage]=useState(''),[busy,setBusy]=useState(false),[openUid,setOpenUid]=useState<string|null>(null);
 const data=session.appUsage,rows=data?.rows??[];
 useEffect(()=>{setExpanded(false);setOpenUid(null);setMessage('');},[session.id]);
 useEffect(()=>{if(data?.to||data?.reason)setMessage('');},[data?.to,data?.reason]);
 async function refresh(){
  if(busy)return;setBusy(true);setMessage('');
  try{const accepted=await native.refreshSessionUsage(session.id);setMessage(accepted?'Collecting estimates… Results appear shortly.':'Not ready. Wait a minute before refreshing.');}
  catch(_){setMessage('Could not request app usage.');}finally{setBusy(false);}
 }
 return <View style={{gap:12}}>
  <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}><Copy style={{fontSize:16,fontWeight:'500'}}>App battery usage</Copy><Copy muted style={{fontSize:12}}>Estimated</Copy></View>
  {data?.status==='ready'?<>
   <Copy muted style={{fontSize:12}}>{data.final?'Session boundary snapshots':'Partial session snapshot'} · {stamp(data.from??0)} – {stamp(data.to??0)}</Copy>
   <Surface style={{paddingHorizontal:16,paddingVertical:4}}>
    {rows.length===0?<Copy muted style={{paddingVertical:12}}>No positive matched estimates yet.</Copy>:rows.slice(0,expanded?500:8).map((r,i)=><View key={r.uid} style={{borderTopWidth:i?StyleSheet.hairlineWidth:0,borderColor:p.line}}><Pressable accessibilityRole="button" accessibilityLabel={r.label+' process-state breakdown'} accessibilityState={{expanded:openUid===r.uid}} onPress={()=>setOpenUid(v=>v===r.uid?null:r.uid)} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:62,paddingVertical:10}}>
     {r.packageName?<GameIcon pkg={r.packageName} label={r.label} size={36}/>:<View style={{width:36,height:36,borderRadius:9,backgroundColor:p.raised,alignItems:'center',justifyContent:'center'}}><Glyph name="battery" color={p.muted} size={18}/></View>}
     <View style={{flex:1,gap:6}}><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{flex:1}}><Copy>{r.label}</Copy></View><Copy style={{fontVariant:['tabular-nums']}}>{r.share.toFixed(1)}%</Copy></View><View style={{height:4,backgroundColor:p.line,borderRadius:2}}><View style={{height:4,borderRadius:2,backgroundColor:p.accent,width:`${Math.max(0,Math.min(100,r.share))}%`}}/></View><Copy muted style={{fontSize:12}}>{Number(r.mah.toPrecision(3))} mAh</Copy></View>
     <View style={{transform:[{rotate:openUid===r.uid?'90deg':'0deg'}]}}><Glyph name="next" size={16} color={p.muted}/></View>
    </Pressable>{openUid===r.uid?<AppStateDetail row={r}/>:null}</View>)}
    {rows.length>8?<Action title={expanded?'Show less':'View all apps'} onPress={()=>setExpanded(v=>!v)}/>:null}
   </Surface>
   <Copy muted style={{fontSize:12}}>Share of positive matched UID estimates, not battery percentage. {data.revised??0} recalculated and {data.unmatched??0} unmatched entries excluded. Values may not equal device discharge.</Copy>
  </>:<Copy muted>{data?.reason||(session.state==='active'?'Refresh app usage to collect an accounting snapshot.':'No app usage recorded for this session.')}</Copy>}
  {session.canRefreshUsage?<Action title="Refresh app usage" disabled={busy} onPress={()=>void refresh()}/>:null}
  {message?<Copy muted style={{fontSize:12}}>{message}</Copy>:null}
 </View>;
}
export function BatteryMonitorPage(){
 const {p}=useUI(),insets=useSafeAreaInsets(),focused=useIsFocused(),navigation=useNavigation();
 const [foreground,setForeground]=useState(AppState.currentState==='active'),[page,setPage]=useState<Page>('home'),[charging,setCharging]=useState(false),[selected,setSelected]=useState<string|null>(null);
 const [snapshot,setSnapshot]=useState<BatterySnapshot|null>(null),[history,setHistory]=useState<BatteryHistory|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[revision,setRevision]=useState(0);
 const changing=useRef(false),flight=useRef(false),active=focused&&foreground;
 const enabled=snapshot?.options.mode==='continuous';
 const back=useCallback(()=>{setError('');setHistory(null);setPage(v=>v==='session'?'history':'home');},[]);
 useEffect(()=>{const sub=AppState.addEventListener('change',s=>setForeground(s==='active'));return()=>sub.remove();},[]);
 useEffect(()=>{navigation.setOptions({title:page==='home'?'Battery Monitor':page==='session'?'Session details':charging?'Charging history':'Discharge history',headerLeft:page==='home'?undefined:()=> <Pressable accessibilityLabel="Back" accessibilityRole="button" onPress={back} style={{minWidth:48,minHeight:48,justifyContent:'center'}}><Glyph name="back" color={p.ink}/></Pressable>});},[navigation,page,charging,back,p.ink]);
 useEffect(()=>{if(!focused||page==='home')return;const sub=BackHandler.addEventListener('hardwareBackPress',()=>{back();return true;});return()=>sub.remove();},[focused,page,back]);
 useEffect(()=>{
  if(!active)return;
  let live=true;
  void native.visible(true).catch(()=>{if(live)setError('Could not open battery tracking');});
  return()=>{live=false;void native.visible(false).catch(()=>{});};
 },[active]);
 useEffect(()=>{
  if(!active)return;
  let live=true;
  const loop=visiblePolling(async()=>{
    if(flight.current||changing.current)return;
    flight.current=true;
    try{
      if(page==='home'){const next=JSON.parse(await native.snapshot()) as BatterySnapshot;if(live)setSnapshot(next);}
      else {const next=JSON.parse(await native.history(charging,page==='session'?selected:null)) as BatteryHistory;if(live)setHistory(next);}
    }catch(_){if(live)setError('Could not read battery data. Try again.');}
    finally{flight.current=false;}
  },page==='home'?5000:15000,true);
  return()=>{live=false;loop.dispose();};
 },[active,page,charging,selected,revision]);
 async function toggle(next:boolean){
  if(changing.current)return;changing.current=true;setBusy(true);setError('');
  try{
    if(next&&Platform.OS==='android'&&Number(Platform.Version)>=33){
      const permission=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);
      if(permission!==PermissionsAndroid.RESULTS.GRANTED){setError('Allow QTools notifications in Android settings to start monitoring.');return;}
    }
    const result=JSON.parse(await native.configure(JSON.stringify({mode:next?'continuous':'off'}))) as BatterySnapshot;
    diagnosticEvent('BatteryMonitor','operation','success');
    setSnapshot(result);
  }catch(_){diagnosticEvent('BatteryMonitor','operation','failure');setError('Could not change monitoring. Reopen the app and try again.');}
  finally{changing.current=false;setBusy(false);setRevision(v=>v+1);}
 }
 function openHistory(value:boolean){setCharging(value);setSelected(null);setHistory(null);setError('');setPage('history');}
 const padding={padding:16,paddingBottom:Math.max(insets.bottom,16)+16};
 if(page==='history')return <FlatList data={history?.sessions??[]} keyExtractor={s=>s.id} contentContainerStyle={padding}
   ListHeaderComponent={<View style={{gap:8,marginBottom:12}}><Copy muted>Recorded sessions · latest 50 days</Copy>{error?<Copy style={{color:p.danger}}>{error}</Copy>:null}</View>}
   ListEmptyComponent={<Copy muted>{history?'No sessions recorded yet':'Loading sessions…'}</Copy>}
   renderItem={({item:s,index})=><View>
    {index===0||new Date(history!.sessions[index-1].startWall).toDateString()!==new Date(s.startWall).toDateString()?<Copy muted style={{fontSize:12,paddingTop:16,paddingBottom:8}}>{new Date(s.startWall).toLocaleDateString(undefined,{weekday:'short',month:'short',day:'numeric'})}</Copy>:null}
    <Pressable accessibilityRole="button" onPress={()=>{setSelected(s.id);setHistory(null);setPage('session');}} style={{minHeight:64,paddingVertical:12,flexDirection:'row',alignItems:'center',gap:12}}>
     <View style={{flex:1,gap:4}}><Copy style={{fontSize:16,fontVariant:['tabular-nums']}}>{pct(s.startPct)} → {pct(s.endPct)}</Copy><Copy muted style={{fontSize:12}}>{new Date(s.startWall).toLocaleTimeString(undefined,{hour:'2-digit',minute:'2-digit'})} · {status(s)}</Copy></View>
     <Copy muted style={{fontVariant:['tabular-nums']}}>{shortDuration(s.onMs+s.offMs)}</Copy><Glyph name="next" size={16} color={p.muted}/>
    </Pressable><Divider/>
   </View>}/>;
 if(page==='session'){
   const s=history&&history.selected&&history.selected.id===selected?history.selected:null;
   return <ScrollView contentContainerStyle={{...padding,gap:16}}>
    {s?<><Surface style={{padding:20,gap:12}}><Copy muted>{charging?'Charging session':'Discharge session'}</Copy><Copy style={{fontSize:32,color:p.accent,fontWeight:'500',fontVariant:['tabular-nums']}}>{pct(s.startPct)} → {pct(s.endPct)}</Copy><Copy muted style={{fontSize:12}}>{stamp(s.startWall)} · {status(s)}</Copy><Divider/><Summary body={s.summary??'Session statistics unavailable'}/></Surface>
     {!charging?<AppUsage key={s.id} session={s}/>:null}
     {s.state==='interrupted'||(s.gapCount??0)>0?<View style={{gap:4}}><Copy muted>Only recorded intervals are included. Unobserved time is not estimated.</Copy>{s.gapReason?<Copy muted style={{fontSize:12}}>Last interruption: {s.gapReason}</Copy>:null}{!charging&&(s.gapCount??0)>0?<Copy muted style={{fontSize:12}}>App usage uses Android accounting snapshots for the displayed time range; it may include tracking gaps.</Copy>:null}</View>:null}
     <Copy muted style={{fontSize:12}}>Drain is an observed battery-level rate, not a precise power measurement. Screen time is device interactive time.</Copy>
    </>:<Copy muted>{error||(history?'Session no longer available':'Loading session…')}</Copy>}
   </ScrollView>;
 }
 return <ScrollView contentContainerStyle={{...padding,gap:20}}>
  <View style={{flexDirection:'row',alignItems:'center',minHeight:64,gap:16}}>
   <View style={{flex:1,gap:4}}><Copy style={{fontSize:16,fontWeight:'500'}}>Battery monitoring</Copy><Copy muted style={{fontSize:12}}>Record in the background with a live notification</Copy></View>
   <ThemedSwitch value={enabled} onValueChange={v=>void toggle(v)} disabled={busy||snapshot===null} accessibilityLabel="Battery monitoring"/>
  </View>
  {error?<Copy style={{color:p.danger}}>{error}</Copy>:null}
  {enabled&&!snapshot?.tracking?<Surface style={{padding:16,gap:12}}><Copy>{snapshot?.error||'Monitoring is not recording yet'}</Copy><Action title="Resume monitoring" onPress={()=>void toggle(true)} disabled={busy}/></Surface>:null}
  {enabled&&snapshot?.notificationsAllowed===false?<Copy muted>Notifications are blocked. Allow them in Android settings.</Copy>:null}
  <Surface style={{padding:20,gap:12}}>
   <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:12}}><Copy muted>{snapshot?.live.batteryStatus??'Battery'}</Copy><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{height:8,width:8,borderRadius:4,backgroundColor:snapshot?.tracking?p.accent:p.muted}}/><Copy muted style={{fontSize:12}}>{snapshot?.tracking?'Recording':enabled?'Starting':'Off'}</Copy></View></View>
   <Copy style={{fontSize:40,fontWeight:'500',color:p.accent,fontVariant:['tabular-nums']}}>{pct(snapshot?.live.batteryPercent)}</Copy>
   {snapshot?.tracking&&snapshot.notice?<><Copy muted style={{fontSize:13}}>{snapshot.notice.title.split(' · ').slice(1).filter(v=>v!==snapshot.live.batteryStatus).join(' · ')}</Copy><Divider/><Summary body={snapshot.notice.body}/></>:<Copy muted>{enabled?'Waiting for a valid sample':'Enable monitoring to start a battery session'}</Copy>}
  </Surface>
  <View style={{gap:4}}><Copy style={{fontSize:16,fontWeight:'500'}}>Battery sessions</Copy><LinkRow label="Discharge history" subtitle="Screen time, drain and sleep" icon="clock" onPress={()=>openHistory(false)}/><Divider/><LinkRow label="Charging history" subtitle="Battery gained and connected time" icon="zap" onPress={()=>openHistory(true)}/></View>
  <Copy muted style={{fontSize:12}}>History is retained for up to 50 days. Drain uses reported battery-level changes; small changes may not be measurable yet.</Copy>
 </ScrollView>;
}
