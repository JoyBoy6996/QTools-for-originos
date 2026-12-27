import React, {useEffect, useState, useCallback, useRef} from 'react';
import {AppState,DeviceEventEmitter,NativeModules,Pressable,View,FlatList,ScrollView,RefreshControl} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {useUI,Copy,Section,Surface,Row,Divider,Action,Loading,ErrorText,Glyph,ScreenContext} from './Design';
import {duration,ROOT_HEADER_FADE_HEIGHT} from './UIModel';
import {DOCK_CONTENT_PADDING} from './FloatingNav';
import {useQ} from './Controller';
import {GameIcon} from './GameIcon';
import {sessionLabel} from './QualityModel';
import {PerformanceReport,FullReportGraph,CompareReport,AdvancedReport} from './PerformanceReport';
import type {ReportSession,ReportKind,Window} from './ReportModel';
import {retainedLoader} from './SessionDetailCache';

export type Session = ReportSession;
const native = NativeModules.QTools;
const sessionDetails=retainedLoader<Session>(async id=>JSON.parse(await native.historyDetail(id)) as Session);
const fmt = (v?: number | null) => v == null || !Number.isFinite(v) ? '-' : v.toFixed(1);
const titleFor = (pkg: string, labels: Record<string, string>) => labels[pkg] ?? (pkg==='android'?'System':pkg);

