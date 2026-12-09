import React,{useEffect,useRef,useState} from 'react';
import {AppState,NativeModules,View,Pressable,StyleSheet,ScrollView,PermissionsAndroid,Platform,TextInput} from 'react-native';
import {useIsFocused} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import Svg,{Path,Rect,Line,Text as SvgText} from 'react-native-svg';
import {useUI,Copy,Row,Action,Divider,Glyph,ThemedSwitch,ErrorText} from './Design';
import {visiblePolling} from './VisiblePolling';
import {BatteryTab,BatteryMode,BatteryOptions,BatterySnapshot,BatteryHistory,BatteryEstimate,BatteryUsage,BatterySession,BatteryPoint,finite,number,duration,rate,sleepShare,averagePower,coverage,capacityEvidence,chargeEta,plot} from './BatteryModel';
const native=NativeModules.QToolsBatteryMonitor;
const tabs:[BatteryTab,string][]=[['Health','heart'],['Charging','zap'],['Usage','storage'],['Info','info'],['Settings','sliders']];
type Advanced={values:Record<string,unknown>;sources:Record<string,string>;shell?:string};
const stamp=(v:number)=>new Date(v).toLocaleString();
const pct=(v:unknown)=>number(v,'%',0);
function Heading({children}:{children:React.ReactNode}){return <Copy style={{fontSize:18,fontWeight:'500',marginTop:8}}>{children}</Copy>;}
function Reading({label,value,large=false}:{label:string;value:string;large?:boolean}){const {p}=useUI();return <View style={{gap:4,flexShrink:1}}><Copy muted style={{fontSize:13}}>{label}</Copy><Copy style={{fontSize:large?40:24,lineHeight:large?48:32,fontWeight:'500',color:large?p.accent:p.ink,fontVariant:['tabular-nums']}}>{value}</Copy></View>;}
function Metrics({items}:{items:[string,string][]}){return <View>{items.map(([label,value])=><Row key={label} title={label} tail={<Copy style={{fontSize:14,fontVariant:['tabular-nums'],textAlign:'right',maxWidth:160}}>{value}</Copy>}/>)}</View>;}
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
 const [usagePeriod,setUsagePeriod]=useState('session'),[periodData,setPeriodData]=useState<{summary:BatterySession;points:BatteryPoint[]}|null>(null);
 const [throughput,setThroughput]=useState<{mah:number;coverageMs:number}|null>(null),[reference,setReference]=useState(''),[compareId,setCompareId]=useState<string|null>(null);
 const inFlight=useRef(false),actionBusy=useRef(false),active=focused&&appActive;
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
    if(!alive)return;setSnapshot(raw);setError(raw.error??'');
    const now=Date.now();
    if((tab==='Usage'||tab==='Charging')&&now-lastHistory>=15000){
     const next=JSON.parse(await native.history(tab==='Charging',selected)) as BatteryHistory;
     if(!alive)return;setHistory(next);lastHistory=now;
     if(tab==='Usage'&&usagePeriod!=='session'){const aggregate=JSON.parse(await native.period(usagePeriod)) as {summary:BatterySession;points:BatteryPoint[]};if(alive)setPeriodData(aggregate);}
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
 const changeTab=(next:BatteryTab)=>{if(next===tab)return;setHistory(null);setSelected(null);setCompareId(null);setUsagePeriod('session');setPeriodData(null);setError('');setTab(next);};
 async function action(work:()=>Promise<void>){if(actionBusy.current)return;actionBusy.current=true;setBusy(true);setError('');try{await work();refresh(v=>v+1);}catch(e){setError(String(e));}finally{actionBusy.current=false;setBusy(false);}}
 const configure=(patch:Partial<BatteryOptions>)=>void action(async()=>{
  if((patch.chargeAlert||patch.lowAlert||patch.tempAlert)&&Platform.OS==='android'&&Number(Platform.Version)>=33){
   const result=await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);if(result!==PermissionsAndroid.RESULTS.GRANTED)throw Error('Notification permission required for reminders');
  }
  setSnapshot(JSON.parse(await native.configure(JSON.stringify(patch))) as BatterySnapshot);
 });
 const live=snapshot?.live??{},options=snapshot?.options,item=history?.selected??null,v=advanced?.values??{},evidence=capacityEvidence(estimates),estimate=evidence.estimate;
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
 <ScrollView contentContainerStyle={{padding:20,gap:20,paddingBottom:32}} keyboardShouldPersistTaps="handled">
 <View style={{gap:4}}>
 <View style={{flexDirection:'row',gap:8,alignItems:'center'}}><View style={{width:8,height:8,borderRadius:4,backgroundColor:snapshot?.tracking?p.accent:p.muted}}/><Copy muted style={{fontSize:12}}>{snapshot?.tracking?'Tracking active':options?.mode==='continuous'?'Continuous tracking interrupted':'Tracking inactive'}</Copy></View>
 <Copy style={{fontSize:28,fontWeight:'500'}}>{tab}</Copy>
 </View>
 <ErrorText text={error}/>
 {tab==='Health'?<>
  <Reading large label="Hardware-reported health" value={number(v.batteryHealthPercent,'%',1)}/>
  <Copy muted>Full / design capacity from the same reported battery supply</Copy>
  <Divider/><Reading label="Learned charge-counter capacity" value={number(estimate,' mAh',0)}/>
  {options?.referenceMah&&estimate?<Reading label="Estimated health · confirmed counter basis" value={number(100*estimate/options.referenceMah,'%',1)}/>:<Copy muted style={{fontSize:13}}>Set a matching design-capacity reference in Settings to calculate learned health</Copy>}
  <Copy muted>{evidence.count} accepted charging sessions · {evidence.confidence} confidence</Copy><Copy muted style={{fontSize:13}}>Counter basis may differ from hardware capacity</Copy>
  <Metrics items={ [['Reported design capacity',number(v.batteryDesignMah,' mAh',0)],['Reported full capacity',number(v.batteryFullMah,' mAh',0)],['Charge cycles',number(v.batteryCycles??live.batteryCycles,'',0)],['Battery supply',typeof v.batterySupply==='string'?v.batterySupply:'Unavailable'],['Condition',live.batteryHealth??'Unavailable'],['Equivalent cycles (retained, covered)',options?.referenceMah&&throughput&&throughput.coverageMs>0?number(throughput.mah/options.referenceMah,'',1):'Unavailable']] }/>
  <Heading>Capacity history · mAh</Heading><CapacityGraph rows={estimates}/>
  {!estimates.length?<Copy muted>Complete a charge session spanning at least 20 percentage points to estimate capacity</Copy>:estimates.slice(0,20).map((r,i)=><Row key={r.startWall+':'+i} title={stamp(r.startWall)} tail={<Copy>{number(r.estimate,' mAh',0)}</Copy>}/>)}
  <Copy muted style={{fontSize:13}}>No automatic dual-cell multiplier. Capacity estimates are independent of Android's condition indicator.</Copy>
 </>:tab==='Charging'?<>
  <Reading large label="Net battery power" value={number(live.batteryPowerW,' W',2)}/>
  <Copy muted>{live.batteryStatus??'Status unavailable'} · {pct(live.batteryPercent)}</Copy>
  <View style={{flexDirection:'row',justifyContent:'space-between',gap:8}}><Reading label="Current" value={number(live.batteryMa,' mA',0)}/><Reading label="Voltage" value={number(live.batteryVoltage,' V',2)}/><Reading label="Temperature" value={number(live.batteryC,' °C')}/></View>
  <Copy muted style={{fontSize:13}}>Battery-side power is not wall-adapter output</Copy>
  <Divider/><Heading>Charging curve</Heading><Graph points={history?.points??[]} metric="watts"/>
  {item?<><Copy muted>{stamp(item.startWall)} · {item.state}</Copy><Metrics items={[...sessionMetrics(item,true),['Estimated time to 80% (recent session pace)',duration(chargeEta(item,live.batteryPercent,80,history?.points??[]))]]}/></>:<Copy muted>Enable tracking to record charging sessions</Copy>}
  {historySection()}
 </>:tab==='Usage'?<>
  <Row title="Period" subtitle={usagePeriod==='session'?'Selected discharge session':usagePeriod} onPress={()=>showDialog('Usage period','Only fully tracked discharge intervals are included.',[...([['session','Discharge session'],['today','Today'],['24h','Last 24 hours'],['7d','Last 7 days'],['30d','Last 30 days']] as const).map(([key,text])=>({text,onPress:()=>{setPeriodData(null);setUsagePeriod(key);}})),{text:'Cancel',style:'cancel'}],'menu')}/><Reading large label="Screen-on time (interactive)" value={usageItem?duration(usageItem.onMs):'Unavailable'}/>
  <Copy muted>{usageItem?(usagePeriod==='session'?'Discharge session · '+stamp(usageItem.startWall)+' · '+usageItem.state:'Only observed discharge intervals; missing and boundary periods excluded'):'Enable battery history in Settings'}</Copy>
  <Graph points={usagePoints} metric="level"/>
  {usageItem?<Metrics items={sessionMetrics(usageItem,false)}/>:null}
  <Divider/><Heading>Android battery accounting</Heading>
  <Copy muted style={{fontSize:13}}>On-demand OS estimates. The accounting period may differ from the selected QTools session.</Copy>
  <Action title="Read app consumption" disabled={busy} onPress={()=>void action(async()=>setUsage(JSON.parse(await native.appUsage()) as BatteryUsage))}/>
  {usage?<><Copy muted>{usage.period}</Copy>{usage.available?usage.rows.slice().sort((a,b)=>b.mah-a.mah).slice(0,30).map(r=><Row key={r.uid} title={r.label??r.uid} subtitle={r.label?r.uid:undefined} tail={<Copy>{number(r.mah,' mAh',2)}</Copy>}/>):<Copy muted>No supported power accounting rows on this device</Copy>}</>:null}
  {historySection()}
 </>:tab==='Info'?<>
  <Reading large label="Net battery power" value={number(live.batteryPowerW,' W',2)}/>
  <View style={{flexDirection:'row',justifyContent:'space-between',gap:8}}><Reading label="Current" value={number(live.batteryMa,' mA',0)}/><Reading label="Voltage" value={number(live.batteryVoltage,' V',2)}/><Reading label="Temperature" value={number(live.batteryC,' °C')}/></View>
  <Divider/><Heading>Specifications and sources</Heading>
  {([['Technology','batteryTechnology',''],['Condition','batteryHealth',''],['Design capacity','batteryDesignMah',' mAh'],['Full capacity','batteryFullMah',' mAh'],['Charge counter','batteryChargeMah',' mAh'],['Cycle count','batteryCycles',''],['Design maximum voltage','batteryMaxVoltage',' V'],['Battery supply','batterySupply','']] as const).map(([label,key,unit])=>{const value=v[key]??live[key as keyof typeof live];return <Row key={key} title={label} subtitle={advanced?.sources?.[key]??(value==null?'Not exposed':'Android API')} tail={<Copy>{typeof value==='string'?value:number(value,unit,unit===' V'?2:0)}</Copy>}/>;})}
  <Heading>Thermal sensors</Heading>
  {(Array.isArray(v.thermalSensors)?v.thermalSensors:[]).slice(0,160).map((s:{name?:string;kind?:string;c?:number;source?:string},i:number)=><Row key={i} title={s.name??s.kind??'Sensor'} subtitle={s.source} tail={<Copy>{number(s.c,' °C')}</Copy>}/>)}
  <Copy muted>{advanced?.shell??'Advanced readings not available yet'}</Copy>
  <Copy muted>Cell configuration and charger input power are not inferred</Copy>
  <Action title="Refresh readings" onPress={()=>refresh(x=>x+1)}/>
 </>:<>
  <Heading>Tracking</Heading>
  <Copy muted style={{fontSize:13}}>Optional history recording. No background JavaScript or scheduled wakeup alarms.</Copy>
  {([['off','Off','No history collection'],['efficient','Ultra efficient','Best-effort events while QTools process is available'],['continuous','Continuous','Foreground notification; may still be interrupted by Android'],['manual','Manual','Only while Battery Monitor is visible']] as [BatteryMode,string,string][]).map(([mode,label,subtitle])=><Row key={mode} title={label} subtitle={subtitle} disabled={busy||!options} onPress={()=>configure({mode})} tail={<Glyph name={options?.mode===mode?'check':'info'} color={options?.mode===mode?p.accent:p.muted}/>}/>)}
  {options?.mode==='continuous'&&!snapshot?.service?<Action title="Restart continuous tracking" disabled={busy} onPress={()=>configure({mode:'continuous'})}/>:null}
  <Divider/><Heading>Reminders</Heading>
  {options?<>
   <Row title="Charge reminder" subtitle={options.chargeLimit+'% · tap to change'} onPress={()=>configure({chargeLimit:options.chargeLimit>=100?50:options.chargeLimit+5})} tail={<ThemedSwitch accessibilityLabel="Charge reminder" value={options.chargeAlert} disabled={busy} onValueChange={chargeAlert=>configure({chargeAlert})}/>}/>
   <Row title="Low battery reminder" subtitle={options.lowLimit+'% · tap to change'} onPress={()=>configure({lowLimit:options.lowLimit>=40?5:options.lowLimit+5})} tail={<ThemedSwitch accessibilityLabel="Low battery reminder" value={options.lowAlert} disabled={busy} onValueChange={lowAlert=>configure({lowAlert})}/>}/>
   <Row title="Temperature reminder" subtitle={options.tempLimit+' °C · tap to change'} onPress={()=>configure({tempLimit:options.tempLimit>=50?35:options.tempLimit+1})} tail={<ThemedSwitch accessibilityLabel="Temperature reminder" value={options.tempAlert} disabled={busy} onValueChange={tempAlert=>configure({tempAlert})}/>}/>
   <Copy muted>Reminders never change charging controls. Tracking must be active.</Copy>
   <Divider/><Heading>Capacity reference</Heading><Copy muted style={{fontSize:13}}>Enter the known design capacity in the same cell or pack basis as Android's charge counter. Leave unset if uncertain.</Copy><Row title="Confirmed reference" tail={<Copy>{options.referenceMah?number(options.referenceMah,' mAh',0):'Unset'}</Copy>}/><TextInput accessibilityLabel="Design capacity reference in mAh" keyboardType="number-pad" value={reference} onChangeText={setReference} placeholder="500–30000 mAh" placeholderTextColor={p.muted} style={{minHeight:48,color:p.ink,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:8,padding:12}}/><Action title="Save reference" disabled={busy||!/^\d{3,5}$/.test(reference)||Number(reference)<500||Number(reference)>30000} onPress={()=>configure({referenceMah:Number(reference)})}/><Action title="Clear reference" disabled={busy||!options.referenceMah} onPress={()=>configure({referenceMah:0})}/>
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
