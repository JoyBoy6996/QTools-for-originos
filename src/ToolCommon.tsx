import React,{useCallback} from 'react';
import {NativeModules,Pressable,TextInput,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Glyph,Surface,useUI} from './Design';
import {useQ} from './Controller';
export const tools=NativeModules.QToolsUtilities;
export const bridge=NativeModules.QTools;
export const errorText=(e:unknown)=>e instanceof Error?e.message:String(e);
export function useToolVisible(tab:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(tab);},[setTab,tab]));}
export async function ensureFolder():Promise<boolean>{let folder=await bridge.getReportFolder();if(!folder)folder=await bridge.chooseReportFolder();return Boolean(folder);}
export function ToolConnection({uid,onRefresh,daemon=false,checking=false,shizukuOnly=false}:{uid?:number;onRefresh:()=>void;daemon?:boolean;checking?:boolean;shizukuOnly?:boolean}){
 const q=useQ(),{p}=useUI();if(daemon)return <Surface style={{padding:9,gap:5}}><Copy style={{color:uid===2000?p.good:p.muted,fontSize:13}}>{uid===2000?'QTools Daemon · UID 2000':checking?'QTools Daemon · Checking connection…':'QTools Daemon · Activate in Settings'}</Copy>{uid!==2000?<Action title="Retry connection" onPress={onRefresh}/>:null}</Surface>;return <Surface style={{padding:9,gap:5,borderRadius:14}}><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:uid===2000?p.good:p.muted}}/><Copy style={{fontSize:13,color:uid===2000?p.good:p.muted,flex:1}}>{uid===2000?'Shizuku connected':checking?'Checking Shizuku connection…':q.connection?.authorized?'Checking shell access':'Shizuku authorization required'}</Copy>{uid===2000?<Copy muted style={{fontSize:11}}>UID 2000 · Shell</Copy>:null}</View>{uid!==2000?<Action title={q.connection?.authorized?'Retry connection':'Connect Shizuku'} disabled={q.connectionBusy} onPress={()=>{if(q.connection?.authorized)onRefresh();else void q.requestConnection('shizuku');}}/>:null}{shizukuOnly?<Copy muted style={{fontSize:11}}>ADB Shell uses Shizuku independently of the selected provider. {q.connection?.connected===false?'Start Shizuku and return here.':''}</Copy>:null}</Surface>;
}
export function ToolInput({value,onChangeText,placeholder,multiline=false}:{value:string;onChangeText:(v:string)=>void;placeholder:string;multiline?:boolean}){
 const {p}=useUI();return <TextInput value={value} onChangeText={onChangeText} placeholder={placeholder} placeholderTextColor={p.muted} accessibilityLabel={placeholder} multiline={multiline} autoCapitalize="none" autoCorrect={false} style={{color:p.ink,backgroundColor:p.raised,borderRadius:14,padding:10,minHeight:44,maxHeight:150,textAlignVertical:multiline?'top':'center'}}/>;
}
export function Chip({title,active,onPress}:{title:string;active?:boolean;onPress:()=>void}){
 const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityState={{selected:!!active}} onPress={()=>{tap();onPress();}} style={{paddingHorizontal:10,paddingVertical:7,minHeight:44,justifyContent:'center',borderRadius:22,backgroundColor:active?p.accent:p.raised}}><Copy style={{fontSize:12,fontWeight:'600',color:active?p.onAccent:p.ink}}>{title}</Copy></Pressable>;
}

export function ToolIcon({icon,label,onPress,disabled=false,danger=false}:{icon:string;label:string;onPress:()=>void;disabled?:boolean;danger?:boolean}){
 const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={{width:44,height:44,alignItems:'center',justifyContent:'center',borderRadius:14,backgroundColor:p.raised,opacity:disabled ? .45 : 1}}><Glyph name={icon} size={20} color={danger?p.danger:p.ink}/></Pressable>;
}
