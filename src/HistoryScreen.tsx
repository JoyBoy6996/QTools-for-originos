import React, {useEffect, useState, useCallback, useRef, useMemo} from 'react';
import {Alert,AppState,DeviceEventEmitter,NativeModules,Pressable,Share,StyleSheet,Text,View,FlatList,ScrollView,useWindowDimensions} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes,GraphKind} from './Routes';
import {useUI,Copy,Section,Surface,Row,Divider,Action,Loading,ErrorText,Glyph} from './Design';
import {duration} from './UIModel';
import {useQ} from './Controller';
import {GameIcon} from './GameIcon';
import Svg, {Path, Defs, LinearGradient, Stop, Line, Circle, Text as SvgText} from 'react-native-svg';
import {timelineBins,splitRuns} from './GraphModel';

export type Session = {id: string; packageName: string; startedAt: number; updatedAt: number;
  historyStatus: string; average?: number | null; minimum?: number | null; maximum?: number | null;
  low?: number | null; frames?: number; observedMs?: number; gaps?: number; overlapLosses?: number;
  automatic?: boolean; recordingElapsedMs?: number; apps?: string[]; bucketMs?: number; minimumKind?: string;
  points?: {ms: number; fps: number; count?: number; observedMs?: number}[]; frameTimes?: number[]};
const native = NativeModules.QTools;
const fmt = (v?: number | null) => v == null || !Number.isFinite(v) ? '—' : v.toFixed(1);
const titleFor = (pkg: string, labels: Record<string, string>) => labels[pkg] ?? (pkg==='android'?'System':pkg);
const statusLabel = (status: string) => status === 'switched' ? 'Game switched' : status === 'interrupted' ? 'Interrupted' : 'Completed';

