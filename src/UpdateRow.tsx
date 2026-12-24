import React,{useCallback,useEffect,useRef,useState} from 'react';
import {Linking,NativeModules} from 'react-native';
import {Copy,Row,useUI} from './Design';
import {cacheTtlMs,findUpdate,parseReleases,releaseApi,trackedDownload,Release} from './UpdateModel';
const cloud=NativeModules.QToolsCloud,bridge=NativeModules.QTools;
type State={status:'idle'|'checking'|'current'|'available'|'empty'|'error';release?:Release};
let inFlight:Promise<State>|null=null;
async function check(force:boolean):Promise<State>{
 if(inFlight)return inFlight;
 inFlight=(async():Promise<State>=>{
  const [installed,code]=await Promise.all([bridge.appVersion(),cloud.appVersionCode()]);
  let releases:Release[]|null=null;
  if(!force)try{
   const cache=JSON.parse(await cloud.getUpdateCache());
   if(cache.installed===installed&&cache.code===code&&Date.now()>=cache.at&&Date.now()-cache.at<cacheTtlMs)releases=cache.releases;
  }catch{}
  if(!Array.isArray(releases)){
   const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),10000);
   try{
    const response=await fetch(releaseApi,{headers:{Accept:'application/vnd.github+json','X-GitHub-Api-Version':'2022-11-28'},signal:controller.signal});
    if(!response.ok)throw Error('GitHub returned '+response.status);
    releases=parseReleases(await response.json());
    await cloud.saveUpdateCache(JSON.stringify({installed,code,at:Date.now(),releases})).catch(()=>{});
   }finally{clearTimeout(timer);}
  }
  const release=findUpdate(releases,installed,code);
  return release?{status:'available',release}:{status:releases.length?'current':'empty'};
 })().finally(()=>{inFlight=null;});
 return inFlight;
}
export function UpdateRow({enabled}:{enabled:boolean}){
 const {p,showDialog}=useUI(),[state,setState]=useState<State>({status:'idle'});
 const alive=useRef(true),busy=useRef(false);
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;};},[]);
 const run=useCallback(async(force:boolean)=>{
  if(busy.current)return;busy.current=true;if(alive.current)setState({status:'checking'});
  try{const next=await check(force);if(alive.current)setState(next);}
  catch{if(alive.current)setState({status:'error'});}
  finally{busy.current=false;}
 },[]);
 useEffect(()=>{if(enabled)void run(false);},[enabled,run]);
 const open=(url:string)=>void Linking.openURL(url).catch(()=>showDialog('Unable to open link','Please open the QTools release page in your browser.'));
 const onPress=()=>{
  if(state.status==='available'&&state.release){
   const r=state.release;
   showDialog('Update available · '+r.tag,(r.notes||'No release notes provided.')+(r.apk?.digest?'\n\nGitHub SHA-256: '+r.apk.digest.slice(7):'')+'\n\nAndroid verifies the signing key during an existing-app update. Download only the official APK.',[
    ...(r.apk?[{text:'Download APK',onPress:()=>open(trackedDownload(r.apk!.id))}]:[]),
    {text:'View on GitHub',onPress:()=>open(r.url)},
    {text:'Check again',onPress:()=>void run(true)},{text:'Later',style:'cancel'}]);
   return;
  }
  void run(true);
 };
 const subtitle=state.status==='available'?'New version: '+state.release?.tag:state.status==='checking'?'Checking GitHub…':state.status==='current'?"You're up to date":state.status==='empty'?'No published compatible releases':state.status==='error'?'Unable to check · tap to retry':'Check GitHub Releases';
 return <Row title="Check for updates" subtitle={subtitle} icon="refresh" disabled={state.status==='checking'} onPress={onPress} tail={state.status==='available'?<Copy style={{color:p.accent,fontSize:12,fontWeight:'600'}}>New</Copy>:null}/>;
}
