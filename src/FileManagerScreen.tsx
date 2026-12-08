import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,FlatList,Image,Modal,NativeModules,Pressable,ScrollView,TextInput,View} from 'react-native';
import {useFocusEffect,useNavigation} from '@react-navigation/native';
import type {NativeStackNavigationProp} from '@react-navigation/native-stack';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Row,Surface,ThemedSwitch,useUI} from './Design';
import {Chip,errorText,ToolConnection,ToolIcon,ToolInput,useToolVisible} from './ToolCommon';
import {sizeText} from './ToolsModel';
import type {Routes} from './Routes';
import {INTERNAL,quickAccess,categories,defaults,preferences,parentPath,validName,visibleRows,progress,isImage,isText,isApkSet,activeJob} from './FileManagerModel';
import type {Category,FileEntry,FileListing,FileJob,FilePreferences} from './FileManagerModel';

const native=NativeModules.QToolsFileManager as {
 status():Promise<boolean>;request(op:string,args:string):Promise<string>;preferences():Promise<string>;savePreferences(raw:string):Promise<boolean>;
 open(path:string,mode:string):Promise<string>;preview(path:string):Promise<string>;clearCache():Promise<boolean>;
 installStatus():Promise<string>;confirmInstall(id:string):Promise<boolean>;cancelInstall(id:string):Promise<string>;
};
const tabs=['Storage','Bookmarks','Transfer','Settings'] as const;
type Tab=typeof tabs[number];
type Clipboard={kind:'copy'|'move';paths:string[]};
type Prompt={title:string;value:string;action:(value:string)=>void;path?:string};
type Editor={path:string;text:string;fingerprint:string;writable:boolean};
type Install={id:string;state:string;message:string};
const empty=(path:string):FileListing=>({path,rows:[],next:-1,count:0,total:0,free:0});
const request=async<T,>(op:string,args:object={}):Promise<T>=>JSON.parse(await native.request(op,JSON.stringify(args))) as T;

