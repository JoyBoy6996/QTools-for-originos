import {ROOT_HEADER_FADE_HEIGHT} from './UIModel';
import React,{useState,useRef,useCallback,useEffect} from 'react';
import {AppState,FlatList,View,Pressable,Modal,ScrollView,Keyboard} from 'react-native';
import {Text,TextInput} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import {visiblePolling} from './VisiblePolling';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI,ModalFrame} from './Design';
import {tools,ensureFolder,errorText,useToolVisible,ToolConnection,ToolInput,Chip,ToolIcon} from './ToolCommon';
import {ShellPrefs,Favorite,ShellResult,ConsoleBuffer,ConsoleLine,emptyConsole,appendConsole,library,potentiallyMutating,rememberCommand,shellPrefs,shellStatus} from './ToolsModel';
import {useQ} from './Controller';

const fixedFont=14;
export function ShellPage(){
 useToolVisible('Shell');const {p,showDialog,tap,reduce}=useUI(),inset=useSafeAreaInsets(),q=useQ();
 const selected=q.providerStatus?.provider??q.connection?.provider;
 const selectedRef=useRef(selected);selectedRef.current=selected;
 const [connectedProvider,setConnectedProvider]=useState<string|undefined>();
 const [uid,setUid]=useState<number|undefined>(),[buffer,setBuffer]=useState<ConsoleBuffer>(emptyConsole),[command,setCommand]=useState(''),[error,setError]=useState(''),[status,setStatus]=useState(''),[busy,setBusy]=useState(false);
 const [prefs,setPrefs]=useState<ShellPrefs>(shellPrefs(null)),prefsRef=useRef(prefs),[loaded,setLoaded]=useState(false);
 const [panel,setPanel]=useState<'library'|'history'|'favorites'|null>(null),[category,setCategory]=useState('Device'),[search,setSearch]=useState(''),[favoriteEdit,setFavoriteEdit]=useState<{index:number;name:string;command:string}|null>(null);
 const [message,setMessage]=useState(''),[historyIndex,setHistoryIndex]=useState(-1),[keyboardVisible,setKeyboardVisible]=useState(false);
 useEffect(()=>{const show=Keyboard.addListener('keyboardDidShow',()=>setKeyboardVisible(true)),hide=Keyboard.addListener('keyboardDidHide',()=>setKeyboardVisible(false));return()=>{show.remove();hide.remove();};},[]);
 const list=useRef<FlatList<ConsoleLine>>(null),nearEnd=useRef(true),focused=useRef(false),generation=useRef(0),locked=useRef(false),timer=useRef<ReturnType<typeof setTimeout>|null>(null),messageTimer=useRef<ReturnType<typeof setTimeout>|null>(null);
 const active=useRef<{id:string;cursor:number}|null>(null),connectLock=useRef(false);
 const append=useCallback((items:{kind:ConsoleLine['kind'];text:string}[])=>setBuffer(old=>appendConsole(old,items)),[]);
 const notify=useCallback((text:string)=>{setMessage(text);if(messageTimer.current)clearTimeout(messageTimer.current);messageTimer.current=setTimeout(()=>setMessage(''),4500);},[]);
 const savePrefs=useCallback((patch:Partial<ShellPrefs>)=>{const next=shellPrefs({...prefsRef.current,...patch});prefsRef.current=next;setPrefs(next);void tools.saveToolPrefs(JSON.stringify({shell:next})).catch((e:unknown)=>setError(errorText(e)));},[]);
 const connect=useCallback(async()=>{if(connectLock.current||!focused.current||AppState.currentState!=='active'||locked.current)return;connectLock.current=true;const g=generation.current;const provider=selectedRef.current;try{const info=JSON.parse(await tools.shellIdentity());if(focused.current&&g===generation.current&&provider===selectedRef.current){if(info.uid!==2000||info.provider!==provider)throw Error("Access provider changed");setUid(info.uid);setConnectedProvider(info.provider);setError('');}}catch(e){if(focused.current&&g===generation.current){setUid(undefined);setConnectedProvider(undefined);setError(errorText(e));}}finally{connectLock.current=false;}},[]);
 const release=useCallback((reason:string)=>{generation.current++;if(timer.current)clearTimeout(timer.current);timer.current=null;if(locked.current)append([{kind:'status',text:'\n['+reason+'; command cancellation requested.]\n'}]);active.current=null;locked.current=false;setBusy(false);setStatus('');setUid(undefined);setConnectedProvider(undefined);tools.releaseShell();},[append]);
 useFocusEffect(useCallback(()=>{
  focused.current=true;generation.current++;
  void tools.loadToolPrefs().then((raw:string)=>{if(focused.current){const v=shellPrefs(JSON.parse(raw).shell);prefsRef.current=v;setPrefs(v);setLoaded(true);}}).catch((e:unknown)=>{if(focused.current){setError(errorText(e));setLoaded(true);}});
  void q.refreshProviderStatus();void connect();
  const sub=AppState.addEventListener('change',state=>{if(state!=='active')release('App backgrounded');else if(focused.current)void connect();});
  return()=>{focused.current=false;sub.remove();release('Console closed');};
 },[connect,release,q.refreshProviderStatus]));
 useEffect(()=>{
  if(!focused.current)return;
  if(connectedProvider&&connectedProvider!==selected){release('Access provider changed');return;}
  if(q.providerStatus&&q.providerStatus.provider===selected&&q.providerStatus.connected&&q.providerStatus.authorized){if(uid!==2000)void connect();}
  else if(uid===2000&&q.providerStatus&&q.providerStatus.provider===selected&&(!q.providerStatus.connected||!q.providerStatus.authorized))release('Access provider disconnected');
 },[selected,q.providerStatus?.provider,q.providerStatus?.connected,q.providerStatus?.authorized,uid,connectedProvider,connect,release]);
 useFocusEffect(useCallback(()=>{
  if(uid===2000&&connectedProvider===selected)return;
  const loop=visiblePolling(async()=>{await q.refreshProviderStatus();await connect();},3000,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));
  return()=>{loop.dispose();sub.remove();};
 },[uid,connectedProvider,selected,connect,q.refreshProviderStatus]));
 useEffect(()=>()=>{if(messageTimer.current)clearTimeout(messageTimer.current);},[]);
 const processResult=useCallback((result:ShellResult,g:number)=>{
  if(!focused.current||generation.current!==g)return false;
  const items:{kind:ConsoleLine['kind'];text:string}[]=[];
  if(result.truncated)items.push({kind:'status',text:'\n[Earlier native output truncated.]\n'});
  for(const c of result.chunks)items.push({kind:c.stream,text:c.text});
  if(result.state!=='running'&&!result.more){
   items.push({kind:'status',text:'\n'+shellStatus(result)+'\n'});
   append(items);active.current=null;locked.current=false;setBusy(false);setStatus('');return false;
  }
  append(items);active.current={id:result.id,cursor:result.cursor};setStatus(shellStatus(result));return true;
 },[append]);
 const poll=useCallback(function read(g:number){
  if(!focused.current||g!==generation.current||!active.current)return;
  const current=active.current;
  void tools.readShell(current.id,current.cursor).then((raw:string)=>{
   if(processResult(JSON.parse(raw),g))timer.current=setTimeout(()=>read(g),350);
  }).catch((e:unknown)=>{if(g===generation.current){append([{kind:'status',text:'\n[Connection lost: '+errorText(e)+']\n'}]);active.current=null;locked.current=false;setBusy(false);setStatus('');setUid(undefined);setConnectedProvider(undefined);tools.releaseShell();}});
 },[append,processResult]);
 const run=useCallback(async(cmd:string)=>{
  if(locked.current||!focused.current||!cmd.trim()||uid!==2000||!connectedProvider||connectedProvider!==selectedRef.current||AppState.currentState!=='active')return;locked.current=true;setBusy(true);setStatus('Starting…');setError('');setCommand('');setHistoryIndex(-1);Keyboard.dismiss();
  nearEnd.current=true;const g=generation.current;
  append([{kind:'command',text:'\n$ '+cmd+'\n'}]);
  try{
   const result=JSON.parse(await tools.startShell(cmd,connectedProvider)) as ShellResult;
   if(g!==generation.current)return;
   savePrefs({history:rememberCommand(prefsRef.current.history,cmd)});
   if(processResult(result,g))poll(g);
  }catch(e){if(g===generation.current){append([{kind:'status',text:'\n[Failed to start: '+errorText(e)+']\n'}]);locked.current=false;active.current=null;setBusy(false);setStatus('');setUid(undefined);setConnectedProvider(undefined);}}
 },[append,poll,processResult,savePrefs,uid,connectedProvider]);
 function submit(){
  const cmd=command.trim();if(!cmd||busy||!loaded)return;if(cmd.length>16384){setError('Command is too long');return;}
  const execute=()=>void run(cmd);
  const warn=()=>{if(potentiallyMutating(cmd))showDialog('Review shell command','This command may modify the device or delete data. App Manager protections do not apply to manually entered shell commands.\n\n'+cmd,[{text:'Cancel',style:'cancel'},{text:'Run command',style:'destructive',onPress:execute}]);else execute();};
  if(!prefsRef.current.acknowledged)showDialog('Android shell access','Commands execute through the selected access provider with shell permissions on this device. They may change settings, stop apps, or delete accessible data. Commands are saved in local history; do not enter secrets. Each command runs independently, with a fixed 30-second timeout. Cancellation cannot undo changes or guarantee stopping every descendant process.',[{text:'Cancel',style:'cancel'},{text:'I understand',onPress:()=>{savePrefs({acknowledged:true});warn();}}]);else warn();
 }
 function stop(){const id=active.current?.id;if(!id)return;setStatus('Cancellation requested…');void tools.cancelShell(id).catch((e:unknown)=>setError(errorText(e)));}
 function historyMove(delta:number){const next=Math.max(-1,Math.min(prefs.history.length-1,historyIndex+delta));setHistoryIndex(next);setCommand(next<0?'':prefs.history[next]??'');}
 function openPanel(which:'library'|'history'|'favorites'){setSearch('');setPanel(which);}
 function fill(cmd:string){setCommand(cmd);setHistoryIndex(-1);setPanel(null);}
 function openFavorite(cmd:string,index=-1){setPanel(null);setFavoriteEdit({index,name:index<0?cmd.slice(0,80):prefs.favorites[index].name,command:cmd});}
 function saveFavorite(){const f=favoriteEdit;if(!f||!f.command.trim()||!f.name.trim())return;const next=[...prefsRef.current.favorites];const entry:Favorite={name:f.name.trim(),command:f.command};if(f.index<0)next.unshift(entry);else next[f.index]=entry;savePrefs({favorites:next});setFavoriteEdit(null);notify('Favourite saved');}
 const transcript=()=> (buffer.truncated?'[Earlier console output truncated]\n':'')+buffer.lines.map(l=>l.text).join('');
 const copy=()=>void tools.copyText(transcript()).then(()=>notify('Console copied')).catch((e:unknown)=>setError(errorText(e)));
 const exportLog=()=>void (async()=>{try{if(await ensureFolder())notify('Saved · '+await tools.exportToolText('Shell Logs',transcript()));}catch(e){setError(errorText(e));}})();
 const clear=()=>setBuffer(emptyConsole);
 const options=()=>showDialog('Shell actions','',[{text:'Command history',icon:'note',onPress:()=>openPanel('history')},{text:'Favourites',icon:'bookmark',onPress:()=>openPanel('favorites')},{text:'Copy console',onPress:copy},{text:'Export retained console TXT',icon:'download',onPress:exportLog},{text:'Save battery statistics to Download',onPress:()=>fill('dumpsys -t 20 batterystats --charged > /sdcard/Download/QTools-batterystats-$(date +%Y%m%d-%H%M%S).txt 2>&1')},{text:'Clear console',icon:'trash',onPress:clear},{text:'Clear command history',style:'destructive',onPress:()=>showDialog('Clear command history?','Favourites and console output remain unchanged.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>savePrefs({history:[]})}])},{text:'Cancel',style:'cancel'}],'menu');
 return <View style={{flex:1,paddingHorizontal:12,paddingTop:ROOT_HEADER_FADE_HEIGHT,paddingBottom:keyboardVisible?4:inset.bottom+8,gap:6}}>
  {!keyboardVisible||uid!==2000?<ToolConnection uid={connectedProvider===selected?uid:undefined} daemon={selected==='daemon'} onRefresh={()=>{void q.refreshProviderStatus(true).then(()=>connect());}}/>:null}
  {!keyboardVisible?<View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><Copy muted style={{fontSize:12}}>QTools Shell · Non-PTY</Copy><View style={{flexDirection:'row',gap:8}}><Pressable accessibilityRole="button" accessibilityLabel="Favourites" onPress={()=>openPanel('favorites')} style={{padding:9}}><Glyph name="bookmark" size={20}/></Pressable><Pressable accessibilityRole="button" accessibilityLabel="Shell actions" onPress={options} style={{padding:9}}><Glyph name="menu" size={20}/></Pressable></View></View>:null}
  <View style={{flex:1,minHeight:48,borderRadius:12,backgroundColor:p.light?p.surface:'#0D0D0D',borderColor:p.line,borderWidth:1,overflow:'hidden'}}>
   {buffer.truncated?<Copy muted style={{fontSize:12,padding:8}}>Earlier output truncated · 256 KiB / 320 chunks</Copy>:null}
   <FlatList ref={list} data={buffer.lines} keyExtractor={v=>String(v.key)} contentContainerStyle={{padding:12,flexGrow:1}} keyboardShouldPersistTaps="handled" initialNumToRender={8} maxToRenderPerBatch={4} windowSize={5} updateCellsBatchingPeriod={80}
    onScroll={e=>{const n=e.nativeEvent;nearEnd.current=n.contentSize.height-n.layoutMeasurement.height-n.contentOffset.y<60;}} scrollEventThrottle={100}
    onContentSizeChange={()=>{if(nearEnd.current&&buffer.lines.length)list.current?.scrollToEnd({animated:false});}}
    renderItem={({item})=><Text style={{fontFamily:'monospace',fontSize:fixedFont,color:item.kind==='command'?p.accent:item.kind==='stderr'?p.danger:item.kind==='status'?(/Exit 0\b/.test(item.text)?p.good:/Exit [1-9]\d*|failed|timed out|incomplete/i.test(item.text)?p.danger:p.muted):p.ink,lineHeight:18,includeFontPadding:false}}>{item.kind==='command'||item.kind==='status'?item.text.replace(/^\n+|\n+$/g,''):item.text}</Text>}
    ListEmptyComponent={<Copy muted style={{fontSize:13}}>Enter a command below. Use the diagnostic library to get started.</Copy>}/>
  </View>
  {status?<Copy muted style={{fontSize:12}}>{status}</Copy>:null}<ErrorText text={error||q.providerStatusError}/>{message?<Copy style={{color:p.good,fontSize:12}}>{message}</Copy>:null}
  <View style={{flexDirection:'row',justifyContent:'space-between',gap:4}}><ToolIcon icon="up" label="Previous command" onPress={()=>historyMove(1)}/><ToolIcon icon="down" label="Next command" onPress={()=>historyMove(-1)}/><ToolIcon icon="note" label="Command library" onPress={()=>openPanel('library')}/><ToolIcon icon="bookmark" label="Favourites" onPress={()=>openPanel('favorites')}/>{busy?<ToolIcon icon="stop" label="Stop command" danger onPress={stop}/>:<ToolIcon icon="trash" label="Clear console" onPress={clear}/>}</View>
  <View style={{flexDirection:'row',alignItems:'flex-end',gap:8}}><TextInput value={command} onChangeText={v=>{setCommand(v);setHistoryIndex(-1);}} multiline maxLength={16384} autoCapitalize="none" autoCorrect={false} placeholder="Enter shell command" placeholderTextColor={p.muted} accessibilityLabel="Shell command" style={{flex:1,minHeight:50,maxHeight:120,color:p.ink,backgroundColor:p.surface,fontFamily:'monospace',fontSize:fixedFont,borderRadius:10,padding:12,textAlignVertical:'top'}}/><Pressable accessibilityRole="button" accessibilityLabel="Run command" disabled={busy||!command.trim()||!loaded||uid!==2000||connectedProvider!==selected} onPress={()=>{tap();submit();}} style={{width:50,height:50,alignItems:'center',justifyContent:'center',backgroundColor:p.accent,borderRadius:10,opacity:busy||!command.trim()||!loaded||uid!==2000||connectedProvider!==selected ? .45 : 1}}><Glyph name="play" color={p.onAccent}/></Pressable></View>
  <Modal transparent visible={panel!==null} animationType={reduce?'none':'fade'} onRequestClose={()=>setPanel(null)}><ModalFrame sheet><Surface style={{maxHeight:'100%'}}><Copy style={{fontSize:20,fontWeight:'600'}}>{panel==='library'?'Command library':panel==='history'?'Command history':'Favourites'}</Copy>{panel==='library'?<View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{Object.keys(library).map(c=><Chip key={c} title={c} active={category===c} onPress={()=>setCategory(c)}/>)}</View>:<ToolInput value={search} onChangeText={setSearch} placeholder="Search commands"/>}
  <ScrollView style={{flexGrow:0,flexShrink:1}} keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:8}}>
   {panel==='library'?library[category].map(([name,cmd])=><Row key={cmd} title={name} subtitle={cmd} onPress={()=>fill(cmd)} tail={<Pressable accessibilityLabel="Save favourite" onPress={()=>openFavorite(cmd)} style={{padding:8}}><Glyph name="bookmark" size={18}/></Pressable>}/>):panel==='history'?prefs.history.filter(c=>c.toLowerCase().includes(search.toLowerCase())).map(cmd=><Row key={cmd} title={cmd} onPress={()=>fill(cmd)} tail={<Pressable accessibilityLabel="Save favourite" onPress={()=>openFavorite(cmd)} style={{padding:8}}><Glyph name="bookmark" size={18}/></Pressable>}/>):prefs.favorites.map((f,i)=>({...f,i})).filter(f=>(f.name+' '+f.command).toLowerCase().includes(search.toLowerCase())).map(f=><View key={f.i}><Row title={f.name} subtitle={f.command} onPress={()=>fill(f.command)} tail={<Pressable accessibilityLabel="Edit favourite" onPress={()=>openFavorite(f.command,f.i)} style={{padding:8}}><Glyph name="note" size={18}/></Pressable>}/><Divider/></View>)}
  </ScrollView>{panel==='favorites'?<Action title="Save current command as favourite" disabled={!command.trim()} onPress={()=>openFavorite(command)}/>:null}<Action title="Close" onPress={()=>setPanel(null)}/></Surface></ModalFrame></Modal>
  <Modal transparent visible={favoriteEdit!==null} animationType={reduce?'none':'fade'} onRequestClose={()=>setFavoriteEdit(null)}><ModalFrame sheet>{favoriteEdit?<Surface><Copy style={{fontWeight:'600',fontSize:18}}>Favourite command</Copy><ToolInput value={favoriteEdit.name} onChangeText={v=>setFavoriteEdit(old=>old?{...old,name:v}:old)} placeholder="Name"/><ToolInput value={favoriteEdit.command} onChangeText={v=>setFavoriteEdit(old=>old?{...old,command:v}:old)} placeholder="Command" multiline/><Action title="Save favourite" primary disabled={!favoriteEdit.name.trim()||!favoriteEdit.command.trim()} onPress={saveFavorite}/>{favoriteEdit.index>=0?<Action title="Delete favourite" onPress={()=>{savePrefs({favorites:prefsRef.current.favorites.filter((_,i)=>i!==favoriteEdit.index)});setFavoriteEdit(null);}}/>:null}<Action title="Cancel" onPress={()=>setFavoriteEdit(null)}/></Surface>:null}</ModalFrame></Modal>
 </View>;
}
