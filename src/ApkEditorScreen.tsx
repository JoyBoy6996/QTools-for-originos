import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,Image,NativeModules,View} from 'react-native';
import {TextInput} from './Fonts';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
import {visiblePolling} from './VisiblePolling';
import type {NativeStackNavigationProp} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {Chip,errorText,useToolVisible} from './ToolCommon';
import {ToolAppPicker} from './ToolAppPicker';
import type {PickApp} from './ToolAppPicker';
import {sizeText} from './ToolsModel';
import {validAsset,valueError,versionDisplay} from './ApkEditorModel';
import {reportText} from './ApkCompatibilityModel';
import type {CompatibilityReport} from './ApkCompatibilityModel';
import type {Browser,FileRow,Project,ResourceRow,Workspace,XmlRow} from './ApkEditorModel';

const native=NativeModules.QToolsApkEditor as {
 projects():Promise<string>;status():Promise<string>;cancel():void;importApk():Promise<string|null>;installedApps():Promise<string>;importInstalled(pkg:string):Promise<string>;
 openProject(id:string):Promise<string>;deleteProject(id:string):Promise<boolean>;analyzeRename(id:string,name:string):Promise<string>;edit(id:string,raw:string):Promise<string>;editFile(id:string,kind:string,path:string):Promise<string|null>;
 undo(id:string,redo:boolean):Promise<string>;browse(id:string,kind:Browser,path:string,query:string,offset:number):Promise<string>;extract(id:string,path:string):Promise<boolean|null>;
 previewImage(id:string,path:string):Promise<string>;selectKey():Promise<boolean|null>;clearKey():void;build(id:string,custom:boolean,password:string,alias:string):Promise<string>;exportApk(id:string):Promise<boolean|null>;openOutput(id:string,install:boolean):Promise<boolean>;
};
type Tab='Common'|'Permissions'|'Manifest'|'Resources'|'Files'|'Signing';
type Draft={title:string;kind:string;value:string;op:Record<string,unknown>};
type BrowseRow=ResourceRow|FileRow|XmlRow;
const tabs:Tab[]=['Common','Permissions','Manifest','Resources','Files','Signing'];
export function ApkEditorPage(){
 useToolVisible('ApkEditor');const {p,showDialog}=useUI();const nav=useNavigation<NativeStackNavigationProp<Routes>>();
 const [projects,setProjects]=useState<Project[]>([]),[project,setProject]=useState<Workspace|null>(null),[tab,setTab]=useState<Tab>('Common'),[busy,setBusy]=useState(false),[stage,setStage]=useState(''),[error,setError]=useState(''),[notice,setNotice]=useState(''),[apps,setApps]=useState<PickApp[]>([]),[picker,setPicker]=useState(false);
 const [draft,setDraft]=useState<Draft|null>(null),[permission,setPermission]=useState(''),[query,setQuery]=useState(''),[rows,setRows]=useState<BrowseRow[]>([]),[more,setMore]=useState(false),[offset,setOffset]=useState(0),[xmlFile,setXmlFile]=useState('AndroidManifest.xml'),[asset,setAsset]=useState('assets/'),[custom,setCustom]=useState(false),[keySelected,setKeySelected]=useState(false),[password,setPassword]=useState(''),[alias,setAlias]=useState('');
 const running=useRef(false),mounted=useRef(true),focused=useRef(false),revision=useRef(0),focusEpoch=useRef(0);
 const [preview,setPreview]=useState<{path:string;uri:string}|null>(null);
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;native.clearKey();native.cancel();};},[]);
 const execute=useCallback(async<T,>(work:()=>Promise<T>,apply:(v:T)=>void)=>{
  if(running.current||!mounted.current||!focused.current)return;
  const epoch=focusEpoch.current;running.current=true;setBusy(true);setError('');setNotice('');
  try{const result=await work();if(mounted.current&&focused.current&&focusEpoch.current===epoch)apply(result);}
  catch(e){if(mounted.current&&focused.current&&focusEpoch.current===epoch)setError(errorText(e));}
  finally{running.current=false;if(mounted.current){setBusy(false);setStage('');}}
 },[]);
 const reload=useCallback(()=>void execute(()=>native.projects(),raw=>setProjects(JSON.parse(raw) as Project[])),[execute]);
 useFocusEffect(useCallback(()=>{focused.current=true;reload();return()=>{focused.current=false;focusEpoch.current++;native.cancel();native.clearKey();setPassword('');setKeySelected(false);setPreview(null);};},[reload]));
 useFocusEffect(useCallback(()=>{if(!busy)return;let active=true;const loop=visiblePolling(async()=>{const raw=await native.status();if(active&&mounted.current&&AppState.currentState==='active')setStage(String(JSON.parse(raw).stage||''));},300,AppState.currentState==='active');const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));return()=>{active=false;loop.dispose();sub.remove();};},[busy]));
 function accept(raw:string|null){if(raw===null)return;setProject(JSON.parse(raw) as Workspace);revision.current++;setRows([]);setMore(false);setOffset(0);setDraft(null);setPreview(null);}
 function start(raw:string|null){if(raw===null)return;accept(raw);setTab('Common');setQuery('');setXmlFile('AndroidManifest.xml');setPassword('');setAlias('');}
 function home(){if(running.current)return;setProject(null);setDraft(null);setPreview(null);setPassword('');setAlias('');setCustom(false);setKeySelected(false);native.clearKey();reload();}
 function edit(op:Record<string,unknown>){if(project)void execute(()=>native.edit(project.id,JSON.stringify(op)),accept);}
 function editFile(kind:string,path=''){if(project)void execute(()=>native.editFile(project.id,kind,path),accept);}
 function begin(title:string,kind:string,value:string,op:Record<string,unknown>){setDraft({title,kind,value,op});}
 function saveDraft(){if(!draft||valueError(draft.kind,draft.value))return;
  const op={...draft.op,value:draft.value};
  if(draft.kind==='package'&&project){
   void execute(()=>native.analyzeRename(project.id,draft.value),raw=>{
    const r=JSON.parse(raw) as CompatibilityReport;
    showDialog(r.title,reportText(r),r.status==='blocked'?[{text:'Close'}]:[{text:'Cancel',style:'cancel'},{text:'Apply rename',onPress:()=>edit({...op,consent:true})}]);
   });
  }
  else if(draft.op.kind==='attribute'&&xmlFile==='AndroidManifest.xml')showDialog('Change manifest attribute?','Component changes can affect app behavior and security. Only edit apps you are authorized to modify.',[{text:'Cancel',style:'cancel'},{text:'Apply',onPress:()=>edit(op)}]);
  else edit(op);
 }
 function switchTab(t:Tab){if(running.current)return;setTab(t);setRows([]);setMore(false);setOffset(0);setQuery('');setDraft(null);setPreview(null);setXmlFile('AndroidManifest.xml');}
 const browser:Browser|null=tab==='Resources'?'resources':tab==='Files'?(xmlFile==='AndroidManifest.xml'?'files':'xml'):tab==='Manifest'?'xml':null;
 function browse(next=0){if(!project||!browser)return;const token=revision.current;
  void execute(()=>native.browse(project.id,browser,xmlFile,query,next),raw=>{
   if(revision.current!==token)return;
   const data=JSON.parse(raw) as {rows:BrowseRow[];more:boolean};setRows(data.rows);setMore(data.more);setOffset(next);
  });
 }
 function build(){
  if(!project||draft||!focused.current)return;const id=project.id;
  showDialog('Build and sign APK?','A new APK will be created without changing the original. Android generally rejects updates signed with a different key. A verified signature is not a guarantee that the modified app will run.',[{text:'Cancel',style:'cancel'},{text:'Build',onPress:()=>{
   const secret=password;setPassword('');
   void execute(()=>native.build(id,custom,secret,alias),raw=>{accept(raw);setNotice('Build and signature verification completed.');});
  }}]);
 }
 const input=(value:string,onChangeText:(s:string)=>void,placeholder:string,limit=4096,secure=false,multiline=false)=><TextInput value={value} onChangeText={onChangeText} placeholder={placeholder} placeholderTextColor={p.muted} accessibilityLabel={placeholder} maxLength={limit} editable={!busy} secureTextEntry={secure} multiline={multiline} autoCapitalize="none" autoCorrect={false} style={{backgroundColor:p.raised,color:p.ink,padding:12,borderRadius:12,minHeight:44,maxHeight:180}}/>;
 const status=<>{busy?<Surface><Loading text={stage||'Working…'}/><Action title="Cancel operation" onPress={()=>native.cancel()}/><Copy muted style={{fontSize:12}}>Cancellation takes effect at a safe checkpoint; the original is unchanged.</Copy></Surface>:null}<ErrorText text={error}/>{notice?<Copy style={{color:p.good}}>{notice}</Copy>:null}</>;
 if(!project)return <PageScroll>
  <ScreenContext icon="package">Edit an offline working copy. No root, Shizuku or Domain required. Work only with APKs you are authorized to modify.</ScreenContext>
  <Action title="Open APK" primary icon="download" disabled={busy} onPress={()=>void execute(()=>native.importApk(),start)}/>
  <Action title="Installed apps" icon="package" disabled={busy} onPress={()=>void execute(()=>native.installedApps(),raw=>{setApps(JSON.parse(raw) as PickApp[]);setPicker(true);})}/><Surface><Row title="Split APK Editor / AntiSplit" subtitle="Work with complete APK sets" icon="package" disabled={busy} onPress={()=>nav.navigate("ApkSetEditor")}/></Surface>
  {status}<Section>Recent projects</Section><Action title="Refresh projects" disabled={busy} onPress={reload}/>
  {projects.map(item=><Surface key={item.id}><Row title={item.label} subtitle={item.packageName+' · '+sizeText(item.bytes)+' · '+item.cursor+' edits'} icon="package" disabled={busy} onPress={()=>void execute(()=>native.openProject(item.id),start)}/><Action title="Delete project" disabled={busy} onPress={()=>showDialog('Delete editing project?','The private working copy and edit history will be removed. The imported original outside QTools is not affected.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>void execute(()=>native.deleteProject(item.id),()=>{setProjects(old=>old.filter(x=>x.id!==item.id));})}])}/></Surface>)}
  {!projects.length?<Copy muted>No projects yet.</Copy>:null}
  <Copy muted style={{fontSize:12}}>Standalone workspace: up to 3 projects, 1 GiB APK limit, subject to storage and parser limits. For split-dependent APKs, use Split APK Editor above. DEX/Smali edits are not supported.</Copy>
  <ToolAppPicker visible={picker} apps={apps} title="Choose installed app" onClose={()=>setPicker(false)} onPick={app=>{setPicker(false);void execute(()=>native.importInstalled(app.packageName),start);}}/>
 </PageScroll>;
 const fields:[string,string,string][]=[['Application name','label',project.label],['Package name (experimental)','package',project.packageName],['Version name','versionName',project.versionName??''],['Version code','versionCode',versionDisplay(project.versionCode,project.versionCodeMajor)]];
 return <PageScroll>
  <ScreenContext icon="code">Changes are made to this project copy. Review edits before building and signing.</ScreenContext><Surface><Row title={project.label} subtitle={project.packageName+' · '+sizeText(project.bytes)} icon="package"/><Copy muted>SDK {project.minSdk??'—'} minimum · {project.targetSdk??'—'} target</Copy><Copy muted>{project.cursor} / {project.history} edits</Copy><View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Undo" disabled={busy||project.cursor===0} onPress={()=>void execute(()=>native.undo(project.id,false),accept)}/></View><View style={{flex:1}}><Action title="Redo" disabled={busy||project.cursor===project.history} onPress={()=>void execute(()=>native.undo(project.id,true),accept)}/></View></View><Action title="Refresh workspace" disabled={busy} onPress={()=>void execute(()=>native.openProject(project.id),accept)}/><Action title="All projects" disabled={busy} onPress={home}/></Surface>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{tabs.map(t=><Chip key={t} title={t} active={tab===t} onPress={()=>switchTab(t)}/>)}</View>
  {status}
  {draft?<Surface><Copy style={{fontWeight:'600'}}>{draft.title}</Copy>{input(draft.value,value=>setDraft(old=>old?{...old,value}:null),'New value',4096,false,true)}<ErrorText text={valueError(draft.kind,draft.value)}/><Action title={draft.kind==='package'?'Analyze rename':'Apply edit'} primary disabled={busy||!!valueError(draft.kind,draft.value)} onPress={saveDraft}/><Action title="Cancel edit" disabled={busy} onPress={()=>setDraft(null)}/></Surface>:null}
  {tab==='Common'?<Surface>{fields.map(([title,kind,value])=><Row key={kind} title={title} subtitle={value||'Not set'} disabled={busy} onPress={()=>begin(title,kind,value,{kind})}/>)}<Action title="Replace launcher icon (PNG)" disabled={busy} onPress={()=>editFile('icon')}/><Copy muted style={{fontSize:12}}>Changes application and round icon references. Activity-specific icons and labels can override these values.</Copy></Surface>:null}
  {tab==='Permissions'?<Surface>{input(permission,setPermission,'android.permission.…',255)}<Action title="Add permission" disabled={busy||!permission.trim()} onPress={()=>edit({kind:'permissionAdd',value:permission.trim()})}/>{project.permissions.map(name=><Row key={name} title={name} disabled={busy} onPress={()=>showDialog('Remove permission?',name,[{text:'Cancel',style:'cancel'},{text:'Remove',onPress:()=>edit({kind:'permissionRemove',value:name})}])}/>)}</Surface>:null}
  {browser?<Surface>
   {tab==='Manifest'?<Copy muted>Structured binary manifest attributes. Supported existing component attributes can be edited; other fields are read-only.</Copy>:null}
   {tab==='Resources'?<Copy muted>Plain strings and scalar colors by resource configuration. Styled strings, references and complex resources remain unchanged.</Copy>:null}
   {tab==='Files'&&xmlFile!=='AndroidManifest.xml'?<><Row title={xmlFile}/><Action title="Back to APK files" disabled={busy} onPress={()=>{setXmlFile('AndroidManifest.xml');setRows([]);setMore(false);setOffset(0);setQuery('');setDraft(null);}}/></>:null}
   {input(query,v=>{setQuery(v);setRows([]);setMore(false);setOffset(0);},'Search names or values',120)}
   <Action title="Load / refresh" disabled={busy} onPress={()=>browse(0)}/>
   {preview?<Surface><Copy style={{fontWeight:'600'}}>{preview.path}</Copy><Image source={{uri:preview.uri}} resizeMode="contain" style={{width:'100%',height:200}}/><Action title="Close preview" onPress={()=>setPreview(null)}/></Surface>:null}
   {browser==='files'?<><Divider/>{input(asset,setAsset,'assets/example.txt',512)}<Action title="Add asset from storage" disabled={busy||!validAsset(asset)} onPress={()=>editFile('add',asset)}/></>:null}
   {rows.map((row,i)=>{
    if('path'in row)return <View key={row.path} style={{gap:7,paddingVertical:8}}><Copy style={{fontWeight:'600'}}>{row.path}</Copy><Copy muted style={{fontSize:12}}>{sizeText(row.bytes)}</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>
     {row.xml?<Chip title="XML" onPress={()=>{if(!busy){setXmlFile(row.path);setRows([]);setMore(false);setOffset(0);setQuery('');setDraft(null);}}}/>:null}
     {row.image||row.asset&&/\.(png|jpe?g|webp)$/i.test(row.path)?<Chip title="Preview" onPress={()=>{if(!busy)void execute(()=>native.previewImage(project.id,row.path),uri=>setPreview({path:row.path,uri}));}}/>:null}
     {row.asset||row.image?<Chip title="Replace" onPress={()=>{if(!busy)editFile('replace',row.path);}}/>:null}
     {row.asset?<Chip title="Delete" onPress={()=>{if(!busy)showDialog('Delete asset?',row.path+' may be required at runtime.',[{text:'Cancel',style:'cancel'},{text:'Delete',onPress:()=>edit({kind:'delete',path:row.path})}]);}}/>:null}
     {!row.path.endsWith('/')?<Chip title="Extract" onPress={()=>{if(!busy)void execute(()=>native.extract(project.id,row.path),v=>{if(v)setNotice('Entry saved.');});}}/>:null}</View><Divider/></View>;
    if('config'in row)return <Row key={row.id+':'+row.config+':'+i} title={row.name} subtitle={row.config+' · '+row.value} disabled={busy} onPress={()=>begin(row.name,row.kind,row.value,{kind:'resource',id:row.id,config:row.config})}/>;
    return <Row key={row.node+':'+row.index} title={row.tag+' / '+row.name} subtitle={row.value+(row.editable?'':' · Read only')} disabled={busy||!row.editable} onPress={row.editable?()=>begin(row.name,row.kind.startsWith('COLOR_')?'color':row.kind,row.value,{kind:'attribute',file:xmlFile,node:row.node,index:row.index,name:row.name}):undefined}/>;
   })}
   <View style={{flexDirection:'row',gap:8}}><View style={{flex:1}}><Action title="Previous" disabled={busy||offset===0} onPress={()=>browse(Math.max(0,offset-100))}/></View><View style={{flex:1}}><Action title="Next" disabled={busy||!more} onPress={()=>browse(offset+100)}/></View></View>
  </Surface>:null}
  {tab==='Signing'?<Surface><Copy style={{fontWeight:'600'}}>Signing configuration</Copy><Chip title="QTools local key" active={!custom} onPress={()=>{if(!busy){setCustom(false);setPassword('');}}}/><Chip title="Custom PKCS#12" active={custom} onPress={()=>{if(!busy)setCustom(true);}}/>{custom?<><Action title={keySelected?'Change keystore':'Select .p12 / .pfx keystore'} disabled={busy} onPress={()=>void execute(()=>native.selectKey(),v=>{if(v)setKeySelected(true);})}/>{input(password,setPassword,'Keystore password',1024,true)}{input(alias,setAlias,'Key alias (optional for single key)',256)}</>:<Copy muted>The local signing key is stored in Android Keystore. Uninstalling QTools may permanently remove it.</Copy>}<Copy muted style={{fontSize:12}}>APK signature schemes v2/v3; v1 also enabled for APKs supporting Android versions below 7.0. No signature bypass or automatic uninstall.</Copy></Surface>:null}
  <Surface><Copy style={{fontWeight:'600'}}>Review changes</Copy>{project.changes.length?project.changes.map((s,i)=><Copy muted key={i}>{i+1}. {s}</Copy>):<Copy muted>No pending edits.</Copy>}<Action title="Build & sign APK" primary icon="check" disabled={busy||!!draft||custom&&!keySelected} onPress={build}/>{project.built?<><Copy style={{color:p.good}}>Verified output for this revision.</Copy>{project.certificate?<Copy muted style={{fontSize:12}}>SHA-256 certificate: {project.certificate}</Copy>:null}<Action title="Save APK" disabled={busy} onPress={()=>void execute(()=>native.exportApk(project.id),v=>{if(v)setNotice('APK saved.');})}/><Action title="Share APK" disabled={busy} onPress={()=>void execute(()=>native.openOutput(project.id,false),()=>{})}/><Action title="Install APK" disabled={busy} onPress={()=>showDialog('Open Android installer?','Different signing keys normally prevent updates. QTools will not uninstall or bypass verification.',[{text:'Cancel',style:'cancel'},{text:'Open installer',onPress:()=>void execute(()=>native.openOutput(project.id,true),()=>{})}])}/><Action title="Installation permission settings" disabled={busy} onPress={()=>void execute(()=>NativeModules.QToolsUtilities.installerSettings(),()=>{})}/></>:null}</Surface>
  <Copy muted style={{fontSize:12}}>BETA · Rebuilding does not guarantee runtime compatibility. Native library ELF alignment and app-specific behavior are not changed.</Copy>
 </PageScroll>;
}
