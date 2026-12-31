import React,{useState,useCallback,useRef} from 'react';
import {NativeModules,View,Pressable,Alert,Switch} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';
import {Action,Copy,Surface,Section,Glyph,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {ToolInput,useToolVisible,errorText} from './ToolCommon';

type Segment={done:number;size:number};
type Download={id:string;name:string;state:string;error?:string;size:number;done:number;speed:number;resumable?:boolean;segments:Segment[];priority?:boolean};
type Settings={concurrent:number;limit:number;retries:number};
const native=NativeModules.QToolsDownloads as {
 snapshot():Promise<string>;settings():Promise<string>;configure(n:number,limit:number,retries:number):Promise<boolean>;
 enqueue(url:string,name:string,connections:number,wifi:boolean,hash:string,queued:boolean):Promise<string>;
 action(id:string,action:string,value:string):Promise<boolean>;all(action:string):Promise<boolean>;
 clipboard():Promise<string>;copyLink(id:string):Promise<boolean>;open(id:string,share:boolean):Promise<boolean>;
};
const bytes=(n:number)=>n<0?'-':n>=1e9?(n/1e9).toFixed(2)+' GB':n>=1e6?(n/1e6).toFixed(1)+' MB':n>=1e3?(n/1e3).toFixed(1)+' KB':n+' B';
const percent=(n:number,total:number)=>total>0?Math.min(100,Math.floor(n/total*100)):0;
const isLink=(s:string)=>/^https?:\/\/\S+$/i.test(s.trim());
const labels:Record<string,string>={queued:'Queued',waiting:'Waiting for network',connecting:'Connecting',downloading:'Downloading',verifying:'Verifying',publishing:'Saving file',paused:'Paused',pausing:'Pausing',cancelling:'Cancelling',cancelled:'Cancelled',failed:'Failed',completed:'Completed'};
const editable=['paused','failed','waiting','queued','cancelled'];
type Props=NativeStackScreenProps<Routes,'DownloadManager'>;
export function DownloadManagerPage({route}:Props){
 useToolVisible('DownloadManager');
 const {p}=useUI();
 const [rows,setRows]=useState<Download[]>([]),[tab,setTab]=useState('Active'),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const [form,setForm]=useState(false),[settings,setSettings]=useState(false),[url,setUrl]=useState(''),[filename,setFilename]=useState(''),[hash,setHash]=useState(''),[parts,setParts]=useState(0),[wifi,setWifi]=useState(false);
 const [config,setConfig]=useState<Settings>({concurrent:3,limit:0,retries:5}),[limit,setLimit]=useState('0'),[selected,setSelected]=useState(''),[edit,setEdit]=useState<'url'|'rename'|null>(null),[newValue,setNewValue]=useState('');
 const shared=useRef(''),inFlight=useRef(false);
 const refresh=useCallback(async()=>{if(inFlight.current)return;inFlight.current=true;try{setRows(JSON.parse(await native.snapshot()));}catch(e){setError(errorText(e));}finally{inFlight.current=false;}},[]);
 useFocusEffect(useCallback(()=>{
  let alive=true;void refresh();void native.settings().then(raw=>{if(alive){const c=JSON.parse(raw) as Settings;setConfig(c);setLimit(String(c.limit/1e6));}}).catch(()=>{});
  const incoming=route.params?.sharedUrl;
  if(incoming&&incoming!==shared.current){shared.current=incoming;setUrl(incoming);setForm(true);}
  else if(!incoming){void native.clipboard().then(v=>{if(alive&&isLink(v)&&v!==shared.current){shared.current=v;setUrl(v);setForm(true);}}).catch(()=>{});}
  const timer=setInterval(()=>void refresh(),1000);return()=>{alive=false;clearInterval(timer);};
 },[refresh,route.params?.sharedUrl]));
 async function perform(fn:()=>Promise<unknown>){if(busy)return;setBusy(true);setError('');try{await fn();await refresh();}catch(e){setError(errorText(e));}finally{setBusy(false);}}
 const act=(id:string,action:string,value='')=>void perform(()=>native.action(id,action,value));
 const chosen=rows.find(d=>d.id===selected);
 const active=rows.filter(d=>!['completed','cancelled','queued','waiting'].includes(d.state));
 const visible=tab==='Completed'?rows.filter(d=>d.state==='completed'||d.state==='cancelled'):tab==='Queued'?rows.filter(d=>['queued','waiting'].includes(d.state)):active;
 const speed=rows.reduce((sum,d)=>sum+d.speed,0);
 const pill=(title:string,selected:boolean,onPress:()=>void)=><Pressable key={title} onPress={onPress} accessibilityRole="button" accessibilityState={{selected}} style={{borderRadius:999,paddingHorizontal:13,paddingVertical:10,backgroundColor:selected?p.accent:p.raised}}><Copy style={{color:selected?p.onAccent:p.ink,fontSize:13}}>{title}</Copy></Pressable>;
 const confirm=(d:Download,action:string)=>Alert.alert(action==='delete'?'Delete file?':'Cancel download?',action==='delete'?'This will delete the downloaded file and history.':'Partial download data will be removed.',[{text:'Keep',style:'cancel'},{text:action==='delete'?'Delete':'Cancel download',style:'destructive',onPress:()=>act(d.id,action)}]);
 const submit=(queued:boolean)=>void perform(async()=>{await native.enqueue(url.trim(),filename,parts,wifi,hash,queued);setForm(false);setUrl('');setFilename('');setHash('');setTab(queued?'Queued':'Active');});
 return <PageScroll>
  <Surface><View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center'}}><View><Copy muted>Total download speed</Copy><Copy style={{fontSize:27,fontWeight:'600',color:p.accent}}>{bytes(speed)}/s</Copy></View><View><Copy muted>Active</Copy><Copy style={{fontSize:27,fontWeight:'600'}}>{rows.filter(d=>['connecting','downloading','verifying','publishing'].includes(d.state)).length}</Copy></View></View>
   <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{pill('New download',form,()=>setForm(v=>!v))}{pill('Settings',settings,()=>setSettings(v=>!v))}</View></Surface>
  {form?<Surface><Section>New download</Section><ToolInput value={url} onChangeText={setUrl} placeholder="Paste HTTP or HTTPS link"/>
   <Action title="Paste link" onPress={()=>void native.clipboard().then(setUrl).catch(e=>setError(errorText(e)))}/>
   <ToolInput value={filename} onChangeText={setFilename} placeholder="Filename (automatic)"/>
   <Copy muted>Connections</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{[0,2,4,8,16,32].map(n=>pill(n===0?'Auto':String(n),parts===n,()=>setParts(n)))}</View>
   <Copy muted>Save to Download/QTools</Copy><View style={{flexDirection:'row',justifyContent:'space-between',alignItems:'center'}}><Copy>Wi-Fi only</Copy><Switch value={wifi} onValueChange={setWifi}/></View>
   <ToolInput value={hash} onChangeText={setHash} placeholder="Optional SHA-256 or MD5 checksum"/>
   <Action title="Download" primary disabled={busy||!isLink(url)} onPress={()=>submit(false)}/><Action title="Queue" disabled={busy||!isLink(url)} onPress={()=>submit(true)}/></Surface>:null}
  {settings?<Surface><Section>Settings</Section><Copy>Maximum active downloads</Copy><View style={{flexDirection:'row',gap:8}}>{[1,2,3].map(n=>pill(String(n),config.concurrent===n,()=>setConfig(c=>({...c,concurrent:n})))}</View>
   <Copy>Global speed limit (MB/s, 0 = unlimited)</Copy><ToolInput value={limit} onChangeText={setLimit} placeholder="0"/>
   <Copy>Retry attempts</Copy><View style={{flexDirection:'row',gap:8}}>{[0,3,5,10].map(n=>pill(String(n),config.retries===n,()=>setConfig(c=>({...c,retries:n})))}</View>
   <Action title="Save settings" primary disabled={busy||!Number.isFinite(Number(limit))||Number(limit)<0||Number(limit)>1000} onPress={()=>void perform(async()=>{await native.configure(config.concurrent,Number(limit)*1e6,config.retries);setSettings(false);})}/></Surface>:null}
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{['Active','Queued','Completed'].map(t=>pill(t,tab===t,()=>{setTab(t);setSelected('');}))}</View>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{pill('Pause all',false,()=>void perform(()=>native.all('pause')))}{pill('Resume all',false,()=>void perform(()=>native.all('resume')))}</View>
  {error?<Copy style={{color:p.danger}}>{error}</Copy>:null}
  {visible.length===0?<Surface><Copy muted>No {tab.toLowerCase()} downloads</Copy></Surface>:null}
  {visible.map(d=><Surface key={d.id} style={{gap:8}}>
   <Pressable onPress={()=>{setSelected(selected===d.id?'':d.id);setEdit(null);}} accessibilityRole="button" style={{flexDirection:'row',alignItems:'center',gap:10}}><Glyph name="download" color={p.accent}/><View style={{flex:1}}><Copy style={{fontWeight:'600'}}>{d.name||'Detecting filename…'}</Copy><Copy muted>{labels[d.state]||d.state} · {bytes(d.done)} / {bytes(d.size)}</Copy></View><Glyph name="next"/></Pressable>
   <View style={{height:5,backgroundColor:p.raised,borderRadius:99,overflow:'hidden'}}><View style={{width:((d.state==='completed'?100:percent(d.done,d.size))+'%') as `${number}%`,height:5,backgroundColor:p.accent}}/></View>
   {d.segments.length?<View style={{flexDirection:'row',gap:2}}>{d.segments.map((s,i)=><View key={i} style={{flex:1,height:13,borderRadius:2,backgroundColor:p.raised,justifyContent:'flex-end',overflow:'hidden'}}><View style={{height:(percent(s.done,s.size)+'%') as `${number}%`,backgroundColor:p.accent}}/></View>)}</View>:null}
   <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted>{bytes(d.speed)}/s</Copy><Copy muted>{d.segments.length||1} part(s)</Copy><Copy muted>{d.size>=0?(d.state==='completed'?100:percent(d.done,d.size))+'%':'-'}</Copy></View>
   {d.error?<Copy style={{color:p.danger}}>{d.error}</Copy>:null}
   {['downloading','connecting','verifying','queued','waiting'].includes(d.state)?<Action title="Pause" disabled={busy} onPress={()=>act(d.id,'pause')}/>:null}
   {['paused','failed','queued','waiting'].includes(d.state)?<Action title="Resume" primary disabled={busy} onPress={()=>act(d.id,'resume')}/>:null}
   {d.state==='completed'?<Action title="Open file" onPress={()=>void perform(()=>native.open(d.id,false))}/>:null}
   {chosen?.id===d.id?<View style={{gap:8}}>
    <Copy muted>Resume support: {d.resumable===undefined?'Not checked':d.resumable?'Supported':'Restart required'}</Copy>
    <Copy muted>Estimated remaining: {d.speed>0&&d.size>=d.done?Math.ceil((d.size-d.done)/d.speed)+' s':'-'}</Copy>
    {d.segments.map((s,i)=><Copy key={i} muted>Part {i+1}: {bytes(s.done)} / {bytes(s.size)}</Copy>)}
    <Action title="Copy URL" onPress={()=>void perform(()=>native.copyLink(d.id))}/>
    {d.state==='completed'?<><Action title="Share file" onPress={()=>void perform(()=>native.open(d.id,true))}/><Action title="Delete file" onPress={()=>confirm(d,'delete')}/></>:null}
    {editable.includes(d.state)?<><Action title="Edit URL" onPress={()=>{setEdit('url');setNewValue('');}}/><Action title="Rename" onPress={()=>{setEdit('rename');setNewValue(d.name);}}/><Action title="Restart" onPress={()=>Alert.alert('Restart?','Existing partial data will be removed.',[{text:'Keep',style:'cancel'},{text:'Restart',onPress:()=>act(d.id,'restart')}])}/></>:null}
    {edit&&editable.includes(d.state)?<><ToolInput value={newValue} onChangeText={setNewValue} placeholder={edit==='url'?'New download URL':'New filename'}/><Action title="Save" disabled={!newValue.trim()} onPress={()=>{act(d.id,edit,newValue);setEdit(null);}}/></>:null}
    {d.state==='queued'?<Action title={d.priority?'Normal priority':'High priority'} onPress={()=>act(d.id,'priority',d.priority?'normal':'high')}/>:null}
    {!['completed','cancelled','publishing','cancelling'].includes(d.state)?<Action title="Cancel download" onPress={()=>confirm(d,'cancel')}/>:null}
    {d.state==='cancelled'?<Action title="Remove history" onPress={()=>confirm(d,'delete')}/>:null}
   </View>:null}
  </Surface>)}
 </PageScroll>;
}
