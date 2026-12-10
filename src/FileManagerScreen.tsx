import {accessMessage} from './UIModel';
import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,BackHandler,FlatList,Image,Modal,NativeModules,Pressable,ScrollView,Text,TextInput,View} from 'react-native';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
import {visiblePolling} from './VisiblePolling';
import type {NativeStackNavigationProp} from '@react-navigation/native-stack';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Row,Surface,ThemedSwitch,useUI,ModalFrame} from './Design';
import {Chip,errorText,ToolConnection,ToolInput,useToolVisible} from './ToolCommon';
import {sizeText} from './ToolsModel';
import type {Routes} from './Routes';
import {HatchZipPanel} from './HatchZipPanel';
import {FloatingDock,DOCK_BOTTOM_GAP,DOCK_CONTENT_PADDING} from './FloatingNav';
import {isHatchArchive} from './HatchZipModel';
import {INTERNAL,quickAccess,defaults,preferences,directoryParent,breadcrumbs,displayFileName,installerMessage,validName,visibleRows,progress,isImage,isText,isApkSet,activeJob} from './FileManagerModel';
import type {FileEntry,FileListing,FileJob,FilePreferences} from './FileManagerModel';

const native=NativeModules.QToolsFileManager as {
 status():Promise<boolean>;request(op:string,args:string):Promise<string>;preferences():Promise<string>;savePreferences(raw:string):Promise<boolean>;
 open(path:string,mode:string):Promise<string>;preview(path:string):Promise<string>;clearCache():Promise<boolean>;
 installStatus():Promise<string>;confirmInstall(id:string):Promise<boolean>;cancelInstall(id:string):Promise<string>;
};
const tabs=['Storage','HatchZip','Bookmarks','Transfer','Settings'] as const;
type Tab=typeof tabs[number];
type Clipboard={kind:'copy'|'move';paths:string[]};
type Prompt={title:string;value:string;action:(value:string)=>void;path?:string};
type Editor={path:string;text:string;fingerprint:string;writable:boolean};
type Install={id:string;state:string;message:string};
const empty=(path:string):FileListing=>({path,rows:[],next:-1,count:0,total:0,free:0});
const request=async<T,>(op:string,args:object={}):Promise<T>=>JSON.parse(await native.request(op,JSON.stringify(args))) as T;

