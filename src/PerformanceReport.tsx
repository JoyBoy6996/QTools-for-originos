import React,{useMemo,useState,useEffect} from 'react';
import {Alert,NativeModules,TextInput,View} from 'react-native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Section,Surface,useUI} from './Design';
import {GameIcon} from './GameIcon';
import {ReportChart} from './ReportCharts';
import {ReportSession,ReportKind,Window,chartTitles,graphSeries,elapsed,fmt,finite,analysis,efficiency} from './ReportModel';
import {duration} from './UIModel';
const native=NativeModules.QTools;
function Stat({label,value}:{label:string;value:string}){const {p}=useUI();return <View style={{flexBasis:'30%',flexGrow:1,minWidth:86,gap:4,padding:9,backgroundColor:p.raised,borderRadius:12}}><Copy muted style={{fontSize:11}}>{label}</Copy><Copy style={{fontSize:20,fontWeight:'700',fontVariant:['tabular-nums']}}>{value}</Copy></View>;}
function Stats({items}:{items:[string,string][]}){return <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{items.map(([label,value])=><Stat key={label} label={label} value={value}/>)}</View>;}
function Fold({title,subtitle,initial=false,children}:{title:string;subtitle?:string;initial?:boolean;children:React.ReactNode}){
 const [open,setOpen]=useState(initial);
 return <Surface><Row title={title} subtitle={subtitle} onPress={()=>setOpen(v=>!v)} tail={<Copy muted>{open?'−':'+'}</Copy>}/>{open?<View style={{gap:12}}><Divider/>{children}</View>:null}</Surface>;
}
function ChartBlock({item,kind,cursor,setCursor,window,setWindow,onDrag,onFull}:{item:ReportSession;kind:ReportKind;cursor:number|null;setCursor:(at:number|null)=>void;window:Window;setWindow:(w:Window)=>void;onDrag:(b:boolean)=>void;onFull:(k:ReportKind)=>void}){
 const series=useMemo(()=>graphSeries(item,kind),[item,kind]);
 const recent=kind==='recent';
 const recentTotal=Math.max(1,item.frameTimes?.length??0);
 const [rw,setRW]=useState<Window>({start:0,end:recentTotal}),[rc,setRC]=useState<number|null>(null);
 return <View style={{gap:6}}><Row title={chartTitles[kind]} onPress={()=>onFull(kind)} tail={<Glyph name="expand" size={18}/>}/>
 <ReportChart series={series} total={recent?recentTotal:elapsed(item)} cursor={recent?rc:cursor} setCursor={recent?setRC:setCursor} window={recent?rw:window} setWindow={recent?setRW:setWindow} indices={recent} onDrag={onDrag} showRange={kind!=='fps'&&kind!=='recent'}/></View>;
}
export function PerformanceReport({item,labels,onDrag,onFull,onCompare,onDelete}:{item:ReportSession;labels:Record<string,string>;onDrag:(b:boolean)=>void;onFull:(k:ReportKind)=>void;onCompare:()=>void;onDelete:()=>void}){
 const {p}=useUI(),total=elapsed(item),t=item.telemetry,stat=item.frameStatistics,tracks=t?.series??{};
 const [cursor,setCursor]=useState<number|null>(null),[window,setWindow]=useState<Window>({start:0,end:total}),[cores,setCores]=useState(false);
 const [note,setNote]=useState(item.note??''),[saved,setSaved]=useState(item.note??''),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [socThreshold,setSocThreshold]=useState('90'),[batteryThreshold,setBatteryThreshold]=useState('45');
 const soc=Number(socThreshold),batt=Number(batteryThreshold),validThreshold=Number.isFinite(soc)&&soc>=40&&soc<=150&&Number.isFinite(batt)&&batt>=20&&batt<=80;
 const warnings=useMemo(()=>analysis(item,validThreshold?soc:90,validThreshold?batt:45),[item,validThreshold,soc,batt]);
 const chart=(kind:ReportKind)=><ChartBlock key={kind} item={item} kind={kind} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={onDrag} onFull={onFull}/>;
 const coverage=finite(item.observedMs)&&finite(item.recordingElapsedMs)&&item.recordingElapsedMs>0?Math.min(100,100*item.observedMs/item.recordingElapsedMs):null;
 async function save(){if(busy)return;setBusy(true);setError('');setNotice('');try{await native.saveSessionNote(item.id,note);setSaved(note);setNotice('Notes saved.');}catch(e){setError(String(e));}finally{setBusy(false);}}
 async function exportFile(format:string){if(busy)return;setBusy(true);setError('');setNotice('');try{if(note!==saved){await native.saveSessionNote(item.id,note);setSaved(note);}await native.exportSession(item.id,format);}catch(e){setError(String(e));}finally{setBusy(false);}}
 const label=labels[item.packageName]??item.packageName;
 const battery=tracks.batteryPercent;
 const metadata=t?.metadata;
 const power=efficiency(item);
 return <>
 <Surface><View style={{flexDirection:'row',alignItems:'center',gap:12}}><GameIcon pkg={item.packageName} label={label}/><View style={{flex:1}}><Copy style={{fontSize:21,fontWeight:'700'}}>{label}</Copy><Copy muted>{new Date(item.startedAt).toLocaleString()}</Copy><Copy muted>{duration(item.recordingElapsedMs??item.observedMs)} · {item.historyStatus==='interrupted'?'Interrupted':'Completed'}</Copy></View></View>
 <Copy muted style={{fontSize:12,letterSpacing:1}}>AVERAGE FPS</Copy><Copy style={{fontSize:52,fontWeight:'800',color:p.accent}}>{fmt(item.average)}</Copy>
 <Stats items={[[stat?'1% low':'Recent 1% low',fmt(item.low)],['5% low',fmt(stat?.low5)],['0.1% low',fmt(stat?.low01)],['Frame-time jitter',fmt(stat?.jitter)+'%'],['Avg discharge',fmt(t?.averageDischargeW)+' W'],['Peak battery',fmt(tracks.batteryC?.max)+'°C'],['Coverage',fmt(coverage)+'%'],['Intervals',String(item.frames??'—')],['Energy',fmt(t?.energyWh,2)+' Wh']]}/>
 <View style={{flexDirection:'row',gap:8,flexWrap:'wrap'}}><View style={{flexGrow:1}}><Action title="Compare" onPress={onCompare}/></View><View style={{flexGrow:1}}><Action title="Export" onPress={()=>Alert.alert('Export report','Choose a format',[{text:'CSV',onPress:()=>void exportFile('csv')},{text:'JSON',onPress:()=>void exportFile('json')},{text:'PDF / image',onPress:()=>Alert.alert('Visual report','Choose format',[{text:'PDF',onPress:()=>void exportFile('pdf')},{text:'PNG image',onPress:()=>void exportFile('png')},{text:'Cancel',style:'cancel'}])}])} disabled={busy}/></View></View>
 </Surface>
 {warnings.length?<Surface><Copy style={{fontWeight:'700',color:p.warning}}>Performance observations</Copy>{warnings.map(w=><Copy key={w} style={{fontSize:13}}>{w}</Copy>)}</Surface>:null}
 {!t?<Surface><Copy muted>This recording predates hardware recording, or no hardware samples were captured. Existing FPS data is retained.</Copy></Surface>:null}
 <Fold title="Session notes & device" subtitle="Recorded metadata and editable notes">
 {metadata?Object.entries(metadata).map(([k,v])=><Row key={k} title={({device:'Device',android:'Android version',soc:'SoC',appVersion:'App version'} as Record<string,string>)[k]??k} tail={<Copy style={{maxWidth:'58%',textAlign:'right'}}>{String(v??'—')}</Copy>}/>):<Copy muted>No recorded device metadata.</Copy>}
 <TextInput value={note} onChangeText={setNote} maxLength={2000} multiline placeholder="Graphics settings, game mode, conditions…" placeholderTextColor={p.muted} accessibilityLabel="Session notes" style={{minHeight:94,color:p.ink,backgroundColor:p.raised,padding:12,borderRadius:12,textAlignVertical:'top'}}/>
 <Action title={busy?'Working…':note===saved?'Notes saved':'Save notes'} disabled={busy||note===saved} onPress={()=>void save()}/>
 </Fold>
 <Fold title="Performance" initial subtitle="FPS, frame pacing and stability">
 {chart('overview')}{chart('fps')}{chart('interval')}
 <Stats items={[[item.minimumKind==='interval'?'Min interval FPS':'Minimum FPS',fmt(item.minimum)],['Max interval FPS',fmt(item.maximum)],['P50 (ms)',fmt(stat?.p50,2)],['P95 (ms)',fmt(stat?.p95,2)],['P99 (ms)',fmt(stat?.p99,2)],['P99.9 (ms)',fmt(stat?.p999,2)],['Over 33.3ms',String(stat?.over33??'—')],['Over 50ms',String(stat?.over50??'—')],['Over 100ms',String(stat?.over100??'—')]]}/>
 {stat?.ranges?<Surface><Copy style={{fontWeight:'700'}}>Presentation interval distribution</Copy>{['≤8.33ms','8.33–16.67ms','16.67–33.33ms','33.33–50ms','>50ms'].map((n,i)=><Row key={n} title={n} tail={<Copy>{fmt(100*(stat.ranges?.[i]??0)/Math.max(1,item.frames??1))}% · {stat.rangeMs?duration(stat.rangeMs[i]):'—'}</Copy>}/>)}</Surface>:null}
 <Copy muted style={{fontSize:12}}>Full-session percentiles and slow-tail FPS are histogram estimates. Jitter is frame-interval coefficient of variation (standard deviation / mean × 100). Long intervals are not deadline-jank counts.</Copy>
 {chart('recent')}
 </Fold>
 <Fold title="Processor & graphics" subtitle="CPU policies, GPU and frequencies">
 {chart('cpuUsage')}{chart('cpuFrequency')}
 <Row title="Individual CPU cores" subtitle="Show individual cores in addition to policy averages" onPress={()=>setCores(v=>!v)} tail={<Copy>{cores?'On':'Off'}</Copy>}/>
 {cores?<>{chart('coreUsage')}{chart('coreFrequency')}</>:null}
 {chart('limits')}{chart('gpu')}
 <Copy muted style={{fontSize:12}}>Cluster lines average measured cores in the same detected CPUFreq policy. No policy is guessed for an unidentified core.</Copy>
 </Fold>
 <Fold title="Temperatures & thermal" subtitle="Named sensors and thermal severity">
 {chart('temperature')}{chart('batteryTemperature')}{chart('thermal')}
 <Copy muted>Report warning thresholds (°C; not device safety limits)</Copy>
 <View style={{flexDirection:'row',gap:10}}>{([{label:'CPU/GPU',value:socThreshold,set:setSocThreshold},{label:'Battery',value:batteryThreshold,set:setBatteryThreshold}]).map(v=><View key={v.label} style={{flex:1,gap:5}}><Copy muted>{v.label}</Copy><TextInput accessibilityLabel={v.label+' warning threshold'} value={v.value} onChangeText={v.set} keyboardType="numeric" maxLength={3} style={{backgroundColor:p.raised,color:p.ink,padding:12,borderRadius:10}}/></View>)}</View>
 {!validThreshold?<ErrorText text="Enter CPU/GPU 40–150°C and battery 20–80°C; defaults used until valid."/>:null}
 </Fold>
 <Fold title="Battery & power" subtitle="Device-wide energy and discharge">
 <Stats items={[[ 'First charge',fmt(battery?.first,0)+'%'],['Last charge',fmt(battery?.last,0)+'%'],['Net drain',finite(battery?.first)&&finite(battery?.last)?fmt(battery.first-battery.last,0)+' pp':'—'],['Avg discharge',fmt(t?.averageDischargeW,2)+' W'],['Peak discharge',finite(tracks.batteryPowerW?.min)&&tracks.batteryPowerW.min<0?fmt(-tracks.batteryPowerW.min,2)+' W':'—'],['FPS/W',fmt(power,2)],['Discharged',fmt(t?.energyWh,3)+' Wh'],['Charged',fmt(t?.chargingWh,3)+' Wh'],['Power coverage',fmt(100*(t?.powerCoverageMs??0)/total)+'%']]}/>
 {chart('power')}{chart('electrical')}
 <Copy muted style={{fontSize:12}}>Signed battery power is voltage × current; negative means discharge. Energy integrates adjacent valid readings only, excluding gaps and sign crossings. FPS/W requires at least 80% measured FPS and discharge coverage; it is a device-wide approximation.</Copy>
 </Fold>
 <Fold title="Memory, storage & network" subtitle="Resource activity">
 {chart('memory')}{chart('storage')}{chart('network')}{chart('display')}
 <Stats items={[[ 'Received',finite(t?.receivedBytes)?fmt(t.receivedBytes/1048576,2)+' MiB':'—'],['Sent',finite(t?.sentBytes)?fmt(t.sentBytes/1048576,2)+' MiB':'—']]}/>
 <Copy muted>Network and storage figures are device-wide or data-volume activity, not per-game attribution. Received/sent count valid adjacent counter deltas.</Copy>
 </Fold>
 <Fold title="Applications & measurement quality" subtitle="Observed application performance and source coverage">
 {(item.appStats??[]).map(a=><View key={a.packageName} style={{gap:4}}><Row title={labels[a.packageName]??a.packageName} subtitle={'Observed '+duration(a.observedMs)+' · '+a.frames+' intervals'} tail={<Copy>{fmt(a.average)} FPS</Copy>}/><Divider/></View>)}
 {!item.appStats?.length?<Copy muted>{(item.apps??[item.packageName]).map(a=>labels[a]??a).join(', ')}</Copy>:null}
 <Copy muted>Detected foreground changes: {t?.appEvents?.length??0}. Observed time does not equal app dwell time.</Copy>
 {(t?.appEvents??[]).slice(0,512).map((e,i)=><Row key={i} title={labels[e.packageName]??e.packageName} tail={<Copy muted>{duration(e.ms)}</Copy>}/>)}
 <Stats items={[[ 'Elapsed',duration(total)],['Observed',duration(item.observedMs)],['Read errors',String(t?.failedReads??'—')],['Discarded',String(t?.discardedSamples??'—')],['Hardware resolution',t?fmt(t.bucketMs/1000,1)+'s':'—']]}/>
 {Object.entries(tracks).map(([k,v])=><Row key={k} title={k} subtitle={(v.sources??[]).join(', ')} tail={<Copy muted>{fmt(100*v.coveredMs/total,0)}%</Copy>}/>)}
 <Copy muted>Coverage is an estimate from adjacent valid samples. Missing values are not replaced with zero. Long recordings use bounded min/mean/max buckets.</Copy>
 </Fold>
 <Fold title="Export session" subtitle="Files are created locally and shared through Android">
 {(['csv','json','pdf','png'] as const).map(k=><Action key={k} disabled={busy} title={k==='png'?'Share report image':'Export '+k.toUpperCase()} onPress={()=>void exportFile(k)}/>)}
 <Copy muted>CSV and JSON contain recorded data. PDF includes summaries and hardware plots; the PNG is a compact summary image.</Copy>
 </Fold>
 <ErrorText text={error}/>{notice?<Copy muted>{notice}</Copy>:null}
 <Action title="Delete session" disabled={busy} onPress={onDelete}/>
 </>;
}
export function FullReportGraph({item,kind,onDrag}:{item:ReportSession;kind:ReportKind;onDrag:(v:boolean)=>void}){
 const total=kind==='recent'?Math.max(1,item.frameTimes?.length??0):elapsed(item),series=useMemo(()=>graphSeries(item,kind),[item,kind]);
 const [cursor,setCursor]=useState<number|null>(null),[window,setWindow]=useState<Window>({start:0,end:total});
 return <><Section>{chartTitles[kind]}</Section><ReportChart tall series={series} total={total} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={onDrag} indices={kind==='recent'}/></>;
}
export function CompareReport({a,b,onDrag}:{a:ReportSession;b:ReportSession;onDrag:(active:boolean)=>void}){
 const total=Math.max(elapsed(a),elapsed(b)),[cursor,setCursor]=useState<number|null>(null),[window,setWindow]=useState<Window>({start:0,end:total}),[kind,setKind]=useState<ReportKind>('fps');
 const series=useMemo(()=>[...graphSeries(a,kind).map(s=>({...s,id:'a:'+s.id,label:'A · '+s.label,color:kind==='fps'||kind==='interval'?'#56B4E9':s.color})),...graphSeries(b,kind).map(s=>({...s,id:'b:'+s.id,label:'B · '+s.label,color:kind==='fps'||kind==='interval'?'#E69F00':s.color,dash:true}))],[a,b,kind]);
 useEffect(()=>{setCursor(null);setWindow({start:0,end:total});},[a.id,b.id,total]);
 return <Surface><Section>Overlay comparison</Section><Copy muted>Aligned by elapsed recording time. A is solid; B is dashed. The shorter recording ends at its own duration.</Copy>
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{(['fps','interval','power','temperature','memory','gpu'] as const).map(k=><Action key={k} title={chartTitles[k]} primary={k===kind} onPress={()=>setKind(k)}/>)}</View>
 <ReportChart series={series} total={total} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={onDrag}/>
 <Stats items={[[ 'Avg FPS B − A',finite(a.average)&&finite(b.average)?fmt(b.average-a.average):'—'],['1% low B − A',a.frameStatistics&&b.frameStatistics&&finite(a.low)&&finite(b.low)?fmt(b.low-a.low):'—'],['Energy B − A',finite(a.telemetry?.energyWh)&&finite(b.telemetry?.energyWh)?fmt(b.telemetry.energyWh-a.telemetry.energyWh,3)+' Wh':'—']]}/>
 <Copy muted>Compare equivalent workloads, duration, measurement coverage and sensor sources. Legacy and full-session lows are not directly comparable.</Copy></Surface>;
}
