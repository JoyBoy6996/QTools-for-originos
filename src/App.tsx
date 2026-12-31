import {diagnosticRoute,flushDiagnostics} from './DiagnosticsClient';
import React,{useEffect,useCallback,useRef,useState} from 'react';
import {StatusBar,View,AppState,DeviceEventEmitter,NativeModules,ToastAndroid,useWindowDimensions} from 'react-native';
import {SafeAreaProvider} from 'react-native-safe-area-context';
import {NavigationContainer,DefaultTheme,DarkTheme,createNavigationContainerRef} from '@react-navigation/native';
import {createNativeStackNavigator} from '@react-navigation/native-stack';
import {DesignProvider,useUI,Loading} from './Design';
import {FontProvider,useAppFont,Text} from './Fonts';
import {FontPickerPage} from './FontPickerScreen';
import {ControllerProvider} from './Controller';
import type {Routes} from './Routes';
import {RootPage,RootHeaderFade,HardwarePage,GamesPage,OverlayPage,AppearancePage,PermissionsPage,DiagnosticsPage,AboutPage} from './Screens';
import {SessionPage,ComparePage,GraphPage,ReportDetailsPage} from './HistoryScreen';
import {AppManagerPage,AppDetailsPage,AppHistoryPage,ApkInstallPage} from './AppManager';
import {ShellPage} from './ShellScreen';
import {NetworkLockPage} from './NetworkLockScreen';
import {RefreshRatePage} from './RefreshRateScreen';
import {GameModePage} from './GameModeScreen';
import {FrameEnginePage,FrameProfilePage,FrameThermalPage,FrameDiagnosticsPage} from './FrameEngineScreen';
import {MonsterModePage} from './MonsterModeScreen';
import {SystemTweaksPage} from './SystemTweaksScreen';
import {CoreSyncPage,CoreSyncHistoryPage} from './CoreSyncScreen';
import {ToolIcon} from './ToolCommon';
import {RamMonitorPage} from './RamMonitorScreen';
import {AppCompilerPage} from './AppCompilerScreen';
import {BatteryMonitorPage} from './BatteryMonitorScreen';
import {FileManagerPage} from './FileManagerScreen';
import {DownloadManagerPage} from './DownloadManagerScreen';
import {ApkEditorPage} from './ApkEditorScreen';
import {ApkSetEditorPage} from './ApkSetScreen';
import {PrivilegeProviderPage} from './PrivilegeProviderScreen';
import {WelcomePopup} from './WelcomePopup';
import {CommunityVerificationScreen} from './CommunityVerificationScreen';

