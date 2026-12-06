import React, {useEffect, useState, useCallback, useRef} from 'react';
import {Alert, AppState, NativeModules, Pressable, Share, StyleSheet, Text, View} from 'react-native';
import {GameIcon} from './GameIcon';

export type Session = {id: string; packageName: string; startedAt: number; updatedAt: number;
  historyStatus: string; average?: number | null; minimum?: number | null; maximum?: number | null;
  low?: number | null; frames?: number; observedMs?: number; gaps?: number; overlapLosses?: number;
  automatic?: boolean; recordingElapsedMs?: number; apps?: string[]; bucketMs?: number; minimumKind?: string;
  points?: {ms: number; fps: number; count?: number; observedMs?: number}[]; frameTimes?: number[]};
const native = NativeModules.QTools;
const fmt = (v?: number | null) => v == null || !Number.isFinite(v) ? '—' : v.toFixed(1);
const duration = (ms = 0) => {const sec = Math.max(0, Math.round(ms / 1000)); return Math.floor(sec / 60) + 'm ' + sec % 60 + 's';};
const titleFor = (pkg: string, labels: Record<string, string>) => labels[pkg] ?? pkg;
const statusLabel = (status: string) => status === 'switched' ? 'Game switched' : status === 'interrupted' ? 'Interrupted' : 'Completed';

/** Draw actual samples as line segments, never interpolate across missing buckets. */
function LineGraph({values, unit, elapsed, bucketLabel}: {values:(number|null)[];unit:string;elapsed?:number;bucketLabel?:string}) {
  const [chosen,setChosen]=useState<number|null>(null);
  const [width,setWidth]=useState(0);
  const height=156, left=38, right=10, top=8, bottom=24;
  const plotW=Math.max(1,width-left-right), plotH=height-top-bottom;
  const valid=values.filter((v):v is number=>v!=null&&Number.isFinite(v)&&v>=0);
  const max=Math.max(unit==='FPS'?60:20,...valid);
  const step=Math.pow(10,Math.floor(Math.log10(max/4)));
  const tick=Math.ceil(max/4/step)*step;
  const peak=tick*4;
  const x=(i:number)=>left+(i+.5)/Math.max(1,values.length)*plotW;
  const y=(v:number)=>top+plotH*(1-v/peak);
  const time=(ms:number)=>{
    const sec=Math.max(0,Math.round(ms/1000));
    if(sec<60)return sec+'s';
    return Math.floor(sec/60)+':'+String(sec%60).padStart(2,'0');
  };
  function pick(px:number) {
    setChosen(Math.max(0,Math.min(values.length-1,Math.floor((px-left)/plotW*values.length))));
  }
  if(!valid.length)return <Text style={s.muted}>No chart samples captured.</Text>;
  return <View style={s.chartCard}>
    <Text style={s.muted}>{chosen==null?'Touch or drag to inspect':(elapsed==null?'Interval '+(chosen+1):time(elapsed*chosen/values.length)+'–'+time(elapsed*(chosen+1)/values.length))+' · '+(values[chosen]==null?'No sample':fmt(values[chosen])+' '+unit)}</Text>
    <View onLayout={e=>setWidth(e.nativeEvent.layout.width)} style={{height}} accessible accessibilityRole="adjustable"
      accessibilityLabel={unit+' line graph'} accessibilityValue={{min:1,max:values.length,now:(chosen??0)+1,text:chosen==null?'Select a sample':fmt(values[chosen])+' '+unit}}
      accessibilityActions={[{name:'increment'},{name:'decrement'}]}
      onAccessibilityAction={e=>setChosen(old=>Math.max(0,Math.min(values.length-1,(old??0)+(e.nativeEvent.actionName==='increment'?1:-1))))}
      onStartShouldSetResponder={()=>true} onMoveShouldSetResponder={()=>true}
      onResponderGrant={e=>pick(e.nativeEvent.locationX)} onResponderMove={e=>pick(e.nativeEvent.locationX)}
      onResponderTerminationRequest={()=>true}>
      {width>0?<View pointerEvents="none" style={StyleSheet.absoluteFill}>
        {Array.from({length:5},(_,i)=>{const v=tick*i;return <React.Fragment key={i}>
          <Text style={[s.axisText,{position:'absolute',left:0,top:y(v)-7,width:left-4,textAlign:'right'}]}>{Number(v.toFixed(2))}</Text>
          <View style={{position:'absolute',left,top:y(v),width:plotW,height:1,backgroundColor:'#304253'}}/>
        </React.Fragment>;})}
        {Array.from({length:6},(_,i)=>{const at=left+plotW*i/5;return <React.Fragment key={i}>
          <View style={{position:'absolute',left:at,top,width:1,height:plotH,backgroundColor:'#405369'}}/>
          <Text style={[s.axisText,{position:'absolute',left:Math.max(0,Math.min(width-42,at-21)),top:height-bottom+5,width:42,textAlign:'center'}]}>{elapsed==null?Math.round(values.length*i/5):time(elapsed*i/5)}</Text>
        </React.Fragment>;})}
        {values.map((v,i)=>{
          if(v==null||!Number.isFinite(v))return null;
          const prev=values[i-1];
          if(prev==null||!Number.isFinite(prev))return <View key={i} style={{position:'absolute',left:x(i)-2,top:y(v)-2,width:4,height:4,borderRadius:2,backgroundColor:'#81e6bd'}}/>;
          const dx=x(i)-x(i-1),dy=y(v)-y(prev),len=Math.hypot(dx,dy);
          return <View key={i} style={{position:'absolute',left:(x(i)+x(i-1)-len)/2,top:(y(v)+y(prev))/2-1,width:len,height:2,borderRadius:1,backgroundColor:'#81e6bd',transform:[{rotate:Math.atan2(dy,dx)+'rad'}]}}/>;
        })}
        {chosen!=null?<><View style={{position:'absolute',left:x(chosen),top,width:1,height:plotH,backgroundColor:'#e6f1ff'}}/>
        {values[chosen]!=null?<View style={{position:'absolute',left:x(chosen)-4,top:y(values[chosen]!)-4,width:8,height:8,borderRadius:4,backgroundColor:'#fff'}}/>:null}</>:null}
      </View>:null}
    </View>
    <Text style={s.muted}>{unit} · {elapsed==null?'Recent interval index':'Elapsed time · five equal sections'}{bucketLabel?' · '+bucketLabel:''}</Text>
  </View>;
}

