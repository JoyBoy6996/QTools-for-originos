import React,{useCallback,useEffect,useRef,useState} from 'react';
import {Image,Linking,NativeModules,Pressable,ScrollView,View} from 'react-native';
import {SafeAreaView} from 'react-native-safe-area-context';
import {Action,Copy,ErrorText,Glyph,Loading,useUI} from './Design';
import {communityLinks} from './UIModel';
import {repositoryPage} from './UpdateModel';
import {canContinueVerification,decodeVerification,openedCount,stepOpened,type VerificationState,type VerificationStep} from './CommunityVerificationModel';

const actions:{id:VerificationStep;title:string;subtitle:string;icon:string;url:string}[]=[
 {id:'support',title:'Join support group',subtitle:'Connect with the community',icon:'users',url:communityLinks.support},
 {id:'channel',title:'Join Telegram channel',subtitle:'Updates and announcements',icon:'send',url:communityLinks.channel},
 {id:'repository',title:'Star our repository',subtitle:'Support QTools on GitHub',icon:'code',url:repositoryPage},
];

/** A standalone launch screen, not part of the existing welcome modal. */
export function CommunityVerificationScreen({onVerified}:{onVerified:()=>void}){
 const {p,tap}=useUI();
 const [state,setState]=useState<VerificationState|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const live=useRef(false),working=useRef(false);
 const native=NativeModules.QTools;
 const run=useCallback(async(work:()=>Promise<string>,failure:string)=>{
  if(working.current)return;
  working.current=true;setBusy(true);setError('');
  try{
   const next=decodeVerification(await work());
   if(!live.current)return;
   setState(next);
   if(next.completed)onVerified();
  }catch{if(live.current)setError(failure);}
  finally{working.current=false;if(live.current)setBusy(false);}
 },[onVerified]);
 const refresh=useCallback(()=>run(()=>native.communityVerificationStatus(),'Could not read verification progress. Please retry.'),[native,run]);
 useEffect(()=>{live.current=true;void refresh();return()=>{live.current=false;};},[refresh]);
 function open(action:typeof actions[number]){
  if(!state||working.current)return;
  const install=state.install;
  void run(async()=>{
   // A resolved openURL acknowledges dispatch only, not membership or a star.
   await Linking.openURL(action.url);
   return native.communityVerificationOpened(install,action.id);
  },'Could not open the link or save progress. Please try again.');
 }
 function complete(){
  if(!state||!canContinueVerification(state)||working.current)return;
  void run(()=>native.communityVerificationComplete(state.install),'Could not save completion. Retry Continue.');
 }
 // Checking a completed install must not flash the verification page.
 if(!state||state.completed)return <SafeAreaView style={{flex:1,backgroundColor:p.bg,justifyContent:'center',padding:24}}>
  {error?<View style={{gap:16}}><ErrorText text={error}/><Action title="Retry" primary onPress={()=>void refresh()}/></View>:<Loading text="Opening QTools…"/>}
 </SafeAreaView>;
 const count=openedCount(state);
 return <SafeAreaView style={{flex:1,backgroundColor:p.bg}}>
  <ScrollView contentContainerStyle={{flexGrow:1,padding:24,paddingBottom:28,justifyContent:'center',alignItems:'center'}} keyboardShouldPersistTaps="handled">
   <View style={{width:'100%',maxWidth:460,gap:22}}>
    <View style={{alignItems:'center',gap:12,paddingVertical:14}}>
     <Image source={require('./assets/qtools_icon.webp')} accessibilityLabel="QTools logo" resizeMode="contain" style={{width:76,height:76,borderRadius:18}}/>
     <Copy style={{fontSize:26,fontWeight:'700',textAlign:'center'}}>Welcome to QTools</Copy>
     {state?.version?<View style={{backgroundColor:p.accent+'1A',borderRadius:999,paddingHorizontal:12,paddingVertical:5}}><Copy style={{fontSize:12,color:p.accent,fontWeight:'600'}}>v{state.version.replace(/^v/i,'')}</Copy></View>:null}
     <Copy muted style={{textAlign:'center',fontSize:14}}>Open the three links below, then return to QTools to continue.</Copy>
    </View>
    <>
     <View style={{gap:10}}>
      {actions.map(action=>{
       const done=stepOpened(state,action.id);
       return <Pressable key={action.id} accessibilityRole="button" accessibilityLabel={action.title+(done?', link opened':'')} accessibilityState={{disabled:busy}} disabled={busy} onPress={()=>{tap();open(action);}} style={({pressed})=>({minHeight:72,padding:16,gap:12,flexDirection:'row',alignItems:'center',backgroundColor:p.surface,borderRadius:18,opacity:pressed ? .75 : 1})}>
        <View style={{width:38,height:38,borderRadius:12,backgroundColor:p.raised,alignItems:'center',justifyContent:'center'}}><Glyph name={action.icon} color={p.accent} size={22}/></View>
        <View style={{flex:1,minWidth:0,gap:3}}><Copy style={{fontWeight:'600'}}>{action.title}</Copy><Copy muted style={{fontSize:12}}>{action.subtitle}</Copy></View>
        <Glyph name={done?'check':'send'} color={done?p.good:p.muted} size={20}/>
       </Pressable>;
      })}
     </View>
     <View style={{gap:8}}>
      <View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center'}}><Copy muted style={{fontSize:12}}>{count} of 3 links opened</Copy><Copy muted style={{fontSize:12}}>{Math.round(count/3*100)}%</Copy></View>
      <View style={{height:5,borderRadius:999,backgroundColor:p.raised,overflow:'hidden'}}><View style={{height:5,borderRadius:999,backgroundColor:p.accent,width:(count/3*100+'%') as `${number}%`}}/></View>
      <Pressable accessibilityRole="button" accessibilityState={{disabled:busy||!canContinueVerification(state)}} disabled={busy||!canContinueVerification(state)} onPress={()=>{tap();complete();}} style={({pressed})=>({minHeight:52,marginTop:10,borderRadius:999,alignItems:'center',justifyContent:'center',backgroundColor:canContinueVerification(state)?p.accent:p.raised,opacity:busy||pressed ? .7 : 1})}>
       <Copy style={{fontWeight:'600',color:canContinueVerification(state)?p.onAccent:p.muted}}>{busy?'Please wait…':'Continue'}</Copy>
      </Pressable>
     </View>
    </>
    {error?<View style={{gap:8}}><ErrorText text={error}/><Action title="Refresh progress" disabled={busy} onPress={()=>void refresh()}/></View>:null}
   </View>
  </ScrollView>
 </SafeAreaView>;
}