function useSessions(enabled:boolean,revision?:string,recording=false){
  const [rows,setRows]=useState<Session[]>([]),[more,setMore]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');
  const request=useRef(false),pending=useRef(false),alive=useRef(true),cursor=useRef(0);
  const loaded=useRef(false),dirty=useRef(false),visible=useRef(enabled),lastRevision=useRef('');
  visible.current=enabled;
  const load=useCallback(async function load(reset=true):Promise<void>{
    if(request.current){if(reset)pending.current=true;return;}
    request.current=true;setBusy(true);setError('');
    try {
      const target=reset?Math.max(50,cursor.current):cursor.current+50;
      let offset=reset?0:cursor.current,hasMore=false;
      const result:Session[]=[];
      do {
        const next=JSON.parse(await native.listHistory(offset)) as Session[];
        if(!alive.current)return;
        result.push(...next);offset+=next.length;hasMore=next.length===50;
      }while(hasMore&&offset<target);
      cursor.current=offset;loaded.current=true;
      setRows(old=>{const unique=new Map<string,Session>();for(const item of reset?result:[...old,...result])unique.set(item.id,item);return [...unique.values()];});
      setMore(hasMore);
    }catch(e){if(alive.current)setError(String(e));}
    finally{request.current=false;if(alive.current){setBusy(false);if(pending.current){pending.current=false;if(visible.current)void load();else dirty.current=true;}}}
  },[]);
  useEffect(()=>{
    alive.current=true;
    const sub=AppState.addEventListener('change',state=>{if(state==='active'){if(visible.current)void load();else dirty.current=true;}});
    const renamed=DeviceEventEmitter.addListener('qtools.historyRenamed',(entry:Session)=>{setRows(old=>old.map(v=>v.id===entry.id?{...v,customName:entry.customName}:v));dirty.current=true;if(visible.current){dirty.current=false;void load();}});
    const deleted=DeviceEventEmitter.addListener('qtools.historyDeleted',(id:string)=>{setRows(old=>old.filter(x=>x.id!==id));dirty.current=true;if(visible.current){dirty.current=false;void load();}});
    return()=>{alive.current=false;sub.remove();deleted.remove();renamed.remove();};
  },[load]);
  useEffect(()=>{
    if(!enabled)return;
    const key=(revision??'')+':'+String(recording);
    if(!loaded.current||dirty.current||(!recording&&key!==lastRevision.current)){
      dirty.current=false;lastRevision.current=key;void load();
    }else if(recording)lastRevision.current=key;
  },[enabled,revision,recording,load]);
  return {rows,more,busy,error,load};
}
export const SessionRow=React.memo(function SessionRow({item,label,onOpen,showDate=true}:{item:Session;label:string;onOpen:(id:string)=>void;showDate?:boolean}){
  const {p,tap}=useUI();
  return <Pressable accessibilityRole="button" accessibilityLabel={label+', '+fmt(item.average)+' average FPS'} onPress={()=>{tap();onOpen(item.id);}} style={({pressed})=>({flexDirection:'row',alignItems:'center',gap:12,paddingVertical:12,minHeight:66,opacity:pressed ? .6 : 1})}>
    <GameIcon pkg={item.packageName} label={label}/>
    <View style={{flex:1,gap:4}}><Copy style={{fontWeight:'600'}}>{label}</Copy>
      <Copy muted style={{fontSize:12}}>{showDate?new Date(item.startedAt).toLocaleDateString()+' · ':''}{new Date(item.startedAt).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'})}</Copy>
      <Copy muted style={{fontSize:12}}>{duration(item.recordingElapsedMs??item.observedMs)}{item.historyStatus==='interrupted'?' · Interrupted':''}</Copy>
    </View>
    <View style={{alignItems:'flex-end'}}><Copy style={{color:p.accent,fontSize:21,fontWeight:'600',fontVariant:['tabular-nums']}}>{fmt(item.average)}</Copy><Copy muted style={{fontSize:12}}>Avg FPS</Copy></View>
    <Glyph name="next" color={p.muted} size={16}/>
  </Pressable>;
});
export function SessionList({header,enabled,onOpen,scrollEnabled=true,docked=false}:{header:React.ReactElement;enabled:boolean;onOpen:(id:string)=>void;scrollEnabled?:boolean;docked?:boolean}){
  const {labels,snapshot}=useQ();
  const h=useSessions(enabled,snapshot.recording?.id,Boolean(snapshot.recording?.active));
  return <FlatList data={h.rows} keyExtractor={item=>item.id} contentContainerStyle={{padding:20,paddingTop:Math.max(20,ROOT_HEADER_FADE_HEIGHT),paddingBottom:docked?DOCK_CONTENT_PADDING:24}} scrollEnabled={scrollEnabled} showsVerticalScrollIndicator={!docked}
    ListHeaderComponent={header} ItemSeparatorComponent={Divider}
    renderItem={({item,index})=><>{index===0||new Date(h.rows[index-1].startedAt).toDateString()!==new Date(item.startedAt).toDateString()?<Copy muted style={{fontSize:12,marginTop:10,marginBottom:4}}>{new Date(item.startedAt).toLocaleDateString(undefined,{month:'long',day:'numeric',year:'numeric'})}</Copy>:null}<SessionRow item={item} label={sessionLabel(item,labels)} onOpen={onOpen} showDate={false}/></>}
    ListEmptyComponent={h.busy?<Loading text="Loading sessions…"/>:h.error?null:<Surface><Glyph name="FPS" size={32}/><Copy style={{fontWeight:'600'}}>No recordings yet</Copy><Copy muted>Start the monitor, then tap the floating FPS widget to record.</Copy></Surface>}
    ListFooterComponent={<View style={{gap:10,paddingVertical:10}}><ErrorText text={h.error}/>{h.more?<Action title={h.busy?'Loading…':'Load more sessions'} disabled={h.busy} onPress={()=>void h.load(false)}/>:h.error?<Action title="Retry" onPress={()=>void h.load()}/>:null}</View>}
    refreshing={h.busy&&h.rows.length>0} onRefresh={()=>void h.load()} keyboardShouldPersistTaps="handled"/>;
}
function useSession(id:string){
  const [item,setItem]=useState<Session|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(true);
  const [attempt,retry]=useState(0);
  useEffect(()=>{let alive=true;setBusy(true);setError('');setItem(null);
    const detail=sessionDetails.acquire(id,attempt>0);
    detail.promise.then(next=>{if(alive)setItem(next);}).catch((e:unknown)=>{if(alive)setError(String(e));}).finally(()=>{if(alive)setBusy(false);});
    return()=>{alive=false;detail.release();};
  },[id,attempt]);
  useEffect(()=>{
    const renamed=DeviceEventEmitter.addListener('qtools.historyRenamed',(entry:Session)=>{if(entry.id===id){sessionDetails.invalidate(id);setItem(old=>old?{...old,customName:entry.customName}:old);}});
    const noted=DeviceEventEmitter.addListener('qtools.historyNoteChanged',(entry:{id:string;note:string})=>{if(entry.id===id){sessionDetails.invalidate(id);setItem(old=>old?{...old,note:entry.note}:old);}});
    const deleted=DeviceEventEmitter.addListener('qtools.historyDeleted',(removed:string)=>{if(removed===id)sessionDetails.invalidate(id);});
    return()=>{renamed.remove();noted.remove();deleted.remove();};
  },[id]);
  return {item,error,busy,retry:()=>retry(n=>n+1)};
}
export function PageScroll({children,scrollEnabled=true,refreshControl,docked=false,padding=20,bottomPadding}:{children:React.ReactNode;scrollEnabled?:boolean;refreshControl?:React.ReactElement<React.ComponentProps<typeof RefreshControl>>;docked?:boolean;padding?:number;bottomPadding?:number}){const inset=useSafeAreaInsets();return <ScrollView refreshControl={refreshControl} scrollEnabled={scrollEnabled} showsVerticalScrollIndicator={!docked} contentContainerStyle={[{padding,paddingTop:Math.max(padding,ROOT_HEADER_FADE_HEIGHT),gap:16,paddingBottom:inset.bottom+(docked?DOCK_CONTENT_PADDING:28)},bottomPadding!=null?{paddingBottom:bottomPadding}:null]} keyboardShouldPersistTaps="handled">{children}</ScrollView>;}
export function SessionPage({route,navigation}:NativeStackScreenProps<Routes,'Session'>){
 const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab('Session');},[setTab]));
 const {labels}=useQ(),h=useSession(route.params.id),[deleting,setDeleting]=useState(false),[error,setError]=useState('');
 const {showDialog}=useUI(),deletion=useRef(false);
 const setHeader=useCallback((actions:()=>React.ReactNode)=>navigation.setOptions({headerRight:actions}),[navigation]);
 const onCompare=useCallback(()=>navigation.navigate('Compare',{id:route.params.id}),[navigation,route.params.id]);
 const onFull=useCallback((kind:ReportKind,cursor?:number|null,window?:Window)=>navigation.navigate('Graph',{id:route.params.id,kind,cursor,window}),[navigation,route.params.id]);
 const onMore=useCallback(()=>navigation.navigate('ReportDetails',{id:route.params.id}),[navigation,route.params.id]);
 useEffect(()=>{if(h.item)navigation.setOptions({title:sessionLabel(h.item,labels)});},[h.item,labels,navigation]);
 if(h.busy)return <Loading/>;
 if(!h.item)return <PageScroll><ErrorText text={h.error||'Session unavailable'}/><Action title="Retry" onPress={h.retry}/></PageScroll>;
 const item=h.item;
 async function remove(){
   let shared=false;
   try{shared=await NativeModules.QToolsCloud.hasShare(item.id);}catch{}
   const deleteLocal=async(revoke:boolean)=>{
     if(deletion.current)return;deletion.current=true;setDeleting(true);
     try{
       if(revoke)await NativeModules.QToolsCloud.revokeShare(item.id);
       await native.deleteHistory(item.id);DeviceEventEmitter.emit('qtools.historyDeleted',item.id);if(navigation.isFocused())navigation.goBack();
     }catch(e){setError(String(e));}finally{deletion.current=false;setDeleting(false);}
   };
   showDialog('Delete this recording?',shared?'This recording has a cloud link. Revoke it before deleting, or keep the link active until it expires.':'This cannot be undone.',[
     {text:'Cancel',style:'cancel'},
     ...(shared?[{text:'Revoke and delete',style:'destructive' as const,onPress:()=>void deleteLocal(true)}]:[]),
     {text:shared?'Delete locally':'Delete',style:'destructive',onPress:()=>void deleteLocal(false)}
   ]);
 }
 return <View style={{flex:1}}><PerformanceReport key={item.id} item={item} labels={labels} onFull={onFull} onCompare={onCompare} onMore={onMore} onDelete={remove} setHeader={setHeader}/>{deleting?<Loading text="Deleting…"/>:null}<ErrorText text={error}/></View>;
}

