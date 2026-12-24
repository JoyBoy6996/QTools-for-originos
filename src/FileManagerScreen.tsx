import {diagnosticEvent} from './DiagnosticsClient';
import React,{useState,useCallback,useRef,useMemo} from 'react';
import {NativeModules,View} from 'react-native';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
import {useUI,Copy,Action,Surface} from './Design';
import {palette} from './UIModel';

// Resolve both system variants with the same palette used by the rest of QTools.
export function FileManagerPage(){
 const nav=useNavigation(),{p,prefs,ready,reduce}=useUI(),[error,setError]=useState(''),opening=useRef(false);
 const appearance=useMemo(()=>JSON.stringify({light:palette(prefs,true),dark:palette(prefs,false),haptics:prefs.haptics,reduce}),[prefs,reduce]);
 const launch=useCallback(async()=>{if(!ready||opening.current)return;opening.current=true;setError('');try{await NativeModules.QToolsFileManager.launch(appearance);diagnosticEvent('FileManager','operation','success');nav.goBack();}catch(e){diagnosticEvent('FileManager','operation','failure');setError(String(e));}finally{opening.current=false;}},[nav,appearance,ready]);
 useFocusEffect(useCallback(()=>{void launch();},[launch]));
 return <View style={{flex:1,backgroundColor:p.bg,alignItems:'center',justifyContent:'center',padding:24}}><Surface style={{width:'100%'}}><Copy muted={!error}>{error||'Opening File Manager…'}</Copy>{error?<Action title="Retry" primary onPress={()=>void launch()}/>:null}</Surface></View>;
}
