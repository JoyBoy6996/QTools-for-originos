import React,{useEffect,useRef,useState} from 'react';
import {Image,Linking,Modal,NativeModules,Pressable,ScrollView,StyleSheet,View} from 'react-native';
import {SafeAreaProvider,SafeAreaView} from 'react-native-safe-area-context';
import {Copy,ErrorText,Glyph,useUI} from './Design';
import {communityLinks} from './UIModel';

type WelcomeActionVariant='primary'|'secondary'|'text';
function WelcomeAction({title,icon,variant='secondary',disabled=false,onPress}:{title:string;icon?:string;variant?:WelcomeActionVariant;disabled?:boolean;onPress:()=>void}){
 const {p,tap}=useUI();
 const primary=variant==='primary',plain=variant==='text';
 const color=primary?p.onAccent:plain?p.muted:p.ink;
 return <Pressable accessibilityRole="button" accessibilityLabel={title} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>[styles.action,{backgroundColor:primary?p.accent:plain?'transparent':p.raised,borderColor:p.line,borderWidth:variant==='secondary'?1:0,minHeight:plain?48:52,opacity:disabled ? .45 : pressed ? .75 : 1}]}>
  <View pointerEvents="none" style={styles.actionGroup}>
   {icon?<View style={styles.actionIcon}><Glyph name={icon} size={20} color={primary?p.onAccent:p.danger}/></View>:null}
   <Copy style={{flexShrink:1,minWidth:0,textAlign:'center',fontWeight:plain?'500':'600',color}}>{title}</Copy>
  </View>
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
     <View accessibilityViewIsModal style={[styles.dialog,{backgroundColor:p.surface,borderColor:p.line}]}>
      <ScrollView style={styles.scroll} contentContainerStyle={styles.content} bounces={false}>
       <View style={styles.heading}>
        <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={styles.logo}/>
        <Copy style={{fontSize:24,fontWeight:'700',textAlign:'center'}}>QTools</Copy>
        <View style={[styles.versionPill,{backgroundColor:p.accent+'1A'}]}><Copy style={{fontSize:12,fontWeight:'600',color:p.accent,textAlign:'center'}}>{versionLabel}</Copy></View>
       </View>
       <Copy muted style={{fontSize:14,textAlign:'center'}}>Thanks for using QTools. Your support keeps it free and getting better.</Copy>
       <View style={styles.actions}>
        <WelcomeAction title="Join support group" icon="send" variant="primary" disabled={opening} onPress={()=>void open(communityLinks.support)}/>
        <WelcomeAction title="Donate" icon="heart" disabled={opening} onPress={()=>void open(communityLinks.donate)}/>
        <WelcomeAction title="Close" variant="text" onPress={onClose}/>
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
 dialog:{width:'100%',maxWidth:340,maxHeight:'100%',flexShrink:1,borderRadius:28,borderWidth:1,overflow:'hidden'},
 scroll:{flexGrow:0,flexShrink:1},
 content:{padding:24,paddingVertical:28,gap:22},
 heading:{alignItems:'center',gap:10},
 logo:{width:76,height:76,borderRadius:18,marginBottom:8},
 versionPill:{maxWidth:'100%',borderRadius:999,paddingHorizontal:12,paddingVertical:5},
 actions:{gap:10},
 action:{alignSelf:'stretch',alignItems:'center',justifyContent:'center',paddingHorizontal:14,paddingVertical:10,borderRadius:18},
 actionGroup:{maxWidth:'100%',flexShrink:1,flexDirection:'row',justifyContent:'center',alignItems:'center',gap:10},
 actionIcon:{flexShrink:0},
});