function Chart({values,unit}: {values:number[];unit:string}) {
  return <LineGraph values={values.map(v=>Number.isFinite(v)&&v>=0?v:null)} unit={unit}/>;
}

function Timeline({item,interval=false}: {item:Session;interval?:boolean}) {
  const elapsed=item.recordingElapsedMs??item.observedMs??0;
  // Match bucket resolution to the stored timeline; finer bins would create false gaps.
  const count=Math.max(1,Math.min(120,Math.ceil(elapsed/(item.bucketMs??Math.max(1,elapsed/60)))));
  const bins=Array.from({length:count},()=>({count:0,ms:0}));
  for(const p of item.points??[]){
    if(!Number.isFinite(p.ms)||!Number.isFinite(p.fps)||p.fps<=0||elapsed<=0)continue;
    const i=Math.max(0,Math.min(count-1,Math.floor(p.ms/elapsed*count)));
    const n=p.count??1,ms=p.observedMs??1000/p.fps*n;
    if(!Number.isFinite(n)||!Number.isFinite(ms)||n<=0||ms<=0)continue;
    bins[i].count+=n;bins[i].ms+=ms;
  }
  const values=bins.map(b=>b.count===0?null:interval?b.ms/b.count:b.count*1000/b.ms);
  return <LineGraph values={values} unit={interval?'ms':'FPS'} elapsed={elapsed}
    bucketLabel={item.recordingElapsedMs==null?'Legacy observed-time samples':item.bucketMs?'Stored resolution '+(item.bucketMs/1000)+'s; missing samples left blank':undefined}/>;
}