export function FileManagerPage(){
 useToolVisible('FileManager');
 const nav=useNavigation<NativeStackNavigationProp<Routes>>(),{p,showDialog}=useUI(),insets=useSafeAreaInsets();
 const [tab,setTab]=useState<Tab>('Storage'),[prefs,setPrefs]=useState<FilePreferences>(defaults),[connected,setConnected]=useState(false);
 const prefsRef=useRef(defaults),prefsQueue=useRef(Promise.resolve());
 const [left,setLeft]=useState<FileListing>(empty(INTERNAL)),[right,setRight]=useState<FileListing>(empty(INTERNAL)),[pane,setPane]=useState<0|1>(0);
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState(''),[jobs,setJobs]=useState<FileJob[]>([]);
 const [selection,setSelection]=useState<FileEntry[]>([]),[clipboard,setClipboard]=useState<Clipboard|null>(null),[query,setQuery]=useState('');
 const [prompt,setPrompt]=useState<Prompt|null>(null),[editor,setEditor]=useState<Editor|null>(null),[image,setImage]=useState<string|null>(null);
 const [results,setResults]=useState<{rows:FileEntry[];message:string}|null>(null),[install,setInstall]=useState<Install|null>(null);
 const live=useRef(false),locked=useRef(false),generation=useRef(0),leftRef=useRef(left),rightRef=useRef(right),poll=useRef(false);
 const connectedRef=useRef(false),speedRef=useRef<{at:number;bytes:number}|null>(null);const [speed,setSpeed]=useState(0);
 const current=pane===0?left:right;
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
  try{const result=await work();if(live.current&&epoch===generation.current)done?.(result);}
  catch(e){if(live.current&&epoch===generation.current){setError(errorText(e));if(/authentication|APK changed|Reactivate|Daemon disconnected|Connection refused/i.test(errorText(e)))setConnection(false);}}
  finally{locked.current=false;if(live.current)setBusy(false);}
 }
 function putListing(which:0|1,value:FileListing){
  if(which===0){leftRef.current=value;setLeft(value);}else{rightRef.current=value;setRight(value);}
 }
 function browse(path:string,which:0|1=pane,append=false){
  void run(()=>request<FileListing>('file.list',{path,offset:append?(which===0?leftRef.current:rightRef.current).next:0}),data=>{
   if(append){const prev=which===0?leftRef.current:rightRef.current;const unique=new Map([...prev.rows,...data.rows].map(r=>[r.path,r]));putListing(which,{...data,rows:[...unique.values()]});}
   else{putListing(which,data);setPane(which);setSelection([]);setResults(null);setQuery('');updatePrefs({recent:[data.path,...prefsRef.current.recent.filter(x=>x!==data.path)].slice(0,10)});}
  });
 }
 function connect(){
  void run(async()=>{
   await native.status();
   try{return {listing:await request<FileListing>('file.list',{path:leftRef.current.path}),problem:''};}
   catch(e){return {listing:null,problem:errorText(e)};}
  },data=>{setConnection(true);if(data.listing)putListing(0,data.listing);else setError(data.problem);});
 }
 useFocusEffect(useCallback(()=>{
  live.current=true;generation.current++;setBusy(locked.current);
  void native.preferences().then(raw=>{if(live.current){const value=preferences(JSON.parse(raw));prefsRef.current=value;setPrefs(value);}}).catch(e=>{if(live.current)setError(errorText(e));});
  connect();
  const timer=setInterval(()=>{
   if(!live.current||locked.current||poll.current||AppState.currentState!=='active'||!connectedRef.current)return;
   poll.current=true;locked.current=true;const epoch=generation.current;
   void Promise.all([request<FileJob[]>('file.jobs'),native.installStatus()]).then(([value,raw])=>{
    if(live.current&&epoch===generation.current){setJobs(value);const now=Date.now(),bytes=value.reduce((sum,j)=>sum+j.bytes,0),old=speedRef.current;setSpeed(old&&bytes>=old.bytes?Math.round((bytes-old.bytes)*1000/Math.max(1,now-old.at)):0);speedRef.current={at:now,bytes};const i=JSON.parse(raw) as Install;if(i.id)setInstall(i);}
   }).catch(e=>{if(live.current&&epoch===generation.current){setError(errorText(e));if(/authentication|APK changed|Reactivate|Daemon disconnected|Connection refused/i.test(errorText(e)))setConnection(false);}})
   .finally(()=>{locked.current=false;poll.current=false;if(live.current)setBusy(false);});
  },2500);
  return()=>{live.current=false;generation.current++;clearInterval(timer);};
 },[]));
 useEffect(()=>{if(connected&&prefs.dual&&rightRef.current.rows.length===0&&!busy)browse(INTERNAL,1);},[connected,prefs.dual]);
 function refresh(){if(!connected)connect();else if(tab==='Transfer')void run(()=>request<FileJob[]>('file.jobs'),setJobs);else browse(currentPath,pane);}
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
  showDialog('Permanently delete '+rows.length+' item(s)?','This cannot be undone. Recursive deletion can partially complete if Android denies access or a job is cancelled.',[{text:'Cancel',style:'cancel'},{text:'Delete',style:'destructive',onPress:()=>queue('delete',rows.map(r=>r.path),'',{consent:true})}]);
 }
 function editText(r:FileEntry){void run(()=>request<{text:string;fingerprint:string}>('file.text',{path:r.path}),value=>setEditor({...value,path:r.path,writable:r.writable}));}
 function open(r:FileEntry){
  if(selection.length){select(r);return;}
  if(r.kind==='folder'){browse(r.path);return;}
  if(r.kind!=='file'||!r.readable){setError('This file cannot be opened with shell access.');return;}
  if(isText(r.name))editText(r);
  else if(isImage(r.name)&&r.bytes<=8*1024*1024)void run(()=>native.preview(r.path),setImage);
  else void run(()=>native.open(r.path,'open'),()=>{});
 }
 function apk(r:FileEntry){
  const split=isApkSet(r.name);
  void run(()=>split?NativeModules.QToolsApkSet.importDaemonArchive(r.path) as Promise<string>:NativeModules.QToolsApkEditor.importDaemonFile(r.path) as Promise<string>,()=>{if(split)nav.navigate('ApkSetEditor');else nav.navigate('ApkEditor');});
 }
 function fileMenu(rows:FileEntry[]){
  if(!rows.length)return;const r=rows[0],single=rows.length===1,paths=rows.map(x=>x.path);
  const actions:{text:string;style?:'cancel'|'destructive'|'default';onPress?:()=>void}[]=[
   {text:'Copy',onPress:()=>{setClipboard({kind:'copy',paths});setSelection([]);setNotice('Choose a destination and tap Paste');}},
   ...(rows.every(x=>x.writable)?[{text:'Move',onPress:()=>{setClipboard({kind:'move',paths});setSelection([]);setNotice('Choose a destination and tap Paste');}},{text:'Delete',style:'destructive' as const,onPress:()=>remove(rows)}]:[]),
   {text:'Compress ZIP here',onPress:()=>setPrompt({title:'ZIP archive name',value:'Archive.zip',action:name=>queue('zip',paths,currentPath,{archiveName:/\.zip$/i.test(name)?name:name+'.zip'})})}
  ];
  if(single){
   if(r.writable)actions.push({text:'Rename',onPress:()=>setPrompt({title:'Rename',value:r.name,action:name=>void run(async()=>{await request('file.rename',{path:r.path,name});return request<FileListing>('file.list',{path:currentPath});},data=>{putListing(pane,data);setSelection([]);setResults(null);setNotice('Renamed');})})});
   if(r.kind==='folder'){actions.push({text:'Bookmark',onPress:()=>bookmark(r)},{text:'Analyze folder size',onPress:()=>queue('size',paths)});}
   if(r.kind==='file'&&r.readable){
    actions.push({text:'Open with',onPress:()=>void run(()=>native.open(r.path,'open'))},{text:'Share',onPress:()=>void run(()=>native.open(r.path,'share'))},{text:'Calculate SHA-256 / MD5',onPress:()=>queue('hash',paths)});
    if(isText(r.name))actions.push({text:'Text editor',onPress:()=>editText(r)});
    if(/\.zip$/i.test(r.name))actions.push({text:'Extract ZIP here',onPress:()=>queue('extract',paths,currentPath)});
    if(/\.apk$/i.test(r.name)||isApkSet(r.name))actions.push({text:'Open in APK Editor',onPress:()=>apk(r)});
    if(/\.apk$/i.test(r.name))actions.push({text:'Install APK',onPress:()=>showDialog('Install APK?','Android will verify the package and request confirmation.',[{text:'Cancel',style:'cancel'},{text:'Install',onPress:()=>void run(()=>native.open(r.path,'install'),raw=>{setInstall(JSON.parse(raw));setTab('Transfer');})}])});
   }
   actions.push({text:'Properties',onPress:()=>void run(()=>request<FileEntry>('file.stat',{path:r.path}),v=>showDialog(v.name,v.path+'\n'+v.kind+' · '+sizeText(v.bytes)+'\nModified: '+new Date(v.modified).toLocaleString()+'\nShell read: '+v.readable+' · Shell write: '+v.writable+'\nMode: '+(v.permissions??'Unavailable'),[{text:'Close'}]))});
  }
  actions.push({text:'Cancel',style:'cancel'});
  showDialog(single?r.name:rows.length+' selected',single?r.path:'Selected items',actions,'menu');
 }
 function create(folder:boolean){setPrompt({title:folder?'New folder':'New file',value:'',action:name=>void run(async()=>{await request('file.create',{path:currentPath,name,folder});return request<FileListing>('file.list',{path:currentPath});},data=>{putListing(pane,data);setNotice('Created');})});}
 function search(category:Category='All'){queue('search',[category==='All'?currentPath:INTERNAL],'',{query:category==='All'?query:'',category});}
 function jobControl(j:FileJob,action:string){void run(()=>request<FileJob>('file.control',{id:j.id,action}),v=>setJobs(old=>old.map(x=>x.id===v.id?v:x)));}
 function showResults(j:FileJob){void run(()=>request<{rows:FileEntry[];message:string}>('file.result',{id:j.id}),v=>{setResults(v);setSelection([]);setTab('Storage');});}
 const tile=(name:string,icon:string,onPress:()=>void)=><Pressable key={name} accessibilityRole="button" disabled={!connected||busy} onPress={onPress} style={{flex:1,alignItems:'center',gap:5,padding:10,borderRadius:14,backgroundColor:p.raised,minHeight:65}}><Glyph name={icon} size={25}/><Copy style={{fontSize:12,fontWeight:'600'}}>{name}</Copy></Pressable>;
 const row=(r:FileEntry,compact=false)=><Pressable key={r.path} accessibilityRole="button" accessibilityState={{selected:selection.some(x=>x.path===r.path)}} onPress={()=>!busy&&open(r)} onLongPress={()=>!busy&&select(r)} style={{flexDirection:'row',alignItems:'center',gap:7,minHeight:52,padding:5,borderRadius:12,backgroundColor:selection.some(x=>x.path===r.path)?p.raised:'transparent'}}><Glyph name={r.kind==='folder'?'folder':isImage(r.name)?'image':/\.apk$/i.test(r.name)?'package':/\.zip$/i.test(r.name)?'archive':'file'} size={24}/><View style={{flex:1}}><Copy style={{fontWeight:'600',fontSize:compact?11:14}}>{r.name}</Copy>{!compact?<Copy muted style={{fontSize:11}}>{r.kind==='file'?sizeText(r.bytes):r.kind}{r.kind==='link'?' · not followed':''}</Copy>:null}</View>{!compact?<ToolIcon icon="info" label={'Actions for '+r.name} disabled={busy} onPress={()=>fileMenu([r])}/>:null}</Pressable>;
 const display=results?visibleRows(results.rows,prefs):visibleRows(current.rows,prefs,query);
 const header=<View style={{gap:10}}>
  <ToolConnection daemon uid={connected?2000:undefined} onRefresh={connect}/>
  <Surface><Row title="Internal storage" subtitle={left.total?sizeText(left.free)+' free of '+sizeText(left.total):'Storage information unavailable'} icon="storage"/><View style={{height:6,backgroundColor:p.raised,borderRadius:6}}><View style={{height:6,width:(left.total?Math.max(0,Math.min(100,(1-left.free/left.total)*100))+'%':'0%') as `${number}%`,backgroundColor:p.accent,borderRadius:6}}/></View></Surface>
  <View style={{flexDirection:'row',gap:5}}>{categories.map((c,i)=>tile(c,['image','display','package','archive'][i],()=>search(c)))}</View>
  <Copy style={{fontWeight:'700',color:p.accent}}>Quick access</Copy>
  <View style={{flexDirection:'row',gap:6}}>{quickAccess.slice(0,3).map(q=>tile(q.name,q.icon,()=>browse(q.path)))}</View>
  <View style={{flexDirection:'row',gap:6}}>{quickAccess.slice(3).map(q=>tile(q.name,q.icon,()=>browse(q.path)))}</View>
  <Surface><Copy muted style={{fontSize:11}}>{results?results.message:currentPath}</Copy>
   <View style={{flexDirection:'row',gap:6,flexWrap:'wrap'}}><Chip title="Up" onPress={()=>browse(parentPath(currentPath))}/><Chip title="Refresh" onPress={refresh}/><Chip title="New +" onPress={()=>showDialog('Create item','',[{text:'Folder',onPress:()=>create(true)},{text:'File',onPress:()=>create(false)},{text:'Cancel',style:'cancel'}])}/><Chip title="Bookmark" onPress={()=>bookmark({name:currentPath.split('/').pop()||'Root',path:currentPath})}/></View>
   <ToolInput value={query} onChangeText={setQuery} placeholder="Filter loaded files or search recursively"/>
   <Action title="Search recursively" disabled={!connected||busy||!query.trim()} onPress={()=>search()}/>
   {clipboard?<Action title={'Paste '+clipboard.paths.length+' item(s) · '+clipboard.kind} primary disabled={!connected||busy} onPress={paste}/>:null}
   {clipboard?<Action title="Clear clipboard" onPress={()=>setClipboard(null)}/>:null}
   {selection.length?<View style={{gap:6}}><Copy>{selection.length} selected</Copy><Action title="Selected file actions" onPress={()=>fileMenu(selection)}/><Action title="Clear selection" onPress={()=>setSelection([])}/></View>:null}
   {results?<Action title="Close search results" onPress={()=>setResults(null)}/>:null}
  </Surface>
 </View>;
 return <View style={{flex:1,paddingHorizontal:12,paddingTop:8,paddingBottom:insets.bottom+6,gap:8}}>
  <ErrorText text={error}/>{notice?<Copy muted style={{fontSize:11}}>{notice}</Copy>:null}{busy?<Loading text="File Manager working…"/>:null}
  {!connected&&tab!=='Settings'?<Surface><ToolConnection daemon checking={busy} onRefresh={connect}/><Copy muted>Activate the updated native daemon in Settings. No Shizuku or normal-mode fallback.</Copy><Action title="Privilege provider" onPress={()=>nav.navigate('PrivilegeProvider')}/></Surface>:
  tab==='Storage'?prefs.dual&&!results?<ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}>{header}<View style={{flexDirection:'row',gap:6}}>{([left,right] as const).map((listing,i)=><View key={i} style={{flex:1}}><Surface><Pressable onPress={()=>{setPane(i as 0|1);setSelection([]);setQuery('');}}><Copy style={{color:pane===i?p.accent:p.ink,fontWeight:'700'}}>Pane {i+1}</Copy><Copy muted style={{fontSize:10}}>{listing.path}</Copy></Pressable><Action title="Up" disabled={busy} onPress={()=>browse(parentPath(listing.path),i as 0|1)}/>{visibleRows(listing.rows,prefs).map(r=><Pressable key={r.path} onPress={()=>{setPane(i as 0|1);if(r.kind==='folder')browse(r.path,i as 0|1);else fileMenu([r]);}} onLongPress={()=>select(r)} style={{flexDirection:'row',alignItems:'center',gap:3,paddingVertical:8}}><Glyph name={r.kind==='folder'?'folder':'file'} size={17}/><View style={{flex:1}}><Copy style={{fontSize:11}}>{r.name}</Copy></View></Pressable>)}{listing.next>=0?<Action title="More" onPress={()=>browse(listing.path,i as 0|1,true)}/>:null}</Surface></View>)}</View></ScrollView>:
  <FlatList style={{flex:1}} key={prefs.grid?'grid':'list'} numColumns={prefs.grid?2:1} data={display} keyExtractor={r=>r.path} ListHeaderComponent={header} renderItem={({item})=>prefs.grid?<View style={{flex:1,margin:2}}>{row(item,true)}</View>:row(item)} contentContainerStyle={{gap:5,paddingBottom:10}} ListFooterComponent={!results&&current.next>=0?<Action title="Load more files" disabled={busy} onPress={()=>browse(currentPath,pane,true)}/>:<Copy muted style={{fontSize:11}}>{display.length} visible items</Copy>}/>:
  tab==='Bookmarks'?<ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}><Copy style={{fontWeight:'700'}}>Pinned locations</Copy>{prefs.bookmarks.map(b=><Surface key={b.path}><Row title={b.name} subtitle={b.path} icon="bookmark" onPress={()=>{setTab('Storage');browse(b.path);}}/><Action title="Remove bookmark" onPress={()=>updatePrefs({bookmarks:prefsRef.current.bookmarks.filter(x=>x.path!==b.path)})}/></Surface>)}<Action title="Add bookmark" onPress={()=>setPrompt({title:'Bookmark path',value:currentPath,path:'absolute',action:path=>void run(()=>request<FileListing>('file.list',{path}),v=>bookmark({name:v.path.split('/').pop()||'Root',path:v.path}))})}/><Copy style={{fontWeight:'700'}}>Recently visited</Copy>{prefs.recent.map(path=><Row key={path} title={path} icon="folder" onPress={()=>{setTab('Storage');browse(path);}}/>)}</ScrollView>:
  tab==='Transfer'?<ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}>
   <Surface><Row title="Native transfer queue" subtitle={jobs.filter(activeJob).length+' active jobs · '+jobs.length+' retained'} icon="transfer"/><Copy style={{fontWeight:'700',fontSize:20}}>{sizeText(speed)}/s</Copy><Copy muted style={{fontSize:11}}>Observed transfer throughput (includes checksum and archive processing)</Copy><Action title="Refresh transfers" disabled={busy} onPress={refresh}/><Copy muted>Jobs continue in the daemon when leaving this screen. History is kept until the daemon restarts.</Copy></Surface>
   {install?<Surface><Row title={'Installer · '+install.state} subtitle={install.message} icon="package"/>{install.state==='confirmation'?<Action primary title="Continue Android confirmation" disabled={busy} onPress={()=>void run(()=>native.confirmInstall(install.id))}/>:null}{['submitted','confirmation'].includes(install.state)?<Action title="Cancel installation" disabled={busy} onPress={()=>void run(()=>native.cancelInstall(install.id),raw=>setInstall(JSON.parse(raw)))}/>:null}</Surface>:null}
   {[...jobs].reverse().map(j=><Surface key={j.id}><Row title={j.kind+' · '+(j.paused?'paused':j.state)} subtitle={(j.sources[0]||'')+(j.sources.length>1?' + more':'')} icon="transfer"/><Copy muted>{j.dest||j.message}</Copy><View style={{height:6,backgroundColor:p.raised,borderRadius:5}}><View style={{height:6,backgroundColor:p.accent,width:(progress(j)+'%') as `${number}%`,borderRadius:5}}/></View><Copy muted>{sizeText(j.bytes)} / {sizeText(j.total)} · {j.files} entries</Copy>{j.message?<Copy>{j.message}</Copy>:null}{activeJob(j)?<View style={{flexDirection:'row',gap:8}}><Chip title={j.paused?'Resume':'Pause'} onPress={()=>jobControl(j,j.paused?'resume':'pause')}/><Chip title="Cancel" onPress={()=>jobControl(j,'cancel')}/></View>:j.kind==='search'&&j.state==='completed'?<Action title="View search results" onPress={()=>showResults(j)}/>:null}</Surface>)}
   {!jobs.length?<Copy muted>No transfers yet.</Copy>:null}
  </ScrollView>:
  <ScrollView style={{flex:1}} contentContainerStyle={{gap:10}}><ToolConnection daemon uid={connected?2000:undefined} onRefresh={connect}/><Surface><Copy style={{fontWeight:'700'}}>Appearance</Copy>{([{key:'hidden',title:'Show hidden files'},{key:'grid',title:'Grid layout'},{key:'dual',title:'Dual-pane browsing'}] as const).map(s=><Row key={s.key} title={s.title} tail={<ThemedSwitch accessibilityLabel={s.title} value={prefs[s.key]} onValueChange={v=>{if(s.key==='dual'&&!v){setPane(0);setSelection([]);}updatePrefs({[s.key]:v});}}/>}/>)}<Divider/><Copy muted>Sort loaded files</Copy><View style={{flexDirection:'row',gap:6}}>{(['name','size','date'] as const).map(sort=><Chip key={sort} title={sort} active={prefs.sort===sort} onPress={()=>updatePrefs({sort})}/>)}</View></Surface><Surface><Copy style={{fontWeight:'700'}}>File operations</Copy><Row title="Verify copied files" subtitle="Always on · SHA-256 readback"/><Row title="Confirm deletion" subtitle="Always on · permanent deletion"/><Row title="Conflict action" subtitle="Never overwrite existing files"/><Row title="Background transfers" subtitle="Native daemon worker · no UI required"/><Row title="System and Root" subtitle="Read-only · restricted to allowed shell-readable paths"/><Action title="Clear expired viewer cache" disabled={busy||!connected} onPress={()=>void run(()=>native.clearCache(),()=>setNotice('Expired exports cleared'))}/></Surface><Copy muted>Temp lists a dedicated QTools workspace. System and Root expose only allowlisted shell-readable paths. Shell permissions are not root permissions. Links and special files are not followed.</Copy></ScrollView>}
  <View style={{flexDirection:'row',justifyContent:'space-between',borderTopWidth:1,borderTopColor:p.raised,paddingTop:5}}>{tabs.map((t,i)=><Pressable key={t} accessibilityRole="tab" accessibilityState={{selected:tab===t}} onPress={()=>setTab(t)} style={{flex:1,alignItems:'center',gap:3,paddingVertical:6}}><View style={{borderRadius:24,paddingHorizontal:16,paddingVertical:5,backgroundColor:tab===t?p.raised:'transparent'}}><Glyph name={['storage','bookmark','transfer','Settings'][i]} color={tab===t?p.accent:p.muted}/></View><Copy style={{fontSize:11,color:tab===t?p.accent:p.muted}}>{t}</Copy></Pressable>)}</View>
  <Modal visible={prompt!==null} transparent onRequestClose={()=>setPrompt(null)}>{prompt?<View style={{flex:1,justifyContent:'center',padding:20,backgroundColor:'#0009'}}><Surface><Copy style={{fontWeight:'700'}}>{prompt.title}</Copy><ToolInput value={prompt.value} onChangeText={value=>setPrompt({...prompt,value})} placeholder={prompt.title}/><Action title="Apply" primary disabled={prompt.path==='absolute'?!prompt.value.startsWith('/'):!validName(prompt.value)} onPress={()=>{const v=prompt;setPrompt(null);v.action(v.value);}}/><Action title="Cancel" onPress={()=>setPrompt(null)}/></Surface></View>:null}</Modal>
  <Modal visible={editor!==null} onRequestClose={()=>setEditor(null)}>{editor?<View style={{flex:1,padding:16,paddingTop:insets.top+12,paddingBottom:insets.bottom+12,backgroundColor:p.raised,gap:8}}><Copy style={{fontWeight:'700'}}>{editor.path.split('/').pop()}</Copy><Copy muted>UTF-8 text · 32 KiB limit · {editor.writable?'editable':'read-only'}</Copy><TextInput style={{flex:1,color:p.ink,textAlignVertical:'top',fontFamily:'monospace',borderWidth:1,borderColor:p.muted,borderRadius:12,padding:10}} multiline editable={editor.writable} value={editor.text} onChangeText={text=>setEditor({...editor,text})} maxLength={32768}/><Action title="Save text" primary disabled={!editor.writable||busy} onPress={()=>{const e=editor;void run(()=>request('file.save',e),()=>{setEditor(null);setNotice('Saved text file');});}}/><Action title="Close" onPress={()=>setEditor(null)}/><ErrorText text={error}/></View>:null}</Modal>
  <Modal visible={image!==null} onRequestClose={()=>setImage(null)}>{image?<View style={{flex:1,backgroundColor:p.raised,padding:12,paddingTop:insets.top+12,paddingBottom:insets.bottom+12}}><Image source={{uri:image}} resizeMode="contain" style={{flex:1}}/><Action title="Close preview" onPress={()=>setImage(null)}/></View>:null}</Modal>
 </View>;
}
