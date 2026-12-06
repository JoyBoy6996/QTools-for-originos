import React, {useEffect, useState, useCallback, useRef} from 'react';
import {Alert, NativeModules, Pressable, Share, StyleSheet, Text, View} from 'react-native';
import {GameIcon} from './GameIcon';

export type Session = {id: string; packageName: string; startedAt: number; updatedAt: number;
  historyStatus: string; average?: number | null; minimum?: number | null; maximum?: number | null;
  low?: number | null; frames?: number; observedMs?: number; gaps?: number; overlapLosses?: number;
  automatic?: boolean; points?: {ms: number; fps: number}[]; frameTimes?: number[]};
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

export function HistoryScreen({labels, running}: {labels: Record<string, string>; running: boolean}) {
  const [rows, setRows] = useState<Session[]>([]);
  const [selected, setSelected] = useState<Session | null>(null);
  const [compare, setCompare] = useState<string[]>([]);
  const [filter, setFilter] = useState<string | null>(null);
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
      if (offset === 0) {setCompare([]); setFilter(null);}
    } catch (e) {if (mounted.current) setError(String(e));}
    finally {activeRequest.current = false; if (mounted.current) setBusy(false);}
  }, []);
  useEffect(() => {mounted.current = true; void load(); return () => {mounted.current = false;};}, [load]);
  async function open(id: string) {
    if (activeRequest.current) return;
    activeRequest.current = true; setBusy(true); setError('');
    try {const detail = JSON.parse(await native.historyDetail(id)) as Session; if (mounted.current) setSelected(detail);}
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
          if (mounted.current) {setSelected(null); setRows(old => old.filter(x => x.id !== item.id)); setCompare(old => old.filter(x => x !== item.id));}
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
      'Status: ' + statusLabel(item.historyStatus), 'Mode: ' + (item.automatic ? 'Automatic' : 'Manual'),
      'Observed time: ' + duration(item.observedMs), 'Average FPS: ' + fmt(item.average),
      'Min / max sample FPS: ' + fmt(item.minimum) + ' / ' + fmt(item.maximum),
      'Recent 1% low FPS: ' + fmt(item.low), 'Counted intervals: ' + (item.frames ?? 0),
      'Discontinuities: ' + (item.gaps ?? 0), 'Buffer overlap losses: ' + (item.overlapLosses ?? 0),
      'Statistics exclude unobserved gaps. Includes app rendering such as menus; not gameplay-only.',
      '', 'Observed time (ms),Sample FPS', ...(item.points ?? []).map(p => p.ms + ',' + p.fps),
      '', 'Recent frame intervals (ms)', ...(item.frameTimes ?? []).map(v => String(v)),
    ].join('\n');
    try {await Share.share({message:report, title:'QStats performance report'});}
    catch(e) {setError(String(e));}
  }
  const compared = rows.filter(x => compare.includes(x.id));
  const shown = filter ? rows.filter(x => x.packageName === filter) : rows;
  if (selected) return <View style={s.stack}>
    <Pressable onPress={() => setSelected(null)} style={s.button}><Text style={s.label}>‹ All sessions</Text></Pressable>
    <View style={s.card}><View style={s.row}><GameIcon pkg={selected.packageName} label={titleFor(selected.packageName, labels)} />
      <View style={s.flex}><Text style={s.heading}>{titleFor(selected.packageName, labels)}</Text><Text style={s.muted}>{statusLabel(selected.historyStatus)} · {new Date(selected.startedAt).toLocaleString()}</Text></View></View>
      <Text style={s.hero}>{fmt(selected.average)} <Text style={s.label}>AVG FPS</Text></Text>
      <Text style={s.muted}>Observed {duration(selected.observedMs)} · {selected.frames ?? 0} intervals</Text>
      <Text style={s.label}>Min {fmt(selected.minimum)} · Max {fmt(selected.maximum)} · 1% low {fmt(selected.low)}</Text>
      <Text style={s.muted}>Gaps {selected.gaps ?? 0} · Buffer losses {selected.overlapLosses ?? 0}</Text>
      <Text style={s.muted}>Partial coverage possible. 1% low is recent, not full-session.</Text>
    </View>
    <Text style={s.heading}>Sample FPS</Text>
    <Chart key={selected.id + 'fps'} values={(selected.points ?? []).map(p => p.fps)} times={(selected.points ?? []).map(p => p.ms)} unit="FPS"/>
    <Text style={s.heading}>Recent frame times</Text>
    <Chart key={selected.id + 'ft'} values={selected.frameTimes ?? []} unit="ms"/>
    <Pressable style={s.button} onPress={() => void share(selected)}><Text style={s.label}>Share performance report</Text></Pressable>
    <Pressable disabled={busy} style={s.button} onPress={() => remove(selected)}><Text style={s.danger}>Delete session</Text></Pressable>
    {error ? <Text style={s.danger}>{error}</Text> : null}
  </View>;
  return <View style={s.stack}>
    <Text style={s.heading}>Session history</Text>
    <Text style={s.muted}>Saved on this device. Game switches and stops finalize sessions. {running ? 'Active game is not listed until finalized.' : ''}</Text>
    <Pressable disabled={busy} style={s.button} onPress={() => void load()}><Text style={s.label}>{busy ? 'Loading…' : 'Refresh history'}</Text></Pressable>
    {rows.length > 0 && <View style={s.stack}>
      <Text style={s.muted}>Filter loaded sessions by game</Text>
      <Pressable style={s.button} onPress={() => setFilter(null)}><Text style={filter == null ? s.accent : s.label}>All games</Text></Pressable>
      {[...new Set(rows.map(x => x.packageName))].map(pkg => <Pressable key={pkg} style={s.button} onPress={() => setFilter(pkg)}>
        <Text style={filter === pkg ? s.accent : s.label}>{titleFor(pkg, labels)}</Text></Pressable>)}
    </View>}
    {compared.length === 2 && <View style={s.card}>
      <Text style={s.heading}>Compare selected sessions</Text>
      {compared.map((item, i) => <View key={item.id} style={s.stack}>
        <Text style={s.label}>{i + 1}. {titleFor(item.packageName, labels)} · {new Date(item.startedAt).toLocaleString()}</Text>
        <Text style={s.accent}>Avg {fmt(item.average)} · 1% low {fmt(item.low)}</Text>
        <Text style={s.muted}>Observed {duration(item.observedMs)} · gaps {item.gaps ?? 0}</Text>
      </View>)}
      <Text style={s.muted}>Compare similar game settings and durations; missing intervals and loading can affect results.</Text>
    </View>}
    {shown.map(item => <View key={item.id} style={s.card}>
      <Pressable onPress={() => void open(item.id)} disabled={busy} style={s.row}>
        <GameIcon pkg={item.packageName} label={titleFor(item.packageName, labels)}/>
        <View style={s.flex}><Text style={s.label}>{titleFor(item.packageName, labels)}</Text>
          <Text style={s.muted}>{new Date(item.startedAt).toLocaleString()}</Text><Text style={s.muted}>{statusLabel(item.historyStatus)} · {duration(item.observedMs)} observed</Text></View>
        <Text style={s.accent}>{fmt(item.average)}</Text>
      </Pressable>
      <Pressable onPress={() => setCompare(old => old.includes(item.id) ? old.filter(id => id !== item.id) : [...old.slice(-1),item.id])}>
        <Text style={s.muted}>{compare.includes(item.id) ? '✓ Selected for comparison' : '+ Select for comparison'}</Text>
      </Pressable>
    </View>)}
    {!busy && rows.length === 0 && <Text style={s.muted}>No saved sessions yet. Play a monitored game, then stop monitoring.</Text>}
    {more && <Pressable disabled={busy} onPress={() => void load(rows.length)} style={s.button}><Text style={s.label}>Load more</Text></Pressable>}
    {error ? <Text style={s.danger}>{error}</Text> : null}
  </View>;
}
const s = StyleSheet.create({
  stack:{gap:12}, card:{backgroundColor:'#151e29',borderRadius:18,padding:16,gap:12,borderWidth:1,borderColor:'#263344'},
  button:{backgroundColor:'#223142',borderRadius:12,padding:14}, row:{flexDirection:'row',alignItems:'center',gap:12},
  flex:{flex:1}, heading:{fontSize:21,fontWeight:'700',color:'#edf5ff'}, label:{color:'#edf5ff',fontWeight:'600'},
  muted:{color:'#99aabb',fontSize:12}, accent:{color:'#a9e8ce',fontWeight:'700'}, danger:{color:'#fca5a5'},
  hero:{fontSize:38,fontWeight:'700',color:'#a9e8ce'}, chartCard:{backgroundColor:'#151e29',borderRadius:14,padding:12,gap:8},
  chart:{height:104,flexDirection:'row',alignItems:'flex-end',borderBottomColor:'#425267',borderBottomWidth:1},
  barSlot:{flex:1,height:'100%',justifyContent:'flex-end',alignItems:'center'},
});
