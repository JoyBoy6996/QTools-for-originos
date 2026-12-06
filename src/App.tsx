import React, {useState} from 'react';
import {NativeModules, SafeAreaView, ScrollView, Text, Pressable, StyleSheet} from 'react-native';
const native = NativeModules.QStats;
export default function App() {
 const [output,setOutput]=useState('Ready');
 const [busy,setBusy]=useState(false);
 async function run(action: string) {
 setBusy(true);
 try { if (!native) throw new Error('Native bridge unavailable'); setOutput(String(await native[action]())); }
 catch(e) {setOutput(String(e));} finally {setBusy(false);}
 }
 return <SafeAreaView style={s.root}><ScrollView contentContainerStyle={s.content}>
 <Text style={s.title}>QStats</Text><Text style={s.sub}>OriginOS · Phase 1 diagnostics</Text>
 { [['Check Shizuku','status'],['Grant permission','authorize'],['List rendering layers','layers']].map(([label,action])=><Pressable key={action} disabled={busy} style={s.button} onPress={()=>run(action)}><Text style={s.label}>{label}</Text></Pressable>)}
 <Text selectable style={s.output}>{busy?'Working…':output}</Text></ScrollView></SafeAreaView>;
}
const s=StyleSheet.create({root:{flex:1,backgroundColor:'#101318'},content:{padding:24,gap:16},title:{fontSize:36,fontWeight:'700',color:'#fff'},sub:{color:'#a5b0c0'},button:{padding:16,backgroundColor:'#253449',borderRadius:12},label:{color:'#fff',fontWeight:'600'},output:{color:'#a9e8ce',fontFamily:'monospace',fontSize:12}});
