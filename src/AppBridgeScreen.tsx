import React,{useEffect,useRef,useState} from 'react';
import {AppState,NativeModules} from 'react-native';
import {Action,Copy,Divider,Row,Surface,useUI} from './Design';

type Candidate={packageName:string;label:string;state:string;canLaunch?:boolean};
type Inspection={mode:'discovery_only';ownerProfile:boolean;managerInstalled:boolean;total:number;truncated:boolean;apps:Candidate[]};
type Session={packageName:string;id?:string;grantId?:string;pid?:number;state:'awaiting_attach'|'attached'|'pending'|'allowed'|'authorized_disconnected'|'connecting'|'revoked'};
type Status={active:boolean;mode:string;observer?:string;sessions:Session[];events?:{packageName:string;time:number;message:string}[]};

const states:Record<string,string>={
 candidate:'Compatible manifest · Not authorized',unsupported_profile:'Unsupported profile',disabled_app:'App disabled',
 ambiguous_uid:'Shared or unverified UID',missing_api_permission:'Missing API declaration',
 missing_provider:'Missing client provider',invalid_provider:'Provider configuration unsupported',
};
export function AppBridgeScreen({domainState}:{domainState:string}){
 const {p,showDialog}=useUI();
 const [report,setReport]=useState<Inspection|null>(null),[status,setStatus]=useState<Status|null>(null);
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const live=useRef(true), pending=useRef(false), polling=useRef<Promise<void>|null>(null);
 useEffect(()=>{live.current=true;return()=>{live.current=false;};},[]);
 const run=async(action:string,value='')=>{
  if(pending.current)return;
  pending.current=true;setBusy(true);setError('');setNotice('');
  try{
   // Never silently drop a user action while the background refresh is in flight.
   if(polling.current)await polling.current;
   const module=NativeModules.QToolsAppBridge;
   if(action==='inspect'){
    const next:Inspection=JSON.parse(await module.inspect());
    if(next.mode!=='discovery_only'||!Array.isArray(next.apps))throw Error('Invalid inspection result');
    if(live.current)setReport(next);
   }else if(action==='connectOpen'){
    // An explicit launch waits for attachment, instead of racing app startup.
    await module.control('connect',value);
    const deadline=Date.now()+6000;
    let attached=false;
    while(live.current&&Date.now()<deadline){
     const next:Status=JSON.parse(await module.control('status',''));
     if(!next.active||!Array.isArray(next.sessions))throw Error('Bridge stopped');
     if(live.current)setStatus(next);
     attached=next.sessions.some(s=>s.packageName===value&&['attached','pending','allowed'].includes(s.state));
     if(attached)break;
     await new Promise<void>(resolve=>setTimeout(resolve,250));
    }
    if(!live.current)return;
    if(!attached){setNotice('Client has not attached yet. Open it normally; the Bridge will retry.');return;}
    await module.openClient(value);
    if(live.current)setNotice('Client opened after Binder attachment.');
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
 const confirm=(id:string,pkg:string)=>showDialog('Allow shell-level access?',pkg+' can run shell commands and call Android system services as UID 2000. Android still enforces shell permissions, but these apps share the Domain’s shell privilege level. Access remains active for this verified installation until revoked or Bridge stops. Completed changes and detached processes may not be reversible. Only allow apps you trust.',[{text:'Cancel',style:'cancel'},{text:'Allow',onPress:()=>void run('allow',id)}]);
 const domainReady=domainState==='Connected · API v13';
 useEffect(()=>{
  if(!domainReady){setStatus(null);return;}
  let cancelled=false;
  const refresh=()=>{
   if(cancelled||pending.current||polling.current||AppState.currentState!=='active')return;
   const task=(async()=>{
    try{
     const next:Status=JSON.parse(await NativeModules.QToolsAppBridge.control('status',''));
     if(!Array.isArray(next.sessions))throw Error('Invalid Bridge status');
     if(!cancelled&&live.current)setStatus(next);
    }catch{if(!cancelled&&live.current)setStatus(null);}
   })();
   polling.current=task;
   void task.finally(()=>{if(polling.current===task)polling.current=null;});
  };
  const listener=AppState.addEventListener('change',next=>{if(next==='active')refresh();});
  const timer=setInterval(refresh,1500);
  refresh();
  return()=>{cancelled=true;clearInterval(timer);listener.remove();};
 },[domainReady]);
 const liveState=(pkg:string)=>{const entries=status?.sessions.filter(s=>s.packageName===pkg)||[];return entries.some(s=>s.state==='allowed')?'Shell access allowed':entries.some(s=>s.state==='authorized_disconnected')?'Authorized · Disconnected':entries.some(s=>s.state==='pending')?'Permission requested':entries.some(s=>s.state==='attached')?'Attached · Not authorized':entries.some(s=>s.state==='revoked')?'Access revoked':entries.some(s=>s.state==='connecting')?'Connecting…':entries.length?'Waiting for attach':null;};
 return <>
  <Surface style={{gap:10}}>
   <Row title="App Bridge" icon="shield" iconColor={p.accent} subtitle="Experimental · API v13"/>
   <Row title="Domain" tail={<Copy muted>{domainState}</Copy>}/>
   <Row title="Bridge" tail={<Copy muted>{status?status.active?'Active':'Inactive':'Not checked'}</Copy>}/>
   {status?.active?<Row title="Reconnect mode" tail={<Copy muted>{status.observer==='process_start'?'Process events':status.observer==='activity_or_uid'?'Activity / UID events':'Scan fallback'}</Copy>}/>:null}
   <Copy muted>Authorized apps can run shell processes and remote Binder calls. UserService is not supported yet. Grant access only to trusted apps.</Copy>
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
   {report.apps.map(app=><React.Fragment key={app.packageName}><Divider/><Row title={app.label} subtitle={app.packageName}/><Copy muted>{liveState(app.packageName)||states[app.state]||'Unverified'}</Copy>
   {app.state==='candidate'?<Action title={liveState(app.packageName)==='Connecting…'?'Connecting…':app.canLaunch?'Connect & open':'Connect / refresh Binder'} disabled={busy||status?.active!==true||liveState(app.packageName)==='Connecting…'} onPress={()=>void run(app.canLaunch?'connectOpen':'connect',app.packageName)}/>:null}</React.Fragment>)}
  </Surface>:null}
  {status?.active?<Surface style={{gap:8}}>
   <Row title="Client sessions" subtitle="Open the client and request permission. Status updates automatically."/>
   {status.sessions.length===0?<Copy muted>No delivered clients yet.</Copy>:null}
   {status.sessions.map(s=><React.Fragment key={s.id||s.packageName}><Divider/><Row title={s.packageName} subtitle={s.state==='pending'?'Permission requested':s.state==='allowed'?'Shell access allowed':s.state==='authorized_disconnected'?'Authorized · Reconnecting when app runs':s.state==='attached'?'Attached · Waiting for request':s.state==='revoked'?'Access revoked · Automatic reconnect stopped':s.state==='connecting'?'Connecting…':'Waiting for successful Binder attach'}/>
   {s.state==='pending'&&s.id?<><Action primary title="Allow" disabled={busy} onPress={()=>confirm(s.id!,s.packageName)}/><Action title="Deny" disabled={busy} onPress={()=>void run('deny',s.id!)}/></>:null}
   {(s.state==='allowed'||s.state==='authorized_disconnected')&&s.id?<Action title="Revoke" disabled={busy} onPress={()=>void run('deny',s.grantId||s.id!)}/>:null}</React.Fragment>)}
  </Surface>:null}
  {status?.active&&status.events?.length?<Surface style={{gap:8}}><Row title="Bridge activity"/>{status.events.slice(-8).reverse().map((item,i)=><React.Fragment key={item.time+'-'+i}><Divider/><Copy>{item.packageName}</Copy><Copy muted>{new Date(item.time).toLocaleTimeString()} · {item.message}</Copy></React.Fragment>)}</Surface>:null}
 </>;
}
