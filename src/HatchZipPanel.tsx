import React,{useEffect,useRef,useState} from 'react';
import {Pressable,ScrollView,TextInput,View} from 'react-native';
import {Action,Copy,Divider,Glyph,Row,Surface,useUI} from './Design';
import {Chip,ToolInput} from './ToolCommon';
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
 const [pick,setPick]=useState<FileListing|null>(null),[details,setDetails]=useState<ArchiveInspection|null>(null),[plan,setPlan]=useState<ArchivePlan|null>(null);
 const [smart,setSmart]=useState(false);
 const [selected,setSelected]=useState<string[]>([]),[recoveries,setRecoveries]=useState<ArchiveRecovery[]>([]);
 const [task,setTask]=useState<{id:string;operation:ArchiveOperation;path:string}|null>(null),[message,setMessage]=useState('');
 const [showRecovery,setShowRecovery]=useState(false),[showAdvanced,setShowAdvanced]=useState(false);
 const job=task?jobs.find(j=>j.id===task.id):undefined;
 const autoResult=useRef('');
 const working=jobs.some(j=>j.kind==='hatch'&&activeJob(j));
 const disabled=!connected||busy||working||status?.available!==true;
 function load(){void run(async()=>({status:await request<{available:boolean;smartEnabled:boolean}>('file.hatch.status'),records:await request<ArchiveRecovery[]>('file.hatch.recoveries')}),v=>{setStatus(v.status);setRecoveries(v.records);});}
 useEffect(()=>{if(connected)load();},[connected]);
 function choose(value:string){setPath(value);setOutput(defaultDestination(value));setDetails(null);setPlan(null);setSelected([]);setPassword('');setPick(null);setTask(null);setMessage('');setSmart(false);}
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
    const v=raw as ArchiveInspection;setDetails(v);setPath(t.path);setOutput(v.output);setPlan(null);onRecent(t.path);
   }else if(t.operation==='plan'){setPlan(raw as ArchivePlan);setSmart(false);}
   else setMessage((raw as {message?:string}).message||'Completed');
   setTask(null);
  });
 }
 useEffect(()=>{if(task&&job?.state==='completed'&&!busy&&autoResult.current!==task.id){autoResult.current=task.id;readResult();}},[task?.id,job?.state,busy]);
 function planNow(){setPlan(null);setSmart(false);start('plan');}
 function changeOutput(v:string){setOutput(v);setPlan(null);setTask(null);setSmart(false);}
 function confirmExtract(){if(!plan||(smart?!plan.smartEnabled||!plan.smartFits||selected.length>0:!plan.fits))return;showDialog(smart?'Consume original archive?':'Extract archive?',smart?'Smart Extract permanently consumes verified portions of the archive. Do not edit the source or output during extraction or recovery. Full undo is not available.':'The original archive will be kept.',[{text:'Cancel',style:'cancel'},{text:smart?'Smart Extract':'Extract',style:smart?'destructive':'default',onPress:()=>start('extract',{smart,consent:smart})}]);}
 function resume(r:ArchiveRecovery){showDialog('Resume extraction?','QTools will validate the recovery journal and original archive before continuing.',[{text:'Cancel',style:'cancel'},{text:'Resume',onPress:()=>start('resume',{recoveryId:r.id,output:r.output},r.archive)}]);}
 return <ScrollView style={{flex:1}} keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:10,paddingBottom:12}}>
  <Surface><Row title="HatchZip" subtitle="Extract archives with the Rust engine." icon="archive"/><Action title="Open archive" primary disabled={disabled} icon="folder" onPress={()=>browse(withinInternal(currentPath)?currentPath:INTERNAL)}/>
   <View style={{flexDirection:'row',gap:8}}><Chip title="Recovery" onPress={()=>{setShowRecovery(!showRecovery);load();}}/><Chip title="Refresh" onPress={load}/></View>
   {status?.available===false?<Copy muted>Engine unavailable. Install an ARM64 build and reactivate the daemon.</Copy>:null}
  </Surface>
  {showRecovery?<Surface><Copy style={{fontWeight:'700'}}>Interrupted extractions</Copy>{recoveries.length?recoveries.map(r=><View key={r.id}><Row title={archiveName(r.archive)} subtitle={r.keep?"Original archive kept":"Smart Extract · source partly consumed"} icon="archive"/><Action title="Resume" disabled={disabled} onPress={()=>resume(r)}/></View>):<Copy muted>No recoveries found.</Copy>}<Copy muted style={{fontSize:12}}>If recovery validation fails, the source and partial output remain untouched for review.</Copy></Surface>:null}
  {pick?<Surface><Row title="Choose archive" subtitle={pick.path}/><View style={{flexDirection:'row',gap:8}}>{pick.path!==INTERNAL?<Chip title="Parent" onPress={()=>browse(parentPath(pick.path))}/>:null}<Chip title="Close" onPress={()=>setPick(null)}/></View>{pick.rows.filter(r=>r.kind==='folder'||r.kind==='file'&&r.readable&&isHatchArchive(r.name)).map(r=><Row key={r.path} title={r.name} icon={r.kind==='folder'?'folder':'archive'} subtitle={r.kind==='file'?sizeText(r.bytes):undefined} onPress={()=>r.kind==='folder'?browse(r.path):choose(r.path)}/>)}{pick.next>=0?<Action title="More" disabled={busy} onPress={()=>browse(pick.path,true)}/>:null}</Surface>:null}
  {!path&&recent.length?<Surface><Copy style={{fontWeight:'700'}}>Recent archives</Copy>{recent.map(r=><Row key={r} title={archiveName(r)} icon="archive" onPress={()=>choose(r)}/>)}</Surface>:null}
  {path?<Surface><Row title={archiveName(path)} subtitle={details?details.format:undefined} icon="archive"/><ToolInput value={path} onChangeText={v=>{setPath(v);setOutput(defaultDestination(v));setDetails(null);setPlan(null);setSelected([]);setTask(null);setSmart(false);}} placeholder="Archive path"/>
   <TextInput value={password} secureTextEntry autoCapitalize="none" autoCorrect={false} onChangeText={v=>{setPassword(v);setPlan(null);setTask(null);setSmart(false);}} placeholder="Password (if needed)" placeholderTextColor={p.muted} style={{color:p.ink,backgroundColor:p.raised,borderRadius:12,padding:12}}/>
   <View style={{flexDirection:'row',gap:8}}><Chip title="Browse contents" onPress={()=>start('inspect')}/><Chip title="Test archive" onPress={()=>start('test')}/><Chip title="Close" onPress={()=>choose('')}/></View>
  </Surface>:null}
  {job?<Surface><Row title={job.operation||task?.operation||'Archive'} subtitle={job.state==='failed'?job.message:job.state} icon="archive"/>
   {activeJob(job)?<Action title="Stop" onPress={()=>void run(()=>request<FileJob>('file.control',{id:job.id,action:'cancel'}),onJob)}/>:job.state==='completed'?<Action title="View result" disabled={busy} onPress={readResult}/>:null}
  </Surface>:null}
  {message?<Copy>{message}</Copy>:null}
  {details?<Surface><Row title={sizeText(details.archiveSize)+' → '+sizeText(details.totalSize)} subtitle={details.entries+' entries'}/>
   <Row title="Archive contents" subtitle={details.dir||'/'} tail={<Chip title={selected.length?selected.length+' selected':'Select'} onPress={()=>{setSelected([]);setPlan(null);setTask(null);setSmart(false);}}/>}/>
   {details.dir?<Chip title="Parent" onPress={()=>start('inspect',{dir:details.dir.includes('/')?details.dir.substring(0,details.dir.lastIndexOf('/')):''})}/>:null}
   {details.rows.map(r=><View key={r.path} style={{flexDirection:'row',alignItems:'center',gap:8}}><Pressable accessibilityRole="checkbox" accessibilityState={{checked:selected.includes(r.path)}} onPress={()=>{setSelected(v=>safeSelection(v,r.path));setPlan(null);setTask(null);setSmart(false);}} style={{padding:9}}><Copy style={{color:p.accent}}>{selected.includes(r.path)?'☑':'☐'}</Copy></Pressable><View style={{flex:1}}><Row title={r.name} subtitle={r.dir?r.files+' files':sizeText(r.size)} icon={r.dir?'folder':'file'} onPress={r.dir?()=>start('inspect',{dir:r.path}):undefined}/></View></View>)}
   {details.next>=0?<Action title="Next page" disabled={disabled} onPress={()=>start('inspect',{dir:details.dir,offset:details.next})}/>:null}
  </Surface>:null}
  {path?<Surface><Copy style={{fontWeight:'700'}}>Extract to</Copy><ToolInput value={output} onChangeText={changeOutput} placeholder="New output folder"/><Action title="Analyze storage" disabled={disabled||!withinInternal(output)||output===INTERNAL} onPress={planNow}/>
   {plan?<><Row title="Normal Extract" subtitle={sizeText(requiredSpace(plan))+" required · "+(plan.fits?"Fits":"Not enough space")} icon="archive" onPress={()=>setSmart(false)} tail={<Copy>{smart?"○":"●"}</Copy>}/><Row title="Smart Extract" subtitle={plan.smartEnabled?sizeText(requiredSpace(plan,true))+" required · "+(plan.smartFits?"Fits":"Not enough space"):plan.smartReason||"Not supported"} icon="storage" onPress={()=>{if(plan.smartEnabled&&!selected.length)setSmart(true);}} tail={<Copy>{smart?"●":"○"}</Copy>}/>{smart?<Copy muted>Original archive is consumed. {plan.holePunch?"Hole punching supported.":"Whole-entry reclamation."}</Copy>:null}<Action title={smart?"Smart Extract":selected.length?"Extract selected":"Extract"} primary disabled={disabled||(smart?!plan.smartEnabled||!plan.smartFits||!!selected.length:!plan.fits)} onPress={confirmExtract}/></>:null}
   <Chip title={showAdvanced?'Hide details':'Details'} onPress={()=>setShowAdvanced(!showAdvanced)}/>
   {showAdvanced?<Copy muted>2 GiB reserve. Smart Extract supports compatible single-volume unencrypted ZIP files. Other supported archives use Normal Extract. RAR is not bundled.</Copy>:null}
  </Surface>:null}
 </ScrollView>;
}