export function FileManagerPage(){
 useToolVisible('FileManager');
 const nav=useNavigation<NativeStackNavigationProp<Routes>>(),{p,showDialog,tap}=useUI(),insets=useSafeAreaInsets();
 const [tab,setTab]=useState<Tab>('Storage'),[prefs,setPrefs]=useState<FilePreferences>(defaults),[connected,setConnected]=useState(false);
 const prefsRef=useRef(defaults),prefsQueue=useRef(Promise.resolve());
 const [left,setLeft]=useState<FileListing>(empty(INTERNAL)),[editingMarks,setEditingMarks]=useState(false),[searchOpen,setSearchOpen]=useState(false);
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState(''),[jobs,setJobs]=useState<FileJob[]>([]);
 const [selection,setSelection]=useState<FileEntry[]>([]),[clipboard,setClipboard]=useState<Clipboard|null>(null),[query,setQuery]=useState('');
 const [prompt,setPrompt]=useState<Prompt|null>(null),[editor,setEditor]=useState<Editor|null>(null),[image,setImage]=useState<string|null>(null);
 const [searchJob,setSearchJob]=useState(''),[hatchSource,setHatchSource]=useState('');
 const [results,setResults]=useState<{rows:FileEntry[];message:string}|null>(null),[install,setInstall]=useState<Install|null>(null);
 const live=useRef(false),locked=useRef(false),generation=useRef(0),leftRef=useRef(left),pollTask=useRef<Promise<void>|null>(null),pendingRefresh=useRef(false);
 const connectedRef=useRef(false),speedRef=useRef<{at:number;bytes:Map<string,number>}|null>(null);const [speed,setSpeed]=useState(0);
 const pendingInstall=!!install&&['submitted','confirmation'].includes(install.state);
 const needsPolling=connected&&(jobs.some(activeJob)||pendingInstall);
 const current=left;
 const currentPath=current.path;
 const setConnection=(value:boolean)=>{connectedRef.current=value;setConnected(value);};
 function updatePrefs(patch:Partial<FilePreferences>){
  const next=preferences({...prefsRef.current,...patch});prefsRef.current=next;setPrefs(next);
  prefsQueue.current=prefsQueue.current.catch(()=>{}).then(async()=>{await native.savePreferences(JSON.stringify(next));}).catch(e=>{if(live.current)setError(errorText(e));});
 }
 async function run<T>(work:()=>Promise<T>,done?:(v:T)=>void){
  if(!live.current||AppState.currentState!=='active')return;
  if(locked.current){setError('Another file request is active; retry shortly.');return;}
  const epoch=generation.current;locked.current=true;setBusy(true);setError('');
  try{await pollTask.current;if(!live.current||epoch!==generation.current||AppState.currentState!=='active')return;const result=await work();if(live.current&&epoch===generation.current)done?.(result);}
  catch(e){if(live.current&&epoch===generation.current){setError(errorText(e));if(/authentication|APK changed|Reactivate|Daemon disconnected|Connection refused/i.test(errorText(e)))setConnection(false);}}
  finally{locked.current=false;if(live.current){setBusy(false);if(pendingRefresh.current&&AppState.currentState==='active'){pendingRefresh.current=false;connect();}}}
 }
 function putListing(value:FileListing){leftRef.current=value;setLeft(value);}
 function browse(path:string,append=false){
  void run(()=>request<FileListing>('file.list',{path,offset:append?leftRef.current.next:0}),data=>{
   if(append){const unique=new Map([...leftRef.current.rows,...data.rows].map(r=>[r.path,r]));putListing({...data,rows:[...unique.values()]});}
   else{putListing(data);setSelection([]);setResults(null);setQuery('');setSearchOpen(false);}
  });
 }
 function updateJobs(value:FileJob[]){
  setJobs(value);
  const now=Date.now(),bytes=new Map(value.filter(activeJob).map(j=>[j.id,j.bytes])),old=speedRef.current;
  const delta=old?value.reduce((sum,j)=>sum+(old.bytes.has(j.id)?Math.max(0,j.bytes-old.bytes.get(j.id)!):0),0):0;
  setSpeed(bytes.size&&old?Math.round(delta*1000/Math.max(1,now-old.at)):0);
  speedRef.current=bytes.size?{at:now,bytes}:null;
 }
 function connect(){
  if(!live.current||AppState.currentState!=='active')return;
  if(locked.current){pendingRefresh.current=true;return;}
  pendingRefresh.current=false;
  void run(async()=>{
   await native.status();
   const {listing,problem}=await request<FileListing>('file.list',{path:leftRef.current.path}).then(listing=>({listing,problem:''})).catch(e=>({listing:null,problem:errorText(e)}));
   const value=await request<FileJob[]>('file.jobs');
   const raw=await native.installStatus();
   return {listing,problem,value,raw};
  },data=>{setConnection(true);if(data.listing)putListing(data.listing);else setError(data.problem||'Could not refresh the current folder. Try another location.');updateJobs(data.value);const i=JSON.parse(data.raw) as Install;setInstall(i.id?i:null);});
 }
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;setBusy(locked.current);
  void native.preferences().then(raw=>{if(live.current){const value=preferences(JSON.parse(raw));prefsRef.current=value;setPrefs(value);}}).catch(e=>{if(live.current)setError(errorText(e));});
  connect();
  const sub=AppState.addEventListener('change',state=>{if(state!=='active')speedRef.current=null;else connect();});
  return()=>{live.current=false;generation.current++;speedRef.current=null;sub.remove();};
 },[]));
 useFocusEffect(useCallback(()=>{
  if(!needsPolling)return;
  const loop=visiblePolling(async()=>{
   if(!live.current||locked.current||pollTask.current||AppState.currentState!=='active'||!connectedRef.current)return;
   const epoch=generation.current;
   const task=Promise.all([request<FileJob[]>('file.jobs'),native.installStatus()]).then(([value,raw])=>{
    if(live.current&&epoch===generation.current){updateJobs(value);const i=JSON.parse(raw) as Install;setInstall(i.id?i:null);}
   }).catch(e=>{if(live.current&&epoch===generation.current){setError(errorText(e));if(/authentication|APK changed|Reactivate|Daemon disconnected|Connection refused/i.test(errorText(e)))setConnection(false);}})
   .finally(()=>{pollTask.current=null;});
   pollTask.current=task;await task;
  },2500,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));
  return()=>{loop.dispose();sub.remove();};
 },[needsPolling]));
 useFocusEffect(useCallback(()=>{
  const back=BackHandler.addEventListener('hardwareBackPress',()=>{
   if(tab!=='Storage'){selectTab('Storage');return true;}
   if(selection.length){setSelection([]);return true;}
   if(results||searchOpen){setResults(null);setSearchOpen(false);setQuery('');return true;}
   const parent=directoryParent(currentPath);if(parent){if(!busy&&!locked.current)browse(parent);return true;}
   return false;
  });return()=>back.remove();
 },[tab,currentPath,selection.length,results,searchOpen,searchJob,busy,connected]));
 function selectTab(next:Tab){
  if(next===tab)return;
  tap();setTab(next);
  if(!connected||locked.current)return;
  if(next==='Storage'&&tab==='Transfer'&&!results&&!searchOpen&&!searchJob&&!selection.length)browse(currentPath);
  else if(next==='Transfer'&&!needsPolling)connect();
 }
 function refresh(){if(!connected||tab==='Transfer')connect();else browse(currentPath);}
 function select(r:FileEntry){setSelection(old=>old.some(x=>x.path===r.path)?old.filter(x=>x.path!==r.path):[...old,r].slice(0,100));}
 function bookmark(r:{name:string;path:string}){updatePrefs({bookmarks:[...prefsRef.current.bookmarks.filter(x=>x.path!==r.path),r].slice(-50)});setNotice('Bookmark saved');}
 function queue(kind:string,paths:string[],dest='',extra:object={}){
  void run(()=>request<FileJob>('file.enqueue',{kind,sources:paths,dest,...extra}),j=>{setJobs(old=>[...old.filter(x=>x.id!==j.id),j]);setNotice('Queued '+kind);setSelection([]);if(kind!=='search')setClipboard(null);setTab('Transfer');});
 }
 function paste(){
  if(!clipboard)return;const item=clipboard;
  if(item.kind==='move')showDialog('Move selected files?','Existing destinations are never overwritten. Cross-filesystem moves may be rejected.',[{text:'Cancel',style:'cancel'},{text:'Move',onPress:()=>queue('move',item.paths,currentPath,{consent:true})}]);
  else queue('copy',item.paths,currentPath);
 }
 function remove(rows:FileEntry[]){
  showDialog(rows.length===1?'Delete '+(rows[0].kind==='folder'?'folder?':'file?'):'Permanently delete '+rows.length+' items?',(rows.length===1?'Delete “'+rows[0].name+'”? ':'')+'This cannot be undone. Recursive deletion can partially complete if Android denies access or a job is cancelled.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>queue('delete',rows.map(r=>r.path),'',{consent:true})}]);
 }
 function editText(r:FileEntry){void run(()=>request<{text:string;fingerprint:string}>('file.text',{path:r.path}),value=>setEditor({...value,path:r.path,writable:r.writable}));}
 function open(r:FileEntry){
  if(selection.length){select(r);return;}
  if(r.kind==='folder'){browse(r.path);return;}
  if(r.kind!=='file'||!r.readable){setError('This file cannot be opened with shell access.');return;}
  if(isHatchArchive(r.name)){setHatchSource(r.path);setTab('HatchZip');}
  else if(isText(r.name))editText(r);
  else if(isImage(r.name)&&r.bytes<=8*1024*1024)void run(()=>native.preview(r.path),setImage);
  else void run(()=>native.open(r.path,'open'),()=>{});
 }
 function apk(r:FileEntry){
  const split=isApkSet(r.name);
  void run(()=>split?NativeModules.QToolsApkSet.importDaemonArchive(r.path) as Promise<string>:NativeModules.QToolsApkEditor.importDaemonFile(r.path) as Promise<string>,()=>{if(split)nav.navigate('ApkSetEditor');else nav.navigate('ApkEditor');});
 }
 function fileMenu(rows:FileEntry[]){
  if(!rows.length)return;const r=rows[0],single=rows.length===1,paths=rows.map(x=>x.path);
  const actions:{text:string;style?:'cancel'|'destructive'|'default';icon?:string;onPress?:()=>void}[]=[
   {text:'Copy',icon:'copy',onPress:()=>{setClipboard({kind:'copy',paths});setSelection([]);setNotice('');}},
   ...(rows.every(x=>x.writable)?[{text:'Move',icon:'transfer',onPress:()=>{setClipboard({kind:'move',paths});setSelection([]);setNotice('');}},{text:'Delete',icon:'trash',style:'destructive' as const,onPress:()=>remove(rows)}]:[]),
   {text:'Compress ZIP here',icon:'archive',onPress:()=>setPrompt({title:'ZIP archive name',value:'Archive.zip',action:name=>queue('zip',paths,currentPath,{archiveName:/\.zip$/i.test(name)?name:name+'.zip'})})}
  ];
  if(single){
   if(r.writable)actions.push({text:'Rename',icon:'note',onPress:()=>setPrompt({title:'Rename',value:r.name,action:name=>void run(async()=>{await request('file.rename',{path:r.path,name});return request<FileListing>('file.list',{path:currentPath});},data=>{putListing(data);setSelection([]);setResults(null);setNotice('Renamed');})})});
   if(r.kind==='folder'){actions.push({text:'Bookmark',icon:'bookmark',onPress:()=>bookmark(r)},{text:'Analyze folder size',icon:'storage',onPress:()=>queue('size',paths)});}
   if(r.kind==='file'&&r.readable){
    actions.push({text:'Open with',icon:'file',onPress:()=>void run(()=>native.open(r.path,'open'))},{text:'Share',icon:'share',onPress:()=>void run(()=>native.open(r.path,'share'))},{text:'Calculate SHA-256 / MD5',icon:'shield',onPress:()=>queue('hash',paths)});
    if(isText(r.name))actions.push({text:'Text editor',icon:'note',onPress:()=>editText(r)});
    if(isHatchArchive(r.name))actions.push({text:'Open in HatchZip',icon:'archive',onPress:()=>{setHatchSource(r.path);setTab('HatchZip');}});
    if(/\.apk$/i.test(r.name)||isApkSet(r.name))actions.push({text:'Open in APK Editor',icon:'code',onPress:()=>apk(r)});
    if(/\.apk$/i.test(r.name))actions.push({text:'Install APK',icon:'download',onPress:()=>showDialog('Install APK?','Android will verify the package and request confirmation.',[{text:'Cancel',style:'cancel'},{text:'Install',onPress:()=>void run(()=>native.open(r.path,'install'),raw=>{setInstall(JSON.parse(raw));setTab('Transfer');})}])});
   }
   actions.push({text:'Properties',icon:'info',onPress:()=>void run(()=>request<FileEntry>('file.stat',{path:r.path}),v=>showDialog(v.name,v.path+'\n'+v.kind+' · '+sizeText(v.bytes)+'\nModified: '+new Date(v.modified).toLocaleString()+'\nShell read: '+v.readable+' · Shell write: '+v.writable+'\nMode: '+(v.permissions??'Unavailable'),[{text:'Close'}]))});
  }
  actions.push({text:'Cancel',style:'cancel'});
  showDialog(single?r.name:rows.length+' selected',single?r.path:'Selected items',actions,'file-menu');
 }
 function create(folder:boolean){setPrompt({title:folder?'New folder':'New file',value:'',action:name=>void run(async()=>{await request('file.create',{path:currentPath,name,folder});return request<FileListing>('file.list',{path:currentPath});},data=>{putListing(data);setNotice('Created');})});}
 function search(){void run(()=>request<FileJob>('file.enqueue',{kind:'search',sources:[currentPath],query,category:'All'}),j=>{setJobs(old=>[...old,j]);setSearchJob(j.id);setResults(null);});}
 useEffect(()=>{
  const job=jobs.find(j=>j.id===searchJob);
  if(tab!=='Storage'||!job||activeJob(job)||busy||locked.current)return;
  setSearchJob('');
  if(job.state==='completed')showResults(job);
  else setNotice(job.message||'Search stopped');
 },[jobs,searchJob,busy,tab]);
 function jobControl(j:FileJob,action:string){void run(()=>request<FileJob>('file.control',{id:j.id,action}),v=>setJobs(old=>old.map(x=>x.id===v.id?v:x)));}
 function showResults(j:FileJob){void run(()=>request<{rows:FileEntry[];message:string}>('file.result',{id:j.id}),v=>{setResults(v);setSelection([]);setTab('Storage');});}
 const iconButton=(icon:string,label:string,onPress:()=>void,disabled=busy)=><Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({width:48,height:48,alignItems:'center',justifyContent:'center',borderRadius:10,opacity:disabled ? .45 : pressed ? .65 : 1})}><Glyph name={icon} size={20} color={p.ink}/></Pressable>;
 const row=(r:FileEntry,grid=false)=>{
  const selected=selection.some(x=>x.path===r.path);
  return <View style={{flexDirection:'row',alignItems:'center',borderRadius:10,backgroundColor:selected?p.raised:'transparent'}}>
   <Pressable accessibilityRole="button" accessibilityLabel={r.name+', '+r.kind} accessibilityState={{selected,disabled:busy}} disabled={busy} onPress={()=>{tap();open(r);}} onLongPress={()=>{tap();select(r);}} style={{flex:1,minWidth:0,flexDirection:'row',alignItems:'center',gap:10,minHeight:prefs.compact?56:68,paddingHorizontal:8,paddingVertical:4}}>
    <Glyph name={selected?'check':r.kind==='folder'?'folder':isImage(r.name)?'image':/\.apk$/i.test(r.name)?'package':/\.zip$/i.test(r.name)?'archive':'file'} size={22} color={r.kind==='folder'||selected?p.accent:p.muted}/>
    <View style={{flex:1,minWidth:0}}><Text numberOfLines={1} ellipsizeMode="middle" style={{fontWeight:'600',fontSize:grid?12:14,color:p.ink}}>{displayFileName(r,prefs.extensions)}</Text>{!grid?<Copy muted style={{fontSize:12}}>{r.kind==='file'?sizeText(r.bytes):r.kind}{r.kind==='link'?' · not followed':''}</Copy>:null}</View>
   </Pressable>{!grid?iconButton('more','Actions for '+r.name,()=>fileMenu(selection.some(x=>x.path===r.path)?selection:[r])):null}
  </View>;
 };
 const display=results?visibleRows(results.rows,prefs):visibleRows(current.rows,prefs,query);
 // Keep directory controls outside the virtualized list: no sticky-header reparenting or imperative scroll on path changes.
 const directoryToolbar=<View style={{gap:8,backgroundColor:p.bg,paddingBottom:4}}>
  {currentPath===INTERNAL&&!results&&!searchOpen?<><Surface><Row title="Internal storage" subtitle={left.total?sizeText(left.free)+' free of '+sizeText(left.total):'Storage information unavailable'} icon="storage"/><View style={{height:5,backgroundColor:p.raised,borderRadius:6}}><View style={{height:5,width:(left.total?Math.max(0,Math.min(100,(1-left.free/left.total)*100))+'%':'0%') as `${number}%`,backgroundColor:p.accent,borderRadius:6}}/></View></Surface>
  <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{gap:6}}>{quickAccess.map(q=><Pressable key={q.name} accessibilityRole="button" accessibilityState={{selected:currentPath===q.path,disabled:busy}} disabled={busy} onPress={()=>{tap();browse(q.path);}} style={{minHeight:48,justifyContent:'center',paddingHorizontal:12,borderRadius:10,backgroundColor:p.raised}}><Copy style={{fontSize:12,fontWeight:'600',color:currentPath===q.path?p.accent:p.ink}}>{q.name}</Copy></Pressable>)}</ScrollView></>:null}
  <View style={{flexDirection:'row',alignItems:'center',gap:2,backgroundColor:p.surface,borderRadius:12}}>
   {directoryParent(currentPath)&&!results?iconButton('back','Go to parent folder',()=>{const parent=directoryParent(currentPath);if(parent)browse(parent);}):null}
   <View style={{flex:1,minWidth:0}}>{results?<Copy muted style={{fontSize:12}}>{results.message}</Copy>:<ScrollView key={currentPath} horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" contentContainerStyle={{alignItems:'center',gap:2}}>{breadcrumbs(currentPath).map((crumb,i,all)=><React.Fragment key={crumb.path}>{i?<Glyph name="next" size={12}/>:null}<Pressable accessibilityRole="button" accessibilityLabel={'Open '+crumb.path} disabled={busy||i===all.length-1} onPress={()=>{tap();browse(crumb.path);}} style={{minHeight:48,justifyContent:'center',paddingHorizontal:4}}><Text numberOfLines={1} ellipsizeMode="middle" style={{maxWidth:180,fontSize:13,fontWeight:i===all.length-1?'600':'400',color:i===all.length-1?p.ink:p.accent}}>{crumb.name}</Text></Pressable></React.Fragment>)}</ScrollView>}</View>
   {iconButton('search','Search',()=>{setSearchOpen(v=>!v);setResults(null);setQuery('');})}
   {iconButton('more','Folder options',()=>showDialog('Folder options','',[{text:'New folder',icon:'folder',onPress:()=>create(true)},{text:'New file',icon:'file',onPress:()=>create(false)},{text:'Add bookmark',icon:'bookmark',onPress:()=>bookmark({name:currentPath.split('/').pop()||'Root',path:currentPath})},{text:'Sort by name',onPress:()=>updatePrefs({sort:'name'})},{text:'Sort by size',onPress:()=>updatePrefs({sort:'size'})},{text:'Sort by date',onPress:()=>updatePrefs({sort:'date'})},{text:prefs.grid?'List layout':'Grid layout',onPress:()=>updatePrefs({grid:!prefs.grid})},{text:'Cancel',style:'cancel'}],'file-menu'))}
  </View>
  {searchOpen?<><ToolInput value={query} onChangeText={setQuery} placeholder="Search files"/><Action title="Search" disabled={busy||!query.trim()||!!searchJob} onPress={search}/></>:null}
  {searchJob?<Row title="Searching…" tail={<Action title="Cancel" onPress={()=>{const j=jobs.find(x=>x.id===searchJob);if(j)jobControl(j,'cancel');}}/>}/>:null}
  {selection.length?<View style={{flexDirection:'row',alignItems:'center',gap:6}}><Copy style={{flex:1}}>{selection.length} selected</Copy><Chip title="Actions" onPress={()=>fileMenu(selection)}/><Chip title="Clear" onPress={()=>setSelection([])}/></View>:null}
  {results?<Action title="Close results" onPress={()=>setResults(null)}/>:null}
 </View>;
 return <View style={{flex:1,paddingHorizontal:12,paddingTop:8,paddingBottom:insets.bottom+DOCK_CONTENT_PADDING,gap:8}}>
  <ErrorText text={error}/>{notice&&tab==='Storage'?<Copy muted style={{fontSize:12}}>{notice}</Copy>:null}{busy?<Loading text="File Manager working…"/>:null}
  {!connected&&tab!=='Settings'?<Surface><ToolConnection daemon checking={busy} onRefresh={connect}/><Action title="Access" onPress={()=>nav.navigate('PrivilegeProvider')}/></Surface>:
  tab==='Storage'?
  <View style={{flex:1,minHeight:0}}>{directoryToolbar}<FlatList refreshing={busy} onRefresh={refresh} style={{flex:1}} key={(prefs.grid?'grid':'list')+':'+currentPath} numColumns={prefs.grid?2:1} data={display} keyExtractor={r=>r.path} renderItem={({item})=>prefs.grid?<View style={{flex:1,margin:2}}>{row(item,true)}</View>:row(item)} ItemSeparatorComponent={Divider} contentContainerStyle={{gap:2,paddingBottom:10}} ListFooterComponent={!results&&current.next>=0?<Action title="Load more files" disabled={busy} onPress={()=>browse(currentPath,true)}/>:<Copy muted style={{fontSize:12}}>{display.length} visible items</Copy>}/></View>:
  tab==='HatchZip'?<HatchZipPanel currentPath={currentPath} source={hatchSource} connected={connected} request={request} busy={busy} run={run} jobs={jobs} recent={prefs.archives} onRecent={path=>updatePrefs({archives:[path,...prefsRef.current.archives.filter(x=>x!==path)].slice(0,10)})} onJob={j=>setJobs(old=>[...old.filter(x=>x.id!==j.id),j])} onTransfer={()=>setTab('Transfer')}/>:
  tab==='Bookmarks'?<ScrollView style={{flex:1}} contentContainerStyle={{gap:8}}><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{flex:1}}><Copy style={{fontWeight:'600'}}>Locations</Copy></View><Chip title={editingMarks?'Done':'Edit'} onPress={()=>setEditingMarks(!editingMarks)}/><Chip title="Add bookmark" onPress={()=>setPrompt({title:'Bookmark path',value:currentPath,path:'absolute',action:path=>void run(()=>request<FileListing>('file.list',{path}),v=>bookmark({name:v.path.split('/').pop()||'Root',path:v.path}))})}/></View><Surface>{prefs.bookmarks.map(b=><Row key={b.path} title={b.name} subtitle={b.path} icon="bookmark" onPress={()=>{if(!editingMarks){setTab('Storage');browse(b.path);}}} tail={editingMarks?<Action title="Remove" onPress={()=>updatePrefs({bookmarks:prefsRef.current.bookmarks.filter(x=>x.path!==b.path)})}/>:undefined}/>)}</Surface></ScrollView>:
  tab==='Transfer'?<ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}>
   <Surface style={{flexDirection:'row',padding:12}}><View style={{flex:1,gap:4}}><Copy muted style={{fontSize:12}}>Transfer speed</Copy><Copy style={{fontSize:22,fontWeight:'600'}}>{sizeText(speed)}/s</Copy></View><View style={{flex:1,gap:4}}><Copy muted style={{fontSize:12}}>Active jobs</Copy><Copy style={{fontSize:22,fontWeight:'600'}}>{jobs.filter(activeJob).length}</Copy></View>{iconButton('refresh','Refresh transfers',refresh)}</Surface>
   {install?<Surface><Row title={'Installer · '+install.state} subtitle={installerMessage(install.message)} icon="package"/>{install.state==='failed'?<Action title="View error details" onPress={()=>showDialog('Installation details',install.message,[{text:'Close'}])}/>:null}{install.state==='confirmation'?<Action primary title="Continue Android confirmation" disabled={busy} onPress={()=>void run(()=>native.confirmInstall(install.id))}/>:null}{['submitted','confirmation'].includes(install.state)?<Action title="Cancel installation" disabled={busy} onPress={()=>void run(()=>native.cancelInstall(install.id),raw=>setInstall(JSON.parse(raw)))}/>:null}</Surface>:null}
   {[true,false].map(active=>{const group=jobs.filter(j=>activeJob(j)===active).reverse();return <React.Fragment key={String(active)}><View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy style={{fontWeight:'600'}}>{active?'Active':'History'}</Copy>{!active&&group.length? <Pressable accessibilityRole="button" disabled={busy} onPress={()=>showDialog('Clear transfer history?','Active jobs and files are not affected.',[{text:'Cancel',style:'cancel'},{text:'Clear',onPress:()=>void run(()=>request<FileJob[]>('file.clear'),updateJobs)}])} style={{minHeight:48,justifyContent:'center'}}><Copy style={{color:p.accent,fontSize:13}}>Clear history</Copy></Pressable>:null}</View>{group.map(j=><Surface key={j.id}><Row title={(j.kind==='hatch'?'HatchZip · '+(j.operation||'archive'):j.kind)+' · '+(j.paused?'pausing':j.state)} subtitle={(j.sources[0]||'')+(j.sources.length>1?' + more':'')} icon="transfer"/>{j.dest?<Copy muted>{j.dest}</Copy>:null}<View style={{height:6,backgroundColor:p.raised,borderRadius:5}}><View style={{height:6,backgroundColor:p.accent,width:(progress(j)+'%') as `${number}%`,borderRadius:5}}/></View>{j.kind==='search'?<Copy muted>{j.files} files scanned</Copy>:j.total>0?<Copy muted>{sizeText(j.bytes)} / {sizeText(j.total)}</Copy>:null}{j.message?<Copy>{j.state==='failed'?accessMessage(j.message):j.message}</Copy>:null}{activeJob(j)?<View style={{flexDirection:'row',gap:8}}>{j.kind==='hatch'?<Chip title="Pause" onPress={()=>jobControl(j,'pause')}/>:<Chip title={j.paused?'Resume':'Pause'} onPress={()=>jobControl(j,j.paused?'resume':'pause')}/>}<Chip title="Cancel" onPress={()=>jobControl(j,'cancel')}/></View>:j.kind==='search'&&j.state==='completed'?<Action title="View search results" onPress={()=>showResults(j)}/>:null}</Surface>)}{!group.length?<Copy muted style={{fontSize:13}}>{active?'No active file jobs.':'No completed file jobs.'}</Copy>:null}</React.Fragment>;})}
  </ScrollView>:
  <ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}><ToolConnection daemon uid={connected?2000:undefined} onRefresh={connect}/><Surface style={{padding:12,gap:2}}><Copy style={{fontWeight:'600'}}>Appearance</Copy>{([{key:'hidden',title:'Show hidden files'},{key:'grid',title:'Grid layout'},{key:'compact',title:'Compact file list'},{key:'extensions',title:'Show file extensions'}] as const).map(s=><Row key={s.key} title={s.title} tail={<ThemedSwitch accessibilityLabel={s.title} value={prefs[s.key]} onValueChange={v=>updatePrefs({[s.key]:v})}/>}/>)}</Surface><Surface style={{padding:12,gap:4}}><Copy style={{fontWeight:'600'}}>File operations</Copy><Row title="Default sorting" subtitle={prefs.sort==='name'?'Name':prefs.sort==='size'?'Size':'Date'} onPress={()=>showDialog('Default sorting','',[{text:'Name',onPress:()=>updatePrefs({sort:'name'})},{text:'Size',onPress:()=>updatePrefs({sort:'size'})},{text:'Date',onPress:()=>updatePrefs({sort:'date'})},{text:'Cancel',style:'cancel'}],'menu')}/></Surface><Surface style={{padding:12,gap:4}}><Copy style={{fontWeight:'600'}}>Maintenance</Copy><Row title="Clear expired cache" disabled={busy} onPress={()=>void run(()=>native.clearCache(),()=>showDialog('Cache cleared','Expired File Manager cache has been cleared.',[{text:'OK'}]))}/></Surface></ScrollView>}
  {clipboard&&tab==='Storage'?<Surface><View style={{flexDirection:'row',alignItems:'center',gap:8}}><View style={{flex:1}}><Copy>{clipboard.paths.length} item(s) · {clipboard.kind}</Copy></View><Chip title="Paste" onPress={paste}/><Chip title="Cancel" onPress={()=>setClipboard(null)}/></View></Surface>:null}
  <FloatingDock items={tabs} selected={tab} onSelect={selectTab} icons={['storage','archive','bookmark','transfer','Settings']} bottom={insets.bottom+DOCK_BOTTOM_GAP}/>
  <Modal visible={prompt!==null} transparent onRequestClose={()=>setPrompt(null)}>{prompt?<ModalFrame><Surface><Copy style={{fontWeight:'600',fontSize:20}}>{prompt.title}</Copy><ToolInput value={prompt.value} onChangeText={value=>setPrompt({...prompt,value})} placeholder={prompt.title}/><Action title="Apply" primary disabled={prompt.path==='absolute'?!prompt.value.startsWith('/'):!validName(prompt.value)} onPress={()=>{const v=prompt;setPrompt(null);v.action(v.value);}}/><Action title="Cancel" onPress={()=>setPrompt(null)}/></Surface></ModalFrame>:null}</Modal>
  <Modal visible={editor!==null} onRequestClose={()=>setEditor(null)}>{editor?<View style={{flex:1,padding:16,paddingTop:insets.top+12,paddingBottom:insets.bottom+12,backgroundColor:p.bg,gap:12}}><Copy style={{fontWeight:'600',fontSize:20}}>{editor.path.split('/').pop()}</Copy><Copy muted>UTF-8 text · 32 KiB limit · {editor.writable?'editable':'read-only'}</Copy><TextInput style={{flex:1,color:p.ink,textAlignVertical:'top',fontFamily:'monospace',backgroundColor:p.surface,borderWidth:1,borderColor:p.line,borderRadius:10,padding:12}} multiline editable={editor.writable} value={editor.text} onChangeText={text=>setEditor({...editor,text})} maxLength={32768}/><Action title="Save text" primary disabled={!editor.writable||busy} onPress={()=>{const e=editor;void run(()=>request('file.save',e),()=>{setEditor(null);setNotice('Saved text file');});}}/><Action title="Close" onPress={()=>setEditor(null)}/><ErrorText text={error}/></View>:null}</Modal>
  <Modal visible={image!==null} onRequestClose={()=>setImage(null)}>{image?<View style={{flex:1,backgroundColor:p.bg,padding:16,paddingTop:insets.top+16,paddingBottom:insets.bottom+16}}><Image source={{uri:image}} resizeMode="contain" style={{flex:1}}/><Action title="Close preview" onPress={()=>setImage(null)}/></View>:null}</Modal>
 </View>;
}
