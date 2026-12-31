import React,{useState,useCallback,useRef,useMemo} from 'react';
import {NativeModules,View,Pressable,PanResponder,Alert,Switch,PermissionsAndroid,Platform} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import Svg,{Polyline,Line} from 'react-native-svg';
import type {Routes} from './Routes';
import {palette} from './UIModel';
import {Action,Copy,Surface,Section,Glyph,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {ToolInput,useToolVisible,errorText} from './ToolCommon';

type Segment={done:number;size:number;speed?:number};
type Download={id:string;name:string;state:string;error?:string;size:number;done:number;speed:number;resumable?:boolean;segments:Segment[];priority?:string;folder?:string;limit?:number;scheduledAt?:number;history?:number[];elapsed?:number;average?:number;peak?:number;retriesUsed?:number;activeConnections?:number;manualQueue?:boolean;exportRecovery?:boolean;browserPage?:string;localBlob?:boolean;browserAuth?:boolean};
type BrowserPick={token:string;url:string;name:string;mime:string;size:number;blob:boolean};
type Settings={concurrent:number;limit:number;retries:number;autoResume:boolean;clipboard:boolean;notifications:boolean;folder:string;keepAwake:boolean};
const defaultConfig:Settings={concurrent:3,limit:0,retries:5,autoResume:true,clipboard:true,notifications:true,folder:'',keepAwake:false};
const native=NativeModules.QToolsDownloads as {
 snapshot():Promise<string>;settings():Promise<string>;configure(n:number,limit:number,retries:number,autoResume:boolean,clipboard:boolean,notifications:boolean,folder:string,keepAwake:boolean):Promise<boolean>;
 enqueue(url:string,name:string,connections:number,wifi:boolean,hash:string,queued:boolean,folder:string,limit:number,scheduledAt:number):Promise<string>;
 openBrowser(appearance:string,start:string):Promise<string>;discardBrowser(token:string):Promise<boolean>;refreshBrowser(id:string,token:string):Promise<boolean>;
 enqueueBrowser(token:string,url:string,name:string,connections:number,wifi:boolean,hash:string,queued:boolean,folder:string,limit:number,scheduledAt:number):Promise<string>;
 action(id:string,action:string,value:string):Promise<boolean>;all(action:string):Promise<boolean>;
 clipboard():Promise<string>;copyLink(id:string):Promise<boolean>;open(id:string,share:boolean):Promise<boolean>;
 chooseFolder():Promise<string|null>;openFolder(folder:string):Promise<boolean>;openQtoolsFolder(appearance:string):Promise<boolean>;restore():Promise<boolean>;keepAwake(v:boolean):Promise<boolean>;
};
const bytes=(v:number|undefined)=>{const n=v??-1;return n<0?'-':n>=1e9?(n/1e9).toFixed(2)+' GB':n>=1e6?(n/1e6).toFixed(1)+' MB':n>=1e3?(n/1e3).toFixed(1)+' KB':n+' B';};
const percent=(n:number,total:number)=>total>0?Math.min(100,Math.max(0,Math.floor(n/total*100))):0;
const pct=(n:number)=>(String(Math.max(0,Math.min(100,n)))+'%') as `${number}%`;
const isLink=(s:string)=>/^https?:\/\/\S+$/i.test(s.trim());
const labels:Record<string,string>={queued:'Queued',scheduled:'Scheduled',waiting:'Waiting for network',connecting:'Connecting',downloading:'Downloading',verifying:'Verifying',publishing:'Saving file',paused:'Paused',pausing:'Pausing',cancelling:'Cancelling',cancelled:'Cancelled',failed:'Failed',completed:'Completed'};
const editable=['paused','failed','waiting','queued','scheduled','cancelled'];
const folderLabel=(folder?:string)=>{if(!folder)return 'Download/QTools';try{return decodeURIComponent(folder.split('/').pop()||'Selected folder').split(':').pop()||'Selected folder';}catch{return 'Selected folder';}};
const limitValid=(v:string)=>v.trim()!==''&&Number.isFinite(Number(v))&&Number(v)>=0&&Number(v)<=1000;
const delayValid=(v:string)=>v.trim()===''||(/^\d+$/.test(v.trim())&&Number(v)>=1&&Number(v)<=43200);
const elapsedText=(ms:number)=>{const s=Math.floor(ms/1000);return Math.floor(s/3600)+'h '+Math.floor(s%3600/60)+'m '+s%60+'s';};
const scheduleTime=(v:string)=>v.trim()?Date.now()+Number(v)*60000:0;
type Props=NativeStackScreenProps<Routes,'DownloadManager'>;
type Edit='url'|'rename'|'limit'|'schedule';
function SpeedHistory({values,color,line}:{values:number[];color:string;line:string}){
 const peak=Math.max(1,...values);
 const points=values.map((v,i)=>[i*300/Math.max(1,values.length-1),76-72*v/peak].join(',')).join(' ');
 return <View><Svg width="100%" height={84} viewBox="0 0 300 84" preserveAspectRatio="none"><Line x1="0" y1="76" x2="300" y2="76" stroke={line} strokeWidth={1}/><Line x1="0" y1="40" x2="300" y2="40" stroke={line} strokeWidth={1} strokeDasharray="3 5"/>{values.length>1?<Polyline points={points} fill="none" stroke={color} strokeWidth={2}/>:null}</Svg><Copy muted style={{fontSize:12}}>{values.length>1?'Recent samples · peak '+bytes(peak)+'/s':'Waiting for speed samples'}</Copy></View>;
}
function QueueDrag({onMove,color}:{onMove:(direction:'up'|'down',steps:number)=>void;color:string}){
 const callback=useRef(onMove);callback.current=onMove;
 const pan=useMemo(()=>PanResponder.create({onStartShouldSetPanResponder:()=>true,onMoveShouldSetPanResponder:()=>true,onPanResponderRelease:(_e,g)=>{if(Math.abs(g.dy)>=20)callback.current(g.dy<0?'up':'down',Math.max(1,Math.min(10,Math.round(Math.abs(g.dy)/100))));}}),[]);
 return <View {...pan.panHandlers} accessible accessibilityLabel="Drag to reorder download" style={{padding:10}}><Glyph name="layers" color={color}/></View>;
}
export function DownloadManagerPage({route}:Props){
 useToolVisible('DownloadManager');
 const {p,prefs,reduce}=useUI();
 const [rows,setRows]=useState<Download[]>([]),[tab,setTab]=useState('Active'),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const [form,setForm]=useState(false),[showSettings,setShowSettings]=useState(false),[url,setUrl]=useState(''),[filename,setFilename]=useState(''),[hash,setHash]=useState(''),[parts,setParts]=useState(0),[wifi,setWifi]=useState(false),[folder,setFolder]=useState(''),[fileLimit,setFileLimit]=useState('0'),[delay,setDelay]=useState('');
 const [browserItems,setBrowserItems]=useState<BrowserPick[]>([]);
 const browserRef=useRef<BrowserPick[]>([]);
 const [config,setConfig]=useState<Settings>(defaultConfig),[limit,setLimit]=useState('0'),[selected,setSelected]=useState(''),[edit,setEdit]=useState<Edit|null>(null),[newValue,setNewValue]=useState('');
 const shared=useRef(''),inFlight=useRef(false),working=useRef(false),focused=useRef(false);
 const refresh=useCallback(async()=>{if(inFlight.current)return;inFlight.current=true;try{const data=JSON.parse(await native.snapshot());if(focused.current)setRows(data);}catch(e){if(focused.current)setError(errorText(e));}finally{inFlight.current=false;}},[]);
 useFocusEffect(useCallback(()=>{
  focused.current=true;let alive=true;void refresh();
  void native.settings().then(async raw=>{if(!alive)return;const c={...defaultConfig,...JSON.parse(raw)} as Settings;setConfig(c);setLimit(String(c.limit/1e6));setFolder(c.folder);await native.keepAwake(c.keepAwake);
   if(c.clipboard&&!route.params?.sharedUrl){const v=await native.clipboard();if(alive&&!browserRef.current.length&&isLink(v)&&v!==shared.current){shared.current=v;setUrl(v);setForm(true);}}
  }).catch(()=>{});
  const incoming=route.params?.sharedUrl;
  if(incoming&&incoming!==shared.current){shared.current=incoming;setUrl(incoming);setForm(true);}
  const timer=setInterval(()=>void refresh(),1000);return()=>{focused.current=false;alive=false;clearInterval(timer);void native.keepAwake(false).catch(()=>{});};
 },[refresh,route.params?.sharedUrl]));
 async function perform(fn:()=>Promise<unknown>){if(working.current)return;working.current=true;setBusy(true);setError('');try{await fn();await refresh();}catch(e){setError(errorText(e));}finally{working.current=false;setBusy(false);}}
 function replaceBrowser(items:BrowserPick[]){const old=browserRef.current;browserRef.current=items;setBrowserItems(items);for(const item of old)if(!items.some(x=>x.token===item.token))void native.discardBrowser(item.token).catch(()=>{});}
 function manualUrl(value:string){replaceBrowser([]);setUrl(value);}
 const launchBrowser=(start='',refreshId?:string)=>void perform(async()=>{
  const picks=JSON.parse(await native.openBrowser(JSON.stringify({light:palette(prefs,true),dark:palette(prefs,false),haptics:prefs.haptics,reduce}),start)) as BrowserPick[];
  if(!picks.length)return;
  if(refreshId){if(picks.length!==1||picks[0].blob){for(const x of picks)void native.discardBrowser(x.token).catch(()=>{});throw new Error('Select exactly one direct download link to refresh.');}
   try{await native.refreshBrowser(refreshId,picks[0].token);}finally{void native.discardBrowser(picks[0].token).catch(()=>{});}return;
  }
  replaceBrowser(picks);setUrl(picks.length===1?picks[0].url:'');setFilename(picks.length===1?picks[0].name:'');setHash('');setForm(true);
 });
 const act=(id:string,action:string,value='')=>void perform(()=>native.action(id,action,value));
 const chosen=rows.find(d=>d.id===selected);
 const active=rows.filter(d=>!['completed','cancelled','queued','waiting','scheduled'].includes(d.state));
 const visible=tab==='Completed'?rows.filter(d=>d.state==='completed'||d.state==='cancelled'):tab==='Queued'?rows.filter(d=>['queued','waiting','scheduled'].includes(d.state)):active;
 const speed=rows.reduce((sum,d)=>sum+d.speed,0);
 const pill=(title:string,checked:boolean,onPress:()=>void)=><Pressable key={title} onPress={onPress} accessibilityRole="button" accessibilityState={{selected:checked}} style={{borderRadius:999,paddingHorizontal:13,paddingVertical:10,backgroundColor:checked?p.accent:p.raised}}><Copy style={{color:checked?p.onAccent:p.ink,fontSize:13}}>{title}</Copy></Pressable>;
 const toggle=(title:string,value:boolean,onChange:(v:boolean)=>void)=><View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center',gap:8}}><Copy>{title}</Copy><Switch value={value} onValueChange={onChange} trackColor={{true:p.accent}}/></View>;
 const pick=(apply:(v:string)=>void|Promise<unknown>)=>void perform(async()=>{const v=await native.chooseFolder();if(v!==null)await apply(v);});
 const confirm=(d:Download,action:string)=>Alert.alert(action==='delete'?'Delete file?':action==='forget'?'Remove history?':'Cancel download?',action==='delete'?'This will delete the downloaded file and history.':action==='forget'?'Downloaded files will not be removed.':'Partial download data will be removed.',[{text:'Keep',style:'cancel'},{text:action==='delete'?'Delete':action==='forget'?'Remove':'Cancel download',style:'destructive',onPress:()=>act(d.id,action)}]);
 const submit=(queued:boolean)=>void perform(async()=>{
  if(Platform.OS==='android'&&Number(Platform.Version)>=33){try{if(!(await PermissionsAndroid.check(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS)))await PermissionsAndroid.request(PermissionsAndroid.PERMISSIONS.POST_NOTIFICATIONS);}catch{}}
  const scheduled=scheduleTime(delay);
  const items=browserRef.current;
  if(items.length){const failed:BrowserPick[]=[];let firstError='';for(const item of items){try{await native.enqueueBrowser(item.token,item.url,items.length===1?filename:item.name,parts,wifi,items.length===1?hash:'',queued,folder,Math.round(Number(fileLimit)*1e6),scheduled);}catch(e){failed.push(item);if(!firstError)firstError=errorText(e);}}
   replaceBrowser(failed);if(failed.length){setUrl(failed.length===1?failed[0].url:'');setFilename(failed.length===1?failed[0].name:'');setTab(queued||scheduled?'Queued':'Active');throw new Error((items.length-failed.length)+' added; '+failed.length+' failed. '+firstError);}
  }else await native.enqueue(url.trim(),filename,parts,wifi,hash,queued,folder,Math.round(Number(fileLimit)*1e6),scheduled);
  setForm(false);setUrl('');setFilename('');setHash('');setDelay('');setFileLimit('0');setTab(queued||scheduled?'Queued':'Active');
 });
 const editValid=edit==='limit'?limitValid(newValue):edit==='schedule'?delayValid(newValue)&&!!newValue.trim():edit==='url'?isLink(newValue):!!newValue.trim();
 return <PageScroll>
  <Surface><View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center'}}><View><Copy muted>Total download speed</Copy><Copy style={{fontSize:27,fontWeight:'600',color:p.accent}}>{bytes(speed)}/s</Copy></View><View><Copy muted>Active</Copy><Copy style={{fontSize:27,fontWeight:'600'}}>{rows.filter(d=>['connecting','downloading','verifying','publishing'].includes(d.state)).length}</Copy></View></View>
   <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{pill('New download',form,()=>setForm(v=>!v))}{pill('Mini browser',false,()=>launchBrowser())}{pill('Settings',showSettings,()=>setShowSettings(v=>!v))}</View></Surface>
  {form?<Surface><Section>New download</Section>
   {browserItems.length?<><Copy>{browserItems.length} file{browserItems.length===1?'':'s'} from Mini Browser</Copy>{browserItems.map(x=><Copy key={x.token} muted>{x.name} · {bytes(x.size)}{x.blob?' · Browser file':''}</Copy>)}<Action title="Clear browser selection" onPress={()=>{replaceBrowser([]);setUrl('');setFilename('');}}/></>:<><ToolInput value={url} onChangeText={manualUrl} placeholder="Paste HTTP or HTTPS link"/><Action title="Paste link" onPress={()=>void native.clipboard().then(manualUrl).catch(e=>setError(errorText(e)))}/></>}
   <Action title="Find download links in Mini Browser" disabled={busy} onPress={()=>launchBrowser(url)}/>
   {browserItems.length<=1?<ToolInput value={filename} onChangeText={setFilename} placeholder="Filename (automatic)"/>:null}
   {browserItems.some(x=>x.blob)?<Copy muted>Browser-generated files are already captured locally; connection and network settings apply only to HTTP downloads.</Copy>:null}
   <Copy muted>Maximum parallel connections</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{[0,1,2,4,8,16,32].map(n=>pill(n===0?'Auto':String(n),parts===n,()=>setParts(n)))}</View>
   <Copy>Storage: {folderLabel(folder)}</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{pill('Choose folder',false,()=>pick(setFolder))}{pill('Default folder',!folder,()=>setFolder(''))}</View>
   {toggle('Wi-Fi only',wifi,setWifi)}
   <Copy muted>File speed limit (MB/s; 0 = unlimited)</Copy><ToolInput value={fileLimit} onChangeText={setFileLimit} placeholder="0"/>
   <Copy muted>Schedule: minutes from now (blank = now)</Copy><ToolInput value={delay} onChangeText={setDelay} placeholder="e.g. 60"/>
   {browserItems.length<=1?<ToolInput value={hash} onChangeText={setHash} placeholder="Optional SHA-256 or MD5 checksum"/>:null}
   <Action title={delay.trim()?'Schedule download':'Download'} primary disabled={busy||(!browserItems.length&&!isLink(url))||!limitValid(fileLimit)||!delayValid(delay)} onPress={()=>submit(false)}/>
   {!delay.trim()?<Action title="Queue" disabled={busy||(!browserItems.length&&!isLink(url))||!limitValid(fileLimit)} onPress={()=>submit(true)}/>:null}</Surface>:null}
  {showSettings?<Surface><Section>Settings</Section><Copy>Maximum active downloads</Copy><View style={{flexDirection:'row',gap:8}}>{[1,2,3].map(n=>pill(String(n),config.concurrent===n,()=>setConfig(c=>({...c,concurrent:n}))))}</View>
   <Copy>Global speed limit (MB/s, 0 = unlimited)</Copy><ToolInput value={limit} onChangeText={setLimit} placeholder="0"/>
   <Copy>Retry attempts</Copy><View style={{flexDirection:'row',gap:8}}>{[0,3,5,10].map(n=>pill(String(n),config.retries===n,()=>setConfig(c=>({...c,retries:n}))))}</View>
   {toggle('Resume interrupted downloads',config.autoResume,v=>setConfig(c=>({...c,autoResume:v})))}
   <Copy muted style={{fontSize:12}}>After reboot or a scheduled time, newer Android versions may require tapping a notification or reopening QTools.</Copy>
   {toggle('Clipboard detection',config.clipboard,v=>setConfig(c=>({...c,clipboard:v})))}
   {toggle('Completion and scheduling notifications',config.notifications,v=>setConfig(c=>({...c,notifications:v})))}
   {toggle('Keep screen awake while viewing',config.keepAwake,v=>setConfig(c=>({...c,keepAwake:v})))}
   <Copy>Default storage: {folderLabel(config.folder)}</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{pill('Choose default folder',false,()=>pick(v=>setConfig(c=>({...c,folder:v}))))}{pill('Reset folder',!config.folder,()=>setConfig(c=>({...c,folder:''})))}</View>
   <Action title="Save settings" primary disabled={busy||!limitValid(limit)} onPress={()=>void perform(async()=>{await native.configure(config.concurrent,Math.round(Number(limit)*1e6),config.retries,config.autoResume,config.clipboard,config.notifications,config.folder,config.keepAwake);setFolder(config.folder);await native.keepAwake(config.keepAwake);setShowSettings(false);})}/></Surface>:null}
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{['Active','Queued','Completed'].map(t=>pill(t,tab===t,()=>{setTab(t);setSelected('');}))}</View>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{pill('Pause all',false,()=>void perform(()=>native.all('pause')))}{pill('Resume all',false,()=>void perform(()=>native.all('resume')))}</View>
  {error?<Copy style={{color:p.danger}}>{error}</Copy>:null}
  {visible.length===0?<Surface><Copy muted>No {tab.toLowerCase()} downloads</Copy></Surface>:null}
  {visible.map(d=><Surface key={d.id} style={{gap:8}}>
   <Pressable onPress={()=>{setSelected(selected===d.id?'':d.id);setEdit(null);}} accessibilityRole="button" style={{flexDirection:'row',alignItems:'center',gap:10}}><Glyph name="download" color={p.accent}/><View style={{flex:1}}><Copy style={{fontWeight:'600'}}>{d.name||'Detecting filename…'}</Copy><Copy muted>{labels[d.state]||d.state} · {bytes(d.done)} / {bytes(d.size)}</Copy></View>{tab!=='Queued'?<Glyph name="next"/>:null}</Pressable>{tab==='Queued'?<QueueDrag color={p.muted} onMove={(direction,steps)=>void perform(async()=>{for(let i=0;i<steps;i++)await native.action(d.id,'move',direction);})}/>:null}
   <View style={{height:5,backgroundColor:p.raised,borderRadius:99,overflow:'hidden'}}><View style={{width:pct(d.state==='completed'?100:percent(d.done,d.size)),height:5,backgroundColor:p.accent}}/></View>
   {d.segments.length?<View style={{flexDirection:'row',gap:1}}>{Array.from({length:Math.min(32,d.segments.length)},(_,i)=>{const from=Math.floor(i*d.segments.length/Math.min(32,d.segments.length)),to=Math.floor((i+1)*d.segments.length/Math.min(32,d.segments.length));const part=d.segments.slice(from,to);return <View key={i} style={{flex:1,height:13,borderRadius:2,backgroundColor:p.raised,justifyContent:'flex-end',overflow:'hidden'}}><View style={{height:pct(percent(part.reduce((n,s)=>n+s.done,0),part.reduce((n,s)=>n+s.size,0))),backgroundColor:p.accent}}/></View>;})}</View>:null}
   <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted>{bytes(d.speed)}/s</Copy><Copy muted>{d.activeConnections||0} connections</Copy><Copy muted>{d.size>=0?(d.state==='completed'?100:percent(d.done,d.size))+'%':'-'}</Copy></View>
   {d.state==='scheduled'&&d.scheduledAt?<Copy muted>Scheduled: {new Date(d.scheduledAt).toLocaleString()}</Copy>:null}
   {d.error?<Copy style={{color:p.danger}}>{d.error}</Copy>:null}
   {['downloading','connecting','verifying','queued','waiting','scheduled'].includes(d.state)?<Action title="Pause" disabled={busy} onPress={()=>act(d.id,'pause')}/>:null}
   {['paused','failed','queued','waiting','scheduled'].includes(d.state)?<Action title={d.state==='scheduled'?'Start now':'Resume'} primary disabled={busy} onPress={()=>act(d.id,'resume')}/>:null}
   {d.state==='completed'?<Action title="Open file" onPress={()=>void perform(()=>native.open(d.id,false))}/>:null}
   {chosen?.id===d.id?<View style={{gap:8}}>
    <Copy muted>Resume support: {d.localBlob?'Local file':d.resumable===undefined?'Not checked':d.resumable?'Supported':'Restart required'}</Copy>
    <Copy muted>Estimated remaining: {d.speed>0&&d.size>=d.done?elapsedText((d.size-d.done)/d.speed*1000):'-'}</Copy>
    <Copy muted>Average: {bytes(d.average)}/s · Peak: {bytes(d.peak)}/s</Copy>
    <Copy muted>Elapsed: {elapsedText(d.elapsed||0)} · Retries: {d.retriesUsed||0}</Copy>
    <Copy muted>Storage: {folderLabel(d.folder)} · Limit: {d.limit?bytes(d.limit)+'/s':'Unlimited'}</Copy>
    <Copy>Speed history</Copy><SpeedHistory values={d.history||[]} color={p.accent} line={p.line}/>
    <Copy>{d.segments.length||1} work segments</Copy>
    {d.segments.map((s,i)=><View key={i} style={{flexDirection:'row',alignItems:'center',gap:6}}><Copy muted style={{fontSize:12}}>Part {i+1}</Copy><View style={{flex:1,height:3,backgroundColor:p.raised,borderRadius:3}}><View style={{width:pct(percent(s.done,s.size)),height:3,backgroundColor:p.accent}}/></View><Copy muted style={{fontSize:12}}>{bytes(s.done)} / {bytes(s.size)} · {bytes(s.speed??0)}/s</Copy></View>)}
    {!d.localBlob?<Action title="Copy URL" onPress={()=>void perform(()=>native.copyLink(d.id))}/>:null}
    {d.state==='completed'?<><Action title="Share file" onPress={()=>void perform(()=>native.open(d.id,true))}/><Action title="Open containing folder" onPress={()=>void perform(()=>native.openFolder(d.folder||''))}/>{!d.folder?<Action title="Open in QTools File Manager (Domain)" onPress={()=>void perform(()=>native.openQtoolsFolder(JSON.stringify({light:palette(prefs,true),dark:palette(prefs,false),haptics:prefs.haptics,reduce})))}/>:null}<Action title="Delete file" onPress={()=>confirm(d,'delete')}/><Action title="Remove history" onPress={()=>confirm(d,'forget')}/></>:null}
    {d.exportRecovery&&editable.includes(d.state)?<Action title="Abandon interrupted export" onPress={()=>Alert.alert('Abandon export?','An old partial or complete document might remain in the previous folder. Internal download data will be retained.',[{text:'Keep',style:'cancel'},{text:'Abandon',onPress:()=>act(d.id,'discardExport')}])}/>:null}
    {editable.includes(d.state)?<>{!d.localBlob?<><Action title="Edit URL" onPress={()=>{setEdit('url');setNewValue('');}}/>{d.state!=='cancelled'?<Action title="Refresh link in Mini Browser" disabled={busy||d.exportRecovery} onPress={()=>launchBrowser(d.browserPage||'',d.id)}/>:null}</>:null}<Action title="Rename" onPress={()=>{setEdit('rename');setNewValue(d.name);}}/><Action title="Change folder" onPress={()=>pick(v=>native.action(d.id,'folder',v))}/><Action title="Use default folder" onPress={()=>act(d.id,'folder',config.folder)}/><Action title="Reschedule" onPress={()=>{setEdit('schedule');setNewValue('');}}/>{!d.localBlob?<Action title="Restart" onPress={()=>Alert.alert('Restart?','Existing partial data will be removed.',[{text:'Keep',style:'cancel'},{text:'Restart',onPress:()=>act(d.id,'restart')}])}/>:null}</>:null}
    {!['completed','cancelled'].includes(d.state)?<Action title="Edit speed limit" onPress={()=>{setEdit('limit');setNewValue(String((d.limit||0)/1e6));}}/>:null}
    {edit?<><ToolInput value={newValue} onChangeText={setNewValue} placeholder={edit==='url'?'New URL':edit==='rename'?'Filename':edit==='limit'?'MB/s, 0 = unlimited':'Minutes from now'}/><Action title="Save" disabled={!editValid} onPress={()=>{act(d.id,edit,edit==='limit'?String(Math.round(Number(newValue)*1e6)):edit==='schedule'?String(scheduleTime(newValue)):newValue);setEdit(null);}}/></>:null}
    {['queued','waiting','scheduled'].includes(d.state)?<><Copy>Priority</Copy><View style={{flexDirection:'row',gap:6}}>{['low','normal','high'].map(v=>pill(v,(d.priority||'normal')===v,()=>act(d.id,'priority',v)))}</View><View style={{flexDirection:'row',gap:6}}>{pill('Move up',false,()=>act(d.id,'move','up'))}{pill('Move down',false,()=>act(d.id,'move','down'))}</View></>:null}
    {!['completed','cancelled','publishing','cancelling'].includes(d.state)?<Action title="Cancel download" onPress={()=>confirm(d,'cancel')}/>:null}
    {d.state==='cancelled'?<Action title="Remove history" onPress={()=>confirm(d,'forget')}/>:null}
   </View>:null}
  </Surface>)}
 </PageScroll>;
}
