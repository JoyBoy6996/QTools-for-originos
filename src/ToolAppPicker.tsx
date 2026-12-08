import React,{useMemo,useState} from 'react';
import {FlatList,Modal,Pressable,View} from 'react-native';
import {SafeAreaView} from 'react-native-safe-area-context';
import {Action,Copy,Divider,useUI} from './Design';
import {GameIcon} from './GameIcon';
import {ToolInput} from './ToolCommon';
export type PickApp={packageName:string;label:string};
export function ToolAppPicker({visible,apps,onClose,onPick,title='Select application'}:{visible:boolean;apps:PickApp[];onClose:()=>void;onPick:(app:PickApp)=>void;title?:string}){
 const {p,tap,reduce}=useUI();const [query,setQuery]=useState('');
 const list=useMemo(()=>apps.filter(a=>(a.label+' '+a.packageName).toLowerCase().includes(query.trim().toLowerCase())),[apps,query]);
 function close(){setQuery('');onClose();}
 return <Modal visible={visible} animationType={reduce?'none':'slide'} onRequestClose={close}><SafeAreaView style={{flex:1,backgroundColor:p.bg,padding:20,gap:16}}>
  <Copy style={{fontSize:22,fontWeight:'600'}}>{title}</Copy><Copy muted style={{fontSize:13}}>Search by name or package</Copy><ToolInput value={query} onChangeText={setQuery} placeholder="Search name or package"/>
  <FlatList data={list} keyExtractor={a=>a.packageName} keyboardShouldPersistTaps="handled" ItemSeparatorComponent={Divider} ListEmptyComponent={<Copy muted>No matching applications.</Copy>}
   renderItem={({item})=><Pressable accessibilityRole="button" onPress={()=>{tap();setQuery('');onPick(item);}} style={{flexDirection:'row',alignItems:'center',minHeight:64,gap:12,paddingVertical:8}}><GameIcon pkg={item.packageName} label={item.label} size={42}/><View style={{flex:1,gap:3}}><Copy style={{fontWeight:'600'}}>{item.label}</Copy><Copy muted style={{fontSize:12}}>{item.packageName}</Copy></View></Pressable>}/>
  <Action title="Cancel" onPress={close}/>
 </SafeAreaView></Modal>;
}
