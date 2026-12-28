import React,{useEffect,useRef,useState} from 'react';
import {NativeModules} from 'react-native';
import {Action,Copy,Divider,Row,Surface,useUI} from './Design';

type Candidate={packageName:string;label:string;state:string};
type Inspection={mode:'discovery_only';ownerProfile:boolean;managerInstalled:boolean;total:number;truncated:boolean;apps:Candidate[]};

const states:Record<string,string>={
 candidate:'Candidate · Not authorized',unsupported_profile:'Unsupported profile',disabled_app:'App disabled',
 ambiguous_uid:'Shared or unverified UID',missing_api_permission:'Missing API declaration',
 missing_provider:'Missing client provider',invalid_provider:'Provider configuration unsupported',
};
export function AppBridgeScreen({domainState}:{domainState:string}){
 const {p}=useUI();
 const [report,setReport]=useState<Inspection|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const live=useRef(true), pending=useRef(false);
 useEffect(()=>{live.current=true;return()=>{live.current=false;};},[]);
 const inspect=async()=>{
  if(pending.current)return;
  pending.current=true;setBusy(true);setError('');setReport(null);
  try{
   const next:Inspection=JSON.parse(await NativeModules.QToolsAppBridge.inspect());
   if(next.mode!=='discovery_only'||!Array.isArray(next.apps))throw Error('Invalid inspection result');
   if(live.current)setReport(next);
  }catch(e){if(live.current)setError(e instanceof Error?e.message:'Inspection failed');}
  finally{pending.current=false;if(live.current)setBusy(false);}
 };
 return <>
  <Surface style={{gap:10}}>
   <Row title="Compatibility inspection" icon="shield" iconColor={p.accent} subtitle="Experimental · Read-only"/>
   <Row title="Domain" tail={<Copy muted>{domainState}</Copy>}/>
   <Copy muted>Find apps that declare the Shizuku client API. This build does not deliver privileged Binder access or grant permissions.</Copy>
   <Action primary title={busy?'Inspecting…':'Inspect installed apps'} disabled={busy} onPress={()=>void inspect()}/>
   {error?<Copy style={{color:p.danger}}>{error}</Copy>:null}
  </Surface>
  {report?<Surface style={{gap:8}}>
   <Row title="Shizuku manager" tail={<Copy muted>{report.managerInstalled?'Installed':'Not detected'}</Copy>}/>
   <Row title="Owner profile" tail={<Copy muted>{report.ownerProfile?'Yes':'Unsupported'}</Copy>}/>
   <Copy muted>{report.total} potential client{report.total===1?'':'s'}{report.truncated?' · Showing first 200':''}. Installation does not establish API compatibility.</Copy>
   {report.apps.map(app=><React.Fragment key={app.packageName}><Divider/><Row title={app.label} subtitle={app.packageName}/><Copy muted>{states[app.state]||'Unverified'}</Copy></React.Fragment>)}
  </Surface>:null}
 </>;
}
