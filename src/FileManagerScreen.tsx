import React,{useState,useCallback,useRef} from 'react';
import {NativeModules,View,Text,Pressable} from 'react-native';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
export function FileManagerPage(){
 const nav=useNavigation(),[error,setError]=useState(''),opening=useRef(false);
 const launch=useCallback(async()=>{if(opening.current)return;opening.current=true;setError('');try{await NativeModules.QToolsFileManager.launch();nav.goBack();}catch(e){setError(String(e));}finally{opening.current=false;}},[nav]);
 useFocusEffect(useCallback(()=>{void launch();},[launch]));
 return <View style={{flex:1,alignItems:'center',justifyContent:'center',padding:24}}><Text>{error||'Opening File Manager…'}</Text>{error?<Pressable onPress={()=>void launch()}><Text>Retry</Text></Pressable>:null}</View>;
}
