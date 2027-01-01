import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,Share,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Loading,ScreenContext,Section,Surface} from './Design';
import {PageScroll} from './HistoryScreen';
import {errorText,useToolVisible} from './ToolCommon';

type LabResult = {
 status:string; detail:string; version?:string; compatibility?:string; apkSha256?:string;
 binding?:string; descriptor?:string; activePackage?:string; artwork?:string;
 artworkAuthority?:string; artworkProvider?:string; artworkAccess?:string; artworkDimensions?:string; artworkMime?:string;
 bigCover?:string; immersiveCover?:string; mediaMetadata?:string; sourceConsistency?:string;
 playState?:string; position?:string; duration?:string; optionalErrors?:string;
};
const native=NativeModules.QToolsOriginPlayerLab;
const labels:ReadonlyArray<[keyof LabResult,string]>=[
 ['status','Result'],['detail','Details'],['version','Origin Player version'],
 ['compatibility','Compatibility'],['apkSha256','APK SHA-256'],['binding','Service binding'],
 ['descriptor','Binder interface'],['activePackage','Active music package'],['artwork','Artwork source'],
 ['artworkAuthority','Artwork authority'],['artworkProvider','Artwork provider'],['artworkAccess','Artwork access'],
 ['artworkDimensions','Artwork dimensions'],['artworkMime','Artwork image format'],
 ['bigCover','Big cover setting'],['immersiveCover','Immersive cover setting'],
 ['mediaMetadata','Media session metadata'],['sourceConsistency','Source consistency'],
 ['playState','Playback state (raw)'],['position','Position (raw ms)'],['duration','Duration (raw ms)'],
 ['optionalErrors','Optional query errors'],
];
export function OriginPlayerLabPage(){
 useToolVisible('OriginPlayerLab');
 const [busy,setBusy]=useState(false),[result,setResult]=useState<LabResult|null>(null),[error,setError]=useState('');
 const focused=useRef(false),running=useRef(false),epoch=useRef(0);
 const cancel=useCallback(()=>{
  epoch.current++;running.current=false;
  try{native?.cancel();}catch{}
  setBusy(false);
 },[]);
 useFocusEffect(useCallback(()=>{
  focused.current=true;setBusy(false);
  const subscription=AppState.addEventListener('change',state=>{if(state!=='active'&&running.current)cancel();});
  return()=>{
   focused.current=false;epoch.current++;running.current=false;
   try{native?.cancel();}catch{}
   subscription.remove();
  };
 },[cancel]));
 const run=async()=>{
  if(running.current||!focused.current||AppState.currentState!=='active')return;
  if(!native){setError('Origin Player Lab native module unavailable.');return;}
  const id=++epoch.current;running.current=true;setBusy(true);setError('');setResult(null);
  try{
   const response:LabResult=await native.inspect();
   if(focused.current&&epoch.current===id)setResult(response);
  }catch(e){if(focused.current&&epoch.current===id)setError(errorText(e));}
  finally{if(focused.current&&epoch.current===id){running.current=false;setBusy(false);}}
 };
 const share=async()=>{
  if(!result)return;
  try{
   await Share.share({message:['QTools — Origin Player Lab',...labels.filter(([key])=>result[key]!=null).map(([key,label])=>label+': '+result[key])].join('\n')});
  }catch(e){if(focused.current)setError(errorText(e));}
 };
 return <PageScroll>
  <ScreenContext icon="code">Read-only compatibility research for Vivo Origin Player. No root or Access Domain required.</ScreenContext>
  <Surface>
   <Copy style={{fontWeight:'600'}}>Test active playback</Copy>
   <Copy muted>Play a song and show Origin Player on the lock screen once. Return here while playback continues, then run the test.</Copy>
   <Copy muted>Only the exact audited 17.0.12.0 APK is supported. The lab checks artwork headers and available metadata without changing playback, artwork, package identity or settings.</Copy>
   <Action title={busy?'Testing…':'Run test'} primary disabled={busy} onPress={()=>{void run();}}/>
   {busy?<><Loading text="Checking Origin Player…"/><Action title="Cancel" onPress={cancel}/></>:null}
   <ErrorText text={error}/>
  </Surface>
  {result?<><Section>Test result</Section><Surface>
   {labels.filter(([key])=>result[key]!=null).map(([key,label],index)=><View key={key} style={{gap:5}}>
    {index>0?<Divider/>:null}
    <Copy muted style={{fontSize:13}}>{label}</Copy><Copy>{result[key]}</Copy>
   </View>)}
   <Action title="Share result" onPress={()=>{void share();}}/>
  </Surface></>:null}
  <Copy muted>Artwork pixels and URI paths are not shared. Results stay in this screen unless you choose to share them. Immersive artwork is not unlocked by this test.</Copy>
 </PageScroll>;
}
