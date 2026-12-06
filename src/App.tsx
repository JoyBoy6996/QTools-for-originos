import React from 'react';
import {StatusBar,View} from 'react-native';
import {SafeAreaProvider} from 'react-native-safe-area-context';
import {NavigationContainer,DefaultTheme,DarkTheme} from '@react-navigation/native';
import {createNativeStackNavigator} from '@react-navigation/native-stack';
import {DesignProvider,useUI,Loading} from './Design';
import {ControllerProvider} from './Controller';
import type {Routes} from './Routes';
import {RootPage,HardwarePage,GamesPage,OverlayPage,AppearancePage,PermissionsPage,AboutPage,DiagnosticsPage} from './Screens';
import {SessionPage,ComparePage,GraphPage,ReportDetailsPage} from './HistoryScreen';

const Stack=createNativeStackNavigator<Routes>();
function Navigator(){
 const {p,ready,reduce}=useUI();
 if(!ready)return <View style={{flex:1,backgroundColor:p.bg,justifyContent:'center'}}><StatusBar barStyle={p.light?'dark-content':'light-content'}/><Loading text="Opening QTools…"/></View>;
 const base=p.light?DefaultTheme:DarkTheme;
 const theme={...base,colors:{...base.colors,primary:p.accent,background:p.bg,card:p.bg,text:p.ink,border:p.line,notification:p.danger}};
 return <><StatusBar barStyle={p.light?'dark-content':'light-content'}/>
 <NavigationContainer theme={theme}>
 <Stack.Navigator screenOptions={{headerStyle:{backgroundColor:p.bg},headerTintColor:p.ink,headerShadowVisible:false,contentStyle:{backgroundColor:p.bg},animation:reduce?'none':'slide_from_right',headerTitleStyle:{fontWeight:'700'}}}>
 <Stack.Screen name="Root" component={RootPage} options={{headerShown:false}}/>
 <Stack.Screen name="Hardware" component={HardwarePage} options={{title:'Hardware'}}/>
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