export function HistoryScreen({labels, running}: {labels: Record<string, string>; running: boolean}) {
  const [rows, setRows] = useState<Session[]>([]);
  const [selected, setSelected] = useState<Session | null>(null);
  const [comparing, setComparing] = useState(false);
  const [other, setOther] = useState<Session | null>(null);
  const [more, setMore] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const activeRequest = useRef(false);
  const mounted = useRef(true);
  const load = useCallback(async (offset = 0) => {
    if (activeRequest.current) return;
    activeRequest.current = true; setBusy(true); setError('');
    try {
      const next = JSON.parse(await native.listHistory(offset)) as Session[];
      if (!mounted.current) return;
      setRows(old => offset === 0 ? next : [...old, ...next.filter(x => !old.some(y => y.id === x.id))]);
      setMore(next.length === 50);

    } catch (e) {if (mounted.current) setError(String(e));}
    finally {activeRequest.current = false; if (mounted.current) setBusy(false);}
  }, []);
  useEffect(() => {mounted.current = true; void load(); const sub=AppState.addEventListener('change',state=>{if(state==='active')void load();}); return () => {mounted.current = false;sub.remove();};}, [load]);
  useEffect(()=>{if(!running)void load();},[running,load]);
  async function open(id: string) {
    if (activeRequest.current) return;
    activeRequest.current = true; setBusy(true); setError('');
    try {const detail = JSON.parse(await native.historyDetail(id)) as Session; if (mounted.current) {setSelected(detail);setComparing(false);setOther(null);}}
    catch(e) {if (mounted.current) setError(String(e));}
    finally {activeRequest.current = false; if (mounted.current) setBusy(false);}
  }
  function remove(item: Session) {
    Alert.alert('Delete this session?', 'This removes the stored report from this device.', [
      {text:'Cancel', style:'cancel'},
      {text:'Delete', style:'destructive', onPress: async () => {
        if (activeRequest.current) return;
        activeRequest.current = true; setBusy(true);
        try {
          await native.deleteHistory(item.id);
          if (mounted.current) {setSelected(null); setRows(old => old.filter(x => x.id !== item.id)); setOther(null);setComparing(false);}
        } catch(e) {if (mounted.current) setError(String(e));}
        finally {activeRequest.current = false; if (mounted.current) {setBusy(false); void load();}}
      }},
    ]);
  }
  async function share(item: Session) {
    const report = [
      'QTools performance report', titleFor(item.packageName, labels), item.packageName,
      'First checkpoint: ' + new Date(item.startedAt).toLocaleString(),
      'Last checkpoint: ' + new Date(item.updatedAt).toLocaleString(),
      'Status: ' + statusLabel(item.historyStatus), 'Recording duration: ' + duration(item.recordingElapsedMs ?? item.observedMs),
      'Apps: ' + (item.apps ?? [item.packageName]).join(', '),
      'Observed time: ' + duration(item.observedMs), 'Average FPS: ' + fmt(item.average),
      (item.minimumKind==='interval'?'Min / max interval FPS: ':'Min / max sample FPS: ') + fmt(item.minimum) + ' / ' + fmt(item.maximum),
      'Recent 1% low FPS: ' + fmt(item.low), 'Counted intervals: ' + (item.frames ?? 0),
      'Discontinuities: ' + (item.gaps ?? 0), 'Buffer overlap losses: ' + (item.overlapLosses ?? 0),
      'Statistics exclude unobserved gaps. Includes app rendering such as menus; not gameplay-only.',
      '', 'Timeline time (ms),Sample FPS', ...(item.points ?? []).map(p => p.ms + ',' + p.fps),
      '', 'Recent frame intervals (ms)', ...(item.frameTimes ?? []).map(v => String(v)),
    ].join('\n');
    try {await Share.share({message:report, title:'QTools performance report'});}
    catch(e) {setError(String(e));}
  }
  if (selected) return <View style={s.stack}>
    <Pressable onPress={()=>{setSelected(null);setOther(null);setComparing(false);}} style={s.button}><Text style={s.label}>‹ All sessions</Text></Pressable>
    <View style={s.card}>
      <View style={s.row}><GameIcon pkg={selected.packageName} label={titleFor(selected.packageName,labels)}/>
        <View style={s.flex}><Text style={s.heading}>{titleFor(selected.packageName,labels)}</Text><Text style={s.muted}>{new Date(selected.startedAt).toLocaleString()} · {statusLabel(selected.historyStatus)}</Text></View>
      </View>
      <Text style={s.hero}>{fmt(selected.average)} <Text style={s.label}>AVG FPS</Text></Text>
      <Text style={s.label}>Duration {duration(selected.recordingElapsedMs ?? selected.observedMs)}</Text>
      <Text style={s.muted}>Observed {duration(selected.observedMs)} · {selected.frames ?? 0} intervals</Text>
      <Text style={s.label}>Min {fmt(selected.minimum)} · Max {fmt(selected.maximum)} · 1% low {fmt(selected.low)}</Text>
      <Text style={s.muted}>{selected.minimumKind==='interval'?'Min/max are individual interval FPS.':'Min/max are legacy sample FPS.'} 1% low uses recent measured intervals.</Text>
      <Text style={s.muted}>Apps: {(selected.apps?.length ? selected.apps : [selected.packageName]).map(p=>titleFor(p,labels)).join(', ')}</Text>
      <Text style={s.muted}>Missing intervals are excluded from statistics. Duration includes unobserved time.</Text>
    </View>
    <Text style={s.heading}>FPS timeline</Text><Timeline key={selected.id+'fps'} item={selected}/>
    <Text style={s.heading}>Average frame interval timeline</Text><Timeline key={selected.id+'interval'} item={selected} interval/>
    <Text style={s.heading}>Recent frame times</Text>
    <Chart key={selected.id+'recent'} values={selected.frameTimes??[]} unit="ms"/>
    <Pressable style={s.button} onPress={()=>void share(selected)}><Text style={s.label}>Share performance report</Text></Pressable>
    <Pressable style={s.button} onPress={()=>{setComparing(v=>!v);setOther(null);}}><Text style={s.label}>{comparing?'Close comparison':'Compare session'}</Text></Pressable>
    {comparing && <View style={s.card}>
      <Text style={s.label}>Choose another session</Text>
      {rows.filter(x=>x.id!==selected.id).map(item=><Pressable key={item.id} style={s.button} onPress={()=>setOther(item)}>
        <Text style={s.label}>{titleFor(item.packageName,labels)} · {new Date(item.startedAt).toLocaleString()}</Text><Text style={s.muted}>{fmt(item.average)} AVG FPS</Text>
      </Pressable>)}
      {more && <Pressable disabled={busy} style={s.button} onPress={()=>void load(rows.length)}><Text style={s.label}>Load more sessions</Text></Pressable>}
      {other && <View style={s.stack}>
        {[selected,other].map(item=><View key={item.id}><Text style={s.label}>{titleFor(item.packageName,labels)}</Text>
          <Text style={s.accent}>Avg {fmt(item.average)} · 1% low {fmt(item.low)}</Text>
          <Text style={s.muted}>Observed {duration(item.observedMs)} · {new Date(item.startedAt).toLocaleString()}</Text></View>)}
        <Text style={s.muted}>Compare similar workloads; missing intervals and different apps affect the results.</Text>
      </View>}
    </View>}
    <Pressable disabled={busy} style={s.button} onPress={()=>remove(selected)}><Text style={s.danger}>Delete session</Text></Pressable>
    {error?<Text style={s.danger}>{error}</Text>:null}
  </View>;
  return <View style={s.stack}>
    <Text style={s.heading}>Sessions</Text>
    {running?<Text style={s.muted}>Recording in progress. It will appear here after recording ends.</Text>:null}
    {rows.map(item=><Pressable key={item.id} disabled={busy} style={[s.card,s.row]} onPress={()=>void open(item.id)}>
      <GameIcon pkg={item.packageName} label={titleFor(item.packageName,labels)}/>
      <View style={s.flex}><Text style={s.label}>{new Date(item.startedAt).toLocaleDateString()}</Text><Text style={s.muted}>{new Date(item.startedAt).toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'})}</Text></View>
      <View style={{alignItems:'flex-end'}}><Text style={s.accent}>{fmt(item.average)}</Text><Text style={s.muted}>AVG FPS</Text></View>
    </Pressable>)}
    {!busy && rows.length===0?<Text style={s.muted}>No recordings yet. Tap the FPS overlay to record.</Text>:null}
    {more?<Pressable disabled={busy} style={s.button} onPress={()=>void load(rows.length)}><Text style={s.label}>Load more</Text></Pressable>:null}
    {error?<Text style={s.danger}>{error}</Text>:null}
  </View>;
}
const s = StyleSheet.create({
  stack:{gap:12}, card:{backgroundColor:'#151e29',borderRadius:18,padding:16,gap:12,borderWidth:1,borderColor:'#263344'},
  button:{backgroundColor:'#223142',borderRadius:12,padding:14}, row:{flexDirection:'row',alignItems:'center',gap:12},
  flex:{flex:1}, heading:{fontSize:21,fontWeight:'700',color:'#edf5ff'}, label:{color:'#edf5ff',fontWeight:'600'},
  muted:{color:'#99aabb',fontSize:12}, accent:{color:'#a9e8ce',fontWeight:'700'}, danger:{color:'#fca5a5'},
  hero:{fontSize:38,fontWeight:'700',color:'#a9e8ce'}, chartCard:{backgroundColor:'#151e29',borderRadius:14,padding:12,gap:8},
  chart:{height:104,flexDirection:'row',alignItems:'flex-end',borderBottomColor:'#425267',borderBottomWidth:1},
  timeline:{height:116,flexDirection:'row',borderBottomWidth:1,borderBottomColor:'#425267'},
  timelineSection:{flex:1,flexDirection:'row'},timelineDivider:{borderLeftWidth:1,borderLeftColor:'#526279'},
  timelineLabels:{flexDirection:'row',justifyContent:'space-between'},axisText:{fontSize:10,color:'#99aabb'},
  barSlot:{flex:1,height:'100%',justifyContent:'flex-end',alignItems:'center'},
});