export function ReportDetailsPage({route,navigation}:NativeStackScreenProps<Routes,'ReportDetails'>){
 const {setTab,labels}=useQ();useFocusEffect(useCallback(()=>{setTab('Session');},[setTab]));
 const h=useSession(route.params.id),[drag,setDrag]=useState(false);
 return h.busy?<Loading/>:<PageScroll scrollEnabled={!drag}><ScreenContext icon="FPS">Detailed metrics and recorded device information for this session.</ScreenContext>{h.item?<AdvancedReport item={h.item} labels={labels} onDrag={setDrag} onFull={kind=>navigation.navigate('Graph',{id:route.params.id,kind})}/>:<><ErrorText text={h.error}/><Action title="Retry" onPress={h.retry}/></>}</PageScroll>;
}
const ignoreGraphDrag=()=>{};
export function GraphPage({route,navigation}:NativeStackScreenProps<Routes,'Graph'>){
 const {setTab}=useQ(),{p}=useUI(),inset=useSafeAreaInsets();
 useFocusEffect(useCallback(()=>{setTab('Graph');native.setGraphFullscreen(true);return()=>native.setGraphFullscreen(false);},[setTab]));
 const h=useSession(route.params.id);
 return <View style={{flex:1,backgroundColor:p.bg,paddingLeft:Math.max(8,inset.left),paddingRight:Math.max(8,inset.right),paddingTop:inset.top,paddingBottom:inset.bottom}}>
  <Pressable accessibilityRole="button" accessibilityLabel="Exit fullscreen graph" onPress={()=>navigation.goBack()} style={{position:'absolute',right:Math.max(8,inset.right),top:inset.top,zIndex:2,width:44,height:36,alignItems:'center',justifyContent:'center'}}><Glyph name="close" color={p.ink}/></Pressable>
  {h.busy?<Loading/>:h.item?<FullReportGraph key={h.item.id+':'+route.params.kind} item={h.item} kind={route.params.kind} onDrag={ignoreGraphDrag} initialCursor={route.params.cursor} initialWindow={route.params.window}/>:<><ErrorText text={h.error}/><Action title="Retry" onPress={h.retry}/></>}
 </View>;
}
export function ComparePage({route}:NativeStackScreenProps<Routes,'Compare'>){
 const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab('Compare');},[setTab]));
 const inset=useSafeAreaInsets();
 const {labels}=useQ(),h=useSession(route.params.id),list=useSessions(true),[other,setOther]=useState<Session|null>(null);
 const [compareId,setCompareId]=useState<string|null>(null),[compareError,setCompareError]=useState(''),[drag,setDrag]=useState(false);
 const choose=useCallback((id:string)=>setCompareId(id),[]);
 useEffect(()=>{let live=true;setOther(null);setCompareError('');if(compareId)native.historyDetail(compareId).then((raw:string)=>{if(live)setOther(JSON.parse(raw) as Session);}).catch((e:unknown)=>{if(live)setCompareError(String(e));});return()=>{live=false;};},[compareId]);
 if(other&&h.item)return <PageScroll scrollEnabled={!drag}><ScreenContext icon="compare">Compare measurements aligned by elapsed recording time.</ScreenContext><CompareReport a={h.item} b={other} labels={labels} onDrag={setDrag} onChoose={()=>{setCompareId(null);setOther(null);}}/></PageScroll>;
 return <FlatList data={list.rows.filter(x=>x.id!==route.params.id)} keyExtractor={x=>x.id} contentContainerStyle={{padding:20,paddingTop:ROOT_HEADER_FADE_HEIGHT,gap:10,paddingBottom:28+inset.bottom}}
  ListHeaderComponent={<View style={{gap:12}}><ScreenContext icon="compare">Choose a second recording to compare with this session.</ScreenContext>{h.item?<Surface><Copy muted>Original session</Copy><Copy style={{fontWeight:'600'}}>{sessionLabel(h.item,labels)}</Copy><Copy>Avg {fmt(h.item.average)} FPS</Copy><Copy muted>{duration(h.item.recordingElapsedMs??h.item.observedMs)}</Copy></Surface>:h.busy?<Loading/>:<ErrorText text={h.error}/>}<ErrorText text={compareError}/>{compareId&&!compareError?<Loading text="Loading comparison…"/>:null}<Section>Choose another session</Section></View>}
  renderItem={({item})=><SessionRow item={item} label={sessionLabel(item,labels)} onOpen={choose}/>}
  ItemSeparatorComponent={Divider} ListEmptyComponent={list.busy?<Loading/>:<Copy muted>No other sessions yet.</Copy>}
  ListFooterComponent={<View style={{gap:8}}><ErrorText text={list.error}/>{list.more?<Action title="Load more" disabled={list.busy} onPress={()=>void list.load(false)}/>:null}</View>}/>;
}

