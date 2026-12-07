import React,{useEffect,useCallback,useRef} from 'react';
import {StatusBar,View,AppState,DeviceEventEmitter,NativeModules} from 'react-native';
import {SafeAreaProvider} from 'react-native-safe-area-context';
import {NavigationContainer,DefaultTheme,DarkTheme,createNavigationContainerRef} from '@react-navigation/native';
import {createNativeStackNavigator} from '@react-navigation/native-stack';
import {DesignProvider,useUI,Loading} from './Design';
import {ControllerProvider} from './Controller';
import type {Routes} from './Routes';
import {RootPage,HardwarePage,GamesPage,OverlayPage,AppearancePage,PermissionsPage,AboutPage,DiagnosticsPage} from './Screens';
import {SessionPage,ComparePage,GraphPage,ReportDetailsPage} from './HistoryScreen';
import {AppManagerPage,AppDetailsPage,AppHistoryPage,ApkInstallPage} from './AppManager';
import {ShellPage} from './ShellScreen';

const Stack=createNativeStackNavigator<Routes>();
const navigationRef=createNavigationContainerRef<Routes>();
function Navigator(){
 const {p,ready,reduce}=useUI();
 const checking=useRef(false),pending=useRef(false);
 const openCompleted=useCallback(async function drain(){if(!navigationRef.isReady())return;if(checking.current){pending.current=true;return;}checking.current=true;try{const id=await NativeModules.QTools.consumeCompletedSession();if(typeof id==='string'&&id&&navigationRef.isReady()){const route=navigationRef.getCurrentRoute();if(route?.name!=='Session'||(route.params as {id?:string}|undefined)?.id!==id)navigationRef.navigate('Session',{id});}}catch{}finally{checking.current=false;if(pending.current){pending.current=false;void drain();}}},[]);
 useEffect(()=>{const event=DeviceEventEmitter.addListener('qtools.openSession',()=>void openCompleted());const app=AppState.addEventListener('change',state=>{if(state==='active')void openCompleted();});return()=>{event.remove();app.remove();};},[openCompleted]);
 if(!ready)return <View style={{flex:1,backgroundColor:p.bg,justifyContent:'center'}}><StatusBar barStyle={p.light?'dark-content':'light-content'}/><Loading text="Opening QTools…"/></View>;
 const base=p.light?DefaultTheme:DarkTheme;
 const theme={...base,colors:{...base.colors,primary:p.accent,background:p.bg,card:p.bg,text:p.ink,border:p.line,notification:p.danger}};
 return <><StatusBar barStyle={p.light?'dark-content':'light-content'}/>
 <NavigationContainer theme={theme} ref={navigationRef} onReady={()=>void openCompleted()}>
 <Stack.Navigator screenOptions={{headerStyle:{backgroundColor:p.bg},headerTintColor:p.ink,headerShadowVisible:false,contentStyle:{backgroundColor:p.bg},animation:reduce?'none':'slide_from_right',headerTitleStyle:{fontWeight:'700'}}}>
 <Stack.Screen name="Root" component={RootPage} options={{headerShown:false}}/>
 <Stack.Screen name="Hardware" component={HardwarePage} options={{title:'Hardware'}}/>
 <Stack.Screen name="AppManager" component={AppManagerPage} options={{title:"App Manager"}}/>
 <Stack.Screen name="AppDetails" component={AppDetailsPage} options={{title:"App details"}}/>
 <Stack.Screen name="AppHistory" component={AppHistoryPage} options={{title:"Operation history"}}/>
 <Stack.Screen name="ApkInstall" component={ApkInstallPage} options={{title:"Install APKs"}}/>
 <Stack.Screen name="Shell" component={ShellPage} options={{title:"ADB Shell"}}/>
 <Stack.Screen name="Games" component={GamesPage} options={{title:'Game library'}}/>
 <Stack.Screen name="Session" component={SessionPage} options={{title:'Session details'}}/>
 <Stack.Screen name="ReportDetails" component={ReportDetailsPage} options={{title:"More metrics"}}/>
 <Stack.Screen name="Compare" component={ComparePage} options={{title:'Compare sessions'}}/>
 <Stack.Screen name="Graph" component={GraphPage} options={{title:'Graph inspection'}}/>
 <Stack.Screen name="Overlay" component={OverlayPage} options={{title:'Overlay customization'}}/>
 <Stack.Screen name="Appearance" component={AppearancePage} options={{title:'Appearance'}}/>
 <Stack.Screen name="Permissions" component={PermissionsPage}/>
 <Stack.Screen name="Diagnostics" component={DiagnosticsPage} options={{title:'Advanced diagnostics'}}/>
 <Stack.Screen name="About" component={AboutPage} options={{title:'About QTools'}}/>
 </Stack.Navigator>
 </NavigationContainer></>;
}
export default function App(){return <SafeAreaProvider><DesignProvider><ControllerProvider><Navigator/></ControllerProvider></DesignProvider></SafeAreaProvider>;}
