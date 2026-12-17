import React,{useEffect,useRef,useState} from 'react';
import {Image,Linking,Modal,NativeModules,Pressable,ScrollView,StyleSheet,View} from 'react-native';
import {SafeAreaProvider,SafeAreaView} from 'react-native-safe-area-context';
import {Copy,ErrorText,Glyph,useUI} from './Design';
import {communityLinks} from './UIModel';

// Equal icon slots keep every label centered on the dialog's central axis.
function WelcomeAction({title,icon,primary=false,disabled=false,onPress}:{title:string;icon?:string;primary?:boolean;disabled?:boolean;onPress:()=>void}){
 const {p,tap}=useUI();
 const color=primary?p.onAccent:p.ink;
 return <Pressable accessibilityRole="button" accessibilityLabel={title} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>[styles.action,{backgroundColor:primary?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1}]}>
  <View pointerEvents="none" style={styles.iconSlot}>{icon?<Glyph name={icon} size={20} color={primary?p.onAccent:p.muted}/>:null}</View>
  <Copy style={{flex:1,minWidth:0,textAlign:'center',fontWeight:'600',color}}>{title}</Copy>
  <View pointerEvents="none" style={styles.iconSlot}/>
 </Pressable>;
}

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
 const versionLabel=version==='Unavailable'?'Version unavailable':version?'v'+version.trim().replace(/^v/i,''):'Version…';
 return <Modal transparent visible animationType={reduce?'none':'fade'} onRequestClose={onClose} statusBarTranslucent navigationBarTranslucent>
  <SafeAreaProvider style={[styles.safe,{backgroundColor:'#0009'}]}>
   <SafeAreaView style={styles.safe}>
    <View style={styles.center}>
     <View accessibilityViewIsModal style={[styles.dialog,{backgroundColor:p.bg,borderColor:p.line}]}>
      <ScrollView style={styles.scroll} contentContainerStyle={styles.content} bounces={false}>
       <View style={styles.heading}>
        <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={styles.logo}/>
        <Copy style={{fontSize:22,fontWeight:'600',textAlign:'center'}}>QTools</Copy>
        <Copy style={{fontSize:12,color:p.accent,textAlign:'center'}}>{versionLabel}</Copy>
       </View>
       <Copy style={{fontSize:18,fontWeight:'600',textAlign:'center'}}>Helloo! 💙</Copy>
       <Copy muted style={{fontSize:14,textAlign:'center'}}>Thanks for using QTools! Your support keeps us going.</Copy>
       <View style={styles.actions}>
        <WelcomeAction title="Support Group" icon="send" primary disabled={opening} onPress={()=>void open(communityLinks.support)}/>
        <WelcomeAction title="Donate" icon="heart" disabled={opening} onPress={()=>void open(communityLinks.donate)}/>
        <WelcomeAction title="Close" onPress={onClose}/>
       </View>
       {error?<ErrorText text={error}/>:null}
      </ScrollView>
     </View>
    </View>
   </SafeAreaView>
  </SafeAreaProvider>
 </Modal>;
}

const styles=StyleSheet.create({
 safe:{flex:1},
 center:{flex:1,justifyContent:'center',alignItems:'center',padding:20},
 dialog:{width:'100%',maxWidth:340,maxHeight:'100%',flexShrink:1,borderRadius:16,borderWidth:StyleSheet.hairlineWidth,overflow:'hidden'},
 scroll:{flexGrow:0,flexShrink:1},
 content:{padding:20,gap:10},
 heading:{alignItems:'center',gap:8},
 logo:{width:64,height:64,borderRadius:14},
 actions:{gap:8},
 action:{alignSelf:'stretch',minHeight:48,flexDirection:'row',alignItems:'center',paddingHorizontal:14,paddingVertical:10,gap:8,borderRadius:10},
 iconSlot:{width:20,alignItems:'center'},
});
