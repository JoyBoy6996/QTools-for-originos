import React,{useCallback} from 'react';
import {NativeModules,Pressable,ScrollView,View} from 'react-native';
import {TextInput} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Glyph,Surface,useUI} from './Design';
import {useQ} from './Controller';
export const tools=NativeModules.QToolsUtilities;
export const bridge=NativeModules.QTools;
export const errorText=(e:unknown)=>e instanceof Error?e.message:String(e);
export function useToolVisible(tab:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(tab);},[setTab,tab]));}
export async function ensureFolder():Promise<boolean>{let folder=await bridge.getReportFolder();if(!folder)folder=await bridge.chooseReportFolder();return Boolean(folder);}
export function ToolConnection({uid,onRefresh,daemon=false,checking=false,shizukuOnly=false,reason,detail}:{uid?:number;onRefresh:()=>void;daemon?:boolean;checking?:boolean;shizukuOnly?:boolean;reason?:string;detail?:string}){
 const q=useQ(),{p}=useUI();if(daemon)return <Surface style={{padding:9,gap:5}}><Copy style={{color:uid===2000?p.good:p.muted,fontSize:13}}>{uid===2000?'Domain connected':checking?'Checking Domain…':reason==='busy'?'Domain busy':reason==='timeout'?'Domain connection timed out':reason==='reactivate'?'Domain needs reactivation':reason==='authentication'?'Domain authentication failed':reason==='unknown'||detail?'Domain status unverified':'Start Domain in Access'}</Copy>{uid!==2000&&detail?<Copy muted style={{fontSize:12}}>{detail}</Copy>:null}{uid!==2000&&!checking?<Action title="Retry connection" onPress={onRefresh}/>:null}</Surface>;return <Surface style={{padding:9,gap:5,borderRadius:14}}><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:uid===2000?p.good:p.muted}}/><Copy style={{fontSize:13,color:uid===2000?p.good:p.muted,flex:1}}>{uid===2000?'Shizuku connected':checking?'Checking Shizuku connection…':q.connection?.authorized?'Checking shell access':'Shizuku authorization required'}</Copy></View>{uid!==2000&&!checking?<Action title={q.connection?.authorized?'Retry connection':'Connect Shizuku'} disabled={q.connectionBusy} onPress={()=>{if(q.connection?.authorized)onRefresh();else void q.requestConnection('shizuku');}}/>:null}{shizukuOnly?<Copy muted style={{fontSize:12}}>ADB Shell uses Shizuku independently of the selected provider. {q.connection?.connected===false?'Start Shizuku and return here.':''}</Copy>:null}</Surface>;
}
export function ToolInput({value,onChangeText,placeholder,multiline=false,pill=false}:{value:string;onChangeText:(v:string)=>void;placeholder:string;multiline?:boolean;pill?:boolean}){
 const {p}=useUI();return <TextInput value={value} onChangeText={onChangeText} placeholder={placeholder} placeholderTextColor={p.muted} accessibilityLabel={placeholder} multiline={multiline} autoCapitalize="none" autoCorrect={false} style={{color:p.ink,backgroundColor:p.raised,borderRadius:pill&&!multiline?999:10,padding:12,minHeight:48,maxHeight:150,textAlignVertical:multiline?'top':'center'}}/>;
}
export function Chip({title,active,onPress,disabled=false,fill=false}:{title:string;active?:boolean;onPress:()=>void;disabled?:boolean;fill?:boolean}){
 const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityState={{selected:!!active,disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({flex:fill?1:undefined,paddingHorizontal:12,paddingVertical:8,minHeight:48,justifyContent:'center',alignItems:'center',borderRadius:999,borderWidth:1,borderColor:active?p.accent:p.line,backgroundColor:active?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1})}><Copy style={{fontSize:13,fontWeight:'600',textAlign:'center',color:active?p.onAccent:p.ink}}>{title}</Copy></Pressable>;
}
/** Center short groups; scroll longer groups without wrapping or clipping their first item. */
export function PillRow({children}:{children:React.ReactNode}){
 return <ScrollView horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={{flexGrow:1,justifyContent:'center',alignItems:'center',gap:8}}>{children}</ScrollView>;
}

export function ToolIcon({icon,label,onPress,disabled=false,danger=false}:{icon:string;label:string;onPress:()=>void;disabled?:boolean;danger?:boolean}){
 const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={{width:48,height:48,alignItems:'center',justifyContent:'center',borderRadius:999,backgroundColor:p.raised,opacity:disabled ? .45 : 1}}><Glyph name={icon} size={20} color={danger?p.danger:p.ink}/></Pressable>;
}
