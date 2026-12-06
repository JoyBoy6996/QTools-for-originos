import React, {useEffect, useState, useCallback, useRef} from 'react';
import {Alert, AppState, NativeModules, Pressable, Share, StyleSheet, Text, View} from 'react-native';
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
const duration = (ms = 0) => {const sec = Math.max(0, Math.round(ms / 1000)); return Math.floor(sec / 60) + 'm ' + sec % 60 + 's';};
const titleFor = (pkg: string, labels: Record<string, string>) => labels[pkg] ?? pkg;
const statusLabel = (status: string) => status === 'switched' ? 'Game switched' : status === 'interrupted' ? 'Interrupted' : 'Completed';

/** Render one continuous SVG path per measured run, with gaps left unconnected. */
function LineGraph({values,unit,elapsed,bucketWidth,bucketLabel,reference}: {
  values:(number|null)[];unit:string;elapsed?:number;bucketWidth?:number;bucketLabel?:string;reference?:number|null;
}) {
  const [chosen,setChosen]=useState<number|null>(null);
  const [width,setWidth]=useState(0);
  const height=214,left=38,right=20,top=20,bottom=40;
  const plotW=Math.max(1,width-left-right),plotH=height-top-bottom,base=height-bottom;
  const runs=splitRuns(values);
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
          <Defs><LinearGradient id="shade" x1="0" y1="0" x2="0" y2="1"><Stop offset="0" stopColor="#81e6bd" stopOpacity={0.24}/><Stop offset="1" stopColor="#81e6bd" stopOpacity={0}/></LinearGradient></Defs>
          <SvgText x={left} y={12} fill="#99aabb" fontSize={10}>{unit==='FPS'?'FPS':'Frame interval (ms)'}</SvgText>
          {Array.from({length:5},(_,i)=>{const v=tick*i;return <React.Fragment key={i}>
            <SvgText x={left-6} y={y(v)+3} fontSize={10} fill="#99aabb" textAnchor="end">{Number(v.toFixed(2))}</SvgText>
            <Line x1={left} x2={left+plotW} y1={y(v)} y2={y(v)} stroke="#304253" strokeWidth={1}/>
          </React.Fragment>;})}
          {Array.from({length:6},(_,i)=>{const at=left+plotW*i/5;return <React.Fragment key={i}>
            <Line x1={at} x2={at} y1={top} y2={base} stroke="#405369" strokeWidth={1}/>
            <SvgText x={at} y={base+15} fill="#99aabb" fontSize={10} textAnchor={i===5?'end':i===0?'start':'middle'}>{elapsed==null?Math.round(values.length*i/5):time(elapsed*i/5)}</SvgText>
          </React.Fragment>;})}
          {runs.map(run=>{
            const d=run.map((i,k)=>(k?'L':'M')+x(i)+' '+y(values[i]!)).join(' ');
            return run.length>1?<Path key={'fill'+run[0]} d={d+' L'+x(run[run.length-1])+' '+base+' L'+x(run[0])+' '+base+' Z'} fill="url(#shade)"/>:null;
          })}
          {ref!=null?<Line x1={left} x2={left+plotW} y1={y(ref)} y2={y(ref)} stroke="#ffd166" strokeWidth={1} strokeDasharray="5 4"/>:null}
          {runs.map(run=>run.length===1?<Circle key={run[0]} cx={x(run[0])} cy={y(values[run[0]]!)} r={2} fill="#81e6bd"/>:
            <Path key={run[0]} d={run.map((i,k)=>(k?'L':'M')+x(i)+' '+y(values[i]!)).join(' ')} stroke="#81e6bd" strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" fill="none"/>)}
          {selection!=null?<><Line x1={x(selection)} x2={x(selection)} y1={top} y2={base} stroke="#e6f1ff" strokeWidth={1}/>
            {values[selection]!=null?<Circle cx={x(selection)} cy={y(values[selection]!)} r={4} fill="#fff"/>:null}</>:null}
          <SvgText x={left+plotW/2} y={height-5} fontSize={10} textAnchor="middle" fill="#99aabb">{elapsed==null?'Recent interval index':'Elapsed time'}</SvgText>
        </Svg>
      </View>:null}
    </View>
    {ref!=null?<Text style={{color:'#ffd166',fontSize:12}}>– –  Average {fmt(ref)} {unit}</Text>:null}
    <Text style={s.muted}>{elapsed==null?'Latest measured intervals':'Five equal time sections'}{bucketLabel?' · '+bucketLabel:''}</Text>
  </View>;
}

function Chart({values,unit}: {values:number[];unit:string}) {
  const valid=values.filter(v=>Number.isFinite(v)&&v>=0);
  return <LineGraph values={values.map(v=>Number.isFinite(v)&&v>=0?v:null)} unit={unit} reference={valid.length?valid.reduce((a,b)=>a+b,0)/valid.length:null}/>;
}

function Timeline({item,interval=false}: {item:Session;interval?:boolean}) {
  const elapsed=item.recordingElapsedMs??item.observedMs??0;
  const {bins,width}=timelineBins(item.points??[],elapsed,item.bucketMs);
  const values=bins.map(b=>b.count===0?null:interval?b.ms/b.count:b.count*1000/b.ms);
  const reference=interval?(item.average&&item.average>0?1000/item.average:null):item.average;
  return <LineGraph values={values} unit={interval?'ms':'FPS'} elapsed={elapsed} bucketWidth={width} reference={reference}
    bucketLabel={item.recordingElapsedMs==null?'Legacy observed-time samples':item.bucketMs?'Stored resolution '+(item.bucketMs/1000)+'s; missing samples left blank':undefined}/>;
}

export function HistoryScreen({labels, running, revision}: {labels: Record<string, string>; running: boolean; revision?: string}) {
  const [rows, setRows] = useState<Session[]>([]);
  const [selected, setSelected] = useState<Session | null>(null);
  const [comparing, setComparing] = useState(false);
  const [other, setOther] = useState<Session | null>(null);
  const [more, setMore] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const activeRequest = useRef(false);
  const reloadPending = useRef(false);
  const mounted = useRef(true);
  const load = useCallback(async (offset = 0) => {
    if (activeRequest.current) {if(offset===0)reloadPending.current=true;return;}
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
  useEffect(()=>{if(!running)void load();},[running,revision,load]);
  useEffect(()=>{if(!busy&&reloadPending.current){reloadPending.current=false;void load();}},[busy,load]);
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
});
