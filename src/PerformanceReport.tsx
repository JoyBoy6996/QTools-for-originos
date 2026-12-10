import React,{useMemo,useState,useEffect,useRef,useCallback} from 'react';
import {NativeModules,TextInput,Text,View,Pressable,Modal,FlatList,DeviceEventEmitter,ScrollView} from 'react-native';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI,ThemedSwitch,ModalFrame} from './Design';
import {GameIcon} from './GameIcon';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {ReportChart} from './ReportCharts';
import {ReportSession,ReportKind,Window,chartTitles,graphSeries,compactSeries,compactTitles,primaryKinds,secondaryKinds,reportSummary,thermalHeadline,elapsed,fmt,finite,analysis,efficiency,transferMiB,energyDelta,displayDelta,normalizeWindow,reportColor,fpsResolution} from './ReportModel';
import {duration} from './UIModel';
import {exportFormats,ExportFormat,ExportDestination,sessionLabel} from './QualityModel';
const native=NativeModules.QTools;
export function ReportIcon({name,label,onPress,disabled=false}:{name:string;label:string;onPress:()=>void;disabled?:boolean}){
 const {p,tap}=useUI();return <Pressable accessibilityLabel={label} accessibilityRole="button" disabled={disabled} onPress={()=>{tap();onPress();}} hitSlop={4} style={{width:48,height:48,alignItems:'center',justifyContent:'center',opacity:disabled ? .4 : 1}}><Glyph name={name} color={p.ink} size={20}/></Pressable>;
}
function Stat({label,value}:{label:string;value:string}){const {p}=useUI();return <View style={{flexBasis:'45%',flexGrow:1,minWidth:110,gap:4,padding:12,backgroundColor:p.raised,borderRadius:8}}><Copy muted style={{fontSize:12}}>{label}</Copy><Copy style={{fontSize:20,fontWeight:'600',fontVariant:['tabular-nums']}}>{value}</Copy></View>;}
function Stats({items}:{items:[string,string][]}){return <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{items.map(([label,value])=><Stat key={label} label={label} value={value}/>)}</View>;}
function Fold({title,subtitle,initial=false,children}:{title:string;subtitle?:string;initial?:boolean;children:React.ReactNode}){
 const [open,setOpen]=useState(initial);return <Surface><Row title={title} subtitle={subtitle} onPress={()=>setOpen(v=>!v)} tail={<Copy muted>{open?'−':'+'}</Copy>}/>{open?<View style={{gap:12}}><Divider/>{children}</View>:null}</Surface>;
}
const ChartBlock=React.memo(function ChartBlock({item,kind,cursor,setCursor,window,setWindow,onDrag,onFull,compact=false}:{item:ReportSession;kind:ReportKind;cursor:number|null;setCursor:(at:number|null)=>void;window:Window;setWindow:(w:Window)=>void;onDrag:(b:boolean)=>void;onFull:(k:ReportKind,cursor?:number|null,window?:Window)=>void;compact?:boolean}){
 const {quality,saveQuality}=useUI();
 const coreKind=kind==='cpuUsage'?'coreUsage':kind==='cpuFrequency'?'coreFrequency':null;
 const hasCores=useMemo(()=>coreKind!==null&&compactSeries(item,coreKind).length>0,[item,coreKind]);
 const individual=quality.individualCpu&&hasCores;
 const actual=individual&&coreKind?coreKind:kind;
 const series=useMemo(()=>compact?compactSeries(item,actual):graphSeries(item,actual),[item,actual,compact]);
 const recent=kind==='recent',recentTotal=Math.max(1,item.frameTimes?.length??0);
 const [rw,setRW]=useState<Window>({start:0,end:recentTotal}),[rc,setRC]=useState<number|null>(null);
 const track=item.telemetry?.series, temp=track?.cpuTemperature,power=track?.batteryPowerW;
 const peakRecorded=Boolean(item.fpsDetail?.length)||item.points?.some(p=>finite(p.peakMs)&&p.peakMs>0);
 const footer=kind==='overview'||kind==='fps'?fpsResolution(item):kind==='interval'? (peakRecorded?'MAX ':'MAX AVG ')+fmt(series[0]?.points.length?Math.max(...series[0].points.map(p=>p.max)):null)+' ms':kind==='temperature'&&temp?'MAX '+fmt(temp.max)+'°   MIN '+fmt(temp.min)+'°   AVG '+fmt(temp.avg)+'°':kind==='power'&&power?'MAX '+fmt(-power.min,2)+' W   MIN '+fmt(-power.max,2)+' W   AVG '+fmt(-power.avg,2)+' W':undefined;
 return <ReportChart title={compactTitles[kind]??chartTitles[kind]} series={series} total={recent?recentTotal:elapsed(item)} cursor={recent?rc:cursor} setCursor={recent?setRC:setCursor} window={recent?rw:window} setWindow={recent?setRW:setWindow} indices={recent} onDrag={onDrag} showRange={kind!=='fps'&&kind!=='overview'&&kind!=='recent'} spikes={kind==='interval'} bucketPeak={Boolean(peakRecorded)} exclusiveOverlay={kind==='overview'} footer={footer} onFull={()=>onFull(actual,recent?rc:cursor,recent?rw:window)} individual={individual} preferenceKey={actual} onToggleCores={hasCores?()=>saveQuality(current=>({individualCpu:!current.individualCpu})):undefined}/>;
});
type MainProps={item:ReportSession;labels:Record<string,string>;onFull:(k:ReportKind,cursor?:number|null,window?:Window)=>void;onMore:()=>void;onCompare:()=>void;onDelete:()=>void;setHeader:(actions:()=>React.ReactNode)=>void};
export function PerformanceReport({item,labels,onFull,onMore,onCompare,onDelete,setHeader}:MainProps){
 const {p,quality,saveQuality,error:preferencesError,showDialog}=useUI(),inset=useSafeAreaInsets(),total=elapsed(item),metadata=item.telemetry?.metadata;
 const [cursor,setCursor]=useState<number|null>(null),[window,setWindow]=useState<Window>({start:0,end:total}),[dragging,setDragging]=useState(false);
 const drag=setDragging;
 const [note,setNote]=useState(item.note??''),[draft,setDraft]=useState(item.note??''),[editing,setEditing]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const lock=useRef(false),deleteRef=useRef(onDelete);deleteRef.current=onDelete;
 const [renaming,setRenaming]=useState(false),[nameDraft,setNameDraft]=useState(item.customName??''),[customName,setCustomName]=useState(item.customName??'');
 const [exporting,setExporting]=useState(false),[format,setFormat]=useState<ExportFormat>('pdf'),[dest,setDest]=useState<ExportDestination>('save'),[remember,setRemember]=useState(true);
 const [snack,setSnack]=useState<{message:string;path?:string;uri?:string;format?:ExportFormat}|null>(null);
 const snackTimer=useRef<ReturnType<typeof setTimeout>|null>(null),mounted=useRef(true);
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;if(snackTimer.current)clearTimeout(snackTimer.current);};},[]);
 const notify=useCallback((message:string,path?:string,uri?:string,fmt?:ExportFormat)=>{if(!mounted.current)return;if(snackTimer.current)clearTimeout(snackTimer.current);setSnack({message,path,uri,format:fmt});snackTimer.current=setTimeout(()=>setSnack(null),uri?7000:2800);},[]);
 const game=labels[item.packageName]??item.packageName,label=sessionLabel({...item,customName},labels), warning=thermalHeadline(item);
 const chartKinds=useMemo(()=>primaryKinds.filter(k=>compactSeries(item,k).length>0),[item]);
 const save=async()=>{if(lock.current)return;lock.current=true;setBusy(true);setError('');try{await native.saveSessionNote(item.id,draft);setNote(draft);setEditing(false);notify('Note saved');}catch(e){setError(String(e));}finally{lock.current=false;setBusy(false);}};
 const rename=async()=>{if(lock.current)return;lock.current=true;setBusy(true);setError('');try{
   const updated=JSON.parse(await native.renameSession(item.id,nameDraft.trim())) as ReportSession;
   setCustomName(updated.customName??'');DeviceEventEmitter.emit('qtools.historyRenamed',{id:updated.id,customName:updated.customName});
   setRenaming(false);notify(updated.customName?'Session renamed':'Original name restored');
 }catch(e){setError(String(e));}finally{lock.current=false;setBusy(false);}};
 const exportFile=useCallback(async(chosen:ExportFormat,destination:ExportDestination,store:boolean,fromDialog:boolean)=>{
   if(lock.current)return;lock.current=true;setBusy(true);setError('');
   try{
     if(destination==='save'){
       let folder=await native.getReportFolder();
       if(!folder){folder=await native.chooseReportFolder();if(!folder)return;}
       const saved=JSON.parse(await native.saveReportToDevice(item.id,chosen)) as {uri:string;name:string;path:string};
       setExporting(false);notify(chosen.toUpperCase()+' saved to QTools',saved.path,saved.uri,chosen);
     }else{await native.exportSession(item.id,chosen);setExporting(false);}
     if(fromDialog)saveQuality(store?{exportFormat:chosen,exportDestination:destination,rememberExport:true}:{rememberExport:false,exportFormat:'pdf',exportDestination:'save'});
   }catch(e){setError(String(e));if(!fromDialog)showDialog('Export failed',String(e));}
   finally{lock.current=false;setBusy(false);}
 },[item.id,notify,saveQuality,showDialog]);
 const changeFolder=async()=>{if(lock.current)return;lock.current=true;setBusy(true);setError('');try{const folder=await native.chooseReportFolder();if(folder)notify('QTools folder authorized');}catch(e){setError(String(e));}finally{lock.current=false;setBusy(false);}};
 const exportMenu=useCallback(()=>{setError('');setFormat(quality.rememberExport?quality.exportFormat:'pdf');setDest(quality.rememberExport?quality.exportDestination:'save');setRemember(quality.rememberExport);setExporting(true);},[quality.rememberExport,quality.exportFormat,quality.exportDestination]);
 const renameMenu=useCallback(()=>{setError('');setNameDraft(customName);setRenaming(true);},[customName]);
 const actions=useRef({onCompare,onMore,exportFile,exportMenu,renameMenu});actions.current={onCompare,onMore,exportFile,exportMenu,renameMenu};
 // Stable native header callback avoids repeated navigation option updates on preference or cursor changes.
 useEffect(()=>{setHeader(()=> <View style={{flexDirection:'row',alignItems:'center'}}><ReportIcon name="compare" label="Compare sessions" disabled={busy} onPress={()=>actions.current.onCompare()}/><ReportIcon name="share" label="Share report image" disabled={busy} onPress={()=>void actions.current.exportFile('png','share',false,false)}/><ReportIcon name="download" label="Export report" disabled={busy} onPress={()=>actions.current.exportMenu()}/><ReportIcon name="menu" label="Session actions" disabled={busy} onPress={()=>showDialog('Session actions','',[
 {text:'Rename session',icon:'note',onPress:()=>actions.current.renameMenu()},
 {text:'More metrics',icon:'FPS',onPress:()=>actions.current.onMore()},
 {text:'Delete session',icon:'trash',style:'destructive',onPress:()=>deleteRef.current()},
 {text:'Cancel',style:'cancel'}],'menu')}/></View>);},[setHeader,busy,showDialog]);
 const header=<View style={{gap:16}}>
 {warning?<Pressable accessibilityRole="button" onPress={()=>showDialog('Temperature warning',warning+'\nReport thresholds are not device safety limits. Time above threshold is estimated from adjacent samples.')}><Surface style={{padding:12,gap:4}}><View style={{flexDirection:'row',alignItems:'center',gap:7}}><Glyph name="thermal" color={p.warning} size={19}/><Copy style={{color:p.warning,fontWeight:'600',fontSize:13}}>High temperature</Copy></View><Copy muted style={{fontSize:12}}>{warning}</Copy></Surface></Pressable>:null}
 <Surface style={{padding:12,gap:12}}>
 <View style={{flexDirection:'row',alignItems:'center',gap:9}}><GameIcon pkg={item.packageName} label={game}/><View style={{flex:1,minWidth:0}}><Copy style={{fontSize:15,fontWeight:'600'}}>{label}{!customName&&metadata?.appVersion?' ('+metadata.appVersion+')':''}</Copy>{customName?<Copy muted style={{fontSize:12}}>{game}{metadata?.appVersion?' ('+metadata.appVersion+')':''}</Copy>:null}<Copy muted style={{fontSize:12}}>{duration(item.recordingElapsedMs??item.observedMs)} · {item.historyStatus==='interrupted'?'Interrupted':item.historyStatus==='recording'?'Recording':'Completed'}</Copy></View><View style={{alignItems:'flex-end'}}><Copy muted style={{fontSize:12}}>{new Date(item.startedAt).toLocaleDateString()}</Copy><Copy muted style={{fontSize:12}}>{new Date(item.startedAt).toLocaleTimeString()}</Copy></View></View>
 <Divider/><View style={{flexDirection:'row',flexWrap:'wrap',rowGap:14}}>{reportSummary(item).map((v,i)=><View key={i} style={{width:'50%',alignItems:'flex-start',gap:4,paddingHorizontal:4}}><Copy muted style={{fontSize:12}}>{v.label}</Copy><Text numberOfLines={1} adjustsFontSizeToFit minimumFontScale={.7} style={{fontSize:19,fontWeight:'600',color:p.accent,fontVariant:['tabular-nums'],maxWidth:'100%'}}>{v.value}</Text><Copy muted style={{fontSize:12,textAlign:'left'}}>{v.unit}</Copy></View>)}</View>
 {metadata?<><Divider/><View style={{flexDirection:'row',justifyContent:'space-between',gap:8}}>{[['cpu',metadata.soc],['display',metadata.device],['info',metadata.android?'Android '+metadata.android:null]].filter(v=>v[1]!=null).map(([icon,value],i)=><View key={i} style={{flex:1,flexDirection:'row',alignItems:'center',gap:4}}><Glyph name={String(icon)} color={p.muted} size={14}/><Copy muted style={{fontSize:12,flex:1}}>{String(value)}</Copy></View>)}</View></>:null}
 </Surface>
 <Surface style={{paddingHorizontal:12,paddingVertical:2}}><Row title={note?note.replace(/\s+/g,' ').slice(0,80)+(note.length>80?'…':''):'Add session note'} icon="note" onPress={()=>{setError('');setDraft(note);setEditing(true);}}/></Surface>
 <ErrorText text={error||preferencesError}/>
 </View>;
 return <>
 <FlatList style={{flex:1}} data={chartKinds} keyExtractor={k=>k} scrollEnabled={!dragging}
  ListHeaderComponent={header} renderItem={({item:kind})=><ChartBlock item={item} kind={kind} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={drag} onFull={onFull} compact/>}
  ItemSeparatorComponent={()=> <View style={{height:12}}/>} initialNumToRender={2} maxToRenderPerBatch={2} windowSize={5} contentContainerStyle={{padding:16,paddingBottom:28+inset.bottom}} keyboardShouldPersistTaps="handled" ListFooterComponent={<Surface style={{marginTop:12,padding:12}}><Row title="More metrics" icon="FPS" onPress={onMore}/></Surface>}/>
 <Modal transparent visible={editing} onRequestClose={()=>{if(!busy)setEditing(false);}} animationType="none"><ModalFrame><Surface><Copy style={{fontWeight:'600',fontSize:20}}>Session note</Copy><Copy muted style={{fontSize:13}}>Add context to this recording</Copy><TextInput value={draft} onChangeText={setDraft} maxLength={2000} multiline placeholder="Graphics settings, game mode…" placeholderTextColor={p.muted} style={{minHeight:100,backgroundColor:p.raised,color:p.ink,borderRadius:12,padding:12,textAlignVertical:'top'}}/><ErrorText text={error}/><Action title="Save note" primary disabled={busy} onPress={()=>void save()}/><Action title="Cancel" disabled={busy} onPress={()=>setEditing(false)}/></Surface></ModalFrame></Modal>
 <Modal transparent visible={renaming} onRequestClose={()=>{if(!busy)setRenaming(false);}} animationType="none"><ModalFrame><Surface><Copy style={{fontWeight:'600',fontSize:20}}>Rename session</Copy><TextInput value={nameDraft} onChangeText={setNameDraft} maxLength={80} placeholder={game} placeholderTextColor={p.muted} accessibilityLabel="Session name" style={{backgroundColor:p.raised,color:p.ink,borderRadius:12,padding:12}}/><Copy muted style={{fontSize:12}}>Leave blank to restore the game name. Recorded data is unchanged.</Copy><ErrorText text={error}/><Action title="Save name" disabled={busy} primary onPress={()=>void rename()}/><Action title="Cancel" disabled={busy} onPress={()=>setRenaming(false)}/></Surface></ModalFrame></Modal>
 <Modal transparent visible={exporting} onRequestClose={()=>{if(!busy)setExporting(false);}} animationType="none"><ModalFrame><Surface style={{maxHeight:'100%'}}><ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:12}}><Copy style={{fontWeight:'600',fontSize:18}}>Export session</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{exportFormats.map(f=><View key={f} style={{flexBasis:'47%',flexGrow:1}}><Action title={f.toUpperCase()} primary={format===f} disabled={busy} onPress={()=>setFormat(f)}/></View>)}</View><Divider/><Row title="Save to device" subtitle="Internal storage / QTools" disabled={busy} onPress={()=>setDest('save')} tail={dest==='save'?<Glyph name="check"/>:null}/><Row title="Share file" subtitle="Android share menu" disabled={busy} onPress={()=>setDest('share')} tail={dest==='share'?<Glyph name="check"/>:null}/><Divider/><Row title="Remember my preferences" tail={<ThemedSwitch accessibilityLabel="Remember export preferences" disabled={busy} value={remember} onValueChange={setRemember}/>}/>{dest==='save'?<><Copy muted style={{fontSize:12}}>First save: create or select QTools directly in internal storage. Access is remembered.</Copy><Row title="Choose QTools folder" disabled={busy} onPress={()=>void changeFolder()}/></>:null}<ErrorText text={error}/><Action title={busy?'Working…':(dest==='save'?'Save ':'Share ')+format.toUpperCase()} disabled={busy} primary onPress={()=>void exportFile(format,dest,remember,true)}/><Action title="Cancel" disabled={busy} onPress={()=>setExporting(false)}/></ScrollView></Surface></ModalFrame></Modal>
 {snack?<View style={{position:'absolute',left:12,right:12,bottom:inset.bottom+12,elevation:6,backgroundColor:p.raised,borderRadius:14,padding:12,flexDirection:'row',alignItems:'center',gap:9}} accessibilityLiveRegion="polite"><Glyph name="check" color={p.good}/><View style={{flex:1}}><Copy style={{fontWeight:'600',fontSize:13}}>{snack.message}</Copy>{snack.path?<Copy muted style={{fontSize:12}}>{snack.path}</Copy>:null}</View>{snack.uri&&snack.format?<Pressable accessibilityRole="button" onPress={()=>{const uri=snack.uri,fmt=snack.format;if(uri&&fmt)void native.openSavedReport(uri,fmt).catch((e:unknown)=>showDialog('Unable to open file',String(e)));}} style={{padding:8}}><Copy style={{color:p.accent,fontWeight:'600'}}>Open</Copy></Pressable>:null}<Pressable accessibilityRole="button" accessibilityLabel="Dismiss message" onPress={()=>setSnack(null)} style={{padding:8}}><Copy>×</Copy></Pressable></View>:null}
 </>;
}
export function AdvancedReport({item,labels,onDrag,onFull}:{item:ReportSession;labels:Record<string,string>;onDrag:(b:boolean)=>void;onFull:(k:ReportKind)=>void}){
 const {p}=useUI(),total=elapsed(item),t=item.telemetry,stat=item.frameStatistics,tracks=t?.series??{},battery=tracks.batteryPercent,power=efficiency(item);
 const [socThreshold,setSocThreshold]=useState('90'),[batteryThreshold,setBatteryThreshold]=useState('45');
 const soc=Number(socThreshold),batt=Number(batteryThreshold),validThreshold=Number.isFinite(soc)&&soc>=40&&soc<=150&&Number.isFinite(batt)&&batt>=20&&batt<=80;
 const warnings=analysis(item,validThreshold?soc:90,validThreshold?batt:45);
 const available=secondaryKinds.filter(k=>compactSeries(item,k).length>0);
 return <><Surface style={{padding:12}}>{available.length?available.map(k=><Row key={k} title={chartTitles[k]} onPress={()=>onFull(k)}/>):<Copy muted>No additional recorded graphs.</Copy>}</Surface>{warnings.length?<Surface><Copy style={{fontWeight:'600',color:p.warning}}>Performance observations</Copy>{warnings.map(w=><Copy key={w}>{w}</Copy>)}</Surface>:null}
 {t?.metadata?<Fold title="Recorded device information">{Object.entries(t.metadata).map(([k,v])=><Row key={k} title={k} tail={<Copy style={{maxWidth:'58%',textAlign:'right'}}>{String(v??'-')}</Copy>}/>)}</Fold>:null}
  <Fold title="Performance" initial subtitle="FPS, frame pacing and stability">
 <Stats items={[[ '5% low',fmt(stat?.low5)],[stat?'1% low':'Recent 1% low',fmt(item.low)],['0.1% low',fmt(stat?.low01)],['Interval jitter',fmt(stat?.jitter)+'%'],...(item.sampleStatistics?[[ '1s FPS samples',String(item.sampleStatistics.count)],['1s FPS jitter',fmt(item.sampleStatistics.jitter)+'%']] as [string,string][]:[])]}/>
 <Stats items={[[item.minimumKind==='interval'?'Min interval FPS':'Minimum FPS',fmt(item.minimum)],['Max interval FPS',fmt(item.maximum)],['P50 (ms)',fmt(stat?.p50,2)],['P95 (ms)',fmt(stat?.p95,2)],['P99 (ms)',fmt(stat?.p99,2)],['P99.9 (ms)',fmt(stat?.p999,2)],['Over 33.3ms',String(stat?.over33??'-')],['Over 50ms',String(stat?.over50??'-')],['Over 100ms',String(stat?.over100??'-')]]}/>
 {stat?.ranges?<Surface><Copy style={{fontWeight:'600'}}>Presentation interval distribution</Copy>{['≤8.33ms','8.33–16.67ms','16.67–33.33ms','33.33–50ms','>50ms'].map((n,i)=><Row key={n} title={n} tail={<Copy>{fmt(100*(stat.ranges?.[i]??0)/Math.max(1,item.frames??1))}% · {stat.rangeMs?duration(stat.rangeMs[i]):'-'}</Copy>}/>)}</Surface>:null}
 <Copy muted style={{fontSize:12}}>Full-session percentiles and slow-tail FPS are histogram estimates. The 1s FPS statistics use windows with at least 80% observed coverage and one continuous rendering source; interval jitter remains frame-time coefficient of variation. Long intervals are not deadline-jank counts.</Copy>
 
 </Fold>
 <Fold title="Temperatures & thermal" subtitle="Named sensors and thermal severity">
 
 <Copy muted>Advanced analysis thresholds (°C; report headline and exports use 90/45°C defaults)</Copy>
 <View style={{flexDirection:'row',gap:10}}>{([{label:'CPU/GPU',value:socThreshold,set:setSocThreshold},{label:'Battery',value:batteryThreshold,set:setBatteryThreshold}]).map(v=><View key={v.label} style={{flex:1,gap:5}}><Copy muted>{v.label}</Copy><TextInput accessibilityLabel={v.label+' warning threshold'} value={v.value} onChangeText={v.set} keyboardType="numeric" maxLength={3} style={{backgroundColor:p.raised,color:p.ink,padding:12,borderRadius:10}}/></View>)}</View>
 {!validThreshold?<ErrorText text="Enter CPU/GPU 40–150°C and battery 20–80°C; defaults used until valid."/>:null}
 </Fold>
 <Fold title="Battery & power" subtitle="Device-wide energy and discharge">
 <Stats items={[[ 'First charge',fmt(battery?.first,0)+'%'],['Last charge',fmt(battery?.last,0)+'%'],['Net drain',finite(battery?.first)&&finite(battery?.last)?fmt(battery.first-battery.last,0)+' pp':'-'],['Avg discharge',fmt(t?.averageDischargeW,2)+' W'],['Peak discharge',finite(tracks.batteryPowerW?.min)&&tracks.batteryPowerW.min<0?fmt(-tracks.batteryPowerW.min,2)+' W':'-'],['Frames/J (estimated)',fmt(power,2)],['Discharged',fmt(t?.energyWh,3)+' Wh'],['Charged',fmt(t?.chargingWh,3)+' Wh'],['Power coverage',finite(t?.powerCoverageMs)?fmt(100*(t?.powerCoverageMs??0)/total)+'%':'-']]}/>
 
 <Copy muted style={{fontSize:12}}>Signed battery power is voltage × current; negative means discharge. Energy integrates adjacent valid readings only, excluding gaps and sign crossings. FPS/W requires at least 80% measured FPS and discharge coverage; it is a device-wide approximation.</Copy>
 </Fold>
 <Fold title="Network totals" subtitle="Valid adjacent counter deltas">
 
 <Stats items={[[ 'Received',transferMiB(t?.receivedBytes)],['Sent',transferMiB(t?.sentBytes)]]}/>
 <Copy muted>Network and storage figures are device-wide or data-volume activity, not per-game attribution. Received/sent count valid adjacent counter deltas.</Copy>
 </Fold>
 <Fold title="Applications & measurement quality" subtitle="Observed application performance and source coverage">
 {(item.appStats??[]).map(a=><View key={a.packageName} style={{gap:4}}><Row title={labels[a.packageName]??a.packageName} subtitle={'Observed '+duration(a.observedMs)+' · '+a.frames+' intervals'} tail={<Copy>{fmt(a.average)} FPS</Copy>}/><Divider/></View>)}
 {!item.appStats?.length?<Copy muted>{(item.apps??[item.packageName]).map(a=>labels[a]??a).join(', ')}</Copy>:null}
 <Copy muted>Detected foreground changes: {t?.appEvents?.length??'-'}. Observed time does not equal app dwell time.</Copy>
 {(t?.appEvents??[]).slice(0,512).map((e,i)=><Row key={i} title={labels[e.packageName]??e.packageName} tail={<Copy muted>{duration(e.ms)}</Copy>}/>)}
 <Stats items={[[ 'Elapsed',duration(total)],['Observed',duration(item.observedMs)],['Read errors',String(t?.failedReads??'-')],['Discarded',String(t?.discardedSamples??'-')],['Hardware resolution',t?fmt(t.bucketMs/1000,1)+'s':'-']]}/>
 {Object.entries(tracks).map(([k,v])=><Row key={k} title={k} subtitle={(v.sources??[]).join(', ')} tail={<Copy muted>{fmt(100*v.coveredMs/total,0)}%</Copy>}/>)}
 <Copy muted>Coverage is an estimate from adjacent valid samples. Missing values are not replaced with zero. Long recordings use bounded min/mean/max buckets.</Copy>
 </Fold>

 </>;
}
export function FullReportGraph({item,kind,onDrag,initialCursor,initialWindow}:{item:ReportSession;kind:ReportKind;onDrag:(v:boolean)=>void;initialCursor?:number|null;initialWindow?:Window}){
 const total=kind==='recent'?Math.max(1,item.frameTimes?.length??0):elapsed(item),series=useMemo(()=>compactSeries(item,kind),[item,kind]);
 const [cursor,setCursor]=useState<number|null>(initialCursor??null),[window,setWindow]=useState<Window>(initialWindow?normalizeWindow(initialWindow,total,kind==='recent'?1:item.detailVersion===2?250:1000):{start:0,end:total});
 return <ReportChart title={compactTitles[kind]??chartTitles[kind]} tall series={series} total={total} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={onDrag} indices={kind==='recent'} preferenceKey={kind} spikes={kind==='interval'} bucketPeak={Boolean(item.fpsDetail?.length||item.points?.some(p=>finite(p.peakMs)&&p.peakMs>0))} exclusiveOverlay={kind==='overview'} footer={kind==='overview'||kind==='fps'?fpsResolution(item):undefined}/>;
}
export function CompareReport({a,b,onDrag,labels,onChoose}:{a:ReportSession;b:ReportSession;onDrag:(active:boolean)=>void;labels:Record<string,string>;onChoose:()=>void}){
 const total=Math.max(elapsed(a),elapsed(b)),[cursor,setCursor]=useState<number|null>(null),[window,setWindow]=useState<Window>({start:0,end:total}),[kind,setKind]=useState<ReportKind>('fps');
 const {p,showDialog}=useUI(),colorA=reportColor('#83B9F5',p.light,p.ink),colorB=reportColor('#E9A252',p.light,p.ink);
 const series=useMemo(()=>{const first=compactSeries(a,kind),second=compactSeries(b,kind),single=first.length<=1&&second.length<=1;return [...first.map(s=>({...s,id:'a:'+s.id,label:'A · '+s.label,color:single?'#83B9F5':s.color})),...second.map(s=>({...s,id:'b:'+s.id,label:'B · '+s.label,color:single?'#E9A252':s.color,dash:true}))];},[a,b,kind]);
 useEffect(()=>{setCursor(null);setWindow({start:0,end:total});},[a.id,b.id,total]);
 const summary=(s:ReportSession)=>[fmt(s.average),fmt(s.frameStatistics?.low5),fmt(s.telemetry?.averageDischargeW,2),fmt(efficiency(s),2),fmt(s.telemetry?.series?.batteryC?.max),energyDelta(0,s.telemetry?.energyWh)];
 const aa=summary(a),bb=summary(b);
 const av=[a.average,a.frameStatistics?.low5,a.telemetry?.averageDischargeW,efficiency(a),a.telemetry?.series?.batteryC?.max,a.telemetry?.energyWh];
 const bv=[b.average,b.frameStatistics?.low5,b.telemetry?.averageDischargeW,efficiency(b),b.telemetry?.series?.batteryC?.max,b.telemetry?.energyWh];
 return <><View style={{flexDirection:'row',gap:8}}>{[a,b].map((s,i)=><Surface key={s.id} style={{flex:1,padding:12}}><Copy muted style={{fontSize:12}}>Session {i?'B':'A'}</Copy><Copy style={{fontWeight:'600'}}>{sessionLabel(s,labels)}</Copy>{s.customName?<Copy muted style={{fontSize:12}}>{labels[s.packageName]??s.packageName}</Copy>:null}<Copy muted style={{fontSize:12}}>{duration(s.recordingElapsedMs??s.observedMs)}</Copy><Copy style={{fontSize:26,fontWeight:'600',color:i?colorB:colorA}}>{fmt(s.average)}</Copy><Copy muted style={{fontSize:12}}>Average FPS</Copy></Surface>)}</View>
 <ReportChart key={kind} preferenceKey={'compare:'+kind} title={chartTitles[kind]+' comparison'} series={series} total={total} cursor={cursor} setCursor={setCursor} window={window} setWindow={setWindow} onDrag={onDrag}/>
 <Action title="Select comparison graph" onPress={()=>showDialog('Comparison metric','',[
 {text:'FPS',icon:'FPS',onPress:()=>setKind('fps')},
 {text:'Power / battery',icon:'battery',onPress:()=>setKind('power')},
 {text:'CPU temperature',icon:'thermal',onPress:()=>setKind('temperature')},
 {text:'Frame intervals',icon:'FPS',onPress:()=>setKind('interval')},
 {text:'GPU',icon:'cpu',onPress:()=>setKind('gpu')},
 {text:'Memory',icon:'memory',onPress:()=>setKind('memory')},
 {text:'Cancel',style:'cancel'}],'menu')}/>
 <Surface style={{padding:12}}>{['Average FPS','5% low','Average discharge W','FPS/W','Peak battery °C','Discharged energy'].map((v,i)=><View key={v}><View style={{flexDirection:'row',alignItems:'center',paddingVertical:9,gap:6}}><View style={{flex:1}}><Copy muted style={{fontSize:12}}>{v}</Copy><Copy muted style={{fontSize:12}}>Δ {displayDelta(av[i],bv[i],i===5?3:1)}</Copy></View><Copy style={{color:colorA,width:68,textAlign:'right',fontSize:13}}>{aa[i]}</Copy><Copy style={{color:colorB,width:68,textAlign:'right',fontSize:13}}>{bb[i]}</Copy></View>{i<5?<Divider/>:null}</View>)}</Surface>
 <Action title="Choose another session" onPress={onChoose}/><Pressable onPress={()=>showDialog('Comparing sessions','Aligned by elapsed recording time. A is solid; B dashed. Compare similar workloads, durations and measurement coverage. Hardware values are device-wide.')}><Copy muted style={{textAlign:'center',fontSize:12}}>About comparison</Copy></Pressable></>;
}