/** Render one continuous SVG path per measured run, with gaps left unconnected. */
const LineGraph=React.memo(function LineGraph({values,unit,elapsed,bucketWidth,bucketLabel,reference,tall=false}: {
  values:(number|null)[];unit:string;elapsed?:number;bucketWidth?:number;bucketLabel?:string;reference?:number|null;tall?:boolean;
}) {
  const {p}=useUI();
  const s=graphStyles(p);
  const window=useWindowDimensions();
  const [chosen,setChosen]=useState<number|null>(null);
  const [width,setWidth]=useState(0);
  const height=tall?Math.max(230,Math.min(420,window.height*.55)):214,left=38,right=20,top=20,bottom=40;
  const plotW=Math.max(1,width-left-right),plotH=height-top-bottom,base=height-bottom;
  const runs=useMemo(()=>splitRuns(values),[values]);
  const valid=runs.flat().map(i=>values[i]!);
  const ref=typeof reference==='number'&&Number.isFinite(reference)&&reference>=0?reference:null;
  const max=Math.max(unit==='FPS'?60:20,ref??0,...valid);
  const order=Math.pow(10,Math.floor(Math.log10(max/4)));
  const tick=([1,2,2.5,5,10].find(n=>n*order>=max/4)??10)*order;
  const peak=tick*4;
  const start=(i:number)=>elapsed!=null&&bucketWidth!=null?Math.min(elapsed,i*bucketWidth):i;
  const end=(i:number)=>elapsed!=null&&bucketWidth!=null?Math.min(elapsed,(i+1)*bucketWidth):i+1;
  const total=elapsed??values.length;
  const x=(i:number)=>left+(start(i)+end(i))/2/Math.max(1,total)*plotW;
  const y=(v:number)=>top+plotH*(1-v/peak);
  const time=(ms:number)=>{
    const sec=Math.max(0,Math.round(ms/1000));
    if(sec<60)return sec+'s';
    const h=Math.floor(sec/3600),m=Math.floor(sec/60)%60;
    return (h?h+':'+String(m).padStart(2,'0'):m)+':'+String(sec%60).padStart(2,'0');
  };
  const selection=chosen!=null&&chosen<values.length?chosen:null;
  function pick(px:number){
    const pos=Math.max(0,Math.min(1,(px-left)/plotW))*total;
    setChosen(Math.max(0,Math.min(values.length-1,Math.floor(pos/(bucketWidth??1)))));
  }
  if(!valid.length)return <Text style={s.muted}>No chart samples captured.</Text>;
  return <View style={s.chartCard}>
    <Text style={s.muted}>{selection==null?'Touch or drag to inspect':(elapsed==null?'Interval '+(selection+1):time(start(selection))+'–'+time(end(selection)))+' · '+(values[selection]==null?'No sample':fmt(values[selection])+' '+unit)}</Text>
    <View onLayout={e=>setWidth(e.nativeEvent.layout.width)} style={{height}} accessible accessibilityRole="adjustable"
      accessibilityLabel={unit+' line graph'} accessibilityValue={{min:1,max:values.length,now:(selection??0)+1,text:selection==null?'Select a sample':values[selection]==null?'No sample':fmt(values[selection])+' '+unit}}
      accessibilityActions={[{name:'increment'},{name:'decrement'}]}
      onAccessibilityAction={e=>setChosen(old=>Math.max(0,Math.min(values.length-1,(old??0)+(e.nativeEvent.actionName==='increment'?1:-1))))}
      onStartShouldSetResponder={()=>true} onMoveShouldSetResponder={()=>true}
      onResponderGrant={e=>pick(e.nativeEvent.locationX)} onResponderMove={e=>pick(e.nativeEvent.locationX)} onResponderTerminationRequest={()=>true}>
      {width>left+right?<View pointerEvents="none" style={StyleSheet.absoluteFill}>
        <Svg width={width} height={height}>
          <Defs><LinearGradient id="shade" x1="0" y1="0" x2="0" y2="1"><Stop offset="0" stopColor={p.accent} stopOpacity={0.24}/><Stop offset="1" stopColor={p.accent} stopOpacity={0}/></LinearGradient></Defs>
          <SvgText x={left} y={12} fill={p.muted} fontSize={10}>{unit==='FPS'?'FPS':'Frame interval (ms)'}</SvgText>
          {Array.from({length:5},(_,i)=>{const v=tick*i;return <React.Fragment key={i}>
            <SvgText x={left-6} y={y(v)+3} fontSize={10} fill={p.muted} textAnchor="end">{Number(v.toFixed(2))}</SvgText>
            <Line x1={left} x2={left+plotW} y1={y(v)} y2={y(v)} stroke={p.line} strokeWidth={1}/>
          </React.Fragment>;})}
          {Array.from({length:6},(_,i)=>{const at=left+plotW*i/5;return <React.Fragment key={i}>
            <Line x1={at} x2={at} y1={top} y2={base} stroke={p.line} strokeWidth={1}/>
            <SvgText x={at} y={base+15} fill={p.muted} fontSize={10} textAnchor={i===5?'end':i===0?'start':'middle'}>{elapsed==null?Math.round(values.length*i/5):time(elapsed*i/5)}</SvgText>
          </React.Fragment>;})}
          {runs.map(run=>{
            const d=run.map((i,k)=>(k?'L':'M')+x(i)+' '+y(values[i]!)).join(' ');
            return run.length>1?<Path key={'fill'+run[0]} d={d+' L'+x(run[run.length-1])+' '+base+' L'+x(run[0])+' '+base+' Z'} fill="url(#shade)"/>:null;
          })}
          {ref!=null?<Line x1={left} x2={left+plotW} y1={y(ref)} y2={y(ref)} stroke={p.warning} strokeWidth={1} strokeDasharray="5 4"/>:null}
          {runs.map(run=>run.length===1?<Circle key={run[0]} cx={x(run[0])} cy={y(values[run[0]]!)} r={2} fill={p.accent}/>:
            <Path key={run[0]} d={run.map((i,k)=>(k?'L':'M')+x(i)+' '+y(values[i]!)).join(' ')} stroke={p.accent} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" fill="none"/>)}
          {selection!=null?<><Line x1={x(selection)} x2={x(selection)} y1={top} y2={base} stroke={p.ink} strokeWidth={1}/>
            {values[selection]!=null?<Circle cx={x(selection)} cy={y(values[selection]!)} r={4} fill={p.ink}/>:null}</>:null}
          <SvgText x={left+plotW/2} y={height-5} fontSize={10} textAnchor="middle" fill={p.muted}>{elapsed==null?'Recent interval index':'Elapsed time'}</SvgText>
        </Svg>
      </View>:null}
    </View>
    {ref!=null?<Text style={{color:p.warning,fontSize:12}}>– –  Average {fmt(ref)} {unit}</Text>:null}
    <Text style={s.muted}>{elapsed==null?'Latest measured intervals':'Five equal time sections'}{bucketLabel?' · '+bucketLabel:''}</Text>
  </View>;
});

function Chart({values,unit,tall=false}: {values:number[];unit:string;tall?:boolean}) {
  const valid=values.filter(v=>Number.isFinite(v)&&v>=0);
  return <LineGraph tall={tall} values={values.map(v=>Number.isFinite(v)&&v>=0?v:null)} unit={unit} reference={valid.length?valid.reduce((a,b)=>a+b,0)/valid.length:null}/>;
}

function Timeline({item,interval=false,tall=false}: {item:Session;interval?:boolean;tall?:boolean}) {
  const elapsed=item.recordingElapsedMs??item.observedMs??0;
  const {bins,width}=useMemo(()=>timelineBins(item.points??[],elapsed,item.bucketMs),[item.points,elapsed,item.bucketMs]);
  const values=useMemo(()=>bins.map(b=>b.count===0?null:interval?b.ms/b.count:b.count*1000/b.ms),[bins,interval]);
  const reference=interval?(item.average&&item.average>0?1000/item.average:null):item.average;
  return <LineGraph tall={tall} values={values} unit={interval?'ms':'FPS'} elapsed={elapsed} bucketWidth={width} reference={reference}
    bucketLabel={item.recordingElapsedMs==null?'Legacy observed-time samples':item.bucketMs?'Stored resolution '+(item.bucketMs/1000)+'s; missing samples left blank':undefined}/>;
}


const graphStyles=(p:ReturnType<typeof useUI>['p'])=>StyleSheet.create({
 muted:{color:p.muted,fontSize:12},chartCard:{backgroundColor:p.surface,borderRadius:18,padding:12,gap:8}
});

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
    const deleted=DeviceEventEmitter.addListener('qtools.historyDeleted',(id:string)=>{setRows(old=>old.filter(x=>x.id!==id));dirty.current=true;if(visible.current){dirty.current=false;void load();}});
    return()=>{alive.current=false;sub.remove();deleted.remove();};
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
export const SessionRow=React.memo(function SessionRow({item,label,onOpen}:{item:Session;label:string;onOpen:(id:string)=>void}){
  const {p,tap}=useUI();
  return <Pressable accessibilityRole="button" accessibilityLabel={label+', '+fmt(item.average)+' average FPS'} onPress={()=>{tap();onOpen(item.id);}} style={({pressed})=>({flexDirection:'row',alignItems:'center',gap:12,paddingVertical:12,minHeight:66,opacity:pressed ? .6 : 1})}>
    <GameIcon pkg={item.packageName} label={label}/>
    <View style={{flex:1,gap:4}}><Copy style={{fontWeight:'600'}}>{label}</Copy>
      <Copy muted style={{fontSize:12}}>{new Date(item.startedAt).toLocaleDateString()} · {new Date(item.startedAt).toLocaleTimeString([],{hour:'2-digit',minute:'2-digit'})}</Copy>
      <Copy muted style={{fontSize:12}}>{duration(item.recordingElapsedMs??item.observedMs)}{item.historyStatus==='interrupted'?' · Interrupted':''}</Copy>
    </View>
    <View style={{alignItems:'flex-end'}}><Copy style={{color:p.accent,fontSize:21,fontWeight:'700',fontVariant:['tabular-nums']}}>{fmt(item.average)}</Copy><Copy muted style={{fontSize:10}}>AVG FPS</Copy></View>
    <Glyph name="next" color={p.muted} size={16}/>
  </Pressable>;
});
export function SessionList({header,enabled,onOpen}:{header:React.ReactElement;enabled:boolean;onOpen:(id:string)=>void}){
  const {labels,snapshot}=useQ();
  const h=useSessions(enabled,snapshot.recording?.id,Boolean(snapshot.recording?.active));
  return <FlatList data={h.rows} keyExtractor={item=>item.id} contentContainerStyle={{padding:20,paddingBottom:24}}
    ListHeaderComponent={header} ItemSeparatorComponent={Divider}
    renderItem={({item})=><SessionRow item={item} label={titleFor(item.packageName,labels)} onOpen={onOpen}/>}
    ListEmptyComponent={h.busy?<Loading text="Loading sessions…"/>:h.error?null:<Surface><Glyph name="FPS" size={32}/><Copy style={{fontWeight:'700'}}>No recordings yet</Copy><Copy muted>Start the monitor and tap the overlay to record, or use Record on the FPS page.</Copy></Surface>}
    ListFooterComponent={<View style={{gap:10,paddingVertical:10}}><ErrorText text={h.error}/>{h.more?<Action title={h.busy?'Loading…':'Load more sessions'} disabled={h.busy} onPress={()=>void h.load(false)}/>:h.error?<Action title="Retry" onPress={()=>void h.load()}/>:null}</View>}
    refreshing={h.busy&&h.rows.length>0} onRefresh={()=>void h.load()} keyboardShouldPersistTaps="handled"/>;
}
function useSession(id:string){
  const [item,setItem]=useState<Session|null>(null),[error,setError]=useState(''),[busy,setBusy]=useState(true);
  const [attempt,retry]=useState(0);
  useEffect(()=>{let alive=true;setBusy(true);setError('');setItem(null);
    native.historyDetail(id).then((raw:string)=>{if(alive)setItem(JSON.parse(raw) as Session);}).catch((e:unknown)=>{if(alive)setError(String(e));}).finally(()=>{if(alive)setBusy(false);});
    return()=>{alive=false;};
  },[id,attempt]);
  return {item,error,busy,retry:()=>retry(n=>n+1)};
}
export function PageScroll({children,scrollEnabled=true}:{children:React.ReactNode;scrollEnabled?:boolean}){const inset=useSafeAreaInsets();return <ScrollView scrollEnabled={scrollEnabled} contentContainerStyle={{padding:20,gap:14,paddingBottom:28+inset.bottom}} keyboardShouldPersistTaps="handled">{children}</ScrollView>;}
function Report({item,labels}:{item:Session;labels:Record<string,string>}){
  const {p}=useUI(),[show,setShow]=useState(false);
  const elapsed=item.recordingElapsedMs;
  const coverage=typeof elapsed==='number'&&elapsed>0&&item.observedMs!=null?Math.max(0,Math.min(100,item.observedMs/elapsed*100)):null;
  return <Surface>
    <View style={{flexDirection:'row',alignItems:'center',gap:12}}><GameIcon pkg={item.packageName} label={titleFor(item.packageName,labels)}/>
      <View style={{flex:1}}><Copy style={{fontWeight:'700',fontSize:19}}>{titleFor(item.packageName,labels)}</Copy><Copy muted>{new Date(item.startedAt).toLocaleString()}</Copy><Copy muted>{statusLabel(item.historyStatus)}</Copy></View>
    </View>
    <Copy style={{color:p.accent,fontSize:44,fontWeight:'700',fontVariant:['tabular-nums']}}>{fmt(item.average)}</Copy><Copy muted>AVERAGE FPS · {duration(elapsed??item.observedMs)}</Copy>
    <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>
      {[['1% low',fmt(item.low)],['Maximum',fmt(item.maximum)],['Minimum',fmt(item.minimum)],['Intervals',String(item.frames??'—')]].map(([label,value])=><View key={label} style={{flexBasis:'47%',flexGrow:1,backgroundColor:p.raised,borderRadius:12,padding:12,gap:5}}><Copy muted style={{fontSize:12}}>{label}</Copy><Copy style={{fontSize:22,fontWeight:'700'}}>{value}</Copy></View>)}
    </View>
    <Row icon="info" title="Measurement details" subtitle={coverage==null?'Observed '+duration(item.observedMs):fmt(coverage)+'% measured time'} onPress={()=>setShow(v=>!v)}/>
    {show?<View style={{gap:6}}><Copy muted>Observed {duration(item.observedMs)} · elapsed {duration(elapsed??item.observedMs)}</Copy><Copy muted>Apps: {(item.apps?.length?item.apps:[item.packageName]).map(pkg=>titleFor(pkg,labels)).join(', ')}</Copy><Copy muted>{item.minimumKind==='interval'?'Min/max are individual interval FPS.':'Min/max are legacy sample FPS.'} 1% low uses recent measured intervals. Missing intervals are excluded.</Copy>{elapsed!=null&&item.observedMs!=null&&item.observedMs>elapsed+1000?<ErrorText text="Observed time exceeds duration. Coverage may be unreliable."/>:null}</View>:null}
  </Surface>;
}
async function shareReport(item:Session,labels:Record<string,string>){
  const report=['QTools performance report',titleFor(item.packageName,labels),item.packageName,
  'Started: '+new Date(item.startedAt).toLocaleString(),'Ended: '+new Date(item.updatedAt).toLocaleString(),
  'Status: '+statusLabel(item.historyStatus),'Duration: '+duration(item.recordingElapsedMs??item.observedMs),'Observed: '+duration(item.observedMs),
  'Average FPS: '+fmt(item.average),'Min/max FPS: '+fmt(item.minimum)+' / '+fmt(item.maximum),'Recent 1% low: '+fmt(item.low),
  'Apps: '+(item.apps??[item.packageName]).join(', '),'Intervals: '+(item.frames??0),'Missing intervals excluded. Includes app rendering, not only gameplay.',
  '', 'Timeline ms,FPS,Interval count,Observed ms',...(item.points??[]).map(x=>[x.ms,x.fps,x.count??'',x.observedMs??''].join(',')),
  '', 'Recent intervals (ms)',...(item.frameTimes??[]).map(String)].join('\n');
  await Share.share({message:report,title:'QTools performance report'});
}
const titles:Record<GraphKind,string>={fps:'FPS timeline',interval:'Average frame interval',recent:'Recent frame times'};
const GraphBody=React.memo(function GraphBody({item,kind,tall=false}:{item:Session;kind:GraphKind;tall?:boolean}){
  return kind==='recent'?<Chart tall={tall} values={item.frameTimes??[]} unit="ms"/>:<Timeline tall={tall} item={item} interval={kind==='interval'}/>;
});
export function SessionPage({route,navigation}:NativeStackScreenProps<Routes,'Session'>){
 const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab('Session');},[setTab]));
 const {labels}=useQ(),h=useSession(route.params.id),[deleting,setDeleting]=useState(false),[error,setError]=useState('');
 const {tap}=useUI(),deletion=useRef(false);
 if(h.busy)return <Loading/>;
 if(!h.item)return <PageScroll><ErrorText text={h.error||'Session unavailable'}/><Action title="Retry" onPress={h.retry}/></PageScroll>;
 const item=h.item;
 function menu(){tap();Alert.alert('Session actions',titleFor(item.packageName,labels),[
   {text:'Cancel',style:'cancel'},{text:'Share',onPress:()=>{void shareReport(item,labels).catch(e=>setError(String(e)));}},
   {text:'Delete',style:'destructive',onPress:()=>Alert.alert('Delete this recording?','This cannot be undone.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:async()=>{
     if(deletion.current)return;deletion.current=true;setDeleting(true);try{await native.deleteHistory(item.id);DeviceEventEmitter.emit('qtools.historyDeleted',item.id);if(navigation.isFocused())navigation.goBack();}catch(e){setError(String(e));}finally{deletion.current=false;setDeleting(false);}
   }}])}
 ]);}
 return <PageScroll><Report item={item} labels={labels}/>
   {(['fps','interval','recent'] as const).map(kind=><View key={kind} style={{gap:8}}>
     <Row title={titles[kind]} onPress={()=>navigation.navigate('Graph',{id:item.id,kind})} tail={<Glyph name="expand" size={18}/>}/>
     <GraphBody item={item} kind={kind}/>
   </View>)}
   <Action title="Compare session" onPress={()=>navigation.navigate('Compare',{id:item.id})}/>
   <Action title="Session actions" icon="menu" disabled={deleting} onPress={menu}/>
   <ErrorText text={error}/>
 </PageScroll>;
}
export function GraphPage({route}:NativeStackScreenProps<Routes,'Graph'>){
 const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab('Graph');},[setTab]));
 const h=useSession(route.params.id);
 return h.busy?<Loading/>:<PageScroll><Section>{titles[route.params.kind]}</Section>{h.item?<GraphBody item={h.item} kind={route.params.kind} tall/>:<><ErrorText text={h.error}/><Action title="Retry" onPress={h.retry}/></>}</PageScroll>;
}
export function ComparePage({route}:NativeStackScreenProps<Routes,'Compare'>){
 const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab('Compare');},[setTab]));
 const inset=useSafeAreaInsets();
 const {labels}=useQ(),h=useSession(route.params.id),list=useSessions(true),[other,setOther]=useState<Session|null>(null);
 const choose=useCallback((id:string)=>setOther(list.rows.find(x=>x.id===id)??null),[list.rows]);
 return <FlatList data={list.rows.filter(x=>x.id!==route.params.id)} keyExtractor={x=>x.id} contentContainerStyle={{padding:20,gap:10,paddingBottom:28+inset.bottom}}
  ListHeaderComponent={<View style={{gap:12}}>{h.item?<Surface><Copy muted>Original session</Copy><Copy style={{fontWeight:'700'}}>{titleFor(h.item.packageName,labels)}</Copy><Copy>Avg {fmt(h.item.average)} FPS · 1% low {fmt(h.item.low)}</Copy><Copy muted>{duration(h.item.recordingElapsedMs??h.item.observedMs)}</Copy></Surface>:h.busy?<Loading/>:<ErrorText text={h.error}/>}
   {other?<Surface><Copy muted>Compared session</Copy><Copy style={{fontWeight:'700'}}>{titleFor(other.packageName,labels)}</Copy><Copy>Avg {fmt(other.average)} FPS · 1% low {fmt(other.low)}</Copy><Copy muted>{duration(other.recordingElapsedMs??other.observedMs)}</Copy>{h.item?<><Divider/>{([['Average FPS',h.item.average,other.average],['Recent 1% low',h.item.low,other.low],['Maximum FPS',h.item.maximum,other.maximum]] as const).map(([label,a,b])=><Row key={label} title={label} tail={<Copy style={{fontWeight:'700'}}>{fmt(a)} / {fmt(b)}</Copy>}/>)}</>:null}<Copy muted>Compare similar workloads; different apps and coverage affect results.</Copy><Action title="Choose another" onPress={()=>setOther(null)}/></Surface>:<Section>Choose another session</Section>}</View>}
  renderItem={({item})=><SessionRow item={item} label={titleFor(item.packageName,labels)} onOpen={choose}/>}
  ItemSeparatorComponent={Divider} ListEmptyComponent={list.busy?<Loading/>:<Copy muted>No other sessions yet.</Copy>}
  ListFooterComponent={<View style={{gap:8}}><ErrorText text={list.error}/>{list.more?<Action title="Load more" disabled={list.busy} onPress={()=>void list.load(false)}/>:null}</View>}/>;
}
