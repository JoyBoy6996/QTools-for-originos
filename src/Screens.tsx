import React,{useState,useEffect,useRef,useCallback} from 'react';
import {AppState,FlatList,Linking,RefreshControl,NativeModules,Image,Pressable,StyleSheet,TextInput,View,Modal} from 'react-native';
import {useFocusEffect,useIsFocused} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import Svg,{Path,Line,Circle} from 'react-native-svg';
import {SafeAreaView,useSafeAreaInsets} from 'react-native-safe-area-context';
import {useUI,Copy,Surface,Section,Row,Action,Divider,Loading,ErrorText,Glyph,ThemedSwitch,ScreenContext} from './Design';
import {useQ,OverlayConfig} from './Controller';
import {duration,numberText,percent,LivePoint,modes,accents,palette} from './UIModel';
import type {Routes} from './Routes';
export {HardwareDetails as HardwarePage} from './HardwareDetails';
import {GameIcon} from './GameIcon';
import {TrendPoint,trendPath,trendDots,efficiencyModes} from './QualityModel';
import {RangeSlider} from './RangeSlider';
import {SessionList,PageScroll} from './HistoryScreen';
const bridge=NativeModules.QTools;
type Nav=NativeStackScreenProps<Routes,'Root'>['navigation'];
const thermal=(v:unknown)=>typeof v==='number'&&Number.isInteger(v)&&v>=0&&v<=6?['None','Light','Moderate','Severe','Critical','Emergency','Shutdown'][v]:'Unavailable';
function useVisible(name:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(name);},[setTab,name]));}
function Meter({label,value,icon,amount,onPress,trend}:{label:string;value:string;icon:string;amount:number|null;onPress:()=>void;trend?:TrendPoint[]}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="button" accessibilityLabel={label+', '+value} onPress={()=>{tap();onPress();}} style={({pressed})=>({flexBasis:'45%',flexGrow:1,backgroundColor:p.surface,borderColor:p.line,borderWidth:StyleSheet.hairlineWidth,borderRadius:16,padding:16,gap:8,opacity:pressed ? .7 : 1,minHeight:128})}>
   <View style={{flexDirection:'row',alignItems:'center',gap:8}}><Glyph name={icon} size={18}/><Copy muted style={{fontSize:13,flexShrink:1}}>{label}</Copy></View><Copy style={{fontSize:25,fontWeight:'600',fontVariant:['tabular-nums']}}>{value}</Copy>
   {trend?<Svg viewBox="0 0 140 32" width="100%" height={32}><Line x1={0} y1={30} x2={140} y2={30} stroke={p.line}/><Path d={trendPath(trend)} stroke={p.accent} strokeWidth={1.8} fill="none" strokeLinejoin="round"/>{trendDots(trend).map(v=><Circle key={v.at} cx={v.x} cy={v.y} r={2} fill={p.accent}/>)}</Svg>:amount!=null?<View style={{height:32,justifyContent:'center'}}><View style={{height:4,borderRadius:4,backgroundColor:p.raised}}><View style={{height:4,borderRadius:4,backgroundColor:p.accent,width:(amount+'%') as `${number}%`}}/></View></View>:null}
 </Pressable>;
}
function useHomePrivilege(){
 const {connection,providerStatus}=useQ();
 const selectedProvider=connection?.provider??providerStatus?.provider;
 const ready=providerStatus?.provider===selectedProvider&&providerStatus?.connected===true&&providerStatus?.authorized===true;
 const name=selectedProvider==='daemon'?'QTools Domain':selectedProvider==='shizuku'?'Shizuku':'Access';
 const status=ready?'Connected':providerStatus&&providerStatus.provider===selectedProvider?'Disconnected':'Checking…';
 return {ready,subtitle:name+' · '+status};
}
function Home({nav}:{nav:Nav}){
 const {device,deviceError,refreshDevice,deviceRefreshing,cpuTrend,ramTrend,cpuLoading}=useQ(),{p}=useUI();
 const privilege=useHomePrivilege();
 const cpu=typeof device?.cpuUsage==='number'&&Number.isFinite(device.cpuUsage)&&device.cpuUsage>=0&&device.cpuUsage<=100?device.cpuUsage:null;
 const ram=percent(device?.ramUsed,device?.ramTotal),storage=percent(device?.storageUsed,device?.storageTotal);
 const friendly=device?.device?.toLowerCase()==='vivo i2405'?'iQOO Neo 10':device?.device??'Your device';
 return <PageScroll refreshControl={<RefreshControl refreshing={deviceRefreshing} onRefresh={()=>void refreshDevice(true)} tintColor={p.accent} colors={[p.accent]} progressBackgroundColor={p.surface}/>}><View style={{gap:4,paddingBottom:8}}><Copy muted style={{fontSize:13}}>Device overview</Copy><Copy style={{fontSize:28,lineHeight:36,fontWeight:'600'}}>{friendly}</Copy>
 <Copy muted>{device?.soc??'Hardware information'} · {device?.os??'Android'}</Copy>
</View>
 {!device&&!deviceError?<Loading text="Reading device metrics…"/>:null}
 <Section>Device readings</Section><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>
   <Meter label="CPU usage" value={cpu==null?(cpuLoading?'Sampling…':'-'):numberText(cpu,0)+'%'} icon="cpu" amount={cpu} trend={cpuTrend} onPress={()=>nav.navigate('Hardware',{group:'processor'})}/>
   <Meter label="Memory" value={ram==null?'-':numberText(ram,0)+'%'} icon="memory" amount={ram} trend={ramTrend} onPress={()=>nav.navigate('Hardware',{group:'memory'})}/>
   <Meter label="Storage" value={storage==null?'-':numberText(storage,0)+'%'} icon="storage" amount={storage} onPress={()=>nav.navigate('Hardware',{group:'storage'})}/>
   <Meter label="Battery temp" value={device?.batteryC==null?'-':numberText(device.batteryC)+'°C'} icon="thermal" amount={null} onPress={()=>nav.navigate('Hardware',{group:'battery'})}/>
 </View>
 <Section>Device details</Section><Surface><Row title="Access" icon="shield" subtitle={privilege.subtitle} onPress={()=>nav.navigate('PrivilegeProvider')}/><Divider/>
 <Row title="Hardware" icon="cpu" onPress={()=>nav.navigate('Hardware',{group:'processor'})}/><Divider/>
 <Row title="Display" icon="display" onPress={()=>nav.navigate('Hardware',{group:'display'})}/><Divider/>
 <Row title="Network" icon="network" onPress={()=>nav.navigate('Hardware',{group:'network'})}/></Surface>
 <ErrorText text={deviceError}/>{deviceError?<Action title="Retry device readings" onPress={()=>void refreshDevice()}/>:null}
 </PageScroll>;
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
 const q=useQ(),{p,quality,showDialog}=useUI();
 const {snapshot:s,running,busy,live}=q;
 const rec=s.recording?.active===true;
 useEffect(()=>{bridge.setScreenAwake(Boolean(enabled&&running&&quality.keepAwake));return()=>bridge.setScreenAwake(false);},[enabled,running,quality.keepAwake]);
 const [notice,setNotice]=useState('');
 const starting=useRef(false),[preflight,setPreflight]=useState(false);
 const stateLabel:Record<string,string>={stopped:'Ready',monitoring:'Live',idle:'Idle',warming:'Warming up',waiting_game:'Waiting for app',searching:'Finding surface',paused:'Paused',unavailable:'No FPS data',disconnected:'Disconnected',error:'Error'};
 async function start(){if(starting.current)return;starting.current=true;setPreflight(true);setNotice('');try{
   const c=JSON.parse(await bridge.monitorConnectionStatus());const o=JSON.parse(await bridge.overlaySettings());
   if(!o.permitted){nav.navigate('Permissions');return;}
   if(!c.connected||!c.authorized){nav.navigate(c.provider==='daemon'?'PrivilegeProvider':'Permissions');return;}
   await q.control(true,true);
 }catch(e){setNotice(String(e));}finally{starting.current=false;setPreflight(false);}}
 function stop(){if(rec)showDialog('Stop FPS monitor?','Your current recording will be finalized.',[{text:'Cancel',style:'cancel'},{text:'Stop',onPress:()=>void q.control(false)}]);else void q.control(false);}
 const openSession=useCallback((id:string)=>nav.navigate('Session',{id}),[nav]);
 const header=<View style={{gap:14,paddingBottom:14}}>
   <Surface style={{gap:12}}>
     <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy muted style={{fontSize:13}}>System-wide FPS</Copy><Copy style={{fontSize:12,color:running?p.good:p.muted}}>● {stateLabel[s.state]??s.state}</Copy></View>
     <View style={{flexDirection:'row',alignItems:'baseline',gap:8}}><Copy style={{fontSize:48,lineHeight:56,fontWeight:'600',color:p.accent,fontVariant:['tabular-nums']}}>{running?numberText(s.fps):'-'}</Copy><Copy muted>FPS</Copy></View>
     {running?<Copy muted>{s.foregroundPackage?(q.labels[s.foregroundPackage]??s.foregroundPackage):'Waiting for foreground app'}</Copy>:<Copy muted>Start monitoring to see live presentation FPS.</Copy>}
     {running?<LiveGraph points={live}/>:null}
     {running&&live.every(x=>x.fps==null)?<Copy muted style={{fontSize:12}}>Waiting for measured samples.</Copy>:null}
     {rec?<Copy style={{color:p.danger,fontWeight:'600'}}>● Recording · {duration(s.recording?.recordingElapsedMs)}{s.recording?.durationMinutes?' / '+s.recording.durationMinutes+'m':''}</Copy>:null}
     <Action primary title={busy||preflight?'Working…':running?'Stop monitoring':'Start FPS monitor'} disabled={busy||preflight||q.overlayBusy||q.gamesBusy} icon={running?'stop':'play'} onPress={()=>running?stop():void start()}/>
     {running?<Copy muted style={{fontSize:12}}>Tap the FPS overlay to record or stop recording.</Copy>:null}
   </Surface>
   <Surface><Row title="Overlay customization" icon="sliders" subtitle="Size, background opacity and colour" onPress={()=>nav.navigate('Overlay')}/></Surface>
   <ErrorText text={notice||s.error||s.overlayError||s.historyError||q.actionError||q.overlayError}/>
   <Section>Sessions</Section><Copy muted style={{fontSize:13}}>Recordings are saved locally on this device</Copy>
 </View>;
 return <SessionList header={header} enabled={enabled} onOpen={openSession}/>;
}
function Tools({nav}:{nav:Nav}){
 const {p,tap}=useUI(),{included,connection}=useQ();
 const cards=[{name:'Games',icon:'games',subtitle:included.length+' in library',open:()=>nav.navigate('Games')},{name:'App Manager',icon:'package',subtitle:'Manage applications',open:()=>nav.navigate('AppManager')},{name:'ADB Shell',icon:'terminal',subtitle:'Execute commands',open:()=>nav.navigate('Shell')},{name:'Network Lock',icon:'network',subtitle:'NR & Band Lock',open:()=>nav.navigate('NetworkLock')},{name:'Force Refresh Rate',icon:'display',subtitle:'Vivo RMS · no Shizuku',open:()=>nav.navigate('RefreshRate')},{name:'Game Mode Editor',icon:'sliders',tag:'BETA',subtitle:'Per-game interventions',open:()=>nav.navigate('GameMode')},{name:'Hidden Ultra Monster Mode',icon:'flame',tag:'EXCLUSIVE',subtitle:'Open Ultra Monster Mode',open:()=>nav.navigate('MonsterMode')},{name:'RAM Monitor',icon:'memory',subtitle:'Running processes · Quick Boost',open:()=>nav.navigate('RamMonitor')},{name:'Battery Monitor',icon:'battery',subtitle:'Battery health · Charging · Usage',open:()=>nav.navigate('BatteryMonitor')},{name:'APK Editor',icon:'code',tag:'BETA',subtitle:'Edit resources · Rebuild & sign',open:()=>nav.navigate('ApkEditor')},{name:'File Manager',icon:'folder',subtitle:'Files & archives',open:()=>nav.navigate('FileManager')}];
 return <PageScroll><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:connection?.authorized&&connection.connected?p.good:p.muted}}/><Copy muted style={{fontSize:12}}>{connection?.provider==='daemon'?'Domain selected':connection?.authorized&&connection.connected?'Shizuku connected':'Shizuku required for some tools'}</Copy></View>
 <Section>Available tools</Section><Surface style={{paddingVertical:4,gap:0}}>{cards.slice().sort((a,b)=>(a.tag==='EXCLUSIVE'?0:a.tag==='BETA'?2:1)-(b.tag==='EXCLUSIVE'?0:b.tag==='BETA'?2:1)).map((card,i)=><React.Fragment key={card.name}>{i>0?<Divider/>:null}<Pressable accessibilityRole="button" onPress={()=>{tap();card.open();}} style={({pressed})=>({minHeight:68,flexDirection:'row',alignItems:'center',gap:12,paddingVertical:12,opacity:pressed ? .7 : 1})}><View style={{width:40,height:40,borderRadius:10,backgroundColor:p.raised,alignItems:'center',justifyContent:'center'}}><Glyph name={card.icon} size={20}/></View><View style={{flex:1,minWidth:0,gap:2}}><View style={{flexDirection:'row',alignItems:'center',flexWrap:'wrap',gap:8}}><Copy style={{fontWeight:'600',fontSize:16}}>{card.name}</Copy>{card.tag?<View style={{backgroundColor:p.raised,borderRadius:6,paddingHorizontal:8,paddingVertical:4}}><Copy style={{fontSize:12,fontWeight:'600',color:card.tag==='EXCLUSIVE'?p.warning:p.danger}}>{card.tag}</Copy></View>:null}</View><Copy muted style={{fontSize:13,lineHeight:18}}>{card.subtitle}</Copy></View><Glyph name="next" size={18}/></Pressable></React.Fragment>)}</Surface></PageScroll>;
}
export function GamesPage(){
 useVisible('Games');const inset=useSafeAreaInsets();const q=useQ(),{p}=useUI(),[adding,setAdding]=useState(false),[error,setError]=useState('');
 const list=adding?q.unclassified.filter(x=>!q.extraGames.includes(x.packageName)):q.included;
 async function launch(pkg:string){try{setError('');await bridge.launchApp(pkg);}catch(e){setError(String(e));}}
 return <FlatList data={list} keyExtractor={x=>x.packageName} contentContainerStyle={{padding:20,gap:8,paddingBottom:28+inset.bottom}} keyboardShouldPersistTaps="handled"
  ListHeaderComponent={<View style={{gap:12}}><ScreenContext icon="games">{adding?'Find an installed app to include.':q.included.length+' games · independent of FPS monitoring'}</ScreenContext>
  <Action title={adding?'Back to library':'Add games'} icon={adding?'back':'plus'} disabled={q.running&&!adding} onPress={()=>{setAdding(v=>!v);q.setSearch('');}}/>
  {adding?<TextInput value={q.search} onChangeText={q.setSearch} placeholder="Search installed apps" placeholderTextColor={p.muted} accessibilityLabel="Search installed apps" style={{color:p.ink,backgroundColor:p.surface,borderColor:p.line,borderWidth:StyleSheet.hairlineWidth,borderRadius:10,padding:12,minHeight:48}}/>:null}
  {q.running?<Copy muted>Stop monitoring to edit the library.</Copy>:null}<ErrorText text={error||q.appsError}/></View>}
  renderItem={({item})=><View style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:68,paddingVertical:8}}>
   <GameIcon pkg={item.packageName} label={item.label}/><View style={{flex:1}}><Copy style={{fontWeight:'600'}}>{item.label}</Copy><Copy muted style={{fontSize:12}}>{item.game?'Recognized game':adding?item.packageName:'Manually added'}</Copy></View>
   <Action title={adding?'Add':'Play'} disabled={adding&&(q.running||q.gamesBusy)} onPress={()=>adding?void q.toggleExtra(item.packageName):void launch(item.packageName)}/>
   {!adding&&!item.game&&!q.running?<Pressable accessibilityRole="button" accessibilityLabel={'Remove '+item.label} onPress={()=>void q.toggleExtra(item.packageName)} disabled={q.gamesBusy} style={{minWidth:48,minHeight:48,justifyContent:'center',alignItems:'center'}}><Copy style={{color:p.danger}}>×</Copy></Pressable>:null}
  </View>} ItemSeparatorComponent={Divider} refreshing={q.appsLoading} onRefresh={()=>void q.loadApps()}
  ListEmptyComponent={q.appsLoading?<Loading/>:<Copy muted>{adding?'No matching apps.':'No games yet. Add a game to begin.'}</Copy>}/>;
}
export function OverlayPage(){
 useVisible('Overlay');const q=useQ(),{p}=useUI(),o=q.overlay;
 const [draft,setDraft]=useState<Partial<OverlayConfig>>({});
 const [dragging,setDragging]=useState(false);
 useEffect(()=>{void q.refreshOverlay();},[]);
 const preview={...o,...draft},scale=.75+.75*preview.size/100;
 const color=preview.color==='white'?'#fff':preview.color==='amber'?'#ffd166':preview.color==='cyan'?'#67e8f9':'#a9e8ce';
 const disabled=q.busy||q.overlayBusy;
 async function commit(patch:Partial<OverlayConfig>){await q.changeOverlay(patch);setDraft({});}
 return <PageScroll scrollEnabled={!dragging}>
 <ScreenContext icon="display">Preview the floating FPS widget and adjust its size, background and colour.</ScreenContext>
 <Surface style={{alignItems:'center',paddingVertical:24,backgroundColor:p.raised}}><Copy muted>Appearance preview · example values</Copy>
 <View style={{backgroundColor:'rgba(20,20,21,'+(preview.opacity/100)+')',borderRadius:8,padding:8,minWidth:76*scale,alignItems:'center'}}><Copy style={{color,fontSize:23*scale,fontWeight:'600'}}>120</Copy><Copy style={{color:'#ff6969',fontSize:11*scale,fontWeight:'600'}}>● 02:35</Copy></View><Copy muted style={{fontSize:12}}>Timer appears only during recording.</Copy></Surface>
 <Surface><Row title="Show widget" subtitle="Monitoring must be active" tail={<ThemedSwitch accessibilityLabel="Show widget" disabled={disabled} value={o.enabled} onValueChange={enabled=>void commit({enabled})}/>}/><Copy muted style={{fontSize:12}}>Tap to record or stop · drag to move.</Copy></Surface>
 <Surface><RangeSlider label="Overlay size" value={o.size} disabled={disabled} onDrag={setDragging} onPreview={size=>setDraft({size})} onCommit={size=>commit({size})}/><Divider/>
 <RangeSlider label="Background opacity" value={o.opacity} disabled={disabled} onDrag={setDragging} onPreview={opacity=>setDraft({opacity})} onCommit={opacity=>commit({opacity})}/>
 <Copy muted style={{fontSize:12}}>0% makes the background transparent. FPS numbers and recording text stay fully visible. Use Show widget to hide the overlay.</Copy></Surface>
 <Section>Overlay colour</Section><Surface>{['white','mint','cyan','amber'].map(c=><Row key={c} title={c[0].toUpperCase()+c.slice(1)} disabled={disabled} onPress={()=>void commit({color:c})} tail={o.color===c?<Glyph name="check"/>:null}/>)}</Surface>
 <ErrorText text={q.overlayError}/></PageScroll>;
}
function Settings({nav}:{nav:Nav}){
 const {prefs,quality,saveQuality,error,showDialog}=useUI(),q=useQ();return <PageScroll><ScreenContext icon="Settings">Adjust the appearance, monitoring and access settings for QTools.</ScreenContext><Section>Appearance</Section><Surface><Row title="Theme & accent" subtitle={prefs.mode+' · '+prefs.accent} icon="palette" onPress={()=>nav.navigate('Appearance')}/></Surface>
 <Section>Efficiency</Section><Surface>{efficiencyModes.map((mode,i)=><React.Fragment key={mode}>{i>0?<Divider/>:null}<Row title={mode==='eco'?'Eco':mode==='balanced'?'Balanced (default)':'High Precision'} subtitle={mode==='eco'?'Less frequent live hardware refreshes':mode==='balanced'?'Responsive live readings with moderate overhead':'Faster visible hardware refreshes'} onPress={()=>saveQuality({efficiencyMode:mode})} tail={<Copy>{quality.efficiencyMode===mode?'Selected':''}</Copy>}/></React.Fragment>)}<Copy muted>FPS overlay and recording use identical collection settings in every mode.</Copy></Surface>
 <Section>Monitoring</Section><Surface><Row title="Keep screen awake" subtitle="Only while live FPS monitoring is visible" tail={<ThemedSwitch accessibilityLabel="Keep screen awake" value={quality.keepAwake} onValueChange={keepAwake=>saveQuality({keepAwake})}/>}/><Divider/><Row title="Recording notifications" subtitle={q.notificationAllowed===false?'Android notification permission required':'Notify when a completed session is saved'} tail={<ThemedSwitch accessibilityLabel="Recording notifications" value={quality.recordingNotifications} onValueChange={recordingNotifications=>{saveQuality({recordingNotifications});if(recordingNotifications&&q.notificationAllowed===false)void q.requestConnection('notifications');}}/>}/></Surface><ErrorText text={error}/>
 <Section>Reports</Section><Surface><Row title="Reset chart preferences" subtitle="Restore default overlays and CPU clusters" icon="sliders" onPress={()=>showDialog('Reset chart preferences?','Saved recordings and export preferences are unchanged.',[{text:'Cancel',style:'cancel'},{text:'Reset',onPress:()=>saveQuality({individualCpu:false,hiddenSeries:{}})}])}/></Surface>
 <Section>General</Section><Surface><Row title="Access" subtitle={q.connection?.provider==='daemon'?'QTools Domain':'Shizuku'} icon="shield" onPress={()=>nav.navigate('PrivilegeProvider')}/><Divider/><Row title="Permissions" subtitle={q.connection?.authorized&&q.overlay.permitted?'Essential permissions allowed':'Manage app access'} icon="shield" onPress={()=>nav.navigate('Permissions')}/><Divider/>
 <Row title="Advanced diagnostics" subtitle="Troubleshooting and technical data" icon="cpu" onPress={()=>nav.navigate('Diagnostics')}/></Surface>
 </PageScroll>;
}
export function AppearancePage(){
 useVisible('Appearance');const {p,prefs,save,error}=useUI();
 return <PageScroll><ScreenContext icon="palette">Choose the appearance and feedback that feel comfortable on your device.</ScreenContext><Section>Theme</Section><Surface>{modes.map((mode,i)=><React.Fragment key={mode}>{i>0?<Divider/>:null}<Row title={mode} onPress={()=>save({mode})} tail={prefs.mode===mode?<Glyph name="check"/>:null}/></React.Fragment>)}</Surface>
 <Section>Accent colour</Section><Surface>{accents.map((accent,i)=><React.Fragment key={accent}>{i>0?<Divider/>:null}<Row title={accent} onPress={()=>save({accent})} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:24,height:24,borderRadius:12,backgroundColor:palette({...prefs,accent},p.light).accent,borderWidth:1,borderColor:p.line}}/>{prefs.accent===accent?<Glyph name="check"/>:null}</View>}/></React.Fragment>)}</Surface>
 <Surface><Row title="Haptic feedback" subtitle="Subtle feedback for app controls" tail={<ThemedSwitch accessibilityLabel="Haptic feedback" value={prefs.haptics} onValueChange={haptics=>save({haptics})}/>}/></Surface><ErrorText text={error}/></PageScroll>;
}
export function PermissionsPage({navigation:nav}:NativeStackScreenProps<Routes,'Permissions'>){
 useVisible('Permissions');const q=useQ(),{p}=useUI(),[error,setError]=useState('');
 const [background,setBackground]=useState<{unrestricted:boolean;active:boolean}|null>(null);
 useFocusEffect(useCallback(()=>{let alive=true;const update=()=>{void bridge.backgroundStatus().then((raw:string)=>{if(alive)setBackground(JSON.parse(raw));}).catch((e:unknown)=>{if(alive)setError(String(e));});};update();const sub=AppState.addEventListener('change',s=>{if(s==='active')update();});return()=>{alive=false;sub.remove();};},[]));
 return <PageScroll><ScreenContext icon="shield">QTools uses your selected access method and Android overlay access for the floating monitor. ADB Shell and legacy capture still require Shizuku.</ScreenContext>
 <Surface><Row title="Access" subtitle="Choose connection method" icon="shield" onPress={()=>nav.navigate('PrivilegeProvider')}/><Divider/><Row title="Shizuku" icon="shield" subtitle={q.connection==null?'Checking…':!q.connection.connected?'Not running':q.connection.authorized?'Connected':'Permission required'} tail={q.connection?.connected&&!q.connection.authorized?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('shizuku')}/>:null}/>
 {q.connection?.connected===false?<Copy muted>Start Shizuku in its own app, then return here.</Copy>:null}<Divider/>
 <Row title="Display over other apps" icon="display" subtitle={q.overlay.permitted?'Allowed':'Required for FPS widget'} tail={!q.overlay.permitted?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('overlay')}/>:null}/><Divider/>
 <Row title="Notifications" icon="info" subtitle={q.notificationAllowed==null?'Checking…':q.notificationAllowed?'Allowed':'Optional monitoring controls'} tail={q.notificationAllowed===false?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('notifications')}/>:null}/></Surface>
 <Section>Background usage</Section><Surface><Row title="Persistent FPS monitoring" subtitle={background?.active?"Native monitoring session active":"Continues after removing QTools from Recents"} icon="display"/><Divider/><Row title="Battery optimization" subtitle={background==null?"Checking…":background.unrestricted?"Exempt from Android battery optimization":"Optimized · allow unrestricted background activity"} icon="info"/><Action title="Open battery optimization settings" onPress={()=>void bridge.openBatterySettings().catch((e:unknown)=>setError(String(e)))}/><Copy muted>On OriginOS, allow background activity in app battery settings. System process termination, force-stop and Android Task Manager stop are not bypassed. Recovery requires a matching live Domain session.</Copy></Surface>
 <Action title="Open Android app settings" onPress={()=>void Linking.openSettings().catch(e=>setError(String(e)))}/><ErrorText text={error||q.connectionError}/></PageScroll>;
}
export function AboutPage(){
 const {p}=useUI(),[version,setVersion]=useState('-'),[error,setError]=useState('');
 useEffect(()=>{let alive=true;bridge.appVersion().then((v:string)=>{if(alive)setVersion(v);}).catch(()=>{});return()=>{alive=false;};},[]);
 function open(url:string){setError('');void Linking.openURL(url).catch(e=>setError(String(e)));}
 return <PageScroll><Surface><View style={{flexDirection:'row',alignItems:'center',gap:16}}>
 <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={{width:72,height:72,borderRadius:16}}/>
 <View style={{flex:1,minWidth:0,gap:4}}><Copy style={{fontSize:24,fontWeight:'600'}}>QTools</Copy><Copy muted>Rootless tools for OriginOS</Copy><Copy muted style={{fontSize:12}}>Version {version}</Copy></View></View></Surface>
 <Surface><Copy muted style={{fontSize:12,fontWeight:'600'}}>Developed by</Copy><View style={{flexDirection:'row',alignItems:'center',gap:12}}><Glyph name="code" size={25}/><Copy style={{fontSize:20,fontWeight:'600'}}>JoyBoy</Copy></View><Divider/><Copy muted style={{fontSize:12,fontWeight:'600'}}>Contributors</Copy><View style={{flexDirection:'row',alignItems:'center',gap:12}}><Glyph name="users" size={25}/><Copy style={{fontSize:18,fontWeight:'600'}}>Mahesh &amp; Aditya</Copy></View></Surface>
 <Section>Community</Section><Surface><Row title="Support group" subtitle="Join our Telegram community" icon="send" onPress={()=>open('https://t.me/iqoo_neo10')}/></Surface>
 <Action title="Donate to support us" icon="heart" primary onPress={()=>open('https://t.me/iqoo_neo10_channel/1235')}/><ErrorText text={error}/>
 <Copy muted style={{textAlign:'center',fontSize:13,paddingVertical:12}}>Built with passion for the OriginOS community.</Copy>
 <Copy muted style={{fontSize:12,textAlign:'center'}}>Some readings may be unavailable. Third-party notices are bundled with the app.</Copy>
 </PageScroll>;
}
export function DiagnosticsPage(){
 useVisible('Diagnostics');const q=useQ(),{p}=useUI(),s=q.snapshot;
 const [resources,setResources]=useState<Record<string,unknown>|null>(null),[resourceBusy,setResourceBusy]=useState(false),[resourceError,setResourceError]=useState('');
 async function resourceRead(){if(resourceBusy)return;setResourceBusy(true);setResourceError('');try{setResources(JSON.parse(await bridge.resourceDiagnostics()));}catch(e){setResources(null);setResourceError(String(e));}finally{setResourceBusy(false);}}
 return <PageScroll><ScreenContext icon="cpu">Inspect sampler status and resource usage when troubleshooting.</ScreenContext><Surface><Section>QTools resource snapshot</Section><Action title={resourceBusy?'Measuring…':'Measure resource usage'} disabled={resourceBusy} onPress={()=>void resourceRead()}/>{resources?<>{[['App PSS (MiB)',resources.appPssMiB],['App CPU time (s)',resources.appCpuSeconds],['Domain PSS (MiB)',resources.daemonPssMiB],['Domain CPU time (s)',resources.daemonCpuSeconds]].map(([label,value])=><Row key={String(label)} title={String(label)} tail={<Copy>{numberText(typeof value==='number'?value:null)}</Copy>}/>)}<Copy muted>CPU time is cumulative, not utilization. PSS excludes child processes. No battery estimate.</Copy></>:null}<ErrorText text={resourceError}/></Surface><Surface><Section>Sampler</Section>{[
 ['State',s.state],['Target',s.packageName??'-'],['Foreground',s.foregroundPackage??'-'],['App switches',s.gameSwitches??0],['Latency reads',s.readCount??0],['Mean read',numberText(s.meanReadMs)+' ms'],['Slowest read',numberText(s.maxReadMs)+' ms'],['Buffer span',numberText(s.bufferSpanMs)+' ms'],['Next delay',numberText(s.nextDelayMs)+' ms'],['Slow reads',s.slowReads??0],['Idle samples',s.idleSamples??0],['Frame intervals',s.frames??0],['Discontinuities',s.gaps??0],['Overlap losses',s.overlapLosses??0],['Layer/reset gaps',s.layerChanges??0],['Largest buffer',s.bufferFrames??0],['Elapsed monitor time',duration(s.elapsedMs)],['Observed current app',duration(s.observedMs)],['App CPU',numberText(s.appCpuMs==null?null:s.appCpuMs/1000)+' s'],['Service CPU',numberText(s.serviceCpuMs==null?null:s.serviceCpuMs/1000)+' s']
 ].map(([label,value],i)=><React.Fragment key={label}>{i>0?<Divider/>:null}<Row title={String(label)} tail={<Copy muted style={{maxWidth:'50%',textAlign:'right'}}>{value}</Copy>}/></React.Fragment>)}
 <Copy muted>CPU counters exclude dumpsys child processes. Missing frame intervals are excluded from statistics.</Copy>{s.layer||s.lastRenderingLayer?<Copy muted>{s.layer??s.lastRenderingLayer}</Copy>:null}</Surface>
 <Section>Debug tools</Section><Action title="List rendering layers" disabled={q.running||q.busy} onPress={()=>void q.run(n=>n.layers())}/>
 <TextInput value={q.gamePackage} onChangeText={q.setGamePackage} placeholder="com.example.app" accessibilityLabel="Target package" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.surface,padding:14,borderRadius:10,minHeight:48}} autoCapitalize="none" autoCorrect={false}/>
 <Action title="Inspect OS TimeStats" disabled={q.running||q.busy||!(s.packageName||q.gamePackage.trim())} onPress={()=>void q.run(n=>n.timeStats(s.packageName||q.gamePackage.trim()))}/>
 <Action title="Capture timestamps" disabled={q.running||q.busy||!q.gamePackage.trim()} onPress={()=>void q.run(n=>n.captureFrameTimes(q.gamePackage.trim()),'Switch to target app within 8 seconds.')}/>
 <Copy muted>Stop monitoring before debug commands. TimeStats contains OS history, not an independent reference. Manual capture starts after 8 seconds; keep the target rendering.</Copy>
 <ErrorText text={s.error||s.historyError||s.overlayError}/>{q.diagnosticOutput?<Surface><Copy style={{fontFamily:'monospace',fontSize:12}}>{q.diagnosticOutput}</Copy></Surface>:null}</PageScroll>;
}
const tabs=['Home','Tools','FPS','Settings','About'] as const;
type Tab=typeof tabs[number];
export function RootPage({navigation}:NativeStackScreenProps<Routes,'Root'>){
 const {p,tap}=useUI(),{setTab,refreshProviderStatus}=useQ(),focused=useIsFocused();
 const {ready:providerReady}=useHomePrivilege();
 const providerLabel=providerReady?'Active':'Inactive';
 const [tab,setSelected]=useState<Tab>('Home'),[visited,setVisited]=useState<Tab[]>(['Home']);
 useEffect(()=>{if(focused){setTab(tab);if(tab==='Home')void refreshProviderStatus();}},[focused,tab,setTab,refreshProviderStatus]);
 function choose(t:Tab){if(t===tab)return;tap();setVisited(old=>old.includes(t)?old:[...old,t]);setSelected(t);}
 return <SafeAreaView edges={['top','bottom','left','right']} style={{flex:1,backgroundColor:p.bg}}>
 <View style={{paddingHorizontal:22,paddingTop:10,paddingBottom:8,flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy style={{fontSize:26,lineHeight:34,fontWeight:'600'}}>{tab==='Home'?'QTools':tab==='FPS'?'FPS Monitor':tab}</Copy>{tab==='Home'?<View accessible accessibilityLabel={'Access '+providerLabel.toLowerCase()} style={{flexDirection:'row',alignItems:'center',gap:5,paddingHorizontal:8,paddingVertical:6}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:providerReady?p.good:p.muted}}/><Copy style={{fontSize:12,fontWeight:'600',color:providerReady?p.good:p.muted}}>{providerLabel}</Copy></View>:null}</View>
 <View style={{flex:1}}>{visited.map(t=><View key={t} pointerEvents={tab===t?'auto':'none'} style={[StyleSheet.absoluteFillObject,{opacity:tab===t?1:0,zIndex:tab===t?1:0}]} accessibilityElementsHidden={tab!==t} importantForAccessibility={tab===t?'auto':'no-hide-descendants'}>
 {t==='Home'?<Home nav={navigation}/>:t==='Tools'?<Tools nav={navigation}/>:t==='FPS'?<FPS nav={navigation} enabled={focused&&tab==='FPS'}/>:t==='Settings'?<Settings nav={navigation}/>:<AboutPage/>}
 </View>)}</View>
 <View style={{marginHorizontal:12,marginTop:4,marginBottom:8,backgroundColor:p.surface,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:16,padding:4,flexDirection:'row',gap:4}}>
 {tabs.map(t=><Pressable key={t} accessibilityRole="tab" accessibilityState={{selected:tab===t}} onPress={()=>choose(t)} style={({pressed})=>({flex:1,minHeight:56,alignItems:'center',justifyContent:'center',gap:2,borderRadius:10,backgroundColor:tab===t?p.raised:'transparent',opacity:pressed ? .7 : 1})}><Glyph name={t} color={tab===t?p.accent:p.muted}/><Copy style={{fontSize:12,lineHeight:16,color:tab===t?p.ink:p.muted,fontWeight:tab===t?'600':'500'}}>{t}</Copy></Pressable>)}
 </View></SafeAreaView>;
}
