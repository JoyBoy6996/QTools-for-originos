import React, {useEffect, useState} from 'react';
import {useUI} from './Design';
import {Image,NativeModules,View,StyleSheet} from 'react-native';
import {Text} from './Fonts';

const cache=new Map<string,string>();
const pending=new Map<string,Promise<string>>();
const MAX_CACHE_CHARS=2_000_000;
let chars=0;
function cached(pkg:string){const value=cache.get(pkg);if(value!==undefined){cache.delete(pkg);cache.set(pkg,value);}return value;}
function requestIcon(pkg:string):Promise<string>{
 const hit=cached(pkg);if(hit!==undefined)return Promise.resolve(hit);
 const existing=pending.get(pkg);if(existing)return existing;
 const task=Promise.resolve().then(()=>NativeModules.QTools.appIcon(pkg) as Promise<string>).then(value=>{
  if(typeof value==='string'&&value.length<=MAX_CACHE_CHARS){
   while(cache.size&&(cache.size>=100||chars+value.length>MAX_CACHE_CHARS)){const key=cache.keys().next().value!;chars-=cache.get(key)!.length;cache.delete(key);}
   cache.set(pkg,value);chars+=value.length;
  }
  return value;
 }).finally(()=>pending.delete(pkg));
 pending.set(pkg,task);return task;
}
export function GameIcon({pkg, label, size=46}: {pkg: string; label: string; size?: number}) {
  const {p}=useUI();
  const [uri, setUri] = useState<string | undefined>(cache.get(pkg));
  useEffect(() => {
    let alive = true;
    const hit=cached(pkg);setUri(hit);
    if(hit===undefined&&NativeModules.QTools)void requestIcon(pkg).then(value=>{if(alive)setUri(value);}).catch(()=>{});
    return () => {alive = false;};
  }, [pkg]);
  return uri ? <Image source={{uri}} style={[s.icon,{width:size,height:size,borderRadius:size/4,backgroundColor:p.raised}]} accessibilityLabel={label} /> :
    <View style={[s.icon, s.placeholder,{width:size,height:size,borderRadius:size/4,backgroundColor:p.raised}]}><Text style={[s.initial,{color:p.accent,fontSize:size*.48}]}>{label.slice(0, 1).toUpperCase()}</Text></View>;
}
const s = StyleSheet.create({
  icon: {width: 46, height: 46, borderRadius: 12},
  placeholder: {alignItems: 'center', justifyContent: 'center'},
  initial: {fontSize: 22, fontWeight: '600'},
});
