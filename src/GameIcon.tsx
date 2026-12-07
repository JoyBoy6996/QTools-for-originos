import React, {useEffect, useState} from 'react';
import {useUI} from './Design';
import {Image, NativeModules, Text, View, StyleSheet} from 'react-native';

const cache = new Map<string, string>();
export function GameIcon({pkg, label, size=46}: {pkg: string; label: string; size?: number}) {
  const {p}=useUI();
  const [uri, setUri] = useState<string | undefined>(cache.get(pkg));
  useEffect(() => {
    let alive = true;
    setUri(cache.get(pkg));
    if (!cache.has(pkg) && NativeModules.QTools) {
      NativeModules.QTools.appIcon(pkg).then((value: string) => {
        if (cache.size >= 100) cache.delete(cache.keys().next().value!);
        cache.set(pkg, value);
        if (alive) setUri(value);
      }).catch(() => {});
    }
    return () => {alive = false;};
  }, [pkg]);
  return uri ? <Image source={{uri}} style={[s.icon,{width:size,height:size,borderRadius:size/4,backgroundColor:p.raised}]} accessibilityLabel={label} /> :
    <View style={[s.icon, s.placeholder,{width:size,height:size,borderRadius:size/4,backgroundColor:p.raised}]}><Text style={[s.initial,{color:p.accent,fontSize:size*.48}]}>{label.slice(0, 1).toUpperCase()}</Text></View>;
}
const s = StyleSheet.create({
  icon: {width: 46, height: 46, borderRadius: 12, backgroundColor: '#1e2937'},
  placeholder: {alignItems: 'center', justifyContent: 'center'},
  initial: {fontSize: 22, color: '#a9e8ce', fontWeight: '700'},
});
