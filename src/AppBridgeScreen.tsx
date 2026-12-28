import React,{useEffect,useRef,useState} from 'react';
import {NativeModules} from 'react-native';
import {Action,Copy,Divider,Row,Surface,useUI} from './Design';

type Candidate={packageName:string;label:string;state:string};
type Inspection={mode:'discovery_only';ownerProfile:boolean;managerInstalled:boolean;total:number;truncated:boolean;apps:Candidate[]};
type Session={packageName:string;id?:string;pid?:number;state:'awaiting_attach'|'attached'|'pending'|'allowed'};
type Status={active:boolean;mode:string;sessions:Session[]};

const states:Record<string,string>={
 candidate:'Compatible manifest · Not authorized',unsupported_profile:'Unsupported profile',disabled_app:'App disabled',
 ambiguous_uid:'Shared or unverified UID',missing_api_permission:'Missing API declaration',
 missing_provider:'Missing client provider',invalid_provider:'Provider configuration unsupported',
};
export function AppBridgeScreen({domainState}:{domainState:string}){
 const {p,showDialog}=useUI();
 const [report,setReport]=useState<Inspection|null>(null),[status,setStatus]=useState<Status|null>(null);
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const live=useRef(true), pending=useRef(false);
 useEffect(()=>{live.current=true;return()=>{live.current=false;};},[]);
 const run=async(action:string,value='')=>{
  if(pending.current)return;
  pending.current=true;setBusy(true);setError('');setNotice('');
  try{
   const module=NativeModules.QToolsAppBridge;
   if(action==='inspect'){
    const next:Inspection=JSON.parse(await module.inspect());
    if(next.mode!=='discovery_only'||!Array.isArray(next.apps))throw Error('Invalid inspection result');
    if(live.current)setReport(next);
   }else{
    const result=await module.control(action,value);
    const next:Status=JSON.parse(action==='status'?result:await module.control('status',''));
    if(!Array.isArray(next.sessions))throw Error('Invalid Bridge status');
    if(live.current){setStatus(next);if(action!=='status')setNotice(result);}
   }
  }catch(e){
   if(live.current)setError(e instanceof Error?e.message:'Bridge request failed');
   if(action!=='inspect'&&action!=='status'){
    try{
     const latest:Status=JSON.parse(await NativeModules.QToolsAppBridge.control('status',''));
     if(live.current)setStatus(Array.isArray(latest.sessions)?latest:null);
    }catch{if(live.current)setStatus(null);}
   }else if(action==='status'&&live.current)setStatus(null);
  }
  finally{pending.current=false;if(live.current)setBusy(false);}
 };
 const confirm=(id:string,pkg:string)=>showDialog('Allow diagnostic access?',pkg+' can run the fixed shell diagnostics id and getprop ro.build.version.sdk. Access ends when its client disconnects or Bridge stops.',[{text:'Cancel',style:'cancel'},{text:'Allow',onPress:()=>void run('allow',id)}]);
 const domainReady=domainState==='Connected · Restricted test';
 return <>
  <Surface style={{gap:10}}>
   <Row title="App Bridge" icon="shield" iconColor={p.accent} subtitle="Experimental · Restricted API v13"/>
   <Row title="Domain" tail={<Copy muted>{domainState}</Copy>}/>
   <Row title="Bridge" tail={<Copy muted>{status?status.active?'Active':'Inactive':'Not checked'}</Copy>}/>
   <Copy muted>Test Binder delivery, client permission requests and two fixed shell diagnostics. Arbitrary commands, raw Binder forwarding and UserService are not supported.</Copy>
   <Action primary title="Start Bridge" disabled={busy||!domainReady||status?.active===true||report?.managerInstalled===true} onPress={()=>void run('start')}/>
   <Action title="Stop Bridge" disabled={busy||!domainReady} onPress={()=>void run('stop')}/>
   <Action title="Refresh bridge status" disabled={busy||!domainReady} onPress={()=>void run('status')}/>
   <Action title={busy?'Working…':'Inspect installed apps'} disabled={busy} onPress={()=>void run('inspect')}/>
   {error?<Copy style={{color:p.danger}}>{error}</Copy>:null}
   {notice?<Copy muted>{notice}</Copy>:null}
  </Surface>
  {report?<Surface style={{gap:8}}>
   <Row title="Shizuku manager" tail={<Copy muted>{report.managerInstalled?'Installed · Bridge blocked':'Not detected'}</Copy>}/>
   <Row title="Owner profile" tail={<Copy muted>{report.ownerProfile?'Yes':'Unsupported'}</Copy>}/>
   <Copy muted>{report.total} potential client{report.total===1?'':'s'}{report.truncated?' · Showing first 200':''}.</Copy>
   {report.apps.map(app=><React.Fragment key={app.packageName}><Divider/><Row title={app.label} subtitle={app.packageName}/><Copy muted>{states[app.state]||'Unverified'}</Copy>
   {app.state==='candidate'?<Action title="Deliver test Binder" disabled={busy||status?.active!==true} onPress={()=>void run('connect',app.packageName)}/>:null}</React.Fragment>)}
  </Surface>:null}
  {status?.active?<Surface style={{gap:8}}>
   <Row title="Client sessions" subtitle="Open the client, request permission, then refresh here"/>
   {status.sessions.length===0?<Copy muted>No delivered clients yet.</Copy>:null}
   {status.sessions.map(s=><React.Fragment key={s.id||s.packageName}><Divider/><Row title={s.packageName} subtitle={s.state==='pending'?'Permission requested':s.state==='allowed'?'Diagnostic access allowed':s.state==='attached'?'Attached · Waiting for request':'Waiting for successful Binder attach'}/>
   {s.state==='pending'&&s.id?<><Action primary title="Allow" disabled={busy} onPress={()=>confirm(s.id!,s.packageName)}/><Action title="Deny" disabled={busy} onPress={()=>void run('deny',s.id!)}/></>:null}
   {s.state==='allowed'&&s.id?<Action title="Revoke" disabled={busy} onPress={()=>void run('deny',s.id!)}/>:null}</React.Fragment>)}
  </Surface>:null}
 </>;
}
