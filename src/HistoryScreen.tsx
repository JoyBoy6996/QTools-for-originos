import React, {useEffect, useState, useCallback, useRef} from 'react';
import {Alert, AppState, NativeModules, Pressable, Share, StyleSheet, Text, View} from 'react-native';
import {GameIcon} from './GameIcon';

export type Session = {id: string; packageName: string; startedAt: number; updatedAt: number;
  historyStatus: string; average?: number | null; minimum?: number | null; maximum?: number | null;
  low?: number | null; frames?: number; observedMs?: number; gaps?: number; overlapLosses?: number;
  automatic?: boolean; recordingElapsedMs?: number; apps?: string[]; bucketMs?: number; minimumKind?: string;
  points?: {ms: number; fps: number; count?: number; observedMs?: number}[]; frameTimes?: number[]};
const native = NativeModules.QStats;
const fmt = (v?: number | null) => v == null || !Number.isFinite(v) ? '—' : v.toFixed(1);
const duration = (ms = 0) => {const sec = Math.max(0, Math.round(ms / 1000)); return Math.floor(sec / 60) + 'm ' + sec % 60 + 's';};
const titleFor = (pkg: string, labels: Record<string, string>) => labels[pkg] ?? pkg;
const statusLabel = (status: string) => status === 'switched' ? 'Game switched' : status === 'interrupted' ? 'Interrupted' : 'Completed';

function Chart({values, unit, times}: {values: number[]; unit: string; times?: number[]}) {
  const [chosen, setChosen] = useState<number | null>(null);
  const step = Math.max(1, Math.ceil(values.length / 80));
  const bars = values.map((value, i) => ({value, i})).filter(x => x.i % step === 0 || x.i === values.length - 1);
  const scale = Math.max(unit === 'ms' ? 20 : 60, ...bars.map(x => x.value));
  const selected = chosen != null && chosen < values.length ? chosen : null;
  if (bars.length === 0) return <Text style={s.muted}>No chart samples captured.</Text>;
  return <View style={s.chartCard}>
    <Text style={s.muted}>{selected == null ? 'Tap a bar to inspect' :
      (times ? (times[selected] / 1000).toFixed(1) + ' s · ' : 'Interval ' + (selected + 1) + ' · ') + fmt(values[selected]) + ' ' + unit}</Text>
    <Text style={s.muted}>{fmt(scale)} {unit}</Text>
    <View style={s.chart}>{bars.map(({value, i}) => <Pressable key={i}
      accessibilityLabel={fmt(value) + ' ' + unit} onPress={() => setChosen(i)}
      style={s.barSlot}><View style={{height: (Math.max(1, value / scale * 100) + '%') as `${number}%`, backgroundColor: selected === i ? '#ffffff' : '#81e6bd', width:'85%', borderRadius:2}} /></Pressable>)}</View>
    <Text style={s.muted}>0 · {times ? 'Observed interval time' : 'Recent frame intervals'} · {step > 1 ? 'Sampled for display' : 'Tap to inspect'}</Text>
  </View>;
}

/** Five equal elapsed-time sections. Empty time buckets remain empty. */
function Timeline({item, interval = false}: {item: Session; interval?: boolean}) {
  const [chosen,setChosen] = useState<number | null>(null);
  const elapsed = item.recordingElapsedMs ?? item.observedMs ?? 0;
  const bins = Array.from({length:60},()=>({count:0,ms:0}));
  for (const point of item.points ?? []) {
    if (!Number.isFinite(point.ms) || !Number.isFinite(point.fps) || point.fps<=0 || elapsed<=0) continue;
    const index = Math.max(0,Math.min(59,Math.floor(point.ms/elapsed*60)));
    const count = point.count ?? 1;
    const ms = point.observedMs ?? 1000/point.fps*count;
    if (count<=0 || ms<=0) continue;
    bins[index].count += count; bins[index].ms += ms;
  }
  const values = bins.map(b=>b.count===0 ? null : interval ? b.ms/b.count : b.count*1000/b.ms);
  const peak=Math.max(interval?20:60,...values.map(v=>v??0));
  const unit=interval?'ms':'FPS';
  const time=(ms:number)=>{const sec=ms/1000;return sec>=60?(sec/60).toFixed(sec%60===0?0:1)+'m':sec.toFixed(sec<10?1:0)+'s';};
  return <View style={s.chartCard}>
    <Text style={s.muted}>{chosen==null?'Tap a bar to inspect':time(elapsed*chosen/60)+'–'+time(elapsed*(chosen+1)/60)+' · '+fmt(values[chosen])+' '+unit}</Text>
    <Text style={s.muted}>{fmt(peak)} {unit}</Text>
    <View style={s.timeline}>{Array.from({length:5},(_,section)=><View key={section} style={[s.timelineSection,section>0&&s.timelineDivider]}>
      {values.slice(section*12,section*12+12).map((v,i)=><Pressable key={i} accessibilityLabel={v==null?'No measured data':fmt(v)+' '+unit}
        onPress={()=>setChosen(section*12+i)} style={s.barSlot}>
        {v==null?null:<View style={{height:(Math.max(1,v/peak*100)+'%') as `${number}%`,backgroundColor:chosen===section*12+i?'#fff':'#81e6bd',width:'85%'}}/>}
      </Pressable>)}
    </View>)}</View>
    <View style={s.timelineLabels}>{Array.from({length:6},(_,i)=><Text key={i} style={s.axisText}>{time(elapsed*i/5)}</Text>)}</View>
    <Text style={s.muted}>{item.recordingElapsedMs==null?'Legacy session: observed-time samples may omit the beginning.':'Elapsed recording time · five equal sections · empty bars mean no stored sample.'}</Text>
    {item.bucketMs ? <Text style={s.muted}>Stored bucket width {time(item.bucketMs)}; longer recordings are coarsened across the full timeline.</Text>:null}
  </View>;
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
      'QStats performance report', titleFor(item.packageName, labels), item.packageName,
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
    try {await Share.share({message:report, title:'QStats performance report'});}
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
