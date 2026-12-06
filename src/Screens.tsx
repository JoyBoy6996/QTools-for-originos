import React,{useState,useEffect,useRef,useCallback} from 'react';
import {Alert,FlatList,Linking,NativeModules,Pressable,StyleSheet,Switch,TextInput,View,Modal} from 'react-native';
import {useFocusEffect,useIsFocused} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import Svg,{Path,Line,Circle} from 'react-native-svg';
import {SafeAreaView,useSafeAreaInsets} from 'react-native-safe-area-context';
import {useUI,Copy,Surface,Section,Row,Action,Divider,Loading,ErrorText,Glyph} from './Design';
import {useQ,OverlayConfig} from './Controller';
import {duration,numberText,percent,LivePoint,modes,accents,palette} from './UIModel';
import type {Routes,HardwareGroup} from './Routes';
import {GameIcon} from './GameIcon';
import {RangeSlider} from './RangeSlider';
import {SessionList,PageScroll} from './HistoryScreen';
const bridge=NativeModules.QTools;
type Nav=NativeStackScreenProps<Routes,'Root'>['navigation'];
const groups:Record<HardwareGroup,{title:string;icon:string;items:string[][];note:string}>={
 processor:{title:'Processor & graphics',icon:'cpu',items:[['CPU usage','cpuUsage','%'],['Available CPU cores','cpuCores',''],['Highest readable CPU frequency','cpuFrequency',' MHz'],['GPU usage','gpuUsage','%'],['GPU frequency','gpuFrequency',' MHz'],['CPU temperature','cpuTemperature',' °C'],['GPU temperature','gpuTemperature',' °C']],note:'Android restricts some CPU and GPU sensors. Unavailable means the system did not expose a reliable reading.'},
 memory:{title:'Memory & storage',icon:'memory',items:[['RAM used','ramUsed',' GiB'],['RAM total','ramTotal',' GiB'],['Storage used','storageUsed',' GiB'],['Storage total','storageTotal',' GiB']],note:'Available physical memory and app data partition capacity differ from advertised device capacity.'},
 battery:{title:'Battery & thermal',icon:'battery',items:[['Battery','batteryPercent','%'],['Battery temperature','batteryC',' °C'],['Battery current','batteryMa',' mA'],['Battery voltage','batteryVoltage',' V'],['Battery health status','batteryHealth',''],['Charging','charging',''],['Thermal severity','thermalStatus','']],note:'Battery current is device-wide; negative means discharging. Battery health is Android’s reported condition, not remaining capacity.'},
 display:{title:'Display & system',icon:'display',items:[['Refresh rate','dashboardDisplayHz',' Hz'],['Resolution','resolution',''],['Uptime','uptimeSeconds',' s'],['Device model','device',''],['SoC','soc',''],['Android version','os','']],note:'Display refresh rate is not the measured presentation FPS.'},
 network:{title:'Network',icon:'network',items:[['Connection','connection',''],['Receive','rxKBps',' kB/s'],['Send','txKBps',' kB/s']],note:'Transfer rates are device-wide, not per-app readings.'}
};
const thermal=(v:unknown)=>typeof v==='number'&&Number.isInteger(v)&&v>=0&&v<=6?['None','Light','Moderate','Severe','Critical','Emergency','Shutdown'][v]:'Unavailable';
function valueOf(device:Record<string,any>|null,key:string,unit:string){
 const v=device?.[key];if(v==null)return 'Unavailable';
 if(key==='thermalStatus')return thermal(v);
 if(key==='uptimeSeconds')return duration(v*1000);
 return typeof v==='boolean'?(v?'Yes':'No'):typeof v==='number'?numberText(v,key==='cpuCores'||key==='batteryPercent'?0:1)+unit:String(v);
}
function useVisible(name:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(name);},[setTab,name]));}
function Meter({label,value,icon,amount,onPress}:{label:string;value:string;icon:string;amount:number|null;onPress:()=>void}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="button" accessibilityLabel={label+', '+value} onPress={()=>{tap();onPress();}} style={({pressed})=>({flexBasis:'47%',flexGrow:1,backgroundColor:p.surface,borderRadius:20,padding:16,gap:10,opacity:pressed ? .7 : 1,minHeight:122})}>
   <Glyph name={icon}/><Copy muted style={{fontSize:13}}>{label}</Copy><Copy style={{fontSize:25,fontWeight:'700'}}>{value}</Copy>
   {amount!=null?<View style={{height:4,borderRadius:4,backgroundColor:p.raised}}><View style={{height:4,borderRadius:4,backgroundColor:p.accent,width:(amount+'%') as `${number}%`}}/></View>:null}
 </Pressable>;
}
function Home({nav}:{nav:Nav}){
 const {device,deviceError,refreshDevice}=useQ(),{p}=useUI();
 const ram=percent(device?.ramUsed,device?.ramTotal),storage=percent(device?.storageUsed,device?.storageTotal);
 const friendly=device?.device?.toLowerCase()==='vivo i2405'?'iQOO Neo 10':device?.device??'Your device';
 return <PageScroll><View style={{gap:5,paddingBottom:6}}><Copy muted style={{fontSize:12,letterSpacing:1.5}}>DEVICE OVERVIEW</Copy><Copy style={{fontSize:30,fontWeight:'800'}}>{friendly}</Copy>
 <Copy muted>{device?.soc??'Hardware information'} · {device?.os??'Android'}</Copy>
 {device?.device&&friendly!==device.device?<Copy muted style={{fontSize:12}}>{device.device}</Copy>:null}
 {device?<Copy style={{color:device.thermalStatus>=3?p.warning:p.muted,fontSize:13}}>Thermal status · {thermal(device.thermalStatus)}</Copy>:null}</View>
 {!device&&!deviceError?<Loading text="Reading device metrics…"/>:null}
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:10}}>
   <Meter label="Battery" value={device?.batteryPercent==null?'—':numberText(device.batteryPercent,0)+'%'} icon="battery" amount={percent(device?.batteryPercent,100)} onPress={()=>nav.navigate('Hardware',{group:'battery'})}/>
   <Meter label="Memory" value={ram==null?'—':numberText(ram,0)+'%'} icon="memory" amount={ram} onPress={()=>nav.navigate('Hardware',{group:'memory'})}/>
   <Meter label="Storage" value={storage==null?'—':numberText(storage,0)+'%'} icon="storage" amount={storage} onPress={()=>nav.navigate('Hardware',{group:'memory'})}/>
   <Meter label="Battery temp" value={device?.batteryC==null?'—':numberText(device.batteryC)+'°C'} icon="thermal" amount={null} onPress={()=>nav.navigate('Hardware',{group:'battery'})}/>
 </View>
 <Surface><Row title="Processor & graphics" icon="cpu" subtitle={device?.cpuFrequency==null?'Open hardware details':numberText(device.cpuFrequency/1000,2)+' GHz · highest readable core'} onPress={()=>nav.navigate('Hardware',{group:'processor'})}/><Divider/>
 <Row title="Display & system" icon="display" subtitle={device?.dashboardDisplayHz==null?'Display details':numberText(device.dashboardDisplayHz,0)+' Hz'} onPress={()=>nav.navigate('Hardware',{group:'display'})}/><Divider/>
 <Row title="Network" icon="network" subtitle={device?.connection??'Connection details'} onPress={()=>nav.navigate('Hardware',{group:'network'})}/></Surface>
 <ErrorText text={deviceError}/>{deviceError?<Action title="Retry device readings" onPress={()=>void refreshDevice()}/>:null}
 <Copy muted style={{fontSize:12}}>Updates while this dashboard or a hardware detail page is visible.</Copy></PageScroll>;
}
export function HardwarePage({route,navigation}:NativeStackScreenProps<Routes,'Hardware'>){
 useVisible('Hardware');const {device,deviceError,refreshDevice}=useQ();const group=groups[route.params.group];useEffect(()=>{navigation.setOptions({title:group.title});},[navigation,group.title]);const available=group.items.filter(([,key])=>device?.[key]!=null),unavailable=group.items.filter(([,key])=>device?.[key]==null);const [expanded,setExpanded]=useState(false);
 return <PageScroll><Glyph name={group.icon} size={34}/><Section>{group.title}</Section>
 {!device&&!deviceError?<Loading/>:null}
 {available.length?<Surface>{available.map(([label,key,unit],i)=><React.Fragment key={key}>{i>0?<Divider/>:null}<Row title={label} tail={<Copy style={{fontWeight:'700',flexShrink:1,maxWidth:'52%',textAlign:'right'}}>{valueOf(device,key,unit)}</Copy>}/></React.Fragment>)}</Surface>:null}
 {unavailable.length>0&&device?<Surface><Row title="Unavailable readings" subtitle={unavailable.length+' metrics'} icon="info" onPress={()=>setExpanded(v=>!v)}/>{expanded?unavailable.map(([label,key])=><Row key={key} title={label} tail={<Copy muted>Unavailable</Copy>}/>):null}</Surface>:null}
 <Copy muted>{group.note}</Copy><ErrorText text={deviceError}/>{deviceError?<Action title="Retry" onPress={()=>void refreshDevice()}/>:null}</PageScroll>;
}
const LiveGraph=React.memo(function LiveGraph({points}:{points:LivePoint[]}){
 const {p}=useUI();const end=points[points.length-1]?.at??0,start=end-30000;
 const valid=points.filter(x=>x.fps!=null);
 const peak=Math.max(60,Math.ceil(Math.max(0,...valid.map(x=>x.fps!))/30)*30);
 const x=(at:number)=>32+Math.max(0,Math.min(1,(at-start)/30000))*264;
 const y=(fps:number)=>8+76*(1-fps/peak);
 let path='',previous=false;for(const point of points){if(point.fps==null){previous=false;continue;}path+=(previous?' L':' M')+x(point.at)+' '+y(point.fps);previous=true;}
 return <View accessibilityLabel="Live FPS samples from the last 30 seconds"><Svg viewBox="0 0 306 110" width="100%" height={112}>
   {[0,.5,1].map(v=><Line key={v} x1={32} x2={296} y1={y(v*peak)} y2={y(v*peak)} stroke={p.line}/>)}
   {path?<Path d={path} stroke={p.accent} strokeWidth={2} strokeLinecap="round" strokeLinejoin="round" fill="none"/>:null}
   {points.map((point,i)=>point.fps!=null&&(i===0||points[i-1].fps==null)&&(i===points.length-1||points[i+1].fps==null)?<Circle key={point.at} cx={x(point.at)} cy={y(point.fps)} r={2.5} fill={p.accent}/>:null)}
 </Svg><View style={{flexDirection:'row',justifyContent:'space-between',marginTop:-12}}><Copy muted style={{fontSize:11}}>30s ago</Copy><Copy muted style={{fontSize:11}}>0–{peak} FPS</Copy><Copy muted style={{fontSize:11}}>Now</Copy></View></View>;
});
function FPS({nav,enabled}:{nav:Nav;enabled:boolean}){
 const q=useQ(),{p,reduce}=useUI(),[menu,setMenu]=useState(false);
 const {snapshot:s,running,busy,live}=q;
 const rec=s.recording?.active===true;
 const [notice,setNotice]=useState('');
 useEffect(()=>{if(!enabled||!running||rec)setMenu(false);},[enabled,running,rec]);
 const starting=useRef(false),[preflight,setPreflight]=useState(false);
 const stateLabel:Record<string,string>={stopped:'Ready',monitoring:'Live',idle:'Idle',warming:'Warming up',waiting_game:'Waiting for app',searching:'Finding surface',paused:'Paused',unavailable:'No FPS data',disconnected:'Disconnected',error:'Error'};
 async function start(){if(starting.current)return;starting.current=true;setPreflight(true);setNotice('');try{
   const c=JSON.parse(await bridge.connectionStatus());const o=JSON.parse(await bridge.overlaySettings());
   if(!c.connected||!c.authorized||!o.permitted){nav.navigate('Permissions');return;}
   await q.control(true,true);
 }catch(e){setNotice(String(e));}finally{starting.current=false;setPreflight(false);}}
 function stop(){if(rec)Alert.alert('Stop FPS monitor?','Your current recording will be finalized.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void q.control(false)}]);else void q.control(false);}
 const openSession=useCallback((id:string)=>nav.navigate('Session',{id}),[nav]);
 const header=<View style={{gap:14,paddingBottom:14}}>
   <Surface style={{gap:12}}>
     <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy muted style={{fontSize:12,letterSpacing:1}}>SYSTEM-WIDE FPS</Copy><Copy style={{fontSize:12,color:running?p.good:p.muted}}>● {stateLabel[s.state]??s.state}</Copy></View>
     <View style={{flexDirection:'row',alignItems:'baseline',gap:8}}><Copy style={{fontSize:52,fontWeight:'800',color:p.accent,fontVariant:['tabular-nums']}}>{running?numberText(s.fps):'—'}</Copy><Copy muted>FPS</Copy></View>
     {running?<Copy muted>{s.foregroundPackage?(q.labels[s.foregroundPackage]??s.foregroundPackage):'Waiting for foreground app'}</Copy>:<Copy muted>Start monitoring to see live presentation FPS.</Copy>}
     {running?<LiveGraph points={live}/>:null}
     {running&&live.every(x=>x.fps==null)?<Copy muted style={{fontSize:12}}>Waiting for measured samples.</Copy>:null}
     {rec?<Copy style={{color:p.danger,fontWeight:'700'}}>● REC · {duration(s.recording?.recordingElapsedMs)}{s.recording?.durationMinutes?' / '+s.recording.durationMinutes+'m':''}</Copy>:null}
     <Action primary title={busy||preflight?'Working…':running?'Stop monitoring':'Start FPS monitor'} disabled={busy||preflight||q.overlayBusy||q.gamesBusy} icon={running?'stop':'play'} onPress={()=>running?stop():void start()}/>
     {running?<Action title={rec?'Stop recording':'Record'} disabled={busy} icon={rec?'stop':'plus'} onPress={()=>rec?void q.record(-1):setMenu(true)}/>:null}
     {running?<Copy muted style={{fontSize:12}}>Recording is optional. Tap the interactive overlay or use Record here.</Copy>:null}
   </Surface>
   <Surface><Row title="Overlay customization" icon="sliders" subtitle="Size, opacity, touch and colour" onPress={()=>nav.navigate('Overlay')}/></Surface>
   <ErrorText text={notice||s.error||s.overlayError||s.historyError||q.actionError||q.overlayError}/>
   <Section>Sessions</Section>
 </View>;
 return <><SessionList header={header} enabled={enabled} onOpen={openSession}/>
 <Modal transparent visible={menu&&enabled&&running&&!rec} animationType={reduce?'none':'fade'} onRequestClose={()=>setMenu(false)}>
  <View style={{flex:1,backgroundColor:'#0008',justifyContent:'flex-end'}}>
   <SafeAreaView edges={['bottom','left','right']} style={{backgroundColor:p.surface,borderTopLeftRadius:28,borderTopRightRadius:28,padding:22,gap:12}}>
     <Section>Record FPS</Section><Copy muted>Choose a duration, or stop manually. Monitoring continues afterwards.</Copy>
     <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{[5,10,15,20].map(n=><View key={n} style={{flexBasis:'47%',flexGrow:1}}><Action title={n+' min'} onPress={()=>{setMenu(false);void q.record(n);}}/></View>)}</View>
     <Action title="Manual recording" primary onPress={()=>{setMenu(false);void q.record(0);}}/><Action title="Cancel" onPress={()=>setMenu(false)}/>
   </SafeAreaView></View>
 </Modal></>;
}
function Tools({nav}:{nav:Nav}){
 const {p,tap}=useUI(),{included}=useQ();
 return <PageScroll><Copy muted>Utilities for your device.</Copy>
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:12}}>
  <Pressable accessibilityRole="button" onPress={()=>{tap();nav.navigate('Games');}} style={({pressed})=>({width:'47%',minHeight:146,backgroundColor:p.surface,borderRadius:22,padding:18,gap:12,opacity:pressed ? .7 : 1})}>
   <Glyph name="games" size={34}/><Copy style={{fontWeight:'700',fontSize:19}}>Games</Copy><Copy muted>{included.length} in library</Copy>
  </Pressable>
 </View></PageScroll>;
}
export function GamesPage(){
 useVisible('Games');const inset=useSafeAreaInsets();const q=useQ(),{p}=useUI(),[adding,setAdding]=useState(false),[error,setError]=useState('');
 const list=adding?q.unclassified.filter(x=>!q.extraGames.includes(x.packageName)):q.included;
 async function launch(pkg:string){try{setError('');await bridge.launchApp(pkg);}catch(e){setError(String(e));}}
 return <FlatList data={list} keyExtractor={x=>x.packageName} contentContainerStyle={{padding:20,gap:8,paddingBottom:28+inset.bottom}} keyboardShouldPersistTaps="handled"
  ListHeaderComponent={<View style={{gap:12}}><Copy muted>{adding?'Find an installed app to include.':q.included.length+' games · independent of FPS monitoring'}</Copy>
  <Action title={adding?'Back to library':'Add games'} icon={adding?'back':'plus'} disabled={q.running&&!adding} onPress={()=>{setAdding(v=>!v);q.setSearch('');}}/>
  {adding?<TextInput value={q.search} onChangeText={q.setSearch} placeholder="Search installed apps" placeholderTextColor={p.muted} accessibilityLabel="Search installed apps" style={{color:p.ink,backgroundColor:p.surface,borderRadius:16,padding:14,minHeight:48}}/>:null}
  {q.running?<Copy muted>Stop monitoring to edit the library.</Copy>:null}<ErrorText text={error||q.appsError}/></View>}
  renderItem={({item})=><View style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:68,paddingVertical:8}}>
   <GameIcon pkg={item.packageName} label={item.label}/><View style={{flex:1}}><Copy style={{fontWeight:'600'}}>{item.label}</Copy><Copy muted style={{fontSize:12}}>{item.game?'Recognized game':adding?item.packageName:'Manually added'}</Copy></View>
   <Action title={adding?'Add':'Play'} disabled={adding&&(q.running||q.gamesBusy)} onPress={()=>adding?void q.toggleExtra(item.packageName):void launch(item.packageName)}/>
   {!adding&&!item.game&&!q.running?<Pressable accessibilityRole="button" accessibilityLabel={'Remove '+item.label} onPress={()=>void q.toggleExtra(item.packageName)} disabled={q.gamesBusy} style={{minWidth:48,minHeight:48,justifyContent:'center',alignItems:'center'}}><Copy style={{color:p.danger}}>×</Copy></Pressable>:null}
  </View>} ItemSeparatorComponent={Divider} refreshing={q.appsLoading} onRefresh={()=>void q.loadApps()}
  ListEmptyComponent={q.appsLoading?<Loading/>:<Copy muted>{adding?'No matching apps.':'No games found. Add one from installed apps.'}</Copy>}/>;
}
export function OverlayPage(){
 useVisible('Overlay');const q=useQ(),{p}=useUI(),o=q.overlay;
 const [draft,setDraft]=useState<Partial<OverlayConfig>>({});
 useEffect(()=>{void q.refreshOverlay();},[]);
 const preview={...o,...draft},scale=.75+.75*preview.size/100;
 const color=preview.color==='white'?'#fff':preview.color==='amber'?'#ffd166':preview.color==='cyan'?'#67e8f9':'#a9e8ce';
 const disabled=q.busy||q.overlayBusy;
 async function commit(patch:Partial<OverlayConfig>){await q.changeOverlay(patch);setDraft({});}
 return <PageScroll>
 <Surface style={{alignItems:'center',paddingVertical:24,backgroundColor:p.raised}}><Copy muted>Appearance preview · example values</Copy>
 <View style={{backgroundColor:'#0F141B',borderRadius:10,padding:10,opacity:preview.opacity/100,minWidth:86*scale}}><Copy style={{color,fontSize:24*scale,fontWeight:'700'}}>120.0 <Copy style={{color,fontSize:10*scale}}>FPS</Copy></Copy>{preview.detailed?<Copy style={{color:'#fff',fontSize:11*scale}}>AVG 119.8    1% 96.0</Copy>:null}
 {preview.graph?<Svg width={90*scale} height={25*scale} viewBox="0 0 90 25"><Path d="M0 18 L10 12 L20 15 L30 5 L40 11 L50 8 L60 15 L70 9 L90 12" fill="none" stroke={color} strokeWidth={1.5}/></Svg>:null}</View></Surface>
 <Surface><Row title="Show widget" subtitle="Monitoring must be active" tail={<Switch accessibilityLabel="Show widget" disabled={disabled} value={o.enabled} onValueChange={enabled=>void commit({enabled})} trackColor={{true:p.accent}}/>}/><Divider/>
 <Row title="Detailed mode" tail={<Switch accessibilityLabel="Detailed mode" disabled={disabled} value={o.detailed} onValueChange={detailed=>void commit({detailed})} trackColor={{true:p.accent}}/>}/><Divider/>
 <Row title="Frame-time graph" tail={<Switch accessibilityLabel="Frame-time graph" disabled={disabled} value={o.graph} onValueChange={graph=>void commit({graph})} trackColor={{true:p.accent}}/>}/><Divider/>
 <Row title="Touch-through" subtitle={o.locked?'Use notification or FPS page to record':'Tap to record · drag to move'} tail={<Switch accessibilityLabel="Touch-through" disabled={disabled} value={o.locked} onValueChange={locked=>void commit({locked})} trackColor={{true:p.accent}}/>}/></Surface>
 <Surface><RangeSlider label="Overlay size" value={o.size} disabled={disabled} onPreview={size=>setDraft({size})} onCommit={size=>void commit({size})}/><Divider/>
 <RangeSlider label="Opacity" value={o.opacity} disabled={disabled} onPreview={opacity=>setDraft({opacity})} onCommit={opacity=>void commit({opacity})}/>
 <Copy muted style={{fontSize:12}}>0% opacity removes the widget. Android limits touch-through opacity.</Copy></Surface>
 <Section>Overlay colour</Section><Surface>{['white','mint','cyan','amber'].map(c=><Row key={c} title={c[0].toUpperCase()+c.slice(1)} disabled={disabled} onPress={()=>void commit({color:c})} tail={o.color===c?<Glyph name="check"/>:null}/>)}</Surface>
 <ErrorText text={q.overlayError}/></PageScroll>;
}
function Settings({nav}:{nav:Nav}){
 const {prefs}=useUI(),q=useQ();return <PageScroll><Copy muted>APPEARANCE</Copy><Surface><Row title="Theme & accent" subtitle={prefs.mode+' · '+prefs.accent} icon="palette" onPress={()=>nav.navigate('Appearance')}/></Surface>
 <Copy muted>GENERAL</Copy><Surface><Row title="Permissions" subtitle={q.connection?.authorized&&q.overlay.permitted?'Essential permissions allowed':'Manage app access'} icon="shield" onPress={()=>nav.navigate('Permissions')}/><Divider/>
 <Row title="Advanced diagnostics" subtitle="Troubleshooting and technical data" icon="cpu" onPress={()=>nav.navigate('Diagnostics')}/></Surface>
 <Copy muted>ABOUT</Copy><Surface><Row title="About QTools" icon="info" onPress={()=>nav.navigate('About')}/></Surface></PageScroll>;
}
export function AppearancePage(){
 useVisible('Appearance');const {p,prefs,save,error}=useUI();
 return <PageScroll><Section>Theme</Section><Surface>{modes.map((mode,i)=><React.Fragment key={mode}>{i>0?<Divider/>:null}<Row title={mode} onPress={()=>save({mode})} tail={prefs.mode===mode?<Glyph name="check"/>:null}/></React.Fragment>)}</Surface>
 <Section>Accent colour</Section><Surface>{accents.map((accent,i)=><React.Fragment key={accent}>{i>0?<Divider/>:null}<Row title={accent} onPress={()=>save({accent})} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:24,height:24,borderRadius:12,backgroundColor:palette({...prefs,accent},p.light).accent,borderWidth:1,borderColor:p.line}}/>{prefs.accent===accent?<Glyph name="check"/>:null}</View>}/></React.Fragment>)}</Surface>
 <Surface><Row title="Haptic feedback" subtitle="Subtle feedback for app controls" tail={<Switch accessibilityLabel="Haptic feedback" value={prefs.haptics} onValueChange={haptics=>save({haptics})} trackColor={{true:p.accent}}/>}/></Surface><ErrorText text={error}/></PageScroll>;
}
export function PermissionsPage(){
 useVisible('Permissions');const q=useQ(),{p}=useUI(),[error,setError]=useState('');
 return <PageScroll><Copy muted>QTools uses Shizuku for frame data and Android overlay access for the floating monitor.</Copy>
 <Surface><Row title="Shizuku" icon="shield" subtitle={q.connection==null?'Checking…':!q.connection.connected?'Not running':q.connection.authorized?'Connected':'Permission required'} tail={q.connection?.connected&&!q.connection.authorized?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('shizuku')}/>:null}/>
 {q.connection?.connected===false?<Copy muted>Start Shizuku in its own app, then return here.</Copy>:null}<Divider/>
 <Row title="Display over other apps" icon="display" subtitle={q.overlay.permitted?'Allowed':'Required for FPS widget'} tail={!q.overlay.permitted?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('overlay')}/>:null}/><Divider/>
 <Row title="Notifications" icon="info" subtitle={q.notificationAllowed==null?'Checking…':q.notificationAllowed?'Allowed':'Optional monitoring controls'} tail={q.notificationAllowed===false?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('notifications')}/>:null}/></Surface>
 <Action title="Open Android app settings" onPress={()=>void Linking.openSettings().catch(e=>setError(String(e)))}/><ErrorText text={error||q.connectionError}/></PageScroll>;
}
export function AboutPage(){
 useVisible('About');const [version,setVersion]=useState('—');useEffect(()=>{let alive=true;bridge.appVersion().then((v:string)=>{if(alive)setVersion(v);}).catch(()=>{});return()=>{alive=false;};},[]);
 return <PageScroll><Surface><Copy style={{fontSize:32,fontWeight:'800'}}>QTools</Copy><Copy muted>Version {version} · com.qtools.originos</Copy><Copy>System utilities for Android.</Copy><Copy muted>Offline · rootless · no ads. Measurement availability depends on Android and the device.</Copy></Surface>
 <Row title="Source code" subtitle="GitHub · QTools-for-OriginOS" onPress={()=>void Linking.openURL('https://github.com/JoyBoy6996/QTools-for-originos').catch(()=>{})}/></PageScroll>;
}
export function DiagnosticsPage(){
 useVisible('Diagnostics');const q=useQ(),{p}=useUI(),s=q.snapshot;
 return <PageScroll><Surface><Section>Sampler</Section>{[
 ['State',s.state],['Target',s.packageName??'—'],['Foreground',s.foregroundPackage??'—'],['App switches',s.gameSwitches??0],['Latency reads',s.readCount??0],['Mean read',numberText(s.meanReadMs)+' ms'],['Slowest read',numberText(s.maxReadMs)+' ms'],['Buffer span',numberText(s.bufferSpanMs)+' ms'],['Next delay',numberText(s.nextDelayMs)+' ms'],['Slow reads',s.slowReads??0],['Idle samples',s.idleSamples??0],['Frame intervals',s.frames??0],['Discontinuities',s.gaps??0],['Overlap losses',s.overlapLosses??0],['Layer/reset gaps',s.layerChanges??0],['Largest buffer',s.bufferFrames??0],['Elapsed monitor time',duration(s.elapsedMs)],['Observed current app',duration(s.observedMs)],['App CPU',numberText(s.appCpuMs==null?null:s.appCpuMs/1000)+' s'],['Service CPU',numberText(s.serviceCpuMs==null?null:s.serviceCpuMs/1000)+' s']
 ].map(([label,value],i)=><React.Fragment key={label}>{i>0?<Divider/>:null}<Row title={String(label)} tail={<Copy muted style={{maxWidth:'50%',textAlign:'right'}}>{value}</Copy>}/></React.Fragment>)}
 <Copy muted>CPU counters exclude dumpsys child processes. Missing frame intervals are excluded from statistics.</Copy>{s.layer||s.lastRenderingLayer?<Copy muted>{s.layer??s.lastRenderingLayer}</Copy>:null}</Surface>
 <Section>Debug tools</Section><Action title="List rendering layers" disabled={q.running||q.busy} onPress={()=>void q.run(n=>n.layers())}/>
 <TextInput value={q.gamePackage} onChangeText={q.setGamePackage} placeholder="com.example.app" accessibilityLabel="Target package" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.surface,padding:14,borderRadius:14}} autoCapitalize="none" autoCorrect={false}/>
 <Action title="Inspect OS TimeStats" disabled={q.running||q.busy||!(s.packageName||q.gamePackage.trim())} onPress={()=>void q.run(n=>n.timeStats(s.packageName||q.gamePackage.trim()))}/>
 <Action title="Capture timestamps" disabled={q.running||q.busy||!q.gamePackage.trim()} onPress={()=>void q.run(n=>n.captureFrameTimes(q.gamePackage.trim()),'Switch to target app within 8 seconds.')}/>
 <Copy muted>Stop monitoring before debug commands. TimeStats contains OS history, not an independent reference. Manual capture starts after 8 seconds; keep the target rendering.</Copy>
 <ErrorText text={s.error||s.historyError||s.overlayError}/>{q.diagnosticOutput?<Surface><Copy style={{fontFamily:'monospace',fontSize:12}}>{q.diagnosticOutput}</Copy></Surface>:null}</PageScroll>;
}
const tabs=['Home','Tools','FPS','Settings'] as const;
type Tab=typeof tabs[number];
export function RootPage({navigation}:NativeStackScreenProps<Routes,'Root'>){
 const {p,tap}=useUI(),{setTab}=useQ(),focused=useIsFocused();
 const [tab,setSelected]=useState<Tab>('Home'),[visited,setVisited]=useState<Tab[]>(['Home']);
 useEffect(()=>{if(focused)setTab(tab);},[focused,tab,setTab]);
 function choose(t:Tab){if(t===tab)return;tap();setVisited(old=>old.includes(t)?old:[...old,t]);setSelected(t);}
 return <SafeAreaView edges={['top','bottom','left','right']} style={{flex:1,backgroundColor:p.bg}}>
 <View style={{paddingHorizontal:22,paddingTop:10,paddingBottom:8,flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy style={{fontSize:29,fontWeight:'800'}}>{tab==='Home'?'QTools':tab==='FPS'?'FPS Monitor':tab}</Copy>{tab==='Home'?<Pressable accessibilityRole="button" accessibilityLabel="Permissions" onPress={()=>navigation.navigate('Permissions')} style={{padding:12}}><Glyph name="shield"/></Pressable>:null}</View>
 <View style={{flex:1}}>{visited.map(t=><View key={t} pointerEvents={tab===t?'auto':'none'} style={[StyleSheet.absoluteFillObject,{opacity:tab===t?1:0,zIndex:tab===t?1:0}]} accessibilityElementsHidden={tab!==t} importantForAccessibility={tab===t?'auto':'no-hide-descendants'}>
 {t==='Home'?<Home nav={navigation}/>:t==='Tools'?<Tools nav={navigation}/>:t==='FPS'?<FPS nav={navigation} enabled={focused&&tab==='FPS'}/>:<Settings nav={navigation}/>}
 </View>)}</View>
 <View style={{marginHorizontal:16,marginTop:6,marginBottom:8,backgroundColor:p.surface,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:28,padding:5,flexDirection:'row',gap:3,elevation:p.light?3:0}}>
 {tabs.map(t=><Pressable key={t} accessibilityRole="tab" accessibilityState={{selected:tab===t}} onPress={()=>choose(t)} style={({pressed})=>({flex:1,minHeight:54,alignItems:'center',justifyContent:'center',gap:4,borderRadius:23,backgroundColor:tab===t?p.raised:'transparent',opacity:pressed ? .7 : 1})}><Glyph name={t} color={tab===t?p.accent:p.muted}/><Copy style={{fontSize:11,color:tab===t?p.ink:p.muted,fontWeight:tab===t?'700':'500'}}>{t}</Copy></Pressable>)}
 </View></SafeAreaView>;
}
