import React,{useCallback} from 'react';
import {NativeModules,Pressable,TextInput,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Surface,useUI} from './Design';
import {useQ} from './Controller';
export const tools=NativeModules.QToolsUtilities;
export const bridge=NativeModules.QTools;
export const errorText=(e:unknown)=>e instanceof Error?e.message:String(e);
export function useToolVisible(tab:string){const {setTab}=useQ();useFocusEffect(useCallback(()=>{setTab(tab);},[setTab,tab]));}
export async function ensureFolder():Promise<boolean>{let folder=await bridge.getReportFolder();if(!folder)folder=await bridge.chooseReportFolder();return Boolean(folder);}
export function ToolConnection({uid,onRefresh}:{uid?:number;onRefresh:()=>void}){
 const q=useQ(),{p}=useUI();return <Surface style={{padding:12,gap:6}}><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:uid===2000?p.good:p.muted}}/><Copy style={{fontSize:13,color:uid===2000?p.good:p.muted,flex:1}}>{uid===2000?'Shizuku connected':q.connection?.authorized?'Checking shell access':'Shizuku authorization required'}</Copy>{uid===2000?<Copy muted style={{fontSize:11}}>UID 2000 · Shell</Copy>:null}</View>{uid!==2000?<Action title={q.connection?.authorized?'Retry connection':'Connect Shizuku'} onPress={()=>{if(q.connection?.authorized)onRefresh();else void q.requestConnection('shizuku');}}/>:null}</Surface>;
}
export function ToolInput({value,onChangeText,placeholder,multiline=false}:{value:string;onChangeText:(v:string)=>void;placeholder:string;multiline?:boolean}){
 const {p}=useUI();return <TextInput value={value} onChangeText={onChangeText} placeholder={placeholder} placeholderTextColor={p.muted} accessibilityLabel={placeholder} multiline={multiline} autoCapitalize="none" autoCorrect={false} style={{color:p.ink,backgroundColor:p.raised,borderRadius:14,padding:12,minHeight:48,maxHeight:150,textAlignVertical:multiline?'top':'center'}}/>;
}
export function Chip({title,active,onPress}:{title:string;active?:boolean;onPress:()=>void}){
 const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityState={{selected:!!active}} onPress={()=>{tap();onPress();}} style={{paddingHorizontal:13,paddingVertical:9,minHeight:40,justifyContent:'center',borderRadius:22,backgroundColor:active?p.accent:p.raised}}><Copy style={{fontSize:12,fontWeight:'600',color:active?p.onAccent:p.ink}}>{title}</Copy></Pressable>;
}
