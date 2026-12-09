import React,{useEffect,useRef,useState} from 'react';
import {AppState,NativeModules,View,Pressable,StyleSheet,ScrollView,PermissionsAndroid,Platform,TextInput} from 'react-native';
import {useIsFocused} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import Svg,{Path,Rect,Line,Text as SvgText} from 'react-native-svg';
import {useUI,Copy,Row,Action,Divider,Glyph,ThemedSwitch,ErrorText,Surface} from './Design';
import {GameIcon} from './GameIcon';
import {visiblePolling} from './VisiblePolling';
import {BatteryTab,BatteryMode,BatteryOptions,BatterySnapshot,BatteryHistory,BatteryEstimate,BatteryUsage,BatterySession,BatteryPoint,finite,number,duration,rate,sleepShare,averagePower,coverage,capacityEvidence,chargeEta,plot,batteryProfile,osUsage} from './BatteryModel';
const native=NativeModules.QToolsBatteryMonitor;
const tabs:[BatteryTab,string][]=[['Health','heart'],['Charging','zap'],['Usage','clock'],['Info','info'],['Settings','sliders']];
type Advanced={values:Record<string,unknown>;sources:Record<string,string>;shell?:string};
const stamp=(v:number)=>new Date(v).toLocaleString();
const pct=(v:unknown)=>number(v,'%',0);
function Heading({children}:{children:React.ReactNode}){return <Copy style={{fontSize:16,fontWeight:'600'}}>{children}</Copy>;}
function Reading({label,value,large=false}:{label:string;value:string;large?:boolean}){const {p}=useUI();return <View style={{gap:4,flexShrink:1}}><Copy muted style={{fontSize:13}}>{label}</Copy><Copy style={{fontSize:value==='Unavailable'?16:large?36:22,lineHeight:value==='Unavailable'?24:large?44:28,fontWeight:'500',color:large?p.accent:p.ink,fontVariant:['tabular-nums']}}>{value}</Copy></View>;}
function Metrics({items}:{items:[string,string][]}){const {p}=useUI();return <View>{items.map(([label,value],i)=><View key={label} style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:12,minHeight:40,paddingVertical:8,borderTopWidth:i?StyleSheet.hairlineWidth:0,borderColor:p.line}}><Copy muted style={{flex:1,fontSize:13}}>{label}</Copy><Copy style={{fontSize:14,fontVariant:['tabular-nums'],textAlign:'right',maxWidth:'52%'}}>{value==='Unavailable'?'—':value}</Copy></View>)}</View>;}
function BatteryLevel({level,charging}:{level:unknown;charging:boolean}){
 const {p}=useUI();return <View style={{gap:8}}><View style={{flexDirection:'row',alignItems:'center',gap:4}}><View style={{height:24,flex:1,borderRadius:6,borderWidth:1,borderColor:p.line,padding:3}}><View style={{height:'100%',width:finite(level)?(`${Math.max(0,Math.min(100,level))}%` as const):'0%',backgroundColor:p.accent,borderRadius:3}}/></View><View style={{width:4,height:10,borderRadius:2,backgroundColor:p.muted}}/><Copy style={{fontVariant:['tabular-nums'],marginLeft:8}}>{pct(level)}</Copy></View><Copy muted style={{fontSize:12}}>{charging?'Connected to power':'On battery'}</Copy></View>;
}
function OSAccounting({data}:{data:BatteryUsage}){
 const {p}=useUI(),s=data.summary??{},a=osUsage(s),[view,setView]=useState<'apps'|'components'>('apps'),[all,setAll]=useState(false);
 const slices=[{name:'Screen on',ms:a.on,color:p.accent},{name:'Screen off · awake',ms:a.awake,color:p.muted},{name:'Screen off · sleep',ms:a.sleep,color:p.line}];
 const total=slices.reduce((sum,r)=>sum+(r.ms??0),0),validTime=slices.every(r=>r.ms!==null)&&total>0&&a.total!==null&&Math.abs(total-a.total)<60000;
 const rows=view==='apps'?data.rows.map(r=>({key:r.uid,label:r.label??'UID '+r.uid,mah:r.mah,pkg:r.packageName})): (data.components??[]).map(r=>({key:r.name,label:({cpu:'CPU',screen:'Display',mobile_radio:'Mobile radio',wifi:'Wi-Fi',gnss:'GPS',wakelock:'Wake locks'} as Record<string,string>)[r.name]??r.name.replace(/_/g,' '),mah:r.mah,pkg:undefined}));
 const ranked=rows.slice().sort((x,y)=>y.mah-x.mah);
 return <View style={{gap:16}}>
 <Surface style={{gap:12}}><Copy muted style={{fontSize:12}}>Since last charge · Android</Copy><Reading large label="Screen-on time" value={duration(a.on)}/>
 {validTime?<><View style={{flexDirection:'row',height:10,borderRadius:4,overflow:'hidden'}}>{slices.map(r=><View key={r.name} style={{flex:(r.ms??0)/total,backgroundColor:r.color}}/>)}</View>{slices.map(r=><View key={r.name} style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:8,height:8,borderRadius:2,backgroundColor:r.color}}/><Copy muted style={{flex:1,fontSize:13}}>{r.name}</Copy><Copy style={{fontVariant:['tabular-nums'],fontSize:13}}>{duration(r.ms)}</Copy></View>)}</>:null}
 <Divider/><Metrics items={[['Time on battery',duration(a.total)],['Screen-off sleep',pct(a.sleepPercent)],['Battery consumed',finite(s.lowerPct)&&finite(s.upperPct)?s.lowerPct+'–'+s.upperPct+'%':'Unavailable'],['Screen-on drain',number(a.onRate,' %/h',2)],['Screen-off drain',number(a.offRate,' %/h',2)],['Projected full-charge SOT',duration(a.projectedOn)],['Android time remaining',duration(s.remainingMs)],['Reported discharge',number(s.dischargeMah,' mAh',0)]]}/>
 {s.startClock?<Copy muted style={{fontSize:12}}>Accounting started {s.startClock}</Copy>:null}</Surface>
 <Surface style={{gap:12}}><Heading>Consumption</Heading><Reading label="Android computed drain" value={number(s.computedMah,' mAh',0)}/>
 <View style={{flexDirection:'row',gap:4,padding:4,backgroundColor:p.bg,borderRadius:8}}>{(['apps','components'] as const).map(k=><Pressable key={k} accessibilityRole="button" accessibilityState={{selected:view===k}} onPress={()=>{setView(k);setAll(false);}} style={{flex:1,minHeight:44,borderRadius:6,backgroundColor:view===k?p.raised:'transparent',alignItems:'center',justifyContent:'center'}}><Copy style={{fontSize:13,color:view===k?p.ink:p.muted}}>{k==='apps'?'Apps / UIDs':'Components'}</Copy></Pressable>)}</View>
 {ranked.slice(0,all?50:8).map(r=><View key={r.key} style={{flexDirection:'row',gap:12,alignItems:'center',minHeight:44}}>{r.pkg?<GameIcon pkg={r.pkg} label={r.label} size={32}/>:null}<View style={{flex:1,gap:6}}><View style={{flexDirection:'row',gap:8,alignItems:'center'}}><Copy style={{flex:1,fontSize:13}}>{r.label}</Copy><Copy style={{fontSize:13,fontVariant:['tabular-nums']}}>{number(r.mah,' mAh',r.mah<1?2:1)}</Copy></View>{finite(s.computedMah)&&s.computedMah>0?<View style={{height:4,backgroundColor:p.line,borderRadius:2,overflow:'hidden'}}><View style={{height:4,width:`${Math.min(100,100*r.mah/s.computedMah)}%` as const,backgroundColor:p.accent}}/></View>:null}</View></View>)}
 {!ranked.length?<Copy muted>No supported estimates in this snapshot</Copy>:null}{ranked.length>8?<Action title={all?'Show less':'Show more (up to 50)'} onPress={()=>setAll(v=>!v)}/>:null}
 <Copy muted style={{fontSize:12}}>OS estimates · UID totals can include plugged-in activity and shared apps. Not a QTools session. Raw Android mAh basis.</Copy></Surface></View>;
}
function Graph({points,metric}:{points:BatteryPoint[];metric:'level'|'watts'}){
 const {p}=useUI(),g=plot(points,metric);
 const [width,setWidth]=useState(0),[cursor,setCursor]=useState<number|null>(null);
 const chosen=cursor===null?null:points.reduce<BatteryPoint|null>((best,r)=>!best||Math.abs(r.elapsed-cursor)<Math.abs(best.elapsed-cursor)?r:best,null);
 const marker=chosen&&g.end>g.start?24+(chosen.elapsed-g.start)*300/(g.end-g.start):null;
 if(!points.length)return <Copy muted>No recorded samples yet</Copy>;
 return <View style={{gap:8}}>
 <Pressable accessibilityLabel="Inspect recorded battery sample" onLayout={e=>setWidth(e.nativeEvent.layout.width)} onPress={e=>{if(width>0){const fraction=Math.max(0,Math.min(1,(e.nativeEvent.locationX*336/width-24)/300));setCursor(g.start+(g.end-g.start)*fraction);}}}>
 <View pointerEvents="none"><Svg viewBox="0 0 336 148" width="100%" height={width>0?width*148/336:148}>
  {g.bands.map((b,i)=><Rect key={'b'+i} x={b.x} y={8} width={b.width} height={116} fill={p.accent} opacity={0.12}/>)}
  {[0,1,2,3,4].map(i=>{const y=8+i*29;return <React.Fragment key={i}><Line x1={24} x2={324} y1={y} y2={y} stroke={p.line}/><SvgText x={20} y={y+3} fill={p.muted} fontSize={9} textAnchor="end">{Math.round(g.max*(1-i/4))}</SvgText></React.Fragment>;})}
  <Path d={g.path} stroke={p.accent} fill="none" strokeWidth={2} strokeLinejoin="round"/>
  {marker!==null&&marker>=24&&marker<=324?<Line x1={marker} x2={marker} y1={8} y2={124} stroke={p.ink} strokeDasharray="3 3"/>:null}
  <SvgText x={24} y={142} fill={p.muted} fontSize={10}>{duration(g.start)}</SvgText><SvgText x={324} y={142} fill={p.muted} fontSize={10} textAnchor="end">{duration(g.end)}</SvgText>
 </Svg></View></Pressable>
 {chosen?<Copy muted style={{fontSize:12}}>{stamp(chosen.wall)} · {pct(chosen.level)} · {number(chosen.watts,' W',2)} · {number(chosen.temp,' °C')}</Copy>:<Copy muted style={{fontSize:12}}>Tap graph to inspect a sample</Copy>}
 <View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:12,height:12,backgroundColor:p.accent,opacity:0.2}}/><Copy muted style={{fontSize:12}}>Screen interactive · {metric==='level'?'Battery level (%)':'Sampled positive battery charging power (W)'}</Copy></View>
 {points.length>=500?<Copy muted style={{fontSize:12}}>Latest 500 samples shown; full session available in export</Copy>:null}
 </View>;
}
function CapacityGraph({rows}:{rows:BatteryEstimate[]}){
 const {p}=useUI(),a=rows.filter(r=>finite(r.estimate)&&r.estimate>0&&finite(r.startWall)).slice().sort((x,y)=>x.startWall-y.startWall);
 if(a.length<2)return <Copy muted>Collect more eligible charging sessions for a capacity trend</Copy>;
 const low=Math.min(...a.map(r=>r.estimate)),high=Math.max(...a.map(r=>r.estimate)),range=Math.max(1,high-low),first=a[0].startWall,span=Math.max(1,a[a.length-1].startWall-first);
 const path=a.map((r,i)=>(i?'L':'M')+(40+284*(r.startWall-first)/span)+' '+(12+100*(1-(r.estimate-low)/range))).join(' ');
 return <Svg viewBox="0 0 336 144" width="100%" height={152}><Line x1={40} x2={324} y1={12} y2={12} stroke={p.line}/><Line x1={40} x2={324} y1={112} y2={112} stroke={p.line}/><SvgText x={36} y={16} fontSize={9} fill={p.muted} textAnchor="end">{Math.round(high)}</SvgText><SvgText x={36} y={116} fontSize={9} fill={p.muted} textAnchor="end">{Math.round(low)}</SvgText><Path d={path} fill="none" stroke={p.accent} strokeWidth={2}/><SvgText x={40} y={136} fontSize={10} fill={p.muted}>{new Date(first).toLocaleDateString()}</SvgText><SvgText x={324} y={136} fontSize={10} fill={p.muted} textAnchor="end">{new Date(a[a.length-1].startWall).toLocaleDateString()}</SvgText></Svg>;
}
export function BatteryMonitorPage(){
 const {p,quality,showDialog}=useUI(),inset=useSafeAreaInsets(),focused=useIsFocused();
 const [appActive,setAppActive]=useState(AppState.currentState==='active'),[tab,setTab]=useState<BatteryTab>('Usage');
 const [snapshot,setSnapshot]=useState<BatterySnapshot|null>(null),[history,setHistory]=useState<BatteryHistory|null>(null),[advanced,setAdvanced]=useState<Advanced|null>(null),[estimates,setEstimates]=useState<BatteryEstimate[]>([]),[usage,setUsage]=useState<BatteryUsage|null>(null),[selected,setSelected]=useState<string|null>(null);
 const [error,setError]=useState(''),[busy,setBusy]=useState(false),[revision,refresh]=useState(0);
 const [usagePeriod,setUsagePeriod]=useState('android'),[periodData,setPeriodData]=useState<{summary:BatterySession;points:BatteryPoint[]}|null>(null);
 const [throughput,setThroughput]=useState<{mah:number;coverageMs:number}|null>(null),[reference,setReference]=useState(''),[compareId,setCompareId]=useState<string|null>(null);
 const inFlight=useRef(false),actionBusy=useRef(false),active=focused&&appActive;
 const [usageError,setUsageError]=useState(''),[usageLoading,setUsageLoading]=useState(false),[usageRefresh,setUsageRefresh]=useState(0);
 const lastUsage=useRef(0),usageInFlight=useRef(false),usageGeneration=useRef(0);
 useEffect(()=>{
  if(!active||tab!=='Usage'||usagePeriod!=='android')return;
  if(usageInFlight.current)return;
  if(Date.now()-lastUsage.current<60000&&usageRefresh===0)return;
  usageInFlight.current=true;setUsageLoading(true);setUsageError('');
  const g=++usageGeneration.current;
  void native.appUsage().then((raw:string)=>{if(g===usageGeneration.current){setUsage(JSON.parse(raw) as BatteryUsage);lastUsage.current=Date.now();}}).catch((e:unknown)=>{if(g===usageGeneration.current)setUsageError(String(e));}).finally(()=>{usageInFlight.current=false;if(g===usageGeneration.current)setUsageLoading(false);});
 },[active,tab,usagePeriod,usageRefresh]);
 useEffect(()=>()=>{usageGeneration.current++;},[]);
 const period=quality.efficiencyMode==='eco'?3000:quality.efficiencyMode==='precision'?500:1000;
 useEffect(()=>{const sub=AppState.addEventListener('change',s=>setAppActive(s==='active'));return()=>sub.remove();},[]);
 useEffect(()=>{void native.visible(active).catch(()=>{});return()=>{if(active)void native.visible(false).catch(()=>{});};},[active]);
 useEffect(()=>{
  if(!active)return;
  let alive=true,lastHistory=0,lastHardware=0;
  const loop=visiblePolling(async()=>{
   if(inFlight.current||actionBusy.current)return;inFlight.current=true;
   try{
    const raw=JSON.parse(await native.snapshot()) as BatterySnapshot;
    if(!alive)return;setSnapshot(raw);if(raw.error)setError(raw.error);
    const now=Date.now();
    if((tab==='Usage'||tab==='Charging')&&now-lastHistory>=15000){
     const next=JSON.parse(await native.history(tab==='Charging',selected)) as BatteryHistory;
     if(!alive)return;setHistory(next);lastHistory=now;
     if(tab==='Usage'&&usagePeriod!=='session'&&usagePeriod!=='android'){const aggregate=JSON.parse(await native.period(usagePeriod)) as {summary:BatterySession;points:BatteryPoint[]};if(alive)setPeriodData(aggregate);}
    }
    if((tab==='Health'||tab==='Info')&&now-lastHardware>=30000){
     const result=JSON.parse(await NativeModules.QTools.hardwareDetails('battery')) as Advanced;
     if(!alive)return;setAdvanced(result);lastHardware=now;
     if(tab==='Health'){const result=JSON.parse(await native.health()) as {estimates:BatteryEstimate[];throughput:{mah:number;coverageMs:number}};if(alive){setEstimates(result.estimates);setThroughput(result.throughput);}}
    }
   }catch(e){if(alive)setError(String(e));}
   finally{inFlight.current=false;}
  },tab==='Health'||tab==='Settings'?Math.max(period,3000):period,true);
  return()=>{alive=false;loop.dispose();};
 },[active,tab,selected,period,revision,usagePeriod]);
 const changeTab=(next:BatteryTab)=>{if(next===tab)return;setHistory(null);setSelected(null);setCompareId(null);setUsagePeriod('android');setPeriodData(null);setError('');setTab(next);};
 async function action(work:()=>Promise<void>){if(actionBusy.current)return;actionBusy.current=true;setBusy(true);setError('');try{await work();refresh(v=>v+1);}catch(e){setError(String(e));}finally{actionBusy.current=false;setBusy(false);}}
 const configure=(patch:Partial<BatteryOptions>)=>void action(async()=>{
  if((patch.chargeAlert||patch.lowAlert||patch.tempAlert)&&Platform.OS==='android'&&Number(Platform.Version)>=33){
   const result=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);if(result!==PermissionsAndroid.RESULTS.GRANTED)throw Error('Notification permission required for reminders');
  }
  setSnapshot(JSON.parse(await native.configure(JSON.stringify(patch))) as BatterySnapshot);
 });
 const live=snapshot?.live??{},options=snapshot?.options,item=history?.selected??null,v=advanced?.values??{},evidence=capacityEvidence(estimates),estimate=evidence.estimate,profile=batteryProfile(snapshot);
 const aggregate=periodData?.summary;const usageItem=usagePeriod==='session'?item:aggregate&&aggregate.onMs+aggregate.offMs>0?aggregate:null;
 const comparison=history?.sessions.find(s=>s.id===compareId&&s.id!==item?.id);
 const usagePoints=usagePeriod==='session'?history?.points??[]:periodData?.points??[];
 const historySection=()=> <View style={{gap:8}}>
  <Heading>{tab==='Charging'?'Charging history':'Discharge history'}</Heading>
  <Copy muted style={{fontSize:13}}>Latest 60 sessions · Interrupted sessions are marked</Copy>
  {(history?.sessions??[]).map(s=><React.Fragment key={s.id}><Row title={pct(s.startPct)+' → '+pct(s.endPct)} subtitle={stamp(s.startWall)+' · '+s.state} onPress={()=>{setUsagePeriod('session');setSelected(s.id);}} tail={<Copy muted>{duration(s.onMs+s.offMs)}</Copy>}/><Divider/></React.Fragment>)}
  {!history?.sessions?.length?<Copy muted>No recorded sessions</Copy>:null}
  {selected?<Action title="Return to latest session" onPress={()=>setSelected(null)}/>:null}
  {item&&history&&history.sessions.some(s=>s.id!==item.id)?<Action title="Compare sessions" onPress={()=>showDialog('Compare with','Select another recorded session.',[...history.sessions.filter(s=>s.id!==item.id).slice(0,10).map(s=>({text:stamp(s.startWall)+' · '+pct(s.startPct)+' → '+pct(s.endPct),onPress:()=>setCompareId(s.id)})),{text:'Cancel',style:'cancel'}],'menu')}/>:null}
  {item&&comparison?<><Copy muted>Selected / comparison · {stamp(comparison.startWall)}</Copy><Metrics items={ [['Duration',duration(item.onMs+item.offMs)+' / '+duration(comparison.onMs+comparison.offMs)],['Screen-on',duration(item.onMs)+' / '+duration(comparison.onMs)],['Avg sampled power',number(averagePower(item),' W',2)+' / '+number(averagePower(comparison),' W',2)],['Peak temperature',number(item.tempMax,' °C')+' / '+number(comparison.tempMax,' °C')]] }/><Action title="Close comparison" onPress={()=>setCompareId(null)}/></>:null}
  {item?<View style={{gap:8}}><Heading>Export selected session</Heading>{(['csv','json','pdf'] as const).map(format=><Action key={format} title={'Share '+format.toUpperCase()} disabled={busy} onPress={()=>void action(async()=>{await native.export(item.id,format);})}/>)}</View>:null}
 </View>;
 const sessionMetrics=(s:BatterySession,charging:boolean):[string,string][]=>{
  const total=s.onMs+s.offMs,completePct=s.pctCoverageMs>=total&&total>0;
  return charging?[
   ['Session duration',duration(total)],['Battery gained',finite(s.startPct)&&finite(s.endPct)?number(s.endPct-s.startPct,' pp',0):'Unavailable'],
   ['Net charge added (covered)',s.chargeCoverageMs>0?number(s.chargeMah,' mAh',0):'Unavailable'],['Sampled energy',s.powerMs>0?number(s.energyWh,' Wh',2):'Unavailable'],
   ['Average sampled power',number(averagePower(s),' W',2)],['Power coverage',pct(coverage(s))],['Peak sampled charging power',number(s.peakW,' W',2)],['Highest temperature',number(s.tempMax,' °C')]
  ]:[
   ['Screen off',duration(s.offMs)],['Total tracked time',duration(total)],['Battery used',finite(s.startPct)&&finite(s.endPct)?number(s.startPct-s.endPct,' pp',0):completePct?number(s.onPct+s.offPct,' pp',1):'Unavailable'],
   ['Deep sleep (screen off)',pct(sleepShare(s))],['Screen-off awake',duration(s.offMs-s.sleepMs)],
   ['Screen-on drain (estimated)',number(completePct?rate(s.onPct,s.onMs):null,' %/h')],['Screen-off drain (estimated)',number(completePct?rate(s.offPct,s.offMs):null,' %/h')],
   ['Projected screen-on time',completePct&&rate(s.onPct,s.onMs)!>0?duration(100*3600000/rate(s.onPct,s.onMs)!):'Unavailable'],['Sampled energy',s.powerMs>0?number(s.energyWh,' Wh',2):'Unavailable'],['Power coverage',pct(coverage(s))]
  ];
 };
 return <View style={{flex:1,backgroundColor:p.bg}}>
 <ScrollView key={tab} contentContainerStyle={{padding:16,gap:16,paddingBottom:24}} keyboardShouldPersistTaps="handled">
 <View style={{gap:4}}>
 <View style={{flexDirection:'row',gap:8,alignItems:'center'}}><View style={{width:8,height:8,borderRadius:4,backgroundColor:snapshot?.tracking?p.accent:p.muted}}/><Copy muted style={{fontSize:12}}>{snapshot?.tracking?'Tracking active':options?.mode==='continuous'?'Continuous tracking interrupted':'Tracking inactive'}</Copy></View>
 <Copy style={{fontSize:22,fontWeight:'500'}}>{tab}</Copy>
 </View>
 <ErrorText text={error}/>
 {tab==='Health'?<>
  <Surface><Heading>Battery health</Heading>{finite(v.batteryHealthPercent)?<Reading large label="Hardware-reported health" value={number(v.batteryHealthPercent,'%',1)}/>:<Copy muted>Measured health is not exposed by this device. Use learned charging capacity instead.</Copy>}<Reading label="Learned charge-counter capacity" value={number(estimate,' mAh',0)}/><BatteryLevel level={live.batteryPercent} charging={Boolean(live.plugged)}/></Surface>
  {profile?<Surface><Heading>{profile.name}</Heading><Reading label="Typical equivalent capacity" value={number(profile.typicalEquivalent,' mAh',0)}/><Metrics items={ [['Rated equivalent capacity',number(profile.ratedEquivalent,' mAh',0)],['Typical pack capacity',number(profile.typicalPack,' mAh',0)],['Rated pack capacity',number(profile.ratedPack,' mAh',0)],['Nominal energy',number(profile.nominalWh,' Wh',2)]] }/><Copy muted style={{fontSize:12}}>{profile.source} · Not measured battery health</Copy></Surface>:null}
  {options?.referenceMah&&estimate?<Reading label="Estimated health · confirmed counter basis" value={number(100*estimate/options.referenceMah,'%',1)}/>:<Copy muted style={{fontSize:13}}>Set a matching design-capacity reference in Settings to calculate learned health</Copy>}
  <Copy muted>{evidence.count} accepted charging sessions · {evidence.confidence} confidence</Copy><Copy muted style={{fontSize:13}}>Counter basis may differ from hardware capacity</Copy>
  <Metrics items={ [['Reported design capacity',number(v.batteryDesignMah,' mAh',0)],['Reported full capacity',number(v.batteryFullMah,' mAh',0)],['Charge cycles',number(v.batteryCycles??live.batteryCycles,'',0)],['Battery supply',typeof v.batterySupply==='string'?v.batterySupply:'Unavailable'],['Condition',live.batteryHealth??'Unavailable'],['Equivalent cycles (retained, covered)',options?.referenceMah&&throughput&&throughput.coverageMs>0?number(throughput.mah/options.referenceMah,'',1):'Unavailable']] }/>
  <Surface><Heading>Capacity history · mAh</Heading><CapacityGraph rows={estimates}/></Surface>
  {!estimates.length?<Copy muted>Complete a charge session spanning at least 20 percentage points to estimate capacity</Copy>:estimates.slice(0,20).map((r,i)=><Row key={r.startWall+':'+i} title={stamp(r.startWall)} tail={<Copy>{number(r.estimate,' mAh',0)}</Copy>}/>)}
  <Copy muted style={{fontSize:13}}>No automatic dual-cell multiplier. Capacity estimates are independent of Android's condition indicator.</Copy>
 </>:tab==='Charging'?<>
  <Surface><Reading large label="Reported battery power" value={number(live.batteryPowerW,' W',2)}/><BatteryLevel level={live.batteryPercent} charging={Boolean(live.plugged)}/><Copy muted style={{fontSize:12}}>{live.batteryStatus??'Status unavailable'} · Raw Android basis</Copy></Surface>
  <View style={{flexDirection:'row',justifyContent:'space-between',gap:8}}><Reading label="Current" value={number(live.batteryMa,' mA',0)}/><Reading label="Voltage" value={number(live.batteryVoltage,' V',2)}/><Reading label="Temperature" value={number(live.batteryC,' °C')}/></View>
  <Copy muted style={{fontSize:13}}>Battery-side power is not wall-adapter output</Copy>
  <Surface><Heading>Charging curve</Heading><Graph points={history?.points??[]} metric="watts"/></Surface>
  {item?<><Copy muted>{stamp(item.startWall)} · {item.state}</Copy><Metrics items={[...sessionMetrics(item,true),['Estimated time to 80% (recent session pace)',duration(chargeEta(item,live.batteryPercent,80,history?.points??[]))]]}/></>:<Copy muted>{snapshot?.tracking?'Tracking active. Connect your charger to begin a charging session.':'Enable tracking in Settings to record charging sessions.'}</Copy>}
  {historySection()}
 </>:tab==='Usage'?<>
  <Row title="Period" subtitle={usagePeriod==='android'?'Android · since last charge':usagePeriod==='session'?'QTools · discharge session':usagePeriod} onPress={()=>showDialog('Usage period','Android accounting and QTools recordings are separate sources.',[...([['android','Android · since last charge'],['session','QTools · discharge session'],['today','Today'],['24h','Last 24 hours'],['7d','Last 7 days'],['30d','Last 30 days']] as const).map(([key,text])=>({text,onPress:()=>{setPeriodData(null);setUsagePeriod(key);}})),{text:'Cancel',style:'cancel'}],'menu')}/>
 {usagePeriod==='android'?<>{usage?<OSAccounting data={usage}/>:<Surface><Heading>Android battery usage</Heading><Copy muted>{usageLoading?'Reading system battery accounting…':'Read Android statistics to see usage before QTools tracking began.'}</Copy></Surface>}<ErrorText text={usageError}/><Action title={usageLoading?'Reading…':'Refresh Android statistics'} disabled={usageLoading} onPress={()=>setUsageRefresh(v=>v+1)}/>{usage?.readAt?<Copy muted style={{fontSize:12}}>Snapshot {stamp(usage.readAt)} · Cached for 60 seconds</Copy>:null}</>:<><Surface><Reading large label="Screen-on time (interactive)" value={usageItem?duration(usageItem.onMs):'Unavailable'}/>
  <Copy muted>{usageItem?(usagePeriod==='session'?'Discharge session · '+stamp(usageItem.startWall)+' · '+usageItem.state:'Only observed discharge intervals; missing and boundary periods excluded'):'Enable battery history in Settings'}</Copy>
  <Graph points={usagePoints} metric="level"/>
  {usageItem?<Metrics items={sessionMetrics(usageItem,false)}/>:null}</Surface></>}
  {historySection()}
 </>:tab==='Info'?<>
  <Surface><Reading large label="Reported battery power" value={number(live.batteryPowerW,' W',2)}/><BatteryLevel level={live.batteryPercent} charging={Boolean(live.plugged)}/><Copy muted style={{fontSize:12}}>Raw Android voltage × current; whole-pack power not confirmed</Copy></Surface>
  <View style={{flexDirection:'row',justifyContent:'space-between',gap:8}}><Reading label="Current" value={number(live.batteryMa,' mA',0)}/><Reading label="Voltage" value={number(live.batteryVoltage,' V',2)}/><Reading label="Temperature" value={number(live.batteryC,' °C')}/></View>
  {profile?<Surface><Heading>Device profile</Heading><Metrics items={ [['Model',profile.name],['Equivalent typical capacity',number(profile.typicalEquivalent,' mAh',0)],['Pack rated capacity',number(profile.ratedPack,' mAh',0)],['Nominal energy',number(profile.nominalWh,' Wh',2)],['OS accounting capacity',number(usage?.summary?.accountingCapacityMah,' mAh',0)]] }/><Copy muted style={{fontSize:12}}>Published specifications are separate from measured capacity.</Copy></Surface>:null}<Heading>Specifications and sources</Heading>
  {([['Technology','batteryTechnology',''],['Condition','batteryHealth',''],['Design capacity','batteryDesignMah',' mAh'],['Full capacity','batteryFullMah',' mAh'],['Charge counter','batteryChargeMah',' mAh'],['Cycle count','batteryCycles',''],['Design maximum voltage','batteryMaxVoltage',' V'],['Battery supply','batterySupply','']] as const).map(([label,key,unit])=>{const value=v[key]??live[key as keyof typeof live];return <Row key={key} title={label} subtitle={advanced?.sources?.[key]??(value==null?'Not exposed':'Android API')} tail={<Copy>{typeof value==='string'?value:number(value,unit,unit===' V'?2:0)}</Copy>}/>;})}
  <Heading>Thermal sensors</Heading>
  {(Array.isArray(v.thermalSensors)?v.thermalSensors:[]).slice(0,160).map((s:{name?:string;kind?:string;c?:number;source?:string},i:number)=><Row key={i} title={s.name??s.kind??'Sensor'} subtitle={s.source} tail={<Copy>{number(s.c,' °C')}</Copy>}/>)}
  <Copy muted>{advanced?.shell??'Advanced readings not available yet'}</Copy>
  <Copy muted>Cell configuration and charger input power are not inferred</Copy>
  <Action title="Refresh readings" onPress={()=>refresh(x=>x+1)}/>
 </>:<>
  <Heading>Tracking</Heading>
  <Copy muted style={{fontSize:13}}>Optional history recording. No background JavaScript or scheduled wakeup alarms.</Copy>
  {([['off','Off','No history collection'],['efficient','Ultra efficient','Best-effort events while QTools process is available'],['continuous','Continuous','Foreground notification; may still be interrupted by Android'],['manual','Manual','Only while Battery Monitor is visible']] as [BatteryMode,string,string][]).map(([mode,label,subtitle])=><Pressable key={mode} accessibilityRole="radio" accessibilityState={{checked:options?.mode===mode,disabled:busy||!options}} disabled={busy||!options} onPress={()=>configure({mode})} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:48,paddingVertical:8}}><View style={{width:20,height:20,borderRadius:10,borderWidth:1.5,borderColor:options?.mode===mode?p.accent:p.muted,alignItems:'center',justifyContent:'center'}}>{options?.mode===mode?<View style={{width:10,height:10,borderRadius:5,backgroundColor:p.accent}}/>:null}</View><View style={{flex:1,gap:4}}><Copy>{label}</Copy><Copy muted style={{fontSize:12}}>{subtitle}</Copy></View></Pressable>)}
  {options?.mode==='continuous'&&!snapshot?.service?<Action title="Restart continuous tracking" disabled={busy} onPress={()=>configure({mode:'continuous'})}/>:null}
  <Divider/><Heading>Reminders</Heading>
  {options?<>
   <Row title="Charge reminder" subtitle={options.chargeLimit+'% · tap to change'} onPress={()=>configure({chargeLimit:options.chargeLimit>=100?50:options.chargeLimit+5})} tail={<ThemedSwitch accessibilityLabel="Charge reminder" value={options.chargeAlert} disabled={busy} onValueChange={chargeAlert=>configure({chargeAlert})}/>}/>
   <Row title="Low battery reminder" subtitle={options.lowLimit+'% · tap to change'} onPress={()=>configure({lowLimit:options.lowLimit>=40?5:options.lowLimit+5})} tail={<ThemedSwitch accessibilityLabel="Low battery reminder" value={options.lowAlert} disabled={busy} onValueChange={lowAlert=>configure({lowAlert})}/>}/>
   <Row title="Temperature reminder" subtitle={options.tempLimit+' °C · tap to change'} onPress={()=>configure({tempLimit:options.tempLimit>=50?35:options.tempLimit+1})} tail={<ThemedSwitch accessibilityLabel="Temperature reminder" value={options.tempAlert} disabled={busy} onValueChange={tempAlert=>configure({tempAlert})}/>}/>
   <Copy muted>Reminders never change charging controls. Tracking must be active.</Copy>
   <Divider/><Heading>Capacity reference</Heading><Copy muted style={{fontSize:13}}>Enter the known design capacity in the same cell or pack basis as Android's charge counter. Leave unset if uncertain.</Copy><Row title="Confirmed reference" tail={<Copy>{options.referenceMah?number(options.referenceMah,' mAh',0):'Unset'}</Copy>}/>{profile?<Action title="Use rated pack reference (3400 mAh)" disabled={busy} onPress={()=>showDialog('Confirm charge-counter basis','Use this only if the Android charge counter reports pack-basis mAh. Published pack reference is not measured health.',[{text:'Cancel',style:'cancel'},{text:'Confirm',onPress:()=>configure({referenceMah:profile.ratedPack})}])}/>:null}<TextInput accessibilityLabel="Design capacity reference in mAh" keyboardType="number-pad" value={reference} onChangeText={setReference} placeholder="500–30000 mAh" placeholderTextColor={p.muted} style={{minHeight:48,color:p.ink,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:8,padding:12}}/><Action title="Save reference" disabled={busy||!/^\d{3,5}$/.test(reference)||Number(reference)<500||Number(reference)>30000} onPress={()=>configure({referenceMah:Number(reference)})}/><Action title="Clear reference" disabled={busy||!options.referenceMah} onPress={()=>configure({referenceMah:0})}/>
   <Divider/><Heading>Floating widget</Heading>
   <Row title="Show battery widget" subtitle="Power, charge level and temperature over other apps" tail={<ThemedSwitch accessibilityLabel="Floating battery widget" value={options.overlay===true} disabled={busy} onValueChange={value=>void action(async()=>{if(value&&!await native.requestOverlay()){setError('Grant overlay permission, then enable the widget again');return;}setSnapshot(JSON.parse(await native.configure(JSON.stringify({overlay:value}))) as BatterySnapshot);})}/>}/>
   <Copy muted style={{fontSize:13}}>The widget stops reading while the screen is off or locked. Uses a foreground notification.</Copy>
   {options.overlay&&!snapshot?.service?<Action title="Restart widget" disabled={busy} onPress={()=>configure({overlay:true})}/>:null}
   <Divider/><Heading>Data and storage</Heading>
   <Row title="Keep history" subtitle={options.retention===0?'No age limit · bounded storage':options.retention+' days'} onPress={()=>showDialog('History retention','Older completed sessions are deleted when the policy is applied.',[...([30,90,365,0] as const).map(retention=>({text:retention===0?'No age limit':retention+' days',onPress:()=>configure({retention})})),{text:'Cancel',style:'cancel' as const}])}/>
   <Row title="Back up history" icon="share" subtitle="All retained completed sessions · JSON" disabled={busy||snapshot?.tracking} onPress={()=>void action(async()=>{await native.backup();})}/><Row title="Restore history" icon="download" subtitle="Import a QTools battery backup" disabled={busy||snapshot?.tracking} onPress={()=>showDialog('Restore battery history?','Existing IDs are preserved. Imported sessions are marked and do not train health estimates.',[{text:'Cancel',style:'cancel'},{text:'Choose backup',onPress:()=>void action(async()=>{await native.restore();setHistory(null);setEstimates([]);})}])}/>
   <Row title="Clear battery history" icon="trash" onPress={()=>showDialog('Clear battery history?','Stop tracking first. This deletes Battery Monitor history only.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>void action(async()=>{await native.clear();setHistory(null);setEstimates([]);})}])}/>
  </>:null}
  <Divider/><Heading>Efficiency diagnostics</Heading><Metrics items={[['Background JS polling','Off'],['Scheduled wakeup alarms','None'],['Tracking service',snapshot?.service?'Running':'Not running'],['Data storage','On device']]}/>
 </>}
 </ScrollView>
 <View style={{flexDirection:'row',borderTopWidth:StyleSheet.hairlineWidth,borderColor:p.line,paddingTop:4,paddingBottom:Math.max(8,inset.bottom),backgroundColor:p.bg}}>
 {tabs.map(([name,icon])=><Pressable key={name} accessibilityRole="tab" accessibilityState={{selected:tab===name}} onPress={()=>changeTab(name)} style={{flex:1,minHeight:52,alignItems:'center',justifyContent:'center',gap:4}}><Glyph name={icon} size={20} color={tab===name?p.accent:p.muted}/><Copy style={{fontSize:12,color:tab===name?p.accent:p.muted}}>{name}</Copy><View style={{height:2,width:20,backgroundColor:tab===name?p.accent:'transparent'}}/></Pressable>)}
 </View></View>;
}
