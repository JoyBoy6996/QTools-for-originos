import {diagnosticRoute} from './DiagnosticsClient';
import {DiagnosticsConsent} from './DiagnosticsConsent';
import React,{useState,useEffect,useRef,useCallback} from 'react';
import {Animated,AppState,FlatList,Linking,RefreshControl,NativeModules,Image,Pressable,StyleSheet,View,Modal,ScrollView,ToastAndroid,useWindowDimensions} from 'react-native';
import {useFocusEffect,useIsFocused} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import Svg,{Path,Line,Circle,Defs,LinearGradient,Stop,Rect} from 'react-native-svg';
import {SafeAreaView,useSafeAreaInsets} from 'react-native-safe-area-context';
import {useUI,Copy,Surface,Section,Row,Action,Divider,Loading,ErrorText,Glyph,ThemedSwitch,ScreenContext} from './Design';
import {TextInput,useAppFont} from './Fonts';
import {useQ,OverlayConfig} from './Controller';
import {duration,numberText,homeHardware,homeTemperatureColor,homeHardwareColumns,LivePoint,modes,accents,accentLabel,accentColor,palette,communityLinks,ROOT_HEADER_FADE_HEIGHT} from './UIModel';
import type {Routes} from './Routes';
export {HardwareDetails as HardwarePage} from './HardwareDetails';
import {GameIcon} from './GameIcon';
import {efficiencyModes} from './QualityModel';
import {FloatingNav,tabs} from './FloatingNav';
import {TabSwipeGuard,TabSwipeGuardContext,useRootTabPager} from './TabPager';
import {quickShortcuts,defaultShortcuts,type ShortcutId} from './UIModel';
import {RangeSlider} from './RangeSlider';
import {OverlayColorPicker} from './OverlayColorPicker';
import {overlayPresets,overlayColorHex,customOverlayHex} from './OverlayColorModel';
import {SessionList,PageScroll} from './HistoryScreen';
import {UpdateRow} from './UpdateRow';
import {repositoryPage} from './UpdateModel';
import {toolColumnCount,toolRows,toolMatches,toolGridTitleLines} from './ToolsLayout';
const bridge=NativeModules.QTools;
type Nav=NativeStackScreenProps<Routes,'Root'>['navigation'];
const thermal=(v:unknown)=>typeof v==='number'&&Number.isInteger(v)&&v>=0&&v<=6?['None','Light','Moderate','Severe','Critical','Emergency','Shutdown'][v]:'Unavailable';
function useVisible(name:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(name);},[setTab,name]));}
function HardwareBar({amount,color}:{amount:number|null;color:string}){
 const {p}=useUI();
 const valid=amount!=null&&Number.isFinite(amount)&&amount>=0&&amount<=100;
 return <View accessible={false} style={{height:5,borderRadius:5,backgroundColor:p.raised,overflow:'hidden'}}>
  {valid&&amount>0?<View style={{height:5,borderRadius:5,backgroundColor:color,width:(amount+'%') as `${number}%`}}/>:null}
 </View>;
}
function HardwareTile({label,value,unit,subtitle,amount,color,details,onPress}:{label:string;value:string;unit?:string;subtitle:string;amount:number|null;color?:string;details:React.ReactNode;onPress:()=>void}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="button" onPress={()=>{tap();onPress();}} style={({pressed})=>({flex:1,minWidth:0,minHeight:172,gap:10,paddingHorizontal:12,paddingVertical:12,borderRadius:16,backgroundColor:p.surface,opacity:pressed ? .72 : 1})}>
  <Copy muted style={{fontSize:12,fontWeight:'600',letterSpacing:1}}>{label}</Copy>
  <View style={{flexDirection:'row',alignItems:'baseline',flexWrap:'wrap',columnGap:5}}>
   <Copy style={{fontSize:32,fontWeight:'600',fontVariant:['tabular-nums'],flexShrink:1}}>{value}</Copy>
   {unit&&value!=='-'?<Copy muted style={{fontSize:13}}>{unit}</Copy>:null}
  </View>
  <Copy muted style={{fontSize:12}}>{subtitle}</Copy>
  <HardwareBar amount={amount} color={color??p.accent}/>
  <View style={{flex:1,justifyContent:'flex-end'}}>{details}</View>
 </Pressable>;
}
const hardwareValue=(v:number|null,digits:number)=>v==null?'-':numberText(v,digits);
const hardwareCapacity=(v:number|null)=>v==null?'-':hardwareValue(v,1)+' GiB';
function HardwareDetail({label,value}:{label:string;value:string}){
 return <View style={{flex:1,minWidth:0,gap:2}}><Copy style={{fontSize:15,fontWeight:'600',fontVariant:['tabular-nums']}}>{value}</Copy><Copy muted style={{fontSize:12}}>{label}</Copy></View>;
}
function LiveHardware({device,nav}:{device:Record<string,unknown>|null;nav:Nav}){
 const {p}=useUI(),{width,fontScale}=useWindowDimensions(),h=homeHardware(device);
 const direction=homeHardwareColumns(width,fontScale)===2?'row':'column';
 const tempColor=homeTemperatureColor(h.temperature,p.light,p.ink,p.muted);
 return <>
  <View style={{flexDirection:direction,gap:16,alignItems:'stretch'}}>
   <HardwareTile label="PROCESSOR" value={h.cpu==null?'-':hardwareValue(h.cpu,0)+'%'} subtitle="Total utilisation" amount={h.cpu} onPress={()=>nav.navigate('Hardware',{group:'processor'})}
    details={<HardwareDetail label="Peak clock" value={h.clockGHz==null?'-':hardwareValue(h.clockGHz,2)+' GHz'}/>}/>
   <HardwareTile label="MEMORY" value={hardwareValue(h.memory.used,1)} unit="GiB" subtitle="Used memory" amount={h.memory.percent} onPress={()=>nav.navigate('Hardware',{group:'memory'})}
    details={<View style={{flexDirection:'row',gap:8,alignItems:'flex-start'}}><HardwareDetail label="Total" value={hardwareCapacity(h.memory.total)}/><HardwareDetail label="Available" value={hardwareCapacity(h.memory.available)}/></View>}/>
  </View>
  <View style={{flexDirection:direction,gap:16,alignItems:'stretch'}}>
   <HardwareTile label="BATTERY" value={h.battery==null?'-':hardwareValue(h.battery,0)+'%'} subtitle="Charge level" amount={h.battery} color={p.good} onPress={()=>nav.navigate('Hardware',{group:'battery'})}
    details={<View style={{flexDirection:'row',flexWrap:'wrap',alignItems:'flex-end',justifyContent:'space-between',gap:6}}><HardwareDetail label="Cycles" value={hardwareValue(h.cycles,0)}/><View style={{marginLeft:'auto',alignSelf:'flex-end',flexDirection:'row',alignItems:'center',gap:2}}><Glyph name="thermal" size={12} color={tempColor}/><Copy style={{fontSize:13,fontWeight:'500',color:tempColor,fontVariant:['tabular-nums']}}>{h.temperature==null?'-':hardwareValue(h.temperature,1)+'°C'}</Copy></View></View>}/>
   <HardwareTile label="STORAGE" value={hardwareValue(h.storage.used,1)} unit="GiB" subtitle={h.storage.total==null?'Used storage':'of '+hardwareCapacity(h.storage.total)+' used'} amount={h.storage.percent} onPress={()=>nav.navigate('Hardware',{group:'storage'})}
    details={<HardwareDetail label="Available" value={hardwareCapacity(h.storage.available)}/>}/>
  </View>
 </>;
}
const shortcutInfo:Record<ShortcutId,{label:string;icon:string}>={SystemTweaks:{label:'System Tweaks',icon:'phosphor:sliders-horizontal'},Games:{label:'Games',icon:'phosphor:game-controller'},BatteryMonitor:{label:'Battery',icon:'phosphor:battery-charging'},RamMonitor:{label:'RAM',icon:'phosphor:memory'},RamBoost:{label:'RAM Boost',icon:'phosphor:lightning'},Shell:{label:'Shell',icon:'phosphor:terminal-window'},MonsterMode:{label:'Monster Mode',icon:'phosphor:fire'},NetworkLock:{label:'Network Lock',icon:'phosphor:cell-signal-full'},FileManager:{label:'File Manager',icon:'phosphor:folder-open'},AppManager:{label:'App Manager',icon:'phosphor:package'},RefreshRate:{label:'Refresh Rate',icon:'hz'},GameMode:{label:'Game Mode',icon:'phosphor:gauge'},FrameEngine:{label:'Frame Interpolation & Super Resolution',icon:'phosphor:chart-line-up'},ApkEditor:{label:'APK Editor',icon:'phosphor:file-code'},FPS:{label:'FPS Monitor',icon:'phosphor:pulse'}};
function QuickAccess({nav,openFps}:{nav:Nav;openFps:()=>void}){
 const {p,prefs,save,tap,error}=useUI(),inset=useSafeAreaInsets();
 const selected=quickShortcuts(prefs.quickAccess);
 const [editing,setEditing]=useState(false),[draft,setDraft]=useState<ShortcutId[]>([]);
 function edit(){setDraft([...selected]);setEditing(true);}
 function open(id:ShortcutId){switch(id){case 'FPS':openFps();break;case 'Games':nav.navigate('Games');break;case 'BatteryMonitor':nav.navigate('BatteryMonitor');break;case 'RamMonitor':nav.navigate('RamMonitor');break;case 'RamBoost':nav.navigate('RamMonitor',{boost:true});break;case 'Shell':nav.navigate('Shell');break;case 'MonsterMode':nav.navigate('MonsterMode');break;case 'SystemTweaks':nav.navigate('SystemTweaks');break;case 'NetworkLock':nav.navigate('NetworkLock');break;case 'FileManager':nav.navigate('FileManager');break;case 'AppManager':nav.navigate('AppManager');break;case 'RefreshRate':nav.navigate('RefreshRate');break;case 'GameMode':nav.navigate('GameMode');break;case 'FrameEngine':nav.navigate('FrameEngine');break;case 'ApkEditor':nav.navigate('ApkEditor');break;}}
 function move(i:number,d:number){setDraft(old=>{const next=[...old],j=i+d;if(j<0||j>=next.length)return old;[next[i],next[j]]=[next[j],next[i]];return next;});}
 return <><View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Section>Quick access</Section><Pressable accessibilityRole="button" accessibilityLabel="Edit quick access" onPress={()=>{tap();edit();}} style={{minHeight:48,minWidth:48,flexDirection:'row',alignItems:'center',justifyContent:'center',gap:4}}><Glyph name="phosphor:pencil-simple" color={p.muted} size={18}/><Copy style={{color:p.muted,fontSize:13}}>Edit</Copy></Pressable></View>
 <View style={{flexDirection:'row',gap:8}}>{Array.from({length:4},(_,i)=>selected[i]).map((id,i)=><Pressable key={i} accessibilityRole="button" accessibilityLabel={id?shortcutInfo[id].label:'Add shortcut'} onPress={()=>{tap();id?open(id):edit();}} style={({pressed})=>({flex:1,minWidth:0,minHeight:76,padding:6,borderRadius:12,backgroundColor:p.surface,alignItems:'center',justifyContent:'center',gap:6,opacity:pressed ? .7 : 1})}><Glyph name={id?shortcutInfo[id].icon:'phosphor:plus'} color={p.accent} size={28}/><Copy style={{fontSize:11,textAlign:'center'}}>{id==='FrameEngine'?'FI & SR':id?shortcutInfo[id].label:'Empty'}</Copy></Pressable>)}</View>
 <ErrorText text={error}/>
 <Modal visible={editing} transparent animationType="none" onRequestClose={()=>setEditing(false)}><View style={{flex:1,backgroundColor:'#00000080',justifyContent:'flex-end'}}><Pressable accessibilityLabel="Cancel shortcut editing" style={{flex:1}} onPress={()=>setEditing(false)}/><View style={{backgroundColor:p.surface,borderTopLeftRadius:24,borderTopRightRadius:24,padding:16,paddingBottom:16+inset.bottom,maxHeight:'85%',gap:12}} accessibilityViewIsModal>
  <Copy style={{fontSize:20,fontWeight:'600'}}>Customize shortcuts</Copy><Copy muted>Select up to four tools · {draft.length}/4 selected</Copy>
  <ScrollView keyboardShouldPersistTaps="handled" style={{flexGrow:0}} contentContainerStyle={{gap:4}}>
  {(Object.keys(shortcutInfo) as ShortcutId[]).map(id=>{const checked=draft.includes(id),disabled=!checked&&draft.length>=4;return <Pressable key={id} accessibilityRole="checkbox" accessibilityState={{checked,disabled}} disabled={disabled} onPress={()=>{tap();setDraft(old=>old.includes(id)?old.filter(x=>x!==id):old.length<4?[...old,id]:old);}} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:48,opacity:disabled ? .45 : 1}}><Glyph name={shortcutInfo[id].icon} color={p.accent} size={24}/><Copy style={{flex:1}}>{shortcutInfo[id].label}</Copy><View style={{width:22,height:22,borderWidth:1,borderColor:checked?p.accent:p.muted,borderRadius:5,backgroundColor:checked?p.accent:'transparent',alignItems:'center',justifyContent:'center'}}>{checked?<Glyph name="check" color={p.onAccent} size={16}/>:null}</View></Pressable>;})}
  {draft.length>1?<><Divider/><Copy muted>Shortcut order</Copy>{draft.map((id,i)=><View key={id} style={{flexDirection:'row',alignItems:'center',minHeight:48,gap:8}}><Copy style={{flex:1}}>{i+1}. {shortcutInfo[id].label}</Copy>{[-1,1].map(d=><Pressable key={d} accessibilityRole="button" accessibilityLabel={'Move '+shortcutInfo[id].label+(d<0?' up':' down')} accessibilityState={{disabled:i+d<0||i+d>=draft.length}} disabled={i+d<0||i+d>=draft.length} onPress={()=>move(i,d)} style={{width:48,height:48,alignItems:'center',justifyContent:'center',opacity:i+d<0||i+d>=draft.length ? .3 : 1}}><Glyph name={d<0?'up':'down'}/></Pressable>)}</View>)}</>:null}
  </ScrollView><View style={{flexDirection:'row',justifyContent:'space-between',gap:8,flexWrap:'wrap'}}><Action title="Reset" onPress={()=>setDraft([...defaultShortcuts])}/><Action title="Cancel" onPress={()=>setEditing(false)}/><Action title="Save" primary onPress={()=>{save({quickAccess:[...draft]});setEditing(false);}}/></View>
 </View></View></Modal></>;
}
function useHomePrivilege(){
 const {connection,providerStatus}=useQ();
 const selectedProvider=providerStatus?.provider??connection?.provider;
 const ready=providerStatus?.provider===selectedProvider&&providerStatus?.connected===true&&providerStatus?.authorized===true;
 const status=ready?'Connected':providerStatus&&providerStatus.provider===selectedProvider?'Disconnected':'Checking';
 return {ready,status};
}
function Home({nav,openFps}:{nav:Nav;openFps:()=>void}){
 const {device,deviceError,refreshDevice,deviceRefreshing}=useQ(),{p}=useUI();
 const privilege=useHomePrivilege();
 const friendly=device?.device?.toLowerCase()==='vivo i2405'?'iQOO Neo 10':device?.device??'Your device';
 return <PageScroll docked refreshControl={<RefreshControl refreshing={deviceRefreshing} onRefresh={()=>void refreshDevice(true)} tintColor={p.accent} colors={[p.accent]} progressBackgroundColor={p.surface}/>}><View style={{gap:4,paddingBottom:8}}><Copy muted style={{fontSize:13}}>Device overview</Copy><Copy style={{fontSize:28,lineHeight:36,fontWeight:'600'}}>{friendly}</Copy>
 <Copy muted>{device?.soc??'Hardware information'} · {device?.os??'Android'}</Copy>
</View>
 {!device&&!deviceError?<Loading text="Reading device metrics…"/>:null}
 <Section>Live hardware</Section><LiveHardware device={device} nav={nav}/>
 <QuickAccess nav={nav} openFps={openFps}/>
 <Section>Connectivity</Section><Surface><Row title="Access Domain" icon="phosphor:shield-check" accessibilityLabel={'Access Domain, '+privilege.status} tail={<View accessible={false} style={{width:8,height:8,borderRadius:4,backgroundColor:privilege.ready?accentColor('Mint',p.light):privilege.status==='Checking'?p.muted:(p.light?'#B91C1C':'#EF5350')}}/>} onPress={()=>nav.navigate('PrivilegeProvider')}/></Surface>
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
     {running?<Copy muted>{s.packageName&&(!s.automatic||s.packageName===s.foregroundPackage)?(q.labels[s.packageName]??s.packageName):'Waiting for tracked app'}</Copy>:<Copy muted>Start monitoring to see live presentation FPS.</Copy>}
     <LiveGraph points={running?live:[]} />
     {running&&live.every(x=>x.fps==null)?<Copy muted style={{fontSize:12}}>Waiting for measured samples.</Copy>:null}
     {rec?<Copy style={{color:p.danger,fontWeight:'600'}}>● Recording · {duration(s.recording?.recordingElapsedMs)}{s.recording?.durationMinutes?' / '+s.recording.durationMinutes+'m':''}</Copy>:null}
     <Action primary title={busy||preflight?'Working…':running?'Stop monitoring':'Start FPS monitor'} disabled={busy||preflight||q.overlayBusy||q.gamesBusy} icon={running?'stop':'play'} onPress={()=>running?stop():void start()}/>
     {running?<Copy muted style={{fontSize:12}}>Tap the FPS overlay to record or stop recording.</Copy>:null}
   </Surface>
   <Surface><Row title="Overlay customization" icon="sliders" subtitle="Size, background opacity and colour" onPress={()=>nav.navigate('Overlay')}/></Surface>
   <ErrorText text={notice||s.error||s.overlayError||s.historyError||q.actionError||q.overlayError}/>
   <Section>Sessions</Section><Copy muted style={{fontSize:13}}>Recordings are saved locally on this device</Copy>
 </View>;
 return <SessionList header={header} enabled={enabled} onOpen={openSession} docked/>;
}
function Tools({nav}:{nav:Nav}){
 const {p,tap}=useUI(),{connection}=useQ(),[query,setQuery]=useState('');
 const {width,fontScale}=useWindowDimensions();
 const [contentWidth,setContentWidth]=useState(0);
 const toolsWidth=Math.min(contentWidth||Math.max(0,width-32),Math.max(0,width-32));
 const columns=toolColumnCount(toolsWidth,fontScale);
 const gridTitleLines=toolGridTitleLines(toolsWidth,fontScale,columns);
 const gridColumn={flexGrow:1,flexBasis:0,minWidth:0} as const;
 const cards=[{name:'CoreSync',icon:'cpu',subtitle:'CPU & memory performance profiles',open:()=>nav.navigate('CoreSync')},{name:'System Tweaks',icon:'sliders',subtitle:'Performance, display & system settings',open:()=>nav.navigate('SystemTweaks')},{name:'App Manager',icon:'package',subtitle:'Manage applications',open:()=>nav.navigate('AppManager')},{name:'App Compiler',icon:'layers',subtitle:'ART compilation profiles',open:()=>nav.navigate('AppCompiler')},{name:'ADB Shell',icon:'terminal',subtitle:'Execute commands',open:()=>nav.navigate('Shell')},{name:'Network Lock',icon:'network',subtitle:'NR & Band Lock',open:()=>nav.navigate('NetworkLock')},{name:'Force Refresh Rate',icon:'hz',subtitle:'Vivo RMS · no Shizuku',open:()=>nav.navigate('RefreshRate')},{name:'Game Mode Editor',icon:'sliders',tag:'BETA',subtitle:'Per-game interventions',open:()=>nav.navigate('GameMode')},{name:'Frame Interpolation & Super Resolution',icon:'frameGraph',tag:'EXPERIMENTAL',subtitle:'Native graphics enhancements',open:()=>nav.navigate('FrameEngine')},{name:'Ultra Monster Mode',icon:'flame',tag:'EXCLUSIVE',subtitle:'Open Ultra Monster Mode',open:()=>nav.navigate('MonsterMode')},{name:'RAM Monitor',icon:'memory',subtitle:'Memory diagnostics · Smart Boost',open:()=>nav.navigate('RamMonitor')},{name:'Battery Monitor',icon:'battery',subtitle:'Live tracking · Session history',open:()=>nav.navigate('BatteryMonitor')},{name:'APK Editor',icon:'code',tag:'BETA',subtitle:'Edit resources · Rebuild & sign',open:()=>nav.navigate('ApkEditor')},{name:'File Manager',icon:'folder',subtitle:'Files & archives',open:()=>nav.navigate('FileManager')},{name:'QSpoof',icon:'gauge',subtitle:'Performance spoofing · Telegram',open:()=>{void Linking.openURL('https://t.me/iqoo_neo10_channel/700').catch(()=>ToastAndroid.show('Could not open QSpoof.',ToastAndroid.LONG));}}];
 const groups=[{name:'Featured',layout:'featured',names:['Ultra Monster Mode']},{name:'Monitoring',layout:'grid',names:['Battery Monitor','RAM Monitor']},{name:'Gaming & performance',layout:'list',names:['Force Refresh Rate','Game Mode Editor','Frame Interpolation & Super Resolution','CoreSync']},{name:'System utilities',layout:'grid',names:['App Manager','App Compiler','ADB Shell','Network Lock','File Manager','APK Editor','System Tweaks','QSpoof']}];
 const matches=cards.filter(c=>toolMatches(c,query));
 type ToolCard=typeof cards[number];
 const open=(card:ToolCard)=>{tap();card.open();};
 const accessibility=(card:ToolCard)=>card.name+(card.tag==='EXCLUSIVE'?', EXCLUSIVE':'');
 const icon=(card:ToolCard)=><View style={{width:44,height:44,borderRadius:14,backgroundColor:p.raised,alignItems:'center',justifyContent:'center',flexShrink:0}}><Glyph name={card.icon} color={p.accent} size={24}/></View>;
 const description=(card:ToolCard,grid=false)=><View style={{gap:4,minWidth:0}}><Copy style={{fontWeight:'600',fontSize:16,...(grid?{lineHeight:20,includeFontPadding:false,minHeight:20*fontScale*gridTitleLines}:{})}}>{card.name}</Copy><Copy muted style={{fontSize:13,...(grid?{lineHeight:18,includeFontPadding:false,minHeight:18*fontScale*(columns===2?2:1)}:{})}}>{card.subtitle}</Copy></View>;
 const listBody=(card:ToolCard)=><><View style={{flexShrink:0}}>{icon(card)}</View><View style={{flex:1,minWidth:0}}>{description(card)}</View></>;
 return <PageScroll docked padding={16}>
  <TabSwipeGuard><View style={{flexDirection:'row',alignItems:'center',gap:8,backgroundColor:p.surface,borderRadius:14,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,paddingHorizontal:12}}><Glyph name="search"/><TextInput accessibilityLabel="Search tools" value={query} onChangeText={setQuery} placeholder="Search tools…" placeholderTextColor={p.muted} autoCorrect={false} style={{flex:1,minWidth:0,color:p.ink,minHeight:48}}/>{query?<Pressable accessibilityRole="button" accessibilityLabel="Clear search" onPress={()=>setQuery('')} style={{width:48,height:48,alignItems:'center',justifyContent:'center'}}><Copy>×</Copy></Pressable>:null}</View></TabSwipeGuard>
  <Copy muted style={{fontSize:12}}>{query.trim()?matches.length+' matching tools':cards.length+' utilities · Rootless'} · {connection?.provider==='daemon'?'Domain selected':connection?.authorized&&connection.connected?'Shizuku connected':'Shizuku required for some tools'}</Copy>
  <View onLayout={e=>setContentWidth(e.nativeEvent.layout.width)} style={{gap:24}}>
   {groups.map(group=>{
    const items=group.names.flatMap(name=>matches.filter(c=>c.name===name));
    if(!items.length)return null;
    if(group.layout==='featured')return items.map(card=><Pressable key={card.name} accessibilityRole="button" accessibilityLabel={accessibility(card)} onPress={()=>open(card)} style={({pressed})=>({flexDirection:'row',alignItems:'center',gap:16,padding:20,backgroundColor:p.accent,borderRadius:22,opacity:pressed ? .78 : 1})}>
     <View style={{width:32,alignItems:'center',flexShrink:0}}><Glyph name={card.icon} size={30} color={p.onAccent}/></View>
     <View style={{flex:1,minWidth:0,gap:4}}><Copy style={{fontSize:11,fontWeight:'600',letterSpacing:1.2,color:p.onAccent}}>{card.tag}</Copy><Copy style={{fontSize:19,fontWeight:'600',color:p.onAccent}}>{card.name}</Copy><Copy style={{fontSize:13,color:p.onAccent}}>{card.subtitle}</Copy></View><Glyph name="next" size={20} color={p.onAccent}/>
    </Pressable>);
    return <View key={group.name} style={{gap:12}}>
     <Copy muted style={{fontSize:12,fontWeight:'600',letterSpacing:1.1}}>{group.name.toUpperCase()}</Copy>
     {group.layout==='list'?<View style={{backgroundColor:p.surface,borderRadius:22,overflow:'hidden'}}>
      {items.map((card,i)=>{
       return <React.Fragment key={card.name}>{i>0?<Divider/>:null}<Pressable accessibilityRole="button" accessibilityLabel={accessibility(card)} onPress={()=>open(card)} style={({pressed})=>({padding:16,gap:8,opacity:pressed ? .7 : 1})}>
        <View style={{flexDirection:'row',alignItems:'center',gap:14}}>
         {listBody(card)}
         <Glyph name="next" size={18}/>
        </View>
       </Pressable></React.Fragment>;
      })}
     </View>:<View style={{gap:12}}>
      {toolRows(items,columns).map(row=><View key={row[0].name} style={{flexDirection:'row',alignItems:'stretch',gap:12}}>
       {row.map(card=><View key={card.name} style={gridColumn}><Pressable accessibilityRole="button" accessibilityLabel={accessibility(card)} onPress={()=>open(card)} style={({pressed})=>({flexGrow:1,minWidth:0,backgroundColor:p.surface,borderRadius:22,padding:16,gap:14,opacity:pressed ? .7 : 1})}>
        <View style={{flexDirection:'row',alignItems:'flex-start',justifyContent:'space-between',gap:4}}>{icon(card)}</View>
        {description(card,true)}
       </Pressable></View>)}
       {columns===2&&row.length===1?<View pointerEvents="none" style={gridColumn}/>:null}
      </View>)}
     </View>}
    </View>;
   })}
   {!matches.length?<Surface><Copy>No matching tools</Copy><Action title="Clear search" onPress={()=>setQuery('')}/></Surface>:null}
  </View>
 </PageScroll>;
}
export function GamesPage(){
 useVisible('Games');const inset=useSafeAreaInsets();const q=useQ(),{p}=useUI(),[adding,setAdding]=useState(false),[error,setError]=useState('');
 const list=adding?q.unclassified.filter(x=>!q.extraGames.includes(x.packageName)):q.included;
 async function launch(pkg:string){try{setError('');await bridge.launchApp(pkg);}catch(e){setError(String(e));}}
 return <FlatList data={list} keyExtractor={x=>x.packageName} contentContainerStyle={{padding:20,paddingTop:ROOT_HEADER_FADE_HEIGHT,gap:8,paddingBottom:28+inset.bottom}} keyboardShouldPersistTaps="handled"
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
 useVisible('Overlay');const [dragging,setDragging]=useState(false);return <PageScroll scrollEnabled={!dragging}><OverlayControls onDrag={setDragging}/></PageScroll>;
}
function OverlayControls({onDrag}:{onDrag:(active:boolean)=>void}){
 const q=useQ(),{p,prefs}=useUI(),o=q.overlay;
 const [draft,setDraft]=useState<Partial<OverlayConfig>>({});
 const [pickerOpen,setPickerOpen]=useState(false);
 useEffect(()=>{void q.refreshOverlay();return()=>onDrag(false);},[]);
 const preview={...o,...draft};
 const [previewWidth,setPreviewWidth]=useState(0);
 const addons=[{key:'cpuUsage',title:'CPU usage'},{key:'cpuTemperature',title:'CPU temperature'},{key:'gpuUsage',title:'GPU usage'},{key:'gpuTemperature',title:'GPU temperature'},{key:'batteryTemperature',title:'Battery temperature'},{key:'batteryPower',title:'Battery power'}] as const;
 const group=(label:string,values:(string|false)[])=>{const active=values.filter(Boolean);return active.length?(preview.showMetricLabels?label+' ':'')+active.join(' '):null;};
 const segments=[preview.showMetricLabels?'120 FPS':'120',group('CPU',[preview.cpuUsage&&'48%',preview.cpuTemperature&&'62°C']),group('GPU',[preview.gpuUsage&&'76%',preview.gpuTemperature&&'64°C']),group('Battery',[preview.batteryTemperature&&'38°C',preview.batteryPower&&'5.2W'])].filter((v):v is string=>v!==null);
 const height=32;
 const estimatedWidth=20+segments.join(' · ').length*8;
 const [recordingPreview,setRecordingPreview]=useState(false);
 const scale=Math.min(.75+.75*preview.size/100,previewWidth>0?Math.max(1,previewWidth)/estimatedWidth:1);
 const color=preview.color==='theme'?accentColor(prefs.accent,false):overlayColorHex(preview.color);
 const disabled=q.busy||q.overlayBusy;
 async function commit(patch:Partial<OverlayConfig>){await q.changeOverlay(patch);setDraft({});}
 return <>
 <ScreenContext icon="display">Customize the floating FPS widget, optional hardware metrics, size, background and colour.</ScreenContext>
 <Surface style={{alignItems:'center',paddingVertical:24,backgroundColor:p.raised}}><Copy muted>Appearance preview · example values</Copy>
 <View style={{width:'100%',alignItems:'center'}} onLayout={e=>setPreviewWidth(e.nativeEvent.layout.width)}>
 <View style={{backgroundColor:recordingPreview?'rgba(164,40,53,'+Math.max(.8,preview.opacity/100)+')':'rgba(20,20,21,'+(preview.opacity/100)+')',borderRadius:height*scale/2,minHeight:height*scale,paddingHorizontal:10*scale,alignItems:'center',justifyContent:'center',maxWidth:'100%'}}>
 <View style={{flexDirection:'row',alignItems:'center'}}>{segments.map((segment,i)=><React.Fragment key={i}>{i>0?<Copy style={{fontSize:14*scale,color:'#aaa',includeFontPadding:false}}> · </Copy>:null}<Copy style={{fontSize:14*scale,color:i===0?color:'#eee',fontWeight:i===0?'700':'400',includeFontPadding:false,fontVariant:['tabular-nums']}}>{segment}</Copy></React.Fragment>)}</View>
 </View></View><Row title="Recording preview" tail={<ThemedSwitch accessibilityLabel="Recording preview" value={recordingPreview} onValueChange={setRecordingPreview}/>}/></Surface>
 <Surface><Row title="Show widget" subtitle="Monitoring must be active" tail={<ThemedSwitch accessibilityLabel="Show widget" disabled={disabled} value={o.enabled} onValueChange={enabled=>void commit({enabled})}/>}/><Copy muted style={{fontSize:12}}>Tap to record or stop · drag to move.</Copy></Surface>
 <Surface><RangeSlider label="Overlay size" value={o.size} disabled={disabled} onDrag={onDrag} onPreview={size=>setDraft({size})} onCommit={size=>commit({size})}/><Divider/>
 <RangeSlider label="Background opacity" value={o.opacity} disabled={disabled} onDrag={onDrag} onPreview={opacity=>setDraft({opacity})} onCommit={opacity=>commit({opacity})}/>
 <Copy muted style={{fontSize:12}}>0% makes the normal background transparent. Recording stays visibly red. Use Show widget to hide the overlay.</Copy></Surface>
 <Section>Overlay add-ons</Section><Surface>{addons.map((a,i)=><React.Fragment key={a.key}>{i>0?<Divider/>:null}<Row title={a.title} tail={<ThemedSwitch accessibilityLabel={a.title} disabled={disabled} value={o[a.key]} onValueChange={value=>void commit({[a.key]:value})}/>}/></React.Fragment>)}<Divider/><Row title="Show metric labels" subtitle="FPS, CPU, GPU and battery labels" tail={<ThemedSwitch accessibilityLabel="Show metric labels" disabled={disabled} value={o.showMetricLabels} onValueChange={showMetricLabels=>void commit({showMetricLabels})}/>}/><Copy muted style={{fontSize:12}}>Unavailable GPU readings are hidden; other missing values show —. Battery power is positive when discharging and negative when charging.</Copy></Surface>
 <Section>Overlay colour</Section><Surface><Row title="Theme accent" onPress={()=>void commit({color:'theme'})} disabled={disabled||pickerOpen} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:24,height:24,borderRadius:12,backgroundColor:accentColor(prefs.accent,false)}}/>{o.color==='theme'?<Glyph name="check" color={p.accent}/>:null}</View>}/><Divider/>{Object.keys(overlayPresets).map(c=><Row key={c} title={c[0].toUpperCase()+c.slice(1)} disabled={disabled||pickerOpen} onPress={()=>void commit({color:c})} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:24,height:24,borderRadius:12,borderWidth:1,borderColor:p.line,backgroundColor:overlayColorHex(c)}}/>{o.color===c?<Glyph name="check" color={p.accent}/>:null}</View>}/>)}
 <Divider/><Row title="Custom colour" subtitle={customOverlayHex(o.color)??undefined} disabled={disabled} onPress={()=>{setPickerOpen(v=>!v);onDrag(false);}} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><Glyph name="palette" color={customOverlayHex(o.color)?overlayColorHex(o.color):p.muted}/>{customOverlayHex(o.color)?<Glyph name="check" color={p.accent}/>:null}</View>}/>
 {pickerOpen?<OverlayColorPicker color={o.color==='theme'?accentColor(prefs.accent,false):o.color} disabled={disabled} onDrag={onDrag} onCancel={()=>{onDrag(false);setPickerOpen(false);}} onApply={async hex=>{const saved=await q.changeOverlay({color:hex});if(saved){onDrag(false);setPickerOpen(false);}return saved;}}/>:null}</Surface>
 <ErrorText text={q.overlayError}/></>;
}
function Settings({nav,enabled}:{nav:Nav;enabled:boolean}){
 const {p,prefs,save,quality,saveQuality,error}=useUI(),q=useQ(),{selected:font}=useAppFont();
 const [version,setVersion]=useState('');useEffect(()=>{let alive=true;void bridge.appVersion().then((v:string)=>{if(alive)setVersion(v);}).catch(()=>{});return()=>{alive=false;};},[]);
 return <PageScroll docked><Section>Appearance</Section><Surface><Copy style={{fontWeight:'600'}}>Theme</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{modes.map(mode=>{const preview=palette({...prefs,mode},p.light),selected=prefs.mode===mode;return <Pressable key={mode} accessibilityRole="radio" accessibilityState={{checked:selected}} onPress={()=>save({mode})} style={{width:'48%',gap:6,alignItems:'center',minHeight:76}}><View style={{width:'100%',backgroundColor:preview.bg,borderRadius:10,padding:8,gap:6}}><View style={{width:'50%',height:5,backgroundColor:preview.muted,borderRadius:3}}/><View style={{flexDirection:'row',gap:5}}><View style={{flex:1,height:20,backgroundColor:preview.surface,borderRadius:4}}/><View style={{flex:1,height:20,backgroundColor:preview.surface,borderRadius:4}}/></View><View style={{height:4,width:'60%',backgroundColor:preview.accent,borderRadius:2}}/></View><Copy style={{fontSize:12,color:selected?p.accent:p.ink}}>{mode}{selected?' ✓':''}</Copy></Pressable>;})}</View><Divider/><View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy>Accent colour</Copy><Copy muted>{accentLabel(prefs.accent)}</Copy></View><View style={{flexDirection:'row',flexWrap:'wrap',justifyContent:'space-between'}}>{accents.map(accent=><Pressable key={accent} accessibilityRole="radio" accessibilityLabel={accentLabel(accent)} accessibilityState={{checked:prefs.accent===accent}} onPress={()=>save({accent})} style={{width:48,height:48,alignItems:'center',justifyContent:'center'}}><View style={{width:32,height:32,borderRadius:16,backgroundColor:palette({...prefs,accent},p.light).accent,borderColor:p.line,borderWidth:1,alignItems:'center',justifyContent:'center'}}>{prefs.accent===accent?<Glyph name="check" color={p.onAccent}/>:null}</View></Pressable>)}</View><Divider/><Row title="Haptic feedback" subtitle="Subtle feedback for app controls" tail={<TabSwipeGuard><ThemedSwitch accessibilityLabel="Haptic feedback" value={prefs.haptics} onValueChange={haptics=>save({haptics})}/></TabSwipeGuard>}/></Surface>
 <Surface><Row title="Font" subtitle={font.label} icon="sliders" onPress={()=>nav.navigate('Fonts')}/></Surface>
 <Section>Efficiency</Section><Surface><View style={{flexDirection:'row',backgroundColor:p.bg,borderRadius:12,padding:4,gap:4}}>{efficiencyModes.map(mode=>{const active=quality.efficiencyMode===mode,modeColor=accentColor(mode==='eco'?'Mint':mode==='balanced'?'Ice':'Rose',p.light);return <Pressable key={mode} accessibilityRole="radio" accessibilityState={{checked:active}} onPress={()=>saveQuality({efficiencyMode:mode})} style={{flex:1,minWidth:0,minHeight:56,backgroundColor:active?modeColor:'transparent',borderRadius:9,alignItems:'center',justifyContent:'center',gap:4,padding:4}}><Glyph name={mode==='eco'?'leaf':mode==='balanced'?'balance':'zap'} color={active?p.onAccent:modeColor}/><Copy style={{color:active?p.onAccent:modeColor,fontSize:12,textAlign:'center'}}>{mode==='eco'?'Eco':mode==='balanced'?'Balanced':'Precision'}</Copy></Pressable>;})}</View><Copy muted>{quality.efficiencyMode==='eco'?'Less frequent live hardware refreshes':quality.efficiencyMode==='balanced'?'Balanced (default) · Responsive live readings with moderate overhead':'High Precision · Faster visible hardware refreshes'}</Copy></Surface>
 <Section>Monitoring</Section><Surface><Row title="Keep screen awake" subtitle="Only while live FPS monitoring is visible" tail={<TabSwipeGuard><ThemedSwitch accessibilityLabel="Keep screen awake" value={quality.keepAwake} onValueChange={keepAwake=>saveQuality({keepAwake})}/></TabSwipeGuard>}/><Divider/><Row title="Recording notifications" subtitle={q.notificationAllowed===false?'Android notification permission required':'Notify when a completed session is saved'} tail={<TabSwipeGuard><ThemedSwitch accessibilityLabel="Recording notifications" value={quality.recordingNotifications} onValueChange={recordingNotifications=>{saveQuality({recordingNotifications});if(recordingNotifications&&q.notificationAllowed===false)void q.requestConnection('notifications');}}/></TabSwipeGuard>}/></Surface><ErrorText text={error}/>

 <Section>Privacy</Section><DiagnosticsConsent/>
 <Section>System</Section><Surface><Row title="Hardware" icon="phosphor:cpu" onPress={()=>nav.navigate('Hardware',{group:'processor'})}/><Divider/><Row title="Display" icon="phosphor:monitor" onPress={()=>nav.navigate('Hardware',{group:'display'})}/><Divider/><Row title="Network" icon="phosphor:wifi-high" onPress={()=>nav.navigate('Hardware',{group:'network'})}/><Divider/><Row title="Permissions" icon="phosphor:shield-check" onPress={()=>nav.navigate('Permissions')}/><Divider/><Row title="About QTools" icon="phosphor:info" tail={version?<Copy muted style={{fontSize:12}}>{version}</Copy>:null} onPress={()=>nav.navigate('About')}/><Divider/><UpdateRow enabled={enabled}/></Surface>
 </PageScroll>;
}
export function AppearancePage({navigation}:NativeStackScreenProps<Routes,'Appearance'>){
 useVisible('Appearance');const {p,prefs,save,error}=useUI(),{selected:font}=useAppFont();
 return <PageScroll><ScreenContext icon="palette">Choose the appearance and feedback that feel comfortable on your device.</ScreenContext><Section>Theme</Section><Surface>{modes.map((mode,i)=><React.Fragment key={mode}>{i>0?<Divider/>:null}<Row title={mode} onPress={()=>save({mode})} tail={prefs.mode===mode?<Glyph name="check"/>:null}/></React.Fragment>)}</Surface>
 <Section>Accent colour</Section><Surface>{accents.map((accent,i)=><React.Fragment key={accent}>{i>0?<Divider/>:null}<Row title={accent} onPress={()=>save({accent})} tail={<View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:24,height:24,borderRadius:12,backgroundColor:palette({...prefs,accent},p.light).accent,borderWidth:1,borderColor:p.line}}/>{prefs.accent===accent?<Glyph name="check"/>:null}</View>}/></React.Fragment>)}</Surface>
 <Surface><Row title="Font" subtitle={font.label} icon="sliders" onPress={()=>navigation.navigate('Fonts')}/><Divider/><Row title="Haptic feedback" subtitle="Subtle feedback for app controls" tail={<ThemedSwitch accessibilityLabel="Haptic feedback" value={prefs.haptics} onValueChange={haptics=>save({haptics})}/>}/></Surface><ErrorText text={error}/></PageScroll>;
}
export function PermissionsPage({navigation:nav}:NativeStackScreenProps<Routes,'Permissions'>){
 useVisible('Permissions');const q=useQ(),{p,showDialog}=useUI(),[error,setError]=useState('');
 const [background,setBackground]=useState<{unrestricted:boolean;active:boolean}|null>(null);
 const refreshProvider=q.refreshProviderStatus;
 useFocusEffect(useCallback(()=>{let alive=true;let sequence=0;const update=()=>{const token=++sequence;void refreshProvider();void bridge.backgroundStatus().then((raw:string)=>{if(alive&&token===sequence){setBackground(JSON.parse(raw));setError('');}}).catch((e:unknown)=>{if(alive&&token===sequence){setBackground(null);setError(String(e));}});};update();const sub=AppState.addEventListener('change',s=>{if(s==='active')update();else {sequence++;setBackground(null);}});return()=>{alive=false;sub.remove();};},[refreshProvider]));
 const provider=q.providerStatus,selected=provider?.provider??q.connection?.provider;
 const active=!!provider?.connected&&!!provider.authorized;
 const status=(title:string,allowed:boolean|null)=><Copy style={{fontSize:12,color:allowed===true?p.good:p.muted,textAlign:'right'}}>{title}</Copy>;
 return <PageScroll>
 <Section>Access</Section><Surface>
 <Row title={selected==='daemon'?'QTools Domain':selected==='shizuku'?'Shizuku':'Access method'} icon="shield" onPress={()=>nav.navigate('PrivilegeProvider')} tail={status(q.providerStatusError?'Unverified':provider?(active?'Active':'Inactive'):'Checking…',active)}/>
 <Divider/><Row title="Floating overlay" icon="display" tail={q.overlay.permitted?status('Allowed',true):<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('overlay')}/>}/>
 <Divider/><Row title="Notifications" icon="info" tail={q.notificationAllowed===false?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('notifications')}/>:status(q.notificationAllowed===true?'Allowed':'Checking…',q.notificationAllowed)}/>
 {selected!=='shizuku'?<><Divider/><Row title="Shizuku" subtitle="Optional · Legacy capture" icon="shield" onPress={q.connection?.connected&&!q.connection.authorized?undefined:()=>nav.navigate('PrivilegeProvider')} tail={q.connection?.connected&& !q.connection.authorized?<Action title="Grant" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('shizuku')}/>:status(q.connection==null?'Checking…':q.connection.connected&&q.connection.authorized?'Connected':'Not connected',q.connection?.authorized??null)}/></>:null}
 {selected==='shizuku'&&q.connection?.connected&&!q.connection.authorized?<Action title="Grant Shizuku access" disabled={q.connectionBusy} onPress={()=>void q.requestConnection('shizuku')}/>:null}
 </Surface>
 <Section>Background usage</Section><Surface>
 <Row title="Persistent FPS monitoring" icon="display" tail={status(background==null?'Checking…':background.active?'Running':'Not running',background?.active??null)}/>
 <Divider/><Row title="Battery optimization" icon="battery" tail={status(background==null?'Checking…':background.unrestricted?'Exempt':'Optimized',background?.unrestricted??null)}/>
 <Action title="Manage battery settings" onPress={()=>void bridge.openBatterySettings().catch((e:unknown)=>setError(String(e)))}/>
 <Row title="Background restrictions" icon="info" onPress={()=>showDialog('Background restrictions','On OriginOS, allow background activity in app battery settings. QTools cannot bypass force-stop, Android Task Manager stop, or system process termination. Recovery requires a matching live Domain session.')}/>
 </Surface>
 <Surface><Row title="Android app settings" icon="Settings" onPress={()=>void Linking.openSettings().catch(e=>setError(String(e)))}/></Surface>
 <ErrorText text={error||q.connectionError||q.providerStatusError}/></PageScroll>;
}
export function AboutPage(){
 useVisible('About');const {p}=useUI(),[version,setVersion]=useState('-'),[error,setError]=useState('');
 useEffect(()=>{let alive=true;bridge.appVersion().then((v:string)=>{if(alive)setVersion(v);}).catch(()=>{});return()=>{alive=false;};},[]);
 function open(url:string){setError('');void Linking.openURL(url).catch(e=>setError(String(e)));}
 return <PageScroll><View style={{alignItems:'center',gap:8,paddingVertical:20}}>
 <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={{width:72,height:72,borderRadius:16}}/>
 <Copy style={{fontSize:24,fontWeight:'600'}}>QTools</Copy><Copy muted>Rootless tools for OriginOS</Copy><Copy style={{fontSize:13,color:p.accent}}>Version {version}</Copy></View><Section>Development</Section>
 <Surface style={{padding:14}}><View style={{flexDirection:'row',alignItems:'center',gap:12}}>
  <View style={{width:44,height:44,borderRadius:22,alignItems:'center',justifyContent:'center',backgroundColor:p.raised}}><Glyph name="code" size={24} color={p.accent}/></View>
  <View style={{flex:1,minWidth:0,gap:3}}><Copy style={{fontSize:20,fontWeight:'600'}}>JoyBoy</Copy><Copy muted style={{fontSize:13}}>Developer</Copy></View>
 </View></Surface>
 <Section>Contributors</Section><Surface style={{paddingVertical:8,paddingHorizontal:14,gap:4}}>
  {['Mahesh','Aditya','##UNKNOWN','Atom','Soum'].map((name,i)=><React.Fragment key={name}>{i>0?<Divider/>:null}
   <View style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:40,paddingVertical:4}}>
    <View style={{width:32,height:32,borderRadius:16,backgroundColor:p.raised,alignItems:'center',justifyContent:'center'}}><Glyph name="user" size={18} color={p.accent}/></View>
    <Copy style={{flex:1,minWidth:0,fontSize:16,fontWeight:'500',textAlign:'left'}}>{name}</Copy>
   </View>
  </React.Fragment>)}
 </Surface>
 <Section>GitHub</Section><Surface><Row title="Source code" subtitle="Star us on GitHub to support QTools" icon="code" onPress={()=>open(repositoryPage)}/></Surface>
 <Section>Community</Section><Surface><Row title="Support group" subtitle="Join our Telegram community" icon="send" onPress={()=>open(communityLinks.support)}/><Divider/><Row title="Support development" subtitle="Donate to support us" icon="heart" onPress={()=>open(communityLinks.donate)}/></Surface><ErrorText text={error}/>
 <Copy muted style={{textAlign:'center',fontSize:13,paddingVertical:12}}>Built with passion for the OriginOS community.</Copy>
 </PageScroll>;
}
export function DiagnosticsPage(){
 useVisible('Diagnostics');const q=useQ(),{p}=useUI(),s=q.snapshot;
 const [resources,setResources]=useState<Record<string,unknown>|null>(null),[resourceBusy,setResourceBusy]=useState(false),[resourceError,setResourceError]=useState('');
 async function resourceRead(){if(resourceBusy)return;setResourceBusy(true);setResourceError('');try{setResources(JSON.parse(await bridge.resourceDiagnostics()));}catch(e){setResources(null);setResourceError(String(e));}finally{setResourceBusy(false);}}
 return <PageScroll><ScreenContext icon="cpu">Inspect sampler status and resource usage when troubleshooting.</ScreenContext><Surface><Section>QTools resource snapshot</Section><Action title={resourceBusy?'Measuring…':'Measure resource usage'} disabled={resourceBusy} onPress={()=>void resourceRead()}/>{resources?<>{[['UI PSS (MiB)',resources.appPssMiB],['UI CPU time (s)',resources.appCpuSeconds],['Engine PSS (MiB)',resources.enginePssMiB],['Engine CPU time (s)',resources.engineCpuSeconds],['Domain PSS (MiB)',resources.daemonPssMiB],['Domain CPU time (s)',resources.daemonCpuSeconds]].map(([label,value])=><Row key={String(label)} title={String(label)} tail={<Copy>{numberText(typeof value==='number'?value:null)}</Copy>}/>)}<Copy muted>CPU time is cumulative, not utilization. PSS excludes child processes. No battery estimate.</Copy></>:null}<ErrorText text={resourceError}/></Surface><Surface><Section>Sampler</Section>{[
 ['State',s.state],['Target',s.packageName??'-'],['Primary window',s.foregroundPackage??'-'],['Focused window',s.focusedPackage??'-'],['App switches',s.gameSwitches??0],['Latency reads',s.readCount??0],['Mean read',numberText(s.meanReadMs)+' ms'],['Slowest read',numberText(s.maxReadMs)+' ms'],['Buffer span',numberText(s.bufferSpanMs)+' ms'],['Next delay',numberText(s.nextDelayMs)+' ms'],['Slow reads',s.slowReads??0],['Idle samples',s.idleSamples??0],['Frame intervals',s.frames??0],['Discontinuities',s.gaps??0],['Overlap losses',s.overlapLosses??0],['Layer/reset gaps',s.layerChanges??0],['Largest buffer',s.bufferFrames??0],['Elapsed monitor time',duration(s.elapsedMs)],['Observed current app',duration(s.observedMs)],['Engine CPU',numberText(s.appCpuMs==null?null:s.appCpuMs/1000)+' s'],['Service CPU',numberText(s.serviceCpuMs==null?null:s.serviceCpuMs/1000)+' s']
 ].map(([label,value],i)=><React.Fragment key={label}>{i>0?<Divider/>:null}<Row title={String(label)} tail={<Copy muted style={{maxWidth:'50%',textAlign:'right'}}>{value}</Copy>}/></React.Fragment>)}
 <Copy muted>CPU counters exclude dumpsys child processes. Missing frame intervals are excluded from statistics.</Copy>{s.layer||s.lastRenderingLayer?<Copy muted>{s.layer??s.lastRenderingLayer}</Copy>:null}</Surface>
 <Section>Debug tools</Section><Action title="List rendering layers" disabled={q.running||q.busy} onPress={()=>void q.run(n=>n.layers())}/>
 <TextInput value={q.gamePackage} onChangeText={q.setGamePackage} placeholder="com.example.app" accessibilityLabel="Target package" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.surface,padding:14,borderRadius:10,minHeight:48}} autoCapitalize="none" autoCorrect={false}/>
 <Action title="Inspect OS TimeStats" disabled={q.running||q.busy||!(s.packageName||q.gamePackage.trim())} onPress={()=>void q.run(n=>n.timeStats(s.packageName||q.gamePackage.trim()))}/>
 <Action title="Capture timestamps" disabled={q.running||q.busy||!q.gamePackage.trim()} onPress={()=>void q.run(n=>n.captureFrameTimes(q.gamePackage.trim()),'Switch to target app within 8 seconds.')}/>
 <Copy muted>Stop monitoring before debug commands. TimeStats contains OS history, not an independent reference. Manual capture starts after 8 seconds; keep the target rendering.</Copy>
 <ErrorText text={s.error||s.historyError||s.overlayError}/>{q.diagnosticOutput?<Surface><Copy style={{fontFamily:'monospace',fontSize:12}}>{q.diagnosticOutput}</Copy></Surface>:null}</PageScroll>;
}
// The stationary header stays opaque; scrolling rows disappear gradually beneath it.
export function RootHeaderFade({tab,color}:{tab:string;color:string}){
 const id='root-header-fade-'+tab;
 return <View pointerEvents="none" accessible={false} accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={{position:'absolute',left:0,right:0,top:0,height:ROOT_HEADER_FADE_HEIGHT,zIndex:2}}>
  <Svg width="100%" height="100%">
   <Defs><LinearGradient id={id} x1="0%" y1="0%" x2="0%" y2="100%">
    <Stop offset="0%" stopColor={color} stopOpacity={1}/>
    <Stop offset="30%" stopColor={color} stopOpacity={0.8}/>
    <Stop offset="70%" stopColor={color} stopOpacity={0.25}/>
    <Stop offset="100%" stopColor={color} stopOpacity={0}/>
   </LinearGradient></Defs>
   <Rect width="100%" height="100%" fill={'url(#'+id+')'}/>
  </Svg>
 </View>;
}
export function RootPage({navigation}:NativeStackScreenProps<Routes,'Root'>){
 const {p,tap,reduce}=useUI(),{setTab,refreshProviderStatus}=useQ(),focused=useIsFocused();
 const {ready:providerReady,status:providerStatus}=useHomePrivilege();
 const providerLabel=providerReady?'Active':providerStatus==='Checking'?'Checking':'Inactive';
 const providerColor=providerReady?(p.light?'#007A42':'#4ADE80'):providerStatus==='Checking'?p.muted:(p.light?'#B91C1C':'#EF5350');
 const pager=useRootTabPager(focused,reduce,tap),{tab,choose}=pager;
 useEffect(()=>{if(focused)diagnosticRoute(tab==='FPS'?'FPS':undefined);},[focused,tab]);
 useEffect(()=>{if(focused){setTab(tab);void refreshProviderStatus();}},[focused,tab,setTab,refreshProviderStatus]);
 return <SafeAreaView edges={['top','bottom','left','right']} style={{flex:1,backgroundColor:p.bg}}>
 <TabSwipeGuardContext.Provider value={pager.block}>
 <View onLayout={pager.onLayout} style={{flex:1,overflow:'hidden'}} {...pager.panHandlers}>{pager.mounted.map(t=><Animated.View key={t} pointerEvents={tab===t&&pager.interactive?'auto':'none'} style={[StyleSheet.absoluteFillObject,{backgroundColor:p.bg,opacity:pager.visible.includes(t)?1:0,zIndex:pager.visible.includes(t)?1:0,transform:[{translateX:pager.transforms[tabs.indexOf(t)]}]}]} accessibilityElementsHidden={tab!==t||!pager.interactive} importantForAccessibility={tab===t&&pager.interactive?'auto':'no-hide-descendants'}>
  <View style={{backgroundColor:p.bg,paddingHorizontal:22,paddingTop:10,paddingBottom:8,flexDirection:'row',alignItems:'center',justifyContent:'space-between',gap:8}}>
   <Copy style={{fontSize:26,lineHeight:34,fontWeight:'600',flexShrink:1,minWidth:0}}>{t==='Home'?'QTools':t==='FPS'?'FPS Monitor':t}</Copy>
   <View accessible accessibilityLabel={'Access '+providerLabel.toLowerCase()} style={{flexShrink:0,flexDirection:'row',alignItems:'center',gap:5,paddingHorizontal:8,paddingVertical:6}}>
    <View accessible={false} style={{width:7,height:7,borderRadius:4,backgroundColor:providerColor}}/>
    <Copy style={{fontSize:12,fontWeight:'600',color:providerColor}}>{providerLabel}</Copy>
   </View>
  </View>
  <View style={{flex:1,overflow:'hidden'}}>
   {t==='Home'?<Home nav={navigation} openFps={()=>choose('FPS')}/>:t==='Tools'?<Tools nav={navigation}/>:t==='FPS'?<FPS nav={navigation} enabled={focused&&tab==='FPS'}/>:<Settings nav={navigation} enabled={focused&&tab==='Settings'}/>}
   <RootHeaderFade tab={t} color={p.bg}/>
  </View>
 </Animated.View>)}</View>
 </TabSwipeGuardContext.Provider>
 <FloatingNav selected={tab} onSelect={choose} position={pager.position} gesture={pager.dock}/></SafeAreaView>;
}

