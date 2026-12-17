import React,{useEffect,useRef,useState} from 'react';
import {Image,Linking,Modal,NativeModules,ScrollView,View} from 'react-native';
import {Action,Copy,ErrorText,ModalFrame,Surface,useUI} from './Design';
import {communityLinks} from './UIModel';

export function WelcomePopup({onClose}:{onClose:()=>void}){
 const {p,reduce}=useUI();
 const [version,setVersion]=useState(''),[error,setError]=useState(''),[opening,setOpening]=useState(false);
 const live=useRef(true),openingRef=useRef(false);
 useEffect(()=>{
  live.current=true;
  void Promise.resolve().then(()=>NativeModules.QTools.appVersion()).then((value:unknown)=>{
   if(live.current)setVersion(typeof value==='string'&&value.trim()?value:'Unavailable');
  }).catch(()=>{if(live.current)setVersion('Unavailable');});
  return()=>{live.current=false;};
 },[]);
 async function open(url:string){
  if(openingRef.current)return;
  openingRef.current=true;setOpening(true);setError('');
  try{await Linking.openURL(url);if(live.current)onClose();}
  catch{if(live.current)setError('Could not open Telegram link. Please try again.');}
  finally{openingRef.current=false;if(live.current)setOpening(false);}
 }
 return <Modal transparent visible animationType={reduce?'none':'fade'} onRequestClose={onClose}>
  <ModalFrame>
   <ScrollView style={{flexShrink:1}} bounces={false}>
    <Surface style={{padding:20,gap:12}}>
     <View style={{alignItems:'center',gap:6,paddingVertical:8}}>
      <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={{width:80,height:80,borderRadius:18}}/>
      <Copy style={{fontSize:25,fontWeight:'600',textAlign:'center'}}>QTools</Copy>
      <Copy style={{fontSize:13,color:p.accent,textAlign:'center'}}>{version==='Unavailable'?'Version unavailable':'Version '+(version||'…')}</Copy>
     </View>
     <Copy style={{fontSize:20,fontWeight:'600',textAlign:'center'}}>Helloo! 💙</Copy>
     <Copy muted style={{textAlign:'center',lineHeight:22}}>Thanks for using QTools! Your support means a lot and helps us keep improving the app.</Copy>
     <Action title="Support Group" icon="send" primary disabled={opening} onPress={()=>void open(communityLinks.support)}/>
     <Action title="Donate" icon="heart" disabled={opening} onPress={()=>void open(communityLinks.donate)}/>
     <ErrorText text={error}/>
     <Action title="Close" onPress={onClose}/>
    </Surface>
   </ScrollView>
  </ModalFrame>
 </Modal>;
}