const Stack=createNativeStackNavigator<Routes>();
const navigationRef=createNavigationContainerRef<Routes>();
// The welcome is offered once per JS runtime, never on a settings return or resume.
let welcomeOffered=false;
function ToolHeaderBadge({status}:{status:'BETA'|'EXPERIMENTAL'}){
 const {p}=useUI(),color=status==='BETA'?p.danger:p.warning;
 return <View accessible accessibilityLabel={status==='BETA'?'Beta tool':'Experimental tool'} style={{flexShrink:0,backgroundColor:color+'18',borderRadius:999,paddingHorizontal:8,paddingVertical:4}}>
  <Text numberOfLines={1} maxFontSizeMultiplier={1.3} style={{fontSize:10,fontWeight:'600',letterSpacing:.25,color}}>{status}</Text>
 </View>;
}
function FrameEngineHeaderTitle(){
 const {p}=useUI(),{width,fontScale}=useWindowDimensions();
 const title=width/Math.max(1,fontScale)<370?'FI & SR':'Frame Interpolation & Super Resolution';
 return <Text accessibilityLabel="Frame Interpolation & Super Resolution" numberOfLines={2} style={{fontSize:15,lineHeight:17,fontWeight:'600',flexShrink:1,color:p.ink}}>{title}</Text>;
}
function Navigator(){
 const {p,ready,reduce,showDialog}=useUI(),{fontFamily,ready:fontReady}=useAppFont();
 const [welcomeVisible,setWelcomeVisible]=useState(false),[verified,setVerified]=useState(false);
 const markVerified=useCallback(()=>setVerified(true),[]);
 const checking=useRef(false),pending=useRef(false),recoverySeen=useRef(false),recoveryReading=useRef(false);
 const checkNetworkRecovery=useCallback(async():Promise<boolean>=>{if(recoveryReading.current)return true;if(!navigationRef.isReady())return false;recoveryReading.current=true;try{const state=JSON.parse(await NativeModules.QToolsNetworkLock.status());if(state.busy)return true;if(!state.recovery){recoverySeen.current=false;return false;}if(navigationRef.getCurrentRoute()?.name==='NetworkLock'||recoverySeen.current)return true;recoverySeen.current=true;setWelcomeVisible(false);showDialog('Assistant recovery required','A previous Network Lock request may have left your assistant configuration changed. Open Network Lock to review and restore it. No network settings will be changed.',[{text:'Later',style:'cancel'},{text:'Open recovery',onPress:()=>{if(navigationRef.isReady())navigationRef.navigate('NetworkLock');}}]);return true;}catch{return false;}finally{recoveryReading.current=false;}},[showDialog]);
 const openRamBoost=useCallback(async()=>{if(!navigationRef.isReady())return;try{if(await NativeModules.QToolsRamMonitor.consumeOpenRamBoost()&&navigationRef.isReady())navigationRef.navigate('RamMonitor',{boost:true});}catch{}},[]);
 useEffect(()=>{const event=DeviceEventEmitter.addListener('qtools.openRamBoost',()=>void openRamBoost());const sub=AppState.addEventListener('change',state=>{if(state==='active')void openRamBoost();});return()=>{event.remove();sub.remove();};},[openRamBoost]);
 const openBattery=useCallback(async()=>{if(!navigationRef.isReady())return;try{if(await NativeModules.QToolsBatteryMonitor.consumeOpenBattery()&&navigationRef.isReady()&&navigationRef.getCurrentRoute()?.name!=='BatteryMonitor')navigationRef.navigate('BatteryMonitor');}catch{}},[]);
 useEffect(()=>{const event=DeviceEventEmitter.addListener('qtools.openBattery',()=>void openBattery());const sub=AppState.addEventListener('change',state=>{if(state==='active')void openBattery();});return()=>{event.remove();sub.remove();};},[openBattery]);
 const openDownloads=useCallback(async()=>{if(!navigationRef.isReady())return;try{const shared=await NativeModules.QToolsDownloads.consumeIncoming();if(typeof shared==='string'&&shared&&navigationRef.isReady())navigationRef.navigate('DownloadManager',shared==='OPEN'?undefined:{sharedUrl:shared});await NativeModules.QToolsDownloads.restore();}catch{}},[]);
 useEffect(()=>{const e=DeviceEventEmitter.addListener('qtools.openDownloads',()=>void openDownloads());const sub=AppState.addEventListener('change',state=>{if(state==='active')void openDownloads();});const timer=setInterval(()=>{if(AppState.currentState==='active'&&navigationRef.isReady())void NativeModules.QToolsDownloads.restore().catch(()=>{});},30000);return()=>{e.remove();sub.remove();clearInterval(timer);};},[openDownloads]);
 const openCompleted=useCallback(async function drain(){if(!navigationRef.isReady())return;if(checking.current){pending.current=true;return;}checking.current=true;try{const id=await NativeModules.QTools.consumeCompletedSession();if(typeof id==='string'&&id&&navigationRef.isReady()){const route=navigationRef.getCurrentRoute();if(route?.name!=='Session'||(route.params as {id?:string}|undefined)?.id!==id)navigationRef.navigate('Session',{id});}}catch{}finally{checking.current=false;if(pending.current){pending.current=false;void drain();}}},[]);
 useEffect(()=>{const event=DeviceEventEmitter.addListener('qtools.openSession',()=>void openCompleted());const app=AppState.addEventListener('change',state=>{if(state==='active'){flushDiagnostics(true);void openCompleted();void checkNetworkRecovery();}});return()=>{event.remove();app.remove();};},[openCompleted,checkNetworkRecovery]);
 useEffect(()=>{if(!ready||!verified)return;let alive=true;void Promise.resolve().then(()=>NativeModules.QTools.consumeUpgradeNotice()).then((updated:boolean)=>{if(alive&&updated&&AppState.currentState==='active')ToastAndroid.show('QTools updated',ToastAndroid.SHORT);}).catch(()=>{});return()=>{alive=false;};},[ready,verified]);
 const onNavigatorReady=useCallback(async()=>{
  const offer=!welcomeOffered;welcomeOffered=true;flushDiagnostics(true);
  const recovery=checkNetworkRecovery();
  await Promise.all([openCompleted(),openBattery(),openRamBoost()]);
  const blocked=await recovery;
  if(!blocked)await openDownloads();
  if(offer&&!blocked&&!recoverySeen.current&&navigationRef.isReady()&&navigationRef.getCurrentRoute()?.name==='Root'&&AppState.currentState!=='background'&&AppState.currentState!=='inactive')setWelcomeVisible(true);
 },[checkNetworkRecovery,openCompleted,openBattery,openRamBoost,openDownloads]);
 if(!ready||!fontReady)return <View style={{flex:1,backgroundColor:p.bg,justifyContent:'center'}}><StatusBar barStyle={p.light?'dark-content':'light-content'}/><Loading text="Opening QTools…"/></View>;
 // Do not mount the navigation container or its routes until this install
 // has completed verification. Back/resume/deep-link events cannot skip it.
 if(!verified)return <><StatusBar barStyle={p.light?'dark-content':'light-content'}/><CommunityVerificationScreen onVerified={markVerified}/></>;
 const base=p.light?DefaultTheme:DarkTheme;
 const theme={...base,colors:{...base.colors,primary:p.accent,background:p.bg,card:p.bg,text:p.ink,border:p.line,notification:p.danger}};
 return <><StatusBar barStyle={p.light?'dark-content':'light-content'}/>
 <NavigationContainer theme={theme} ref={navigationRef} onReady={()=>void onNavigatorReady()} onStateChange={()=>{const route=navigationRef.getCurrentRoute()?.name;if(route!=='Root'){diagnosticRoute(route);setWelcomeVisible(false);}}}>
 <Stack.Navigator screenLayout={({children,route})=>route.name==='Root'||route.name==='Graph'||route.name==='Shell'?<>{children}</>:<View style={{flex:1,backgroundColor:p.bg,overflow:'hidden'}}>{children}<RootHeaderFade tab={route.key} color={p.bg}/></View>} screenOptions={{headerStyle:{backgroundColor:p.bg},headerTintColor:p.ink,headerShadowVisible:false,contentStyle:{backgroundColor:p.bg},animation:reduce?'none':'slide_from_right',headerTitleStyle:{fontWeight:'600',fontFamily}}}>
 <Stack.Screen name="Root" component={RootPage} options={{headerShown:false}}/>
 <Stack.Screen name="Hardware" component={HardwarePage} options={{title:'Hardware'}}/>
 <Stack.Screen name="AppManager" component={AppManagerPage} options={{title:"App Manager"}}/>
 <Stack.Screen name="AppDetails" component={AppDetailsPage} options={{title:"App details"}}/>
 <Stack.Screen name="AppHistory" component={AppHistoryPage} options={{title:"Operation history"}}/>
 <Stack.Screen name="ApkInstall" component={ApkInstallPage} options={{title:"Install APKs"}}/>
 <Stack.Screen name="Shell" component={ShellPage} options={{title:"ADB Shell",headerShown:false}}/>
 <Stack.Screen name="NetworkLock" component={NetworkLockPage} options={{title:"Network Lock"}}/>
 <Stack.Screen name="RefreshRate" component={RefreshRatePage} options={{title:"Force Refresh Rate"}}/>
 <Stack.Screen name="GameMode" component={GameModePage} options={{title:"Game Mode Editor",headerRight:()=> <ToolHeaderBadge status="BETA"/>}}/>
 <Stack.Screen name="FrameEngine" component={FrameEnginePage} options={{title:"Frame Interpolation & Super Resolution",headerTitle:()=> <FrameEngineHeaderTitle/>,headerRight:()=> <ToolHeaderBadge status="EXPERIMENTAL"/>}}/>
 <Stack.Screen name="FrameProfile" component={FrameProfilePage} options={{title:'Application settings'}}/>
 <Stack.Screen name="FrameThermal" component={FrameThermalPage} options={{title:'Thermal protection'}}/>
 <Stack.Screen name="FrameDiagnostics" component={FrameDiagnosticsPage} options={{title:'Diagnostics'}}/>
 <Stack.Screen name="CoreSync" component={CoreSyncPage} options={({navigation})=>({title:"CoreSync",headerRight:()=> <ToolIcon icon="history" label="CoreSync history" onPress={()=>navigation.navigate("CoreSyncHistory")}/>})}/>
 <Stack.Screen name="CoreSyncHistory" component={CoreSyncHistoryPage} options={{title:"History"}}/>
 <Stack.Screen name="SystemTweaks" component={SystemTweaksPage} options={{title:"System Tweaks"}}/>
 <Stack.Screen name="MonsterMode" component={MonsterModePage} options={{title:"Hidden Ultra Monster Mode"}}/>
  <Stack.Screen name="RamMonitor" component={RamMonitorPage} options={{title:"RAM Monitor"}}/>
  <Stack.Screen name="AppCompiler" component={AppCompilerPage} options={{title:"App Compiler"}}/>
  <Stack.Screen name="BatteryMonitor" component={BatteryMonitorPage} options={{title:"Battery Monitor"}}/>
  <Stack.Screen name="ApkEditor" component={ApkEditorPage} options={{title:"APK Editor",headerRight:()=> <ToolHeaderBadge status="BETA"/>}}/>
  <Stack.Screen name="DownloadManager" component={DownloadManagerPage} options={{title:"Download Manager"}}/>
  <Stack.Screen name="FileManager" component={FileManagerPage} options={{title:"File Manager"}}/>
  <Stack.Screen name="ApkSetEditor" component={ApkSetEditorPage} options={{title:"Split APK Editor"}}/>
 <Stack.Screen name="Games" component={GamesPage} options={{title:'Game library'}}/>
 <Stack.Screen name="Session" component={SessionPage} options={{title:'Session details'}}/>
 <Stack.Screen name="ReportDetails" component={ReportDetailsPage} options={{title:"More metrics"}}/>
 <Stack.Screen name="Compare" component={ComparePage} options={{title:'Compare sessions'}}/>
 <Stack.Screen name="Graph" component={GraphPage} options={{title:'Graph inspection',headerShown:false,animation:'none'}}/>
 <Stack.Screen name="Overlay" component={OverlayPage} options={{title:'Overlay customization'}}/>
 <Stack.Screen name="Appearance" component={AppearancePage} options={{title:'Appearance'}}/>
 <Stack.Screen name="Fonts" component={FontPickerPage} options={{title:'Fonts'}}/>
 <Stack.Screen name="Permissions" component={PermissionsPage}/>
 <Stack.Screen name="PrivilegeProvider" component={PrivilegeProviderPage} options={{title:'Access Domain'}}/>
 <Stack.Screen name="Diagnostics" component={DiagnosticsPage} options={{title:'Advanced diagnostics'}}/>
 <Stack.Screen name="About" component={AboutPage} options={{title:'About QTools'}}/>
 </Stack.Navigator>
 </NavigationContainer>{welcomeVisible?<WelcomePopup onClose={()=>setWelcomeVisible(false)}/>:null}</>;
}
export default function App(){return <SafeAreaProvider><FontProvider><DesignProvider><ControllerProvider><Navigator/></ControllerProvider></DesignProvider></FontProvider></SafeAreaProvider>;}
