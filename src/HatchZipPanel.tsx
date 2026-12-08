import React,{useEffect,useRef,useState} from 'react';
import {Pressable,ScrollView,TextInput,View} from 'react-native';
import {Action,Copy,Divider,Glyph,Row,Surface,useUI,ScreenContext} from './Design';
import {Chip} from './ToolCommon';
import {sizeText} from './ToolsModel';
import {INTERNAL,activeJob,parentPath} from './FileManagerModel';
import type {FileJob,FileListing} from './FileManagerModel';
import {archiveName,defaultDestination,isHatchArchive,requiredSpace,safeSelection,withinInternal} from './HatchZipModel';
import type {ArchiveInspection,ArchiveOperation,ArchivePlan,ArchiveRecovery} from './HatchZipModel';

type Props={currentPath:string;source:string;connected:boolean;busy:boolean;jobs:FileJob[];recent:string[];onRecent:(path:string)=>void;onJob:(job:FileJob)=>void;onTransfer:()=>void;request:<T>(op:string,args?:object)=>Promise<T>;run:<T>(work:()=>Promise<T>,done?:(v:T)=>void)=>Promise<void>};
export function HatchZipPanel({currentPath,source,connected,busy,jobs,recent,onRecent,onJob,onTransfer,request,run}:Props){
 const {p,showDialog}=useUI();
 const [status,setStatus]=useState<{available:boolean;smartEnabled:boolean}|null>(null);
 const [path,setPath]=useState(source),[output,setOutput]=useState(source?defaultDestination(source):''),[password,setPassword]=useState('');
 const [pickMode,setPickMode]=useState<'archive'|'destination'>('archive');
 const [pick,setPick]=useState<FileListing|null>(null),[details,setDetails]=useState<ArchiveInspection|null>(null),[plan,setPlan]=useState<ArchivePlan|null>(null);
 const [smart,setSmart]=useState(false);
 const [selected,setSelected]=useState<string[]>([]),[recoveries,setRecoveries]=useState<ArchiveRecovery[]>([]);
 const [task,setTask]=useState<{id:string;operation:ArchiveOperation;path:string}|null>(null),[message,setMessage]=useState('');
 const [showRecovery,setShowRecovery]=useState(false),[showAdvanced,setShowAdvanced]=useState(false),[showPassword,setShowPassword]=useState(false),[recoveryPassword,setRecoveryPassword]=useState('');
 const job=task?jobs.find(j=>j.id===task.id):undefined;
 const autoResult=useRef(''),autoPlan=useRef(''),loadAttempt=useRef(false);
 const working=jobs.some(j=>j.kind==='hatch'&&activeJob(j));
 const disabled=!connected||busy||working||status?.available!==true;
 function load(){void run(async()=>({status:await request<{available:boolean;smartEnabled:boolean}>('file.hatch.status'),records:await request<ArchiveRecovery[]>('file.hatch.recoveries')}),v=>{setStatus(v.status);setRecoveries(v.records);});}
 useEffect(()=>{if(!connected){loadAttempt.current=false;setStatus(null);return;}if(!status&&!busy&&!working&&!loadAttempt.current){loadAttempt.current=true;load();}},[connected,status,busy,working]);
 function choose(value:string){setPath(value);setOutput(defaultDestination(value));setDetails(null);setPlan(null);setSelected([]);setPassword('');setPick(null);setTask(null);setMessage('');setSmart(false);setShowPassword(false);autoPlan.current='';}
 useEffect(()=>{if(source&&source!==path)choose(source);},[source]);
 function browse(dir:string,more=false){
  void run(()=>request<FileListing>('file.list',{path:dir,offset:more?pick?.next??0:0}),v=>setPick(more&&pick?{...v,rows:[...new Map([...pick.rows,...v.rows].map(r=>[r.path,r])).values()]}:v));
 }
 function start(operation:ArchiveOperation,extra:object={},usePath=path){
  if(disabled||!withinInternal(usePath)||usePath===INTERNAL)return;
  setMessage('');
  const args={kind:'hatch',sources:[usePath],operation,output,password,selected:operation==='plan'||operation==='extract'?selected:[],...extra};
  void run(()=>request<FileJob>('file.enqueue',args),j=>{onJob(j);setTask({id:j.id,operation,path:usePath});if(operation==='extract'||operation==='resume')onTransfer();});
 }
 function readResult(){
  if(!task||!job||job.state!=='completed')return;
  const t=task;
  void run(()=>request<unknown>('file.result',{id:t.id}),raw=>{
   if(t.operation==='inspect'){
    const v=raw as ArchiveInspection;setDetails(v);setPath(t.path);onRecent(t.path);
   }else if(t.operation==='plan'){setPlan(raw as ArchivePlan);setSmart(false);onRecent(t.path);}
   else setMessage((raw as {message?:string}).message||'Completed');
   setTask(null);
  });
 }
 useEffect(()=>{if(task&&job?.state==='completed'&&!busy&&autoResult.current!==task.id){autoResult.current=task.id;readResult();}},[task?.id,job?.state,busy]);
 const planKey=JSON.stringify([path,output,selected,password]);
 function planNow(){autoPlan.current=planKey;setPlan(null);setSmart(false);start('plan');}
 useEffect(()=>{
  if(!disabled&&!task&&!pick&&path&&withinInternal(path)&&withinInternal(output)&&output!==INTERNAL&&autoPlan.current!==planKey){planNow();}
 },[disabled,task,pick,planKey,path,output]);
 function changeOutput(v:string,automatic=true){setOutput(v);setPlan(null);setTask(null);setSmart(false);autoPlan.current=automatic?'':JSON.stringify([path,v,selected,password]);}
 function openPicker(mode:'archive'|'destination'){setPickMode(mode);const dir=mode==='destination'&&withinInternal(parentPath(output))?parentPath(output):withinInternal(currentPath)?currentPath:INTERNAL;browse(dir);}
 function chooseDestination(){if(!pick)return;changeOutput(pick.path+'/'+archiveName(path)+'-extracted');setPick(null);}
 function confirmExtract(){if(!plan||(smart?!plan.smartEnabled||!plan.smartFits||selected.length>0:!plan.fits))return;showDialog(smart?'Consume original archive?':'Extract archive?',smart?'Smart Extract permanently consumes verified portions of the archive. Do not edit the source or output during extraction or recovery. Full undo is not available.':'The original archive will be kept.',[{text:'Cancel',style:'cancel'},{text:smart?'Smart Extract':'Extract',style:smart?'destructive':'default',onPress:()=>start('extract',{smart,consent:smart})}]);}
 function resume(r:ArchiveRecovery){showDialog('Resume extraction?','QTools will validate the recovery journal and original archive before continuing.',[{text:'Cancel',style:'cancel'},{text:'Resume',onPress:()=>start('resume',{recoveryId:r.id,output:r.output,password:recoveryPassword},r.archive)}]);}
 return <ScrollView style={{flex:1}} keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:10,paddingBottom:12}}>
  <ScreenContext icon="archive">Inspect an archive, check available storage and choose an extraction method.</ScreenContext><Surface><Row title="HatchZip" subtitle="Archive workspace" icon="archive"/><Action title="Open archive" primary disabled={disabled} icon="folder" onPress={()=>openPicker('archive')}/>
   <View style={{flexDirection:'row',gap:8}}><Chip title="Recovery" onPress={()=>{setShowRecovery(!showRecovery);if(!showRecovery)load();}}/></View>
   {status?.available===false?<Copy muted>Engine unavailable. Update QTools and restart Domain.</Copy>:!status&&!busy?<Action title="Retry" onPress={load}/>:null}
  </Surface>
  {showRecovery?<Surface><Copy style={{fontWeight:'600'}}>Interrupted extractions</Copy>{recoveries.some(r=>r.keep)?<Chip title={showAdvanced?'Hide password':'Recovery password'} onPress={()=>setShowAdvanced(!showAdvanced)}/>:null}{recoveries.length?recoveries.map(r=><View key={r.id}><Row title={archiveName(r.archive)} subtitle={r.keep?"Original archive kept":"Smart Extract · source partly consumed"} icon="archive"/><Action title="Resume" disabled={disabled} onPress={()=>resume(r)}/></View>):<Copy muted>No recoveries found.</Copy>}{showAdvanced?<Copy muted style={{fontSize:12}}>Recovery validates the remaining archive and journal before continuing.</Copy>:null}{recoveries.some(r=>r.keep)&&showAdvanced?<TextInput value={recoveryPassword} editable={!busy&&!working} secureTextEntry autoCapitalize="none" autoCorrect={false} onChangeText={setRecoveryPassword} placeholder="Password (if needed)" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.raised,borderRadius:12,padding:12}}/>:null}</Surface>:null}
  {pick?<Surface><Row title={pickMode==='archive'?"Choose archive":"Choose destination"} subtitle={pick.path}/>{pickMode==='destination'?<Action title="Use this folder" primary disabled={busy} onPress={chooseDestination}/>:null}<View style={{flexDirection:'row',gap:8}}>{pick.path!==INTERNAL?<Chip title="Parent" onPress={()=>browse(parentPath(pick.path))}/>:null}<Chip title="Close" onPress={()=>setPick(null)}/></View>{pick.rows.filter(r=>r.kind==='folder'||pickMode==='archive'&&r.kind==='file'&&r.readable&&isHatchArchive(r.name)).map(r=><Row key={r.path} title={r.name} icon={r.kind==='folder'?'folder':'archive'} subtitle={r.kind==='file'?sizeText(r.bytes):undefined} onPress={()=>r.kind==='folder'?browse(r.path):choose(r.path)}/>)}{pick.next>=0?<Action title="More" disabled={busy} onPress={()=>browse(pick.path,true)}/>:null}</Surface>:null}
  {!path&&recent.length?<Surface><Copy style={{fontWeight:'600'}}>Recent archives</Copy>{recent.map(r=><Row key={r} title={archiveName(r)} icon="archive" disabled={disabled} onPress={()=>choose(r)}/>)}</Surface>:null}
  {path?<Surface><Row title={archiveName(path)} subtitle={details?details.format:undefined} icon="archive"/>
   {(details?.encrypted||showAdvanced||showPassword||job?.state==='failed'&&/password|encrypt/i.test(job.message))?<TextInput value={password} editable={!busy&&!working} secureTextEntry autoCapitalize="none" autoCorrect={false} onChangeText={v=>{setShowPassword(true);setPassword(v);setPlan(null);setTask(null);setSmart(false);autoPlan.current=JSON.stringify([path,output,selected,v]);}} placeholder="Password (if needed)" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.raised,borderRadius:12,padding:12}}/>:null}
   <View style={{flexDirection:'row',gap:8}}><Chip title="Browse contents" onPress={()=>start('inspect')}/><Chip title="Test archive" onPress={()=>start('test')}/><Chip title="Close" onPress={()=>{if(!busy&&!working)choose('');}}/></View>
  </Surface>:null}
  {job?<Surface><Row title={job.operation==='plan'?'Storage analysis':job.operation==='inspect'?'Archive contents':job.operation==='test'?'Archive test':'Archive'} subtitle={job.state==='failed'?job.message:job.state==='completed'?'Ready':job.state} icon="archive"/>
   {activeJob(job)?<Action title="Stop" onPress={()=>void run(()=>request<FileJob>('file.control',{id:job.id,action:'cancel'}),onJob)}/>:job.state==='completed'?<Action title="View result" disabled={busy} onPress={readResult}/>:null}
  </Surface>:null}
  {message?<Copy>{message}</Copy>:null}
  {details?<Surface><Row title={sizeText(details.archiveSize)+' → '+sizeText(details.totalSize)} subtitle={details.entries+' entries'}/>
   <Row title="Archive contents" subtitle={details.dir||'/'} tail={<Chip title={selected.length?selected.length+' selected':'Select'} onPress={()=>{if(disabled)return;setSelected([]);setPlan(null);setTask(null);setSmart(false);}}/>}/>
   {details.dir?<Chip title="Parent" onPress={()=>start('inspect',{dir:details.dir.includes('/')?details.dir.substring(0,details.dir.lastIndexOf('/')):''})}/>:null}
   {details.rows.map(r=><View key={r.path} style={{flexDirection:'row',alignItems:'center',gap:8}}><Pressable accessibilityRole="checkbox" accessibilityState={{checked:selected.includes(r.path)}} disabled={disabled} onPress={()=>{setSelected(v=>safeSelection(v,r.path));setPlan(null);setTask(null);setSmart(false);}} style={{padding:9}}><Copy style={{color:p.accent}}>{selected.includes(r.path)?'☑':'☐'}</Copy></Pressable><View style={{flex:1}}><Row title={r.name} subtitle={r.dir?r.files+' files':sizeText(r.size)} icon={r.dir?'folder':'file'} onPress={r.dir?()=>start('inspect',{dir:r.path}):undefined}/></View></View>)}
   {details.next>=0?<Action title="Next page" disabled={disabled} onPress={()=>start('inspect',{dir:details.dir,offset:details.next})}/>:null}
  </Surface>:null}
  {path?<Surface><Row title="Extract to" subtitle={output.replace(INTERNAL+"/","Internal storage / ")} icon="folder" disabled={disabled} onPress={()=>openPicker('destination')}/>{!plan?<Action title={working?"Analyzing…":"Analyze storage"} disabled={disabled||!withinInternal(output)||output===INTERNAL} onPress={planNow}/>:null}
   {plan?<><Row title="Normal Extract" subtitle={sizeText(requiredSpace(plan))+" required · "+(plan.fits?"Fits":"Not enough space")} icon="archive" onPress={()=>setSmart(false)} tail={<Copy>{smart?"○":"●"}</Copy>}/><Row title="Smart Extract" subtitle={plan.smartEnabled?sizeText(requiredSpace(plan,true))+" required · "+(plan.smartFits?"Fits":"Not enough space"):"Unavailable for this archive or storage"} icon="storage" disabled={!plan.smartEnabled||!!selected.length} onPress={()=>{if(plan.smartEnabled&&!selected.length)setSmart(true);}} tail={<View style={{gap:4,alignItems:'flex-end'}}><Copy style={{fontSize:12,fontWeight:'600',color:p.warning}}>Experimental</Copy><Copy>{smart?"●":"○"}</Copy></View>}/>{smart?<Copy muted>Smart Extract consumes the original archive.</Copy>:null}<Action title={smart?"Smart Extract":selected.length?"Extract selected":"Extract"} primary disabled={disabled||(smart?!plan.smartEnabled||!plan.smartFits||!!selected.length:!plan.fits)} onPress={confirmExtract}/></>:null}
   <Chip title={showAdvanced?'Hide advanced options':'Advanced options'} onPress={()=>setShowAdvanced(!showAdvanced)}/>
   {showAdvanced?<><TextInput value={output} editable={!busy&&!working} onChangeText={v=>changeOutput(v,false)} placeholder="New output folder" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.raised,borderRadius:12,padding:12}}/><Copy muted>2 GiB reserve. Smart Extract supports compatible single-volume unencrypted ZIP files. Other supported archives use Normal Extract. RAR is not bundled.</Copy>{plan?.smartReason?<Copy muted>{plan.smartReason}</Copy>:null}</>:null}
  </Surface>:null}
 </ScrollView>;
}
