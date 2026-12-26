import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,Image,NativeModules,View} from 'react-native';
import {TextInput} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import {visiblePolling} from './VisiblePolling';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {Chip,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker} from './ToolAppPicker';
import type {PickApp} from './ToolAppPicker';
import {sizeText} from './ToolsModel';
import {validAsset,valueError,versionDisplay} from './ApkEditorModel';
import {reportText} from './ApkCompatibilityModel';
import type {CompatibilityReport} from './ApkCompatibilityModel';
import type {Browser,FileRow,ResourceRow,XmlRow} from './ApkEditorModel';
import {baseModule,canMerge,moduleTitle} from './ApkSetModel';
import type {ApkSet,ModuleInfo,SetProject} from './ApkSetModel';
const native=NativeModules.QToolsApkSet as {
 projects():Promise<string>;status():Promise<string>;cancel():void;openProject(id:string):Promise<string>;deleteProject(id:string):Promise<boolean>;
 importFiles():Promise<string|null>;importArchive():Promise<string|null>;installedApps():Promise<string>;importInstalled(pkg:string):Promise<string>;
 analyzeRename(id:string,name:string):Promise<string>;analyzeMerge(id:string):Promise<string>;edit(id:string,raw:string):Promise<string>;editFile(id:string,index:number,kind:string,path:string):Promise<string|null>;undo(id:string,redo:boolean):Promise<string>;
 moduleInfo(id:string,index:number):Promise<string>;browse(id:string,index:number,kind:Browser,path:string,q:string,offset:number):Promise<string>;
 previewImage(id:string,index:number,path:string):Promise<string>;extract(id:string,index:number,path:string):Promise<boolean|null>;selectKey():Promise<boolean|null>;clearKey():void;
 build(id:string,merge:boolean,custom:boolean,password:string,alias:string):Promise<string>;exportOutput(id:string,merge:boolean):Promise<boolean|null>;
 exportExtras(id:string):Promise<boolean|null>;share(id:string):Promise<boolean>;install(id:string):Promise<string>;continueInstall(requestId:string):Promise<boolean>;cancelInstall(requestId:string):Promise<string>;
};
const installer=NativeModules.QToolsUtilities as {installationStatus():Promise<string>;continueInstall():Promise<boolean>;cancelInstall():Promise<string>;installerSettings():Promise<unknown>};
type Tab='Common'|'Permissions'|'Manifest'|'Resources'|'Files'|'Signing';
type Draft={name:string;kind:string;value:string;op:Record<string,unknown>};
type Install={id:string;state:string;message:string;package:string};
const tabs:Tab[]=['Common','Permissions','Manifest','Resources','Files','Signing'];
export function ApkSetEditorPage(){
 useToolVisible('ApkSetEditor');const {p,showDialog}=useUI();
 const [projects,setProjects]=useState<SetProject[]>([]),[project,setProject]=useState<ApkSet|null>(null),[index,setIndex]=useState(-1),[info,setInfo]=useState<ModuleInfo|null>(null),[tab,setTab]=useState<Tab>('Common');
 const [busy,setBusy]=useState(false),[stage,setStage]=useState(''),[error,setError]=useState(''),[notice,setNotice]=useState(''),[apps,setApps]=useState<PickApp[]>([]),[picker,setPicker]=useState(false);
 const [draft,setDraft]=useState<Draft|null>(null),[permission,setPermission]=useState(''),[rows,setRows]=useState<(FileRow|ResourceRow|XmlRow)[]>([]),[more,setMore]=useState(false),[offset,setOffset]=useState(0),[query,setQuery]=useState(''),[file,setFile]=useState('AndroidManifest.xml'),[asset,setAsset]=useState('assets/');
 const [preview,setPreview]=useState<{path:string;uri:string}|null>(null);
 const [merge,setMerge]=useState(false),[custom,setCustom]=useState(false),[selectedKey,setSelectedKey]=useState(false),[password,setPassword]=useState(''),[alias,setAlias]=useState(''),[install,setInstall]=useState<Install|null>(null);
 const running=useRef(false),focused=useRef(false),mounted=useRef(true),epoch=useRef(0),installId=useRef<string|null>(null);
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;native.cancel();native.clearKey();};},[]);
 const execute=useCallback(async<T,>(work:()=>Promise<T>,apply:(v:T)=>void)=>{
  if(running.current||!focused.current)return;
  running.current=true;const token=epoch.current;setBusy(true);setError('');setNotice('');
  try{const v=await work();if(mounted.current&&focused.current&&token===epoch.current)apply(v);}
  catch(e){if(mounted.current&&focused.current&&token===epoch.current)setError(errorText(e));}
  finally{running.current=false;if(mounted.current){setBusy(false);setStage('');}}
 },[]);
 const reload=useCallback(()=>void execute(()=>native.projects(),s=>setProjects(JSON.parse(s) as SetProject[])),[execute]);
 useFocusEffect(useCallback(()=>{focused.current=true;reload();return()=>{focused.current=false;epoch.current++;native.cancel();native.clearKey();setPassword('');setSelectedKey(false);setPreview(null);};},[reload]));
 useFocusEffect(useCallback(()=>{if(!busy)return;let live=true;const loop=visiblePolling(async()=>{const s=await native.status();if(live&&AppState.currentState==='active')setStage(s);},350,AppState.currentState==='active');const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));return()=>{live=false;loop.dispose();sub.remove();};},[busy]));
 useFocusEffect(useCallback(()=>{if(!installId.current||!install||!['submitted','confirmation'].includes(install.state))return;let live=true;
  const loop=visiblePolling(async()=>{const s=JSON.parse(await installer.installationStatus()) as Install;if(live&&AppState.currentState==='active'&&s.id===installId.current)setInstall(s);},1000,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));return()=>{live=false;loop.dispose();sub.remove();};},[install?.id,install?.state]));
 function clearBrowser(){setPreview(null);setRows([]);setMore(false);setOffset(0);setDraft(null);setQuery('');setFile('AndroidManifest.xml');}
 function accept(raw:string|null,initial=false){
  if(raw===null)return;const s=JSON.parse(raw) as ApkSet;setProject(s);clearBrowser();
  if(initial){setIndex(baseModule(s.parts));setTab('Common');setMerge(false);setInstall(null);installId.current=null;setInfo(s);}
  else{setInfo(index===baseModule(s.parts)?s:null);}
 }
 function home(){if(running.current)return;setProject(null);setInfo(null);setDraft(null);setPassword('');setAlias('');setSelectedKey(false);setCustom(false);setInstall(null);installId.current=null;native.clearKey();reload();}
 function selectModule(i:number){if(!project||running.current)return;setIndex(i);clearBrowser();setInfo(i===baseModule(project.parts)?project:null);}
 function edit(op:Record<string,unknown>){if(project)void execute(()=>native.edit(project.id,JSON.stringify({...op,module:op.module??index})),s=>accept(s));}
 function editFile(kind:string,path='',module=index){if(project)void execute(()=>native.editFile(project.id,module,kind,path),s=>accept(s));}
 function saveDraft(){if(!draft||valueError(draft.kind,draft.value))return;
  const op={...draft.op,value:draft.value};
  if(draft.kind==='package'&&project){
   void execute(()=>native.analyzeRename(project.id,draft.value),raw=>{
    const r=JSON.parse(raw) as CompatibilityReport;
    showDialog(r.title,reportText(r),r.status==='blocked'?[{text:'Close'}]:[{text:'Cancel',style:'cancel'},{text:'Apply rename',onPress:()=>edit({...op,consent:true})}]);
   });
  }
  else if(draft.op.kind==='attribute'&&file==='AndroidManifest.xml')showDialog('Change manifest attribute?','This can change component behavior and security.',[{text:'Cancel',style:'cancel'},{text:'Apply',onPress:()=>edit(op)}]);
  else edit(op);
 }
 const input=(v:string,change:(s:string)=>void,hint:string,max=4096,secure=false,multi=false)=><TextInput value={v} onChangeText={change} placeholder={hint} placeholderTextColor={p.muted} maxLength={max} secureTextEntry={secure} multiline={multi} editable={!busy} autoCapitalize="none" autoCorrect={false} style={{backgroundColor:p.raised,color:p.ink,padding:12,borderRadius:12,minHeight:44,maxHeight:180}}/>;
 const status=<>{busy?<Surface><Loading text={stage||'Working…'}/><Action title="Cancel at next safe checkpoint" onPress={()=>native.cancel()}/></Surface>:null}<ErrorText text={error}/>{notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}</>;
 if(!project)return <PageScroll>
  <ScreenContext icon="package">Import complete APK sets, edit modules or merge compatible splits. No root, Shizuku or Domain required.</ScreenContext>
  <Action title="Open APKS / XAPK / APKM" primary icon="download" disabled={busy} onPress={()=>void execute(()=>native.importArchive(),s=>accept(s,true))}/>
  <Action title="Select multiple APK files" icon="package" disabled={busy} onPress={()=>void execute(()=>native.importFiles(),s=>accept(s,true))}/>
  <Action title="Installed split applications" disabled={busy} onPress={()=>void execute(()=>native.installedApps(),raw=>{setApps(JSON.parse(raw) as PickApp[]);setPicker(true);})}/>
  {status}<Section>Split projects</Section><Action title="Refresh projects" disabled={busy} onPress={reload}/>
  {projects.map(item=><Surface key={item.id}><Row title={item.label} subtitle={item.packageName+' · '+item.modules+' APKs · '+sizeText(item.bytes)} icon="package" disabled={busy} onPress={()=>void execute(()=>native.openProject(item.id),s=>accept(s,true))}/><Action title="Delete project" disabled={busy} onPress={()=>showDialog('Delete split project?','Only QTools private copies and edits will be removed.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>void execute(()=>native.deleteProject(item.id),()=>setProjects(old=>old.filter(x=>x.id!==item.id)))}])}/></Surface>)}
  {!projects.length?<Copy muted>No split projects yet.</Copy>:null}
  <Copy muted>Plain ZIP containers only; encrypted containers and incomplete or inconsistent sets are rejected. Up to 128 parts, 2.15 GB total, 1.07 GB per APK (subject to storage and parser limits).</Copy>
  <ToolAppPicker visible={picker} apps={apps} title="Choose split application" onClose={()=>setPicker(false)} onPick={a=>{setPicker(false);void execute(()=>native.importInstalled(a.packageName),s=>accept(s,true));}}/>
 </PageScroll>;
 const base=baseModule(project.parts),active=project.parts.find(x=>x.index===index);
 const browser:Browser|null=tab==='Resources'?'resources':tab==='Manifest'?'xml':tab==='Files'?(file==='AndroidManifest.xml'?'files':'xml'):null;
 function browse(next:number){if(!project||!browser)return;void execute(()=>native.browse(project.id,index,browser,file,query,next),raw=>{const x=JSON.parse(raw);setRows(x.rows);setMore(x.more);setOffset(next);});}
 function build(){if(!project||draft)return;showDialog(merge?'Merge and sign APK?':'Build and sign entire APK set?',merge?'Compatible feature and configuration splits may be merged after strict checks. The result is device-specific and may not run.':'Every module will be signed with the same key. An existing app signed with a different key generally cannot be updated.',[{text:'Cancel',style:'cancel'},{text:'Build',onPress:()=>{const secret=password;setPassword('');void execute(()=>native.build(project.id,merge,custom,secret,alias),raw=>{accept(raw);setNotice('Build and verification completed.');});}}]);}
 const fields:[string,string,string][]=[['Application name','label',project.label],['Application ID (experimental)','package',project.packageName],['Version name','versionName',project.versionName??''],['Version code (all modules)','versionCode',versionDisplay(project.versionCode,project.versionCodeMajor)]];
 return <PageScroll>
  <ScreenContext icon="package">Review the selected module and its dependencies before building the set.</ScreenContext><Surface><Row title={project.label} subtitle={project.packageName+' · '+project.parts.length+' APKs · '+sizeText(project.bytes)} icon="package"/><Copy muted>{project.cursor} / {project.history} edits</Copy>
   {project.warnings.map(w=><Copy muted key={w} style={{fontSize:12}}>{w}</Copy>)}
   {project.ignored>0?<Copy muted>{project.ignored} non-APK / non-OBB container entries ignored (e.g. metadata).</Copy>:null}
   {project.extras.length>0?<Action title={'Export '+project.extras.length+' OBB expansion files separately'} disabled={busy} onPress={()=>void execute(()=>native.exportExtras(project.id),v=>{if(v)setNotice('Expansion files saved.');})}/>:null}
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Undo" disabled={busy||project.cursor===0} onPress={()=>void execute(()=>native.undo(project.id,false),s=>accept(s))}/></View><View style={{flex:1}}><Action title="Redo" disabled={busy||project.cursor===project.history} onPress={()=>void execute(()=>native.undo(project.id,true),s=>accept(s))}/></View></View>
   <Action title="Refresh workspace" disabled={busy} onPress={()=>void execute(()=>native.openProject(project.id),s=>accept(s))}/><Action title="All split projects" disabled={busy} onPress={home}/>
  </Surface>
  <Section>APK modules · {project.parts.length}</Section><Surface>{project.parts.map(part=><Row key={part.index} title={moduleTitle(part)+(part.index===index?' · selected':'')} subtitle={part.role+' · '+sizeText(part.bytes)+(part.configFor?' · '+part.configFor:'')+(part.depends.length?' · requires '+part.depends.join(', '):'')} disabled={busy} onPress={()=>selectModule(part.index)}/>)}</Surface>
  <Copy muted>Active module: {active?moduleTitle(active):'None'}</Copy>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{tabs.map(t=><Chip key={t} title={t} active={tab===t} onPress={()=>{if(!running.current){setTab(t);clearBrowser();}}}/>)}</View>
  {status}
  {draft?<Surface><Copy style={{fontWeight:'600'}}>{draft.name}</Copy>{input(draft.value,value=>setDraft(old=>old?{...old,value}:null),'New value',4096,false,true)}<ErrorText text={valueError(draft.kind,draft.value)}/><Action title={draft.kind==='package'?'Analyze rename':'Apply edit'} primary disabled={busy||!!valueError(draft.kind,draft.value)} onPress={saveDraft}/><Action title="Cancel edit" disabled={busy} onPress={()=>setDraft(null)}/></Surface>:null}
  {tab==='Common'?<Surface><Copy muted>Common edits affect the base APK; package name and version code changes are coordinated across all modules.</Copy>{fields.map(([name,kind,value])=><Row key={kind} title={name} subtitle={value||'Not set'} disabled={busy} onPress={()=>setDraft({name,kind,value,op:{kind,module:base}})}/>)}<Action title="Replace base launcher icon (PNG)" disabled={busy} onPress={()=>editFile('icon','',base)}/></Surface>:null}
  {tab==='Permissions'?<Surface><Action title="Read selected module permissions" disabled={busy} onPress={()=>void execute(()=>native.moduleInfo(project.id,index),s=>setInfo(JSON.parse(s) as ModuleInfo))}/>{input(permission,setPermission,'android.permission.…',255)}<Action title="Add declared permission" disabled={busy||!permission.trim()} onPress={()=>edit({kind:'permissionAdd',value:permission.trim()})}/>{info?.permissions.map(name=><Row key={name} title={name} disabled={busy} onPress={()=>showDialog('Remove permission?',name,[{text:'Cancel',style:'cancel'},{text:'Remove',onPress:()=>edit({kind:'permissionRemove',value:name})}])}/>)}</Surface>:null}
  {browser?<Surface>
   {tab==='Manifest'?<Copy muted>Existing supported scalar attributes; split identity and dependency metadata remain protected.</Copy>:null}
   {tab==='Resources'?<Copy muted>Plain strings and scalar colors in the selected module.</Copy>:null}
   {tab==='Files'&&file!=='AndroidManifest.xml'?<><Row title={file}/><Action title="Back to module files" disabled={busy} onPress={clearBrowser}/></>:null}
   {input(query,v=>{setQuery(v);setRows([]);setMore(false);setOffset(0);setDraft(null);},'Search',120)}
   <Action title="Load / refresh" disabled={busy} onPress={()=>browse(0)}/>
   {preview?<Surface><Copy>{preview.path}</Copy><Image source={{uri:preview.uri}} resizeMode="contain" style={{width:'100%',height:200}}/><Action title="Close preview" onPress={()=>setPreview(null)}/></Surface>:null}
   {browser==='files'?<><Divider/>{input(asset,setAsset,'assets/example.txt',512)}<Action title="Add asset" disabled={busy||!validAsset(asset)} onPress={()=>editFile('add',asset)}/></>:null}
   {rows.map((row,i)=>{
    if('path'in row)return <View key={row.path} style={{gap:7,paddingVertical:8}}><Copy style={{fontWeight:'600'}}>{row.path}</Copy><Copy muted>{sizeText(row.bytes)}</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>
     {row.xml?<Chip title="XML" onPress={()=>{if(!busy){clearBrowser();setFile(row.path);}}}/>:null}
     {row.image||row.asset&&/\.(png|jpe?g|webp)$/i.test(row.path)?<Chip title="Preview" onPress={()=>{if(!busy)void execute(()=>native.previewImage(project.id,index,row.path),uri=>setPreview({path:row.path,uri}));}}/>:null}
     {row.asset||row.image?<Chip title="Replace" onPress={()=>{if(!busy)editFile('replace',row.path);}}/>:null}
     {row.asset?<Chip title="Delete" onPress={()=>{if(!busy)showDialog('Delete asset?',row.path,[{text:'Cancel',style:'cancel'},{text:'Delete',onPress:()=>edit({kind:'delete',path:row.path})}]);}}/>:null}
     {!row.path.endsWith('/')?<Chip title="Extract" onPress={()=>{if(!busy)void execute(()=>native.extract(project.id,index,row.path),v=>{if(v)setNotice('Entry saved.');});}}/>:null}
    </View><Divider/></View>;
    if('config'in row)return <Row key={row.id+':'+row.config+':'+i} title={row.name} subtitle={row.config+' · '+row.value} disabled={busy} onPress={()=>setDraft({name:row.name,kind:row.kind,value:row.value,op:{kind:'resource',id:row.id,config:row.config,module:index}})}/>;
    return <Row key={row.node+':'+row.index} title={row.tag+' / '+row.name} subtitle={row.value+(row.editable?'':' · Read only')} disabled={busy||!row.editable} onPress={row.editable?()=>setDraft({name:row.name,kind:row.kind.startsWith('COLOR_')?'color':row.kind,value:row.value,op:{kind:'attribute',file,node:row.node,index:row.index,name:row.name,module:index}}):undefined}/>;
   })}
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Previous" disabled={busy||offset===0} onPress={()=>browse(Math.max(0,offset-100))}/></View><View style={{flex:1}}><Action title="Next" disabled={busy||!more} onPress={()=>browse(offset+100)}/></View></View>
  </Surface>:null}
  {tab==='Signing'?<Surface><Chip title="QTools local key" active={!custom} onPress={()=>{if(!busy){setCustom(false);setPassword('');}}}/><Chip title="Custom PKCS#12" active={custom} onPress={()=>{if(!busy)setCustom(true);}}/>{custom?<><Action title={selectedKey?'Change keystore':'Select keystore'} disabled={busy} onPress={()=>void execute(()=>native.selectKey(),v=>{if(v)setSelectedKey(true);})}/>{input(password,setPassword,'Keystore password',1024,true)}{input(alias,setAlias,'Alias (optional)',256)}</>:<Copy muted>Every APK uses the same local Android Keystore key.</Copy>}</Surface>:null}
  <Surface><Copy style={{fontWeight:'600'}}>Output format</Copy><Chip title="Preserve split structure" active={!merge} onPress={()=>{if(!busy)setMerge(false);}}/><Chip title="AntiSplit · merge to APK" active={merge} onPress={()=>{if(!busy&&canMerge(project.parts))setMerge(true);}}/>
   <Copy muted>{canMerge(project.parts)?'Merge is experimental. Use compatibility analysis to test the current edited set.':'Merge requires at least two APKs. Preserve split structure.'}</Copy>
   <Action title="Analyze AntiSplit compatibility" disabled={busy||!!draft||!canMerge(project.parts)} onPress={()=>void execute(()=>native.analyzeMerge(project.id),raw=>{const r=JSON.parse(raw) as CompatibilityReport;showDialog(r.title,reportText(r),[{text:'Close'}]);})}/>
   {project.changes.map((c,i)=><Copy muted key={i}>{i+1}. {c}</Copy>)}
   <Action primary title={merge?'Merge & sign APK':'Build & sign all APKs'} disabled={busy||!!draft||custom&&!selectedKey} onPress={build}/>
   {project.output?<><Copy style={{color:p.good}}>Verified {project.output.merge?'merged APK':project.output.files.length+' APKs'} for this revision</Copy><Copy muted style={{fontSize:12}}>SHA-256 certificate: {project.output.certificate}</Copy>
    <Action title={project.output.merge?'Save merged APK':'Save APK set (.apks ZIP)'} disabled={busy} onPress={()=>void execute(()=>native.exportOutput(project.id,project.output!.merge),v=>{if(v)setNotice('Output saved.');})}/>
    <Action title="Share verified output" disabled={busy} onPress={()=>void execute(()=>native.share(project.id),()=>{})}/>
    <Action title="Install verified output" disabled={busy||!!install&&['submitted','confirmation'].includes(install.state)} onPress={()=>showDialog('Install edited APKs?','Android will ask for confirmation. QTools will not remove or bypass the existing app signature.',[{text:'Cancel',style:'cancel'},{text:'Install',onPress:()=>void execute(()=>native.install(project.id),raw=>{const s=JSON.parse(raw) as Install;installId.current=s.id;setInstall(s);})}])}/>
    <Action title="Installation permission settings" disabled={busy} onPress={()=>void execute(()=>installer.installerSettings(),()=>{})}/>
   </>:null}
   {install?<Surface><Copy>{install.message}</Copy>{install.state==='confirmation'?<Action title="Open Android installer" primary disabled={busy} onPress={()=>void execute(()=>native.continueInstall(install.id),()=>{})}/>:null}{['submitted','confirmation'].includes(install.state)?<Action title="Cancel installation" disabled={busy} onPress={()=>void execute(()=>native.cancelInstall(install.id),raw=>setInstall(JSON.parse(raw) as Install))}/>:null}</Surface>:null}
  </Surface>
  <Copy muted style={{fontSize:12}}>BETA · Missing on-demand features may not be detectable. OBB files are never installed automatically. APK signature validation is not runtime validation.</Copy>
 </PageScroll>;
}
