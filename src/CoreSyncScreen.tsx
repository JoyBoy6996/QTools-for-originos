import {diagnosticEvent} from './DiagnosticsClient';
import React,{useCallback,useEffect,useMemo,useRef,useState} from 'react';
import {Animated,AppState,NativeModules,PanResponder,View,useWindowDimensions} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,Divider,ErrorText,Glyph,Section,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {RangeSlider} from './RangeSlider';
import {SegmentedPill} from './SegmentedPill';
import {ToolConnection,ToolIcon,errorText,useToolVisible} from './ToolCommon';
import {useQ} from './Controller';
import {canStartCore,canStopCore,coreMHz,coreProfiles,coreColors,coreTime,decodeCore,defaultCoreDuration,durationFromPercent,percentFromDuration,swipeComplete,type CoreHistory,type CoreProfile,type CoreState,type CoreResource} from './CoreSyncModel';
// Hermes provides this monotonic clock; RN 0.79's ambient types omit it.
declare const performance: {now():number};
const native=NativeModules.QToolsCoreSync;
const notes=[
 'Higher FPS or better performance is not guaranteed.',
 'Use an external phone cooler, especially for High or longer sessions. Stop if the device becomes unusually hot.',
 'CoreSync can increase power consumption and heat. It does not stop automatically based on temperature; native thermal and frequency protections remain in control.',
 'If release or expiry is uncertain, do not start another session. Reconnect the original provider or restart the device.'
];
function SwipeControl({title,stop,disabled,onSubmit,onDrag}:{title:string;stop:boolean;disabled:boolean;onSubmit:()=>void;onDrag:(v:boolean)=>void}){
 const {p,tap,showDialog}=useUI();
 const x=useRef(new Animated.Value(0)).current;
 const travel=useRef(0);
 const latest=useRef({disabled,onSubmit,onDrag,stop,title});latest.current={disabled,onSubmit,onDrag,stop,title};
 const dragging=useRef(false);
 const reset=useCallback(()=>{dragging.current=false;x.setValue(0);latest.current.onDrag(false);},[x]);
 useEffect(()=>{if(disabled&&dragging.current)reset();},[disabled,reset]);
 useEffect(()=>()=>{x.stopAnimation();if(dragging.current)latest.current.onDrag(false);},[x]);
 const pan=useMemo(()=>PanResponder.create({
  onStartShouldSetPanResponder:()=>!latest.current.disabled&&travel.current>=48,
  onMoveShouldSetPanResponder:(_,g)=>!latest.current.disabled&&g.dx>4&&Math.abs(g.dx)>Math.abs(g.dy),
  onPanResponderGrant:()=>{dragging.current=true;latest.current.onDrag(true);x.setValue(0);},
  onPanResponderMove:(_,g)=>{if(dragging.current&&!latest.current.disabled)x.setValue(Math.max(0,Math.min(travel.current,g.dx)));},
  onPanResponderRelease:(_,g)=>{const done=dragging.current&&!latest.current.disabled&&swipeComplete(g.dx,g.dy,travel.current);reset();if(done){tap();latest.current.onSubmit();}},
  onPanResponderTerminate:reset,onPanResponderTerminationRequest:()=>true
 }),[reset,tap,x]);
 const color=stop?p.danger:p.accent;
 return <View accessible accessibilityRole="button" accessibilityLabel={title} accessibilityState={{disabled}} accessibilityActions={[{name:'activate'}]}
  onAccessibilityAction={e=>{if(e.nativeEvent.actionName==='activate'&&!disabled)showDialog(stop?'Stop CoreSync?':'Activate CoreSync?',stop?'Release the current performance request.':'Start the selected profile and duration.',[{text:'Cancel',style:'cancel'},{text:stop?'Stop':'Activate',onPress:()=>latest.current.disabled?undefined:latest.current.onSubmit()}]);}}
  onLayout={e=>{if(dragging.current)reset();travel.current=Math.max(0,e.nativeEvent.layout.width-60);}}
  style={{minHeight:60,borderRadius:999,backgroundColor:color+'20',justifyContent:'center',overflow:'hidden',opacity:disabled ? .45 : 1}}>
  <Copy style={{fontWeight:'600',color,textAlign:'center',marginLeft:54,marginRight:12}}>{title}</Copy>
  <Animated.View {...pan.panHandlers} style={{position:'absolute',left:5,width:50,height:50,borderRadius:25,alignItems:'center',justifyContent:'center',backgroundColor:color,transform:[{translateX:x}]}}>
   <Glyph name="doubleRight" size={25} color={stop?(p.light?'#FFFFFF':'#141414'):p.onAccent}/>
  </Animated.View>
 </View>;
}
function Frequencies({targets,resources,discovered}:{targets?:number[];resources?:CoreResource[];discovered?:CoreResource[]}){
 const {p}=useUI(),{width,fontScale}=useWindowDimensions();
 const single=width/fontScale<300;
 const values=new Map((resources??[]).map((r,i)=>[r.id,targets?.[i]]));
 const rows=discovered?.length?discovered:resources??[];
 const cpu=rows.filter(r=>r.cpu),memory=rows.filter(r=>!r.cpu);
 const groups=Array.from({length:Math.ceil(cpu.length/2)},(_,i)=>cpu.slice(i*2,i*2+2));
 return <>
  {cpu.length?<Section>CPU frequency</Section>:null}
  {groups.map((group,i)=><View key={i} style={{flexDirection:single?'column':'row',gap:10}}>
   {group.map((r,k)=>{const index=i*2+k,shade=coreColors[index===cpu.length-1?3:index%3],color=p.light?shade.light:shade.color;return <Surface key={r.id} style={{flex:single?undefined:1,gap:6,padding:15}}>
    <View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:8,height:8,borderRadius:4,backgroundColor:color}}/><Copy muted style={{fontSize:13,flexShrink:1}}>{r.name}</Copy></View>
    <Copy style={{fontWeight:'600',fontSize:22,color,fontVariant:['tabular-nums']}}>{coreMHz(values.get(r.id))}</Copy>
    {values.has(r.id)?null:<Copy muted style={{fontSize:12}}>Not verified</Copy>}
   </Surface>;})}
  </View>)}
  {memory.length?<><Section>Memory frequency</Section>
  <Surface>{memory.map((r,i)=><React.Fragment key={r.id}>{i>0?<Divider/>:null}<View style={{flexDirection:'row',alignItems:'center',gap:12}}><Copy muted style={{flex:1}}>{r.name}</Copy><Copy style={{fontVariant:['tabular-nums'],fontWeight:'500'}}>{values.has(r.id)?coreMHz(values.get(r.id)):'Not verified'}</Copy></View></React.Fragment>)}</Surface></>:null}
  {rows.length?<Copy muted style={{fontSize:12}}>Requested frequency floors, not live clock speeds. Actual values may differ.</Copy>:null}
 </>;
}
function useCoreConnection(){
 const q=useQ();
 const selected=q.providerStatus?.provider??q.connection?.provider;
 const authorized=!!q.providerStatus?.connected&&!!q.providerStatus?.authorized&&q.providerStatus.provider===selected;
 return {q,selected,authorized};
}
export function CoreSyncPage(){
 useToolVisible('CoreSync');
 const {q,selected,authorized}=useCoreConnection(),{p,showDialog}=useUI();
 const [profile,setProfile]=useState<CoreProfile>('Medium'),[minutes,setMinutes]=useState(defaultCoreDuration);
 const [state,setState]=useState<CoreState|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[drag,setDrag]=useState(false);
 const [remaining,setRemaining]=useState(0);
 const live=useRef(false),working=useRef(false),dragging=useRef(false),lastRead=useRef(0),anchor=useRef({ms:0,at:0});
 const onDrag=useCallback((v:boolean)=>{dragging.current=v;setDrag(v);},[]);
 const current=useRef({profile,minutes,state,authorized,selected});current.current={profile,minutes,state,authorized,selected};
 const execute=useCallback(async(action:'status'|'start'|'stop'|'test')=>{
  if(working.current||!live.current||AppState.currentState!=='active'||!current.current.authorized)return;
  const snapshot=current.current;
  working.current=true;
  if(action!=='status'||!snapshot.state)setBusy(true);
  setError('');
  try{
   const raw=action==='start'?await native.start(snapshot.profile,snapshot.minutes):action==='stop'?await native.stop(snapshot.state?.sessionId):action==='test'?await native.checkCompatibility(snapshot.profile):await native.status(snapshot.profile);
   const next=decodeCore(raw);
   if(action!=='status')diagnosticEvent('CoreSync','operation',action==='start'?(next.state==='active'?'success':'unverified'):action==='stop'?(next.state==='idle'?'success':'unverified'):next.supported?'success':'unverified');
   if(live.current&&current.current.selected===snapshot.selected&&next.provider===(snapshot.selected==='daemon'?'Domain':'Shizuku')){
    anchor.current={ms:next.remainingMs??0,at:performance.now()};setRemaining(anchor.current.ms);
    setState(next);lastRead.current=performance.now();
   }
  }catch(e){if(action!=='status')diagnosticEvent('CoreSync','operation','failure');if(live.current&&current.current.selected===snapshot.selected){setState(null);setError(errorText(e));lastRead.current=performance.now();}}
  finally{working.current=false;if(live.current)setBusy(false);}
 },[]);
 const read=useCallback(()=>void execute('status'),[execute]);
 const refresh=useCallback(()=>{void q.refreshProviderStatus(true).then(()=>read());},[q.refreshProviderStatus,read]);
 useFocusEffect(useCallback(()=>{
  live.current=true;void q.refreshProviderStatus();read();
  const sub=AppState.addEventListener('change',s=>{if(s==='active'){setState(null);refresh();}else onDrag(false);});
  const timer=setInterval(()=>{
   if(!live.current||AppState.currentState!=='active')return;
   const c=current.current,at=performance.now();
   if(c.state?.state&&c.state.state!=='idle')setRemaining(Math.max(0,anchor.current.ms-(at-anchor.current.at)));
   const needsRead=!c.state||(c.state.state==='idle'&&c.state.profile!==c.profile&&c.state.supported);
   if(c.authorized&&!dragging.current&&((needsRead&&at-lastRead.current>=10000)||(c.state&&c.state.state!=='idle'&&at-lastRead.current>=10000)))read();
  },1000);
  return()=>{live.current=false;sub.remove();clearInterval(timer);onDrag(false);};
 },[q.refreshProviderStatus,read,refresh,onDrag]));
 useEffect(()=>{setState(null);lastRead.current=0;if(authorized&&live.current)read();},[selected,authorized,read]);
 useEffect(()=>{if(authorized&&live.current&&(!current.current.state||current.current.state.state==='idle'))read();},[profile,authorized,read]);
 const matching=!!state&&state.provider===(selected==='daemon'?'Domain':'Shizuku');
 const usable=authorized&&matching&&!busy;
 const active=matching&&state?.state==='active';
 const session=matching&&state?.state!=='idle'&&!!state;
 const idle=matching&&state?.state==='idle';
 const label=!matching?'Unverified':state?.state==='idle'?(busy?'Checking…':state.compatibility==='recovery'?'Recovery required':state.supported?(state.compatibility==='partial'?'Inactive · Partial support':'Inactive'):state.compatibility==='unchecked'?'Check compatibility':state.compatibility==='inconclusive'?'Inconclusive':'Unsupported'):state?.state==='active'?'Active':state?.state==='pending'?'Activating':state?.state==='stopping'?'Stopping':state?.state==='verifying'?'Verifying expiry':'Recovery required';
 const color=active?p.good:idle?p.danger:p.warning;
 const targets=matching&&(session||state?.profile===profile)?state?.targets:undefined;
 const start=()=>{const c=current.current;if(c.authorized&&canStartCore(c.state,c.profile,c.minutes))void execute('start');};
 const stop=()=>{const c=current.current;if(c.authorized&&canStopCore(c.state)&&anchor.current.ms-(performance.now()-anchor.current.at)>10000)void execute('stop');};
 return <PageScroll scrollEnabled={!drag}>
  {!authorized||!matching?<ToolConnection uid={matching?2000:undefined} daemon={selected==='daemon'} checking={busy} onRefresh={refresh}/>:null}
  <Surface>
   <View style={{flexDirection:'row',alignItems:'center',gap:8}}>
    <View style={{width:9,height:9,borderRadius:5,backgroundColor:color}}/><Copy style={{color,fontWeight:'600',fontSize:18,flex:1}}>{label}</Copy>
    {session?<Copy style={{color:p.accent,fontWeight:'600'}}>{state?.profile}</Copy>:null}
   </View>
   {session?<>
    <Copy style={{textAlign:'center',color,fontSize:36,fontVariant:['tabular-nums']}}>{coreTime(remaining)}</Copy>
    <Copy muted style={{textAlign:'center',fontSize:13}}>Remaining time</Copy>
    <View style={{height:5,borderRadius:5,backgroundColor:p.line,overflow:'hidden'}}><View style={{height:5,backgroundColor:color,width:(Math.max(0,Math.min(100,remaining/Math.max(1,(state?.minutes??1)*60000)*100))+'%') as `${number}%`}}/></View>
    <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted style={{fontSize:12}}>{coreTime(Math.max(0,(state?.minutes??0)*60000-remaining))} elapsed</Copy><Copy muted style={{fontSize:12}}>{state?.minutes} min</Copy></View>
   </>:<>
    <SegmentedPill items={coreProfiles} selected={profile} onSelect={setProfile} disabled={!usable||!state?.supported}/>
    <RangeSlider label="Duration" value={percentFromDuration(minutes)} onCommit={v=>setMinutes(durationFromPercent(v))} formatValue={v=>durationFromPercent(v)+' min'} disabled={!usable||!state?.supported} onDrag={onDrag}/>
    <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted style={{fontSize:12}}>10 min</Copy><Copy muted style={{fontSize:12}}>90 min</Copy></View>
   </>}
   {idle&&state?.canTest?<Action title={busy?'Checking compatibility…':state.supported?'Recheck compatibility':'Check compatibility'} disabled={busy||!usable} onPress={()=>showDialog('Check compatibility?','CoreSync will request a modest performance lock for 10 seconds, then verify native expiry. Keep the phone idle and cool. Only verified resources are enabled.',[{text:'Cancel',style:'cancel'},{text:'Check',onPress:()=>void execute('test')}])}/>:null}
   {state?.message?<Copy muted style={{fontSize:13}}>{state.message}</Copy>:null}
   {session&&state?.ownerProvider!==state?.provider?<Copy style={{color:p.warning}}>Reconnect {state?.ownerProvider} to stop this session.</Copy>:null}
   {error?<><ErrorText text={error}/><Action title="Retry status" disabled={busy} onPress={refresh}/></>:null}
  </Surface>
  <Frequencies targets={targets} resources={matching?state?.resources:undefined} discovered={matching?state?.discovered:undefined}/>
  <SwipeControl title={busy?'Please wait…':session?'Slide to stop':'Slide to activate'} stop={session} disabled={!usable||busy||(session?!canStopCore(state)||remaining<=10000:!canStartCore(state,profile,minutes))} onSubmit={session?stop:start} onDrag={onDrag}/>
  <Section>Notes</Section>
  <Surface>{notes.map(s=><View key={s} style={{flexDirection:'row',gap:8,alignItems:'flex-start'}}><Copy muted>•</Copy><Copy muted style={{flex:1,fontSize:13,lineHeight:20}}>{s}</Copy></View>)}</Surface>
 </PageScroll>;
}
export function CoreSyncHistoryPage({navigation}:NativeStackScreenProps<Routes,'CoreSyncHistory'>){
 useToolVisible('CoreSyncHistory');
 const {q,authorized,selected}=useCoreConnection(),{p,showDialog}=useUI();
 const [history,setHistory]=useState<CoreHistory[]>([]),[cached,setCached]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const live=useRef(false),working=useRef(false),auth=useRef(authorized);auth.current=authorized;
 const read=useCallback(async(clear=false)=>{
  if(working.current||!live.current)return;
  working.current=true;setBusy(true);setError('');
  try{
   if(!clear){try{const local=JSON.parse(await native.cachedHistory());if(live.current&&Array.isArray(local.history)){setHistory(local.history);setCached(true);}}catch{}}
   if(auth.current&&AppState.currentState==='active'){
    const next=decodeCore(clear?await native.clearHistory():await native.status('Medium'));
    if(live.current){setHistory(next.history);setCached(false);}
   }else if(clear)throw Error('Connect the original access provider before clearing history.');
  }catch(e){if(live.current)setError(errorText(e));}
  finally{working.current=false;if(live.current)setBusy(false);}
 },[]);
 useFocusEffect(useCallback(()=>{live.current=true;void q.refreshProviderStatus();void read();const sub=AppState.addEventListener('change',s=>{if(s==='active')void read();});return()=>{live.current=false;sub.remove();};},[q.refreshProviderStatus,read]));
 useEffect(()=>{if(authorized&&live.current)void read();},[authorized,selected,read]);
 useEffect(()=>{navigation.setOptions({headerRight:()=> <ToolIcon icon="trash" label="Clear CoreSync history" disabled={busy||!authorized||history.length===0} onPress={()=>showDialog('Clear history?','Past sessions will be deleted. Your current session, if any, is preserved.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>void read(true)}])}/>});},[navigation,busy,authorized,history.length,showDialog,read]);
 return <PageScroll>
  {cached?<Copy muted style={{fontSize:13}}>Last saved history. Reconnect access to refresh session details.</Copy>:null}
  {error?<ErrorText text={error}/>:null}
  <Action title={busy?'Refreshing…':'Refresh history'} disabled={busy} icon="refresh" onPress={()=>void read()}/>
  {!history.length?<Surface><Copy muted>No CoreSync sessions yet.</Copy></Surface>:null}
  {history.map((row,index)=><React.Fragment key={row.id}>
   {(index===0||new Date(row.startedAt).toDateString()!==new Date(history[index-1].startedAt).toDateString())?<Section>{new Date(row.startedAt).toLocaleDateString(undefined,{year:'numeric',month:'long',day:'numeric'})}</Section>:null}
   <Surface>
    <View style={{flexDirection:'row',alignItems:'center',gap:8}}><Copy style={{fontSize:18,fontWeight:'600',flex:1,color:row.profile==='High'?p.danger:row.profile==='Low'?p.good:p.accent}}>{row.profile}</Copy><Copy style={{color:['Active','Expired','Stopped'].includes(row.status)?p.good:p.warning,fontWeight:'500'}}>{row.status}</Copy></View>
    <Divider/>
    {[['Started',new Date(row.startedAt).toLocaleTimeString()],['Duration',row.minutes+' min'],['Elapsed',typeof row.elapsedMs==='number'?coreTime(row.elapsedMs):'Unknown'],['Handle',row.handle==null?'Unknown':String(row.handle)]].map(([key,value])=><View key={key} style={{flexDirection:'row',gap:8,alignItems:'center'}}><Copy muted style={{flex:1}}>{key}</Copy><Copy style={{fontVariant:['tabular-nums']}}>{value}</Copy></View>)}
    {row.message?<Copy muted style={{fontSize:12}}>{row.message}</Copy>:null}
   </Surface>
  </React.Fragment>)}
 </PageScroll>;
}
