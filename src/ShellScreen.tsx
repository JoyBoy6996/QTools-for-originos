import {diagnosticEvent} from './DiagnosticsClient';
import React,{useState,useRef,useCallback,useEffect,useMemo} from 'react';
import {AppState,FlatList,View,Pressable,Modal,ScrollView,Keyboard,KeyboardAvoidingView,BackHandler,StyleSheet} from 'react-native';
import {Text,TextInput} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import {visiblePolling} from './VisiblePolling';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,Divider,ErrorText,Glyph,Row,Surface,useUI,ModalFrame} from './Design';
import {tools as nativeTools,ensureFolder,errorText,useToolVisible,ToolInput,Chip} from './ToolCommon';
import {ShellPrefs,Favorite,ShellResult,ConsoleBuffer,ConsoleLine,emptyConsole,appendConsole,library as adbLibrary,rememberCommand,shellPrefs,shellStatus,moveShellHistory,insertShellClipboard,searchConsole} from './ToolsModel';
import {useQ} from './Controller';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import type {Routes} from './Routes';

const fixedFont=14;
export function ShellPage({navigation}:NativeStackScreenProps<Routes,'Shell'>){
 return <ShellConsole system={false} onBack={()=>navigation.goBack()} onAccess={()=>navigation.navigate('PrivilegeProvider')}/>;
}
export function AndroidShellPage({navigation}:NativeStackScreenProps<Routes,'AndroidShell'>){
 return <ShellConsole system onBack={()=>navigation.goBack()} onAccess={()=>navigation.navigate('SystemShellAccess')}/>;
}
const systemTools={
 copyText:(value:string)=>nativeTools.copyText(value),
 readShellClipboard:()=>nativeTools.readShellClipboard(),
 exportToolText:(kind:string,content:string)=>nativeTools.exportToolText(kind,content),
 loadToolPrefs:()=>nativeTools.loadToolPrefs(),
 saveToolPrefs:(raw:string)=>nativeTools.saveToolPrefs(raw),
 shellIdentity:()=>nativeTools.systemShellIdentity(),
 startShell:(cmd:string,provider:string)=>nativeTools.startSystemShell(cmd,provider),
 readShell:(id:string,cursor:number)=>nativeTools.readSystemShell(id,cursor),
 cancelShell:(id:string)=>nativeTools.cancelSystemShell(id),
 ackShell:(id:string,cursor:number)=>nativeTools.ackSystemShell(id,cursor),
};
const systemLibrary:typeof adbLibrary=Object.fromEntries(Object.entries(adbLibrary).map(([category,entries])=>[category,entries.filter(([,cmd])=>!cmd.includes('>')&&!cmd.startsWith('for '))]));
systemLibrary.Device=[['System identity','id'],['UID','id -u'],['SELinux context','id -Z'],['SELinux enforcement','getenforce'],...systemLibrary.Device.slice(1),['Android SDK','getprop ro.build.version.sdk']];
function ShellConsole({system,onBack,onAccess}:{system:boolean;onBack:()=>void;onAccess:()=>void}){
 const tools=system?systemTools:nativeTools,library=system?systemLibrary:adbLibrary;
 const expectedUid=system?1000:2000,expectedProvider=system?'system':'daemon',prefsKey=system?'systemShell':'shell';
 useToolVisible(system?'AndroidShell':'Shell');const {p,showDialog,tap,reduce}=useUI(),inset=useSafeAreaInsets(),q=useQ();
 const selected=system?'system':q.providerStatus?.provider??q.connection?.provider;
 const selectedRef=useRef(selected);selectedRef.current=selected;
 const [connectedProvider,setConnectedProvider]=useState<string|undefined>();
 const [uid,setUid]=useState<number|undefined>(),[buffer,setBuffer]=useState<ConsoleBuffer>(emptyConsole),[command,setCommand]=useState(''),[error,setError]=useState(''),[status,setStatus]=useState(''),[busy,setBusy]=useState(false);
 const [prefs,setPrefs]=useState<ShellPrefs>(shellPrefs(null)),prefsRef=useRef(prefs),[loaded,setLoaded]=useState(false);
 const [panel,setPanel]=useState<'library'|'history'|'favorites'|null>(null),[category,setCategory]=useState('Device'),[search,setSearch]=useState(''),[favoriteEdit,setFavoriteEdit]=useState<{index:number;name:string;command:string}|null>(null);
 const [message,setMessage]=useState(''),[historyIndex,setHistoryIndex]=useState(-1),[keyboardVisible,setKeyboardVisible]=useState(()=>Keyboard.isVisible());
 const [expanded,setExpanded]=useState(false),[menuOpen,setMenuOpen]=useState(false),[searchOpen,setSearchOpen]=useState(false),[outputQuery,setOutputQuery]=useState(''),[stopping,setStopping]=useState(false);
 const commandRef=useRef(command);commandRef.current=command;
 const draftRef=useRef(''),selectionRef=useRef({start:0,end:0}),stopRef=useRef(false);
 const isReady=uid===expectedUid&&connectedProvider===expectedProvider&&selected===expectedProvider;
 const shownLines=useMemo(()=>searchOpen?searchConsole(buffer,outputQuery):buffer.lines,[buffer,searchOpen,outputQuery]);
 const categories=['Battery','Storage','CPU','Memory','Thermal','Display','Network'] as const;

 useEffect(()=>{const show=Keyboard.addListener('keyboardDidShow',()=>setKeyboardVisible(true)),hide=Keyboard.addListener('keyboardDidHide',()=>setKeyboardVisible(false));setKeyboardVisible(Keyboard.isVisible());return()=>{show.remove();hide.remove();};},[]);
 const list=useRef<FlatList<ConsoleLine>>(null),nearEnd=useRef(true),focused=useRef(false),generation=useRef(0),locked=useRef(false),timer=useRef<ReturnType<typeof setTimeout>|null>(null),messageTimer=useRef<ReturnType<typeof setTimeout>|null>(null);
 const active=useRef<{id:string;cursor:number}|null>(null),connectLock=useRef(false);
 const append=useCallback((items:{kind:ConsoleLine['kind'];text:string}[])=>setBuffer(old=>appendConsole(old,items)),[]);
 const notify=useCallback((text:string)=>{setMessage(text);if(messageTimer.current)clearTimeout(messageTimer.current);messageTimer.current=setTimeout(()=>setMessage(''),4500);},[]);
 const savePrefs=useCallback((patch:Partial<ShellPrefs>)=>{const next=shellPrefs({...prefsRef.current,...patch});prefsRef.current=next;setPrefs(next);void tools.saveToolPrefs(JSON.stringify({[prefsKey]:next})).catch((e:unknown)=>setError(errorText(e)));},[]);
 // Detaching only pauses UI polling. Domain retains the command and bounded output.
 const completed=useRef<{id:string;cursor:number}|null>(null);
 const detach=useCallback(()=>{
  generation.current++;if(timer.current)clearTimeout(timer.current);timer.current=null;
  locked.current=false;setBusy(false);setStopping(false);stopRef.current=false;setStatus('');
  setUid(undefined);setConnectedProvider(undefined);
 },[]);
 useEffect(()=>()=>{if(messageTimer.current)clearTimeout(messageTimer.current);},[]);
 const processResult=useCallback((result:ShellResult,g:number)=>{
  if(!focused.current||AppState.currentState!=='active'||generation.current!==g)return false;
  const items:{kind:ConsoleLine['kind'];text:string}[]=[];
  if(result.truncated)items.push({kind:'status',text:'\n[Earlier native output truncated.]\n'});
  for(const c of result.chunks)items.push({kind:c.stream,text:c.text});
  if(result.state!=='running'&&!result.more){
   if(!system)diagnosticEvent('Shell','operation',result.state==='cancelled'?'cancelled':result.exit===0?'success':typeof result.exit==='number'?'failure':'unverified');
   items.push({kind:'status',text:'\n'+shellStatus(result)+'\n'});
   append(items);completed.current={id:result.id,cursor:result.cursor};active.current=null;locked.current=false;setBusy(false);setStopping(false);stopRef.current=false;setStatus('');
   void tools.ackShell(result.id,result.cursor).catch(()=>{});return false;
  }
  append(items);active.current={id:result.id,cursor:result.cursor};if(!stopRef.current)setStatus(shellStatus(result));return true;
 },[append]);
 const poll=useCallback(function read(g:number){
  if(!focused.current||AppState.currentState!=='active'||g!==generation.current||!active.current)return;
  const current=active.current;
  void tools.readShell(current.id,current.cursor).then((raw:string)=>{
   const result=JSON.parse(raw) as ShellResult;
   if(result.id!==current.id)throw Error('Unexpected shell command');
   if(processResult(result,g))timer.current=setTimeout(()=>read(g),350);
  }).catch((e:unknown)=>{if(g===generation.current){append([{kind:'status',text:'\n[Connection lost; reconnecting: '+errorText(e)+']\n'}]);detach();}});
 },[append,processResult,detach]);
 const connect=useCallback(async()=>{
  if(connectLock.current||!focused.current||AppState.currentState!=='active'||locked.current||selectedRef.current!==expectedProvider)return;
  connectLock.current=true;const g=generation.current;
  try{
   const info=JSON.parse(await tools.shellIdentity());
   if(!focused.current||AppState.currentState!=='active'||g!==generation.current||selectedRef.current!==expectedProvider)return;
   if(info.uid!==expectedUid||info.provider!==expectedProvider)throw Error('Access provider changed');
   if(info.recoverable!==true)throw Error('Update or restart Access Domain to use background shell');
   if(typeof info.jobId==='string'){
    const completedJob=completed.current;
    if(completedJob!==null&&completedJob.id===info.jobId){
     await tools.ackShell(completedJob.id,completedJob.cursor);
     if(!focused.current||g!==generation.current||AppState.currentState!=='active'||selectedRef.current!==expectedProvider)return;
    }else{
     if(active.current?.id!==info.jobId){
      append([{kind:'status',text:'\n[Recovered Domain command]\n'}]);active.current={id:info.jobId,cursor:0};
     }
     locked.current=true;setBusy(true);setStatus('Reconnecting…');poll(g);
    }
   }else if(active.current){
    append([{kind:'status',text:'\n[Previous Domain command is no longer available.]\n'}]);active.current=null;
   }
   setUid(info.uid);setConnectedProvider(info.provider);setError('');
  }catch(e){if(focused.current&&g===generation.current){setUid(undefined);setConnectedProvider(undefined);setError(errorText(e));}}
  finally{connectLock.current=false;}
 },[append,poll]);
 useFocusEffect(useCallback(()=>{
  focused.current=true;generation.current++;
  void tools.loadToolPrefs().then((raw:string)=>{if(focused.current){const v=shellPrefs(JSON.parse(raw)[prefsKey]);prefsRef.current=v;setPrefs(v);setLoaded(true);}}).catch((e:unknown)=>{if(focused.current){setError(errorText(e));setLoaded(true);}});
  if(!system)void q.refreshProviderStatus();void connect();
  const sub=AppState.addEventListener('change',state=>{if(state!=='active')detach();else if(focused.current)void connect();});
  return()=>{focused.current=false;sub.remove();detach();};
 },[connect,detach,q.refreshProviderStatus]));
 useEffect(()=>{
  if(!focused.current||system)return;
  if(connectedProvider&&connectedProvider!==selected){detach();return;}
  if(selected===expectedProvider&&q.providerStatus&&q.providerStatus.provider===selected&&q.providerStatus.connected&&q.providerStatus.authorized){if(uid!==expectedUid)void connect();}
  else if(uid===expectedUid&&q.providerStatus&&q.providerStatus.provider===selected&&(!q.providerStatus.connected||!q.providerStatus.authorized))detach();
 },[selected,q.providerStatus?.provider,q.providerStatus?.connected,q.providerStatus?.authorized,uid,connectedProvider,connect,detach]);
 useFocusEffect(useCallback(()=>{
  if(selected!==expectedProvider||!system&&uid===expectedUid&&connectedProvider===selected)return;
  const loop=visiblePolling(async()=>{if(!system)await q.refreshProviderStatus();await connect();},3000,AppState.currentState==='active');
  const sub=AppState.addEventListener('change',state=>loop.setActive(state==='active'));
  return()=>{loop.dispose();sub.remove();};
 },[uid,connectedProvider,selected,connect,q.refreshProviderStatus]));
 const run=useCallback(async(cmd:string)=>{
  if(locked.current||!focused.current||!cmd.trim()||uid!==expectedUid||connectedProvider!==expectedProvider||connectedProvider!==selectedRef.current||AppState.currentState!=='active')return;locked.current=true;setBusy(true);setStatus('Starting…');setError('');setCommand('');commandRef.current='';selectionRef.current={start:0,end:0};draftRef.current='';setHistoryIndex(-1);setStopping(false);stopRef.current=false;
  nearEnd.current=true;const g=generation.current;
  append([{kind:'command',text:'\n$ '+cmd+'\n'}]);
  savePrefs({history:rememberCommand(prefsRef.current.history,cmd)});
  try{
   const result=JSON.parse(await tools.startShell(cmd,connectedProvider)) as ShellResult;
   if(g!==generation.current)return;
   if(processResult(result,g))poll(g);
  }catch(e){if(g===generation.current){append([{kind:'status',text:'\n[Start not confirmed; reconnecting: '+errorText(e)+']\n'}]);detach();}}
 },[append,poll,processResult,savePrefs,uid,connectedProvider,detach]);
 function submit(){
  const cmd=command.trim();if(!cmd||busy||!loaded||!isReady)return;if(cmd.length>16384){setError('Command is too long');return;}
  if(system&&!Object.values(systemLibrary).flat().some(([,supported])=>supported===cmd.replace(/[ \t]+/g,' '))){setError('Unsupported system diagnostic. Use the command library.');return;}
  const execute=()=>void run(cmd);
  if(!prefsRef.current.acknowledged)showDialog('Android shell access',system?'System UID 1000 runs only the supported read-only diagnostics. History is stored locally. Commands run for up to 30 seconds.':'Commands execute through Domain with shell permissions on this device. They may change settings, stop apps, or delete accessible data. Commands are saved in local history; do not enter secrets. Commands continue through Domain when this app is closed, up to a fixed 30-second timeout. Cancellation cannot undo changes or guarantee stopping every descendant process.',[{text:'Cancel',style:'cancel'},{text:'I understand',onPress:()=>{savePrefs({acknowledged:true});execute();}}]);else execute();
 }
 function stop(){const id=active.current?.id;if(!id||stopRef.current)return;stopRef.current=true;setStopping(true);setStatus('Cancellation requested…');void tools.cancelShell(id).catch((e:unknown)=>{if(active.current?.id===id){stopRef.current=false;setStopping(false);setError(errorText(e));}});}
 function replaceCommand(value:string){commandRef.current=value;selectionRef.current={start:value.length,end:value.length};setCommand(value);}
 function historyMove(delta:number){const next=moveShellHistory(prefs.history,historyIndex,delta,commandRef.current,draftRef.current);draftRef.current=next.draft;setHistoryIndex(next.index);replaceCommand(next.command);}
 function openPanel(which:'library'|'history'|'favorites',initialCategory='Device'){if(!loaded&&which!=='library'){notify('Loading saved commands…');return;}Keyboard.dismiss();setSearch('');if(which==='library')setCategory(initialCategory);setPanel(which);}
 function fill(cmd:string){replaceCommand(cmd);setHistoryIndex(-1);draftRef.current=cmd;setPanel(null);}
 async function paste(){try{
  const g=generation.current,clip=await tools.readShellClipboard();
  if(!focused.current||g!==generation.current)return;
  if(!clip){notify('Clipboard is empty');return;}
  const next=insertShellClipboard(commandRef.current,String(clip),selectionRef.current);
  if(next===null){setError('Pasted command exceeds 16384 characters or is invalid');return;}
  replaceCommand(next);setHistoryIndex(-1);draftRef.current=next;setError('');
 }catch(e){if(focused.current)setError(errorText(e));}}
 function toggleSearch(){setMenuOpen(false);if(searchOpen){closeSearch();return;}setSearchOpen(true);setOutputQuery('');nearEnd.current=false;}
 function closeSearch(){setSearchOpen(false);setOutputQuery('');nearEnd.current=true;Keyboard.dismiss();}
 function toggleExpanded(){setMenuOpen(false);setExpanded(v=>!v);Keyboard.dismiss();}
 useFocusEffect(useCallback(()=>{const sub=BackHandler.addEventListener('hardwareBackPress',()=>{if(menuOpen){setMenuOpen(false);return true;}if(searchOpen){setSearchOpen(false);setOutputQuery('');nearEnd.current=true;return true;}if(expanded){setExpanded(false);return true;}return false;});return()=>sub.remove();},[menuOpen,searchOpen,expanded]));

 function openFavorite(cmd:string,index=-1){if(!loaded){notify('Loading saved commands…');return;}setPanel(null);setFavoriteEdit({index,name:index<0?cmd.slice(0,80):prefs.favorites[index].name,command:cmd});}
 function saveFavorite(){const f=favoriteEdit;if(!loaded||!f||!f.command.trim()||!f.name.trim())return;if(f.command.length>16384||f.command.includes('\0')){notify('Invalid or oversized command');return;}const next=[...prefsRef.current.favorites];const entry:Favorite={name:f.name.trim(),command:f.command};if(f.index<0)next.unshift(entry);else next[f.index]=entry;savePrefs({favorites:next});setFavoriteEdit(null);notify('Command saved');}
 const transcript=()=> (buffer.truncated?'[Earlier console output truncated]\n':'')+buffer.lines.map(l=>l.text).join('');
 const copy=()=>void tools.copyText(transcript()).then(()=>notify('Console copied')).catch((e:unknown)=>setError(errorText(e)));
 const exportLog=()=>void (async()=>{try{if(await ensureFolder())notify('Saved · '+await tools.exportToolText('Shell Logs',transcript()));}catch(e){setError(errorText(e));}})();
 const clear=()=>{setBuffer(emptyConsole);nearEnd.current=true;};
 const statusText=isReady?(system?'System Domain · UID 1000':'Domain active'):!system&&selected===expectedProvider&&!q.providerStatus?'Checking Domain…':'Domain inactive';
 const commandDisabled=!loaded||!isReady||!command.trim();
 const headerIcon=(icon:string,label:string,onPress:()=>void,disabled=false)=><Pressable accessibilityRole="button" accessibilityLabel={label} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={{width:44,height:44,alignItems:'center',justifyContent:'center',opacity:disabled ? .4 : 1}}><Glyph name={icon} color={p.ink} size={22}/></Pressable>;
 const shortcut=(name:string,onPress:()=>void,icon?:string)=><Pressable key={name} accessibilityRole="button" onPress={()=>{tap();onPress();}} style={{minHeight:42,paddingHorizontal:13,borderRadius:999,backgroundColor:p.raised,flexDirection:'row',alignItems:'center',gap:6}}>{icon?<Glyph name={icon} color={p.accent} size={16}/>:null}<Copy style={{fontSize:13,fontWeight:'600'}}>{name}</Copy></Pressable>;
 const menuItems=[{label:'Copy output',icon:'copy',action:copy,disabled:!buffer.lines.length},{label:'Save as TXT',icon:'download',action:exportLog,disabled:busy||!buffer.lines.length},{label:expanded?'Exit expanded view':'Expand terminal',icon:'expand',action:toggleExpanded,disabled:false},{label:'Clear terminal',icon:'trash',action:clear,disabled:busy||!buffer.lines.length}];
 return <KeyboardAvoidingView behavior="padding" keyboardVerticalOffset={0} style={{flex:1,backgroundColor:p.bg}}>
  <View style={{flex:1,minHeight:0,paddingTop:inset.top,paddingBottom:keyboardVisible?4:inset.bottom+8}}>
  <View style={{flexDirection:'row',alignItems:'center',paddingHorizontal:8,minHeight:56}}>
   {headerIcon('back',expanded?'Exit expanded view':'Back',()=>expanded?setExpanded(false):onBack())}
   <View style={{flex:1,minWidth:0,paddingHorizontal:4}}>
    <Text style={{fontSize:20,fontWeight:'600',color:p.ink}} numberOfLines={1}>{system?'Android Shell':'ADB Shell'}</Text>
    <Pressable accessibilityRole={isReady?'text':'button'} accessibilityLabel={statusText} disabled={isReady} onPress={onAccess}><Text style={{fontSize:12,color:isReady?p.good:p.muted}} numberOfLines={1}>{isReady?'● ':''}{statusText}</Text></Pressable>
   </View>
   {headerIcon('paste','Paste command',()=>void paste(),expanded)}
   {headerIcon('search','Search terminal output',toggleSearch)}
   {headerIcon('menu','Shell actions',()=>{Keyboard.dismiss();setMenuOpen(v=>!v);})}
  </View>
  {searchOpen?<View style={{flexDirection:'row',alignItems:'center',marginHorizontal:14,marginBottom:5,gap:8}}><TextInput autoFocus value={outputQuery} onChangeText={setOutputQuery} maxLength={256} autoCapitalize="none" autoCorrect={false} placeholder="Search output" placeholderTextColor={p.muted} accessibilityLabel="Search terminal output" style={{flex:1,minHeight:44,color:p.ink,backgroundColor:p.raised,borderRadius:22,paddingHorizontal:14}}/>{headerIcon('close','Close search',closeSearch)}</View>:null}
  {searchOpen&&outputQuery.trim()?<Copy muted style={{fontSize:12,paddingHorizontal:16,paddingBottom:4}}>{shownLines.length} matching output chunks</Copy>:null}
  <View style={{flex:1,minHeight:0}}>
   {buffer.truncated?<Copy muted style={{fontSize:12,paddingHorizontal:14,paddingVertical:4}}>Earlier output truncated</Copy>:null}
   <FlatList ref={list} data={shownLines} keyExtractor={v=>String(v.key)} contentContainerStyle={{paddingHorizontal:14,paddingTop:8,paddingBottom:12,flexGrow:1}} keyboardShouldPersistTaps="handled" initialNumToRender={8} maxToRenderPerBatch={4} windowSize={5} updateCellsBatchingPeriod={80} removeClippedSubviews={false}
    onScroll={e=>{if(searchOpen)return;const n=e.nativeEvent;nearEnd.current=n.contentSize.height-n.layoutMeasurement.height-n.contentOffset.y<60;}} scrollEventThrottle={100}
    onContentSizeChange={()=>{if(!searchOpen&&nearEnd.current&&buffer.lines.length)list.current?.scrollToEnd({animated:false});}}
    renderItem={({item})=><Text selectable style={{fontFamily:'monospace',fontSize:fixedFont,color:item.kind==='command'?p.good:item.kind==='stderr'?p.danger:item.kind==='status'?(/Exit 0\b/.test(item.text)?p.good:/Exit [1-9]\d*|failed|timed out|incomplete/i.test(item.text)?p.danger:p.muted):p.ink,lineHeight:19,includeFontPadding:false}}>{item.kind==='command'||item.kind==='status'?item.text.replace(/^\n+|\n+$/g,''):item.text}</Text>}
    ListEmptyComponent={<Copy muted style={{fontSize:13}}>{searchOpen&&outputQuery.trim()?'No matching output':isReady?'Enter a command.':system?'Activate System UID in Access.':'Start or select Domain in Access.'}</Copy>}/>
  </View>
  <View style={{paddingHorizontal:14,gap:5}}>
   {status?<Copy muted style={{fontSize:12}}>{status}</Copy>:null}<ErrorText text={error||(!system&&!isReady&&selected===expectedProvider?q.providerStatusError:undefined)}/>{message?<Copy style={{color:p.good,fontSize:12}}>{message}</Copy>:null}
  </View>
  {!expanded?<View style={{gap:8,paddingTop:4}}>
   <ScrollView horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" style={{flexGrow:0,flexShrink:0}} contentContainerStyle={{paddingHorizontal:12,gap:7,alignItems:'center'}}>
    {shortcut('History',()=>openPanel('history'),'history')}{shortcut('Saved',()=>openPanel('favorites'),'bookmark')}{shortcut('Library',()=>openPanel('library'),'note')}{categories.map(c=>shortcut(c,()=>openPanel('library',c)))}
   </ScrollView>
   <View style={{flexDirection:'row',alignItems:'flex-end',gap:2,paddingHorizontal:12}}>
    <TextInput value={command} onChangeText={v=>{commandRef.current=v;setCommand(v);setHistoryIndex(-1);draftRef.current=v;}} onSelectionChange={e=>{selectionRef.current=e.nativeEvent.selection;}} multiline maxLength={16384} autoCapitalize="none" autoCorrect={false} placeholder="Command" placeholderTextColor={p.muted} accessibilityLabel="Shell command" style={{flex:1,minHeight:48,maxHeight:120,color:p.ink,backgroundColor:p.surface,fontFamily:'monospace',fontSize:fixedFont,borderRadius:24,paddingHorizontal:15,paddingVertical:12,textAlignVertical:'center'}}/>
    {headerIcon('up','Previous command',()=>historyMove(1),!prefs.history.length||historyIndex>=prefs.history.length-1)}
    {headerIcon('down','Next command',()=>historyMove(-1),historyIndex<0)}
    <Pressable accessibilityRole="button" accessibilityLabel={busy?'Stop command':'Run command'} accessibilityState={{disabled:busy?stopping||!active.current:commandDisabled}} disabled={busy?stopping||!active.current:commandDisabled} onPress={()=>{tap();busy?stop():submit();}} style={{width:48,height:48,alignItems:'center',justifyContent:'center',backgroundColor:busy?p.danger:p.accent,borderRadius:24,opacity:(busy?stopping||!active.current:commandDisabled) ? .45 : 1}}><Glyph name={busy?'stop':'send'} color={p.onAccent} size={21}/></Pressable>
   </View>
  </View>:busy?<View style={{alignItems:'flex-end',paddingHorizontal:14}}>{headerIcon('stop','Stop command',stop,stopping||!active.current)}</View>:null}
  {menuOpen?<View style={StyleSheet.absoluteFillObject}><Pressable accessibilityLabel="Dismiss shell menu" onPress={()=>setMenuOpen(false)} style={StyleSheet.absoluteFillObject}/><View accessibilityViewIsModal style={{position:'absolute',top:inset.top+52,right:12,backgroundColor:p.surface,borderRadius:18,padding:6,minWidth:196,elevation:8}}>{menuItems.map(item=><Pressable key={item.label} accessibilityRole="button" accessibilityState={{disabled:item.disabled}} disabled={item.disabled} onPress={()=>{setMenuOpen(false);item.action();}} style={{minHeight:48,flexDirection:'row',gap:10,alignItems:'center',paddingHorizontal:12,opacity:item.disabled ? .4 : 1}}><Glyph name={item.icon} color={p.muted} size={18}/><Copy>{item.label}</Copy></Pressable>)}</View></View>:null}
  </View>
  <Modal transparent visible={panel!==null} animationType={reduce?'none':'fade'} onRequestClose={()=>setPanel(null)}><ModalFrame sheet><Surface style={{maxHeight:'100%'}}><Copy style={{fontSize:20,fontWeight:'600'}}>{panel==='library'?'Command library':panel==='history'?'Command history':'Saved commands'}</Copy>{panel==='library'?<ScrollView horizontal showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled" style={{flexGrow:0,flexShrink:0}} contentContainerStyle={{gap:6}}>{Object.keys(library).map(c=><Chip key={c} title={c} active={category===c} onPress={()=>setCategory(c)}/>)}</ScrollView>:null}<ToolInput value={search} onChangeText={setSearch} placeholder="Search commands"/>
  <ScrollView style={{flexGrow:0,flexShrink:1}} keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:8}}>
   {panel==='library'?(library[category]??[]).filter(([name,cmd])=>(name+' '+cmd).toLowerCase().includes(search.toLowerCase())).map(([name,cmd])=><Row key={cmd} title={name} subtitle={cmd} onPress={()=>fill(cmd)} tail={<Pressable accessibilityLabel="Save command" onPress={()=>openFavorite(cmd)} style={{padding:8}}><Glyph name="bookmark" size={18}/></Pressable>}/>):panel==='history'?prefs.history.filter(c=>c.toLowerCase().includes(search.toLowerCase())).map(cmd=><Row key={cmd} title={cmd} onPress={()=>fill(cmd)} tail={<Pressable accessibilityLabel="Save command" onPress={()=>openFavorite(cmd)} style={{padding:8}}><Glyph name="bookmark" size={18}/></Pressable>}/>):prefs.favorites.map((f,i)=>({...f,i})).filter(f=>(f.name+' '+f.command).toLowerCase().includes(search.toLowerCase())).map(f=><View key={f.i}><Row title={f.name} subtitle={f.command} onPress={()=>fill(f.command)} tail={<Pressable accessibilityLabel="Edit saved command" onPress={()=>openFavorite(f.command,f.i)} style={{padding:8}}><Glyph name="note" size={18}/></Pressable>}/><Divider/></View>)}
  </ScrollView>{panel==='history'?<Action title="Clear history" disabled={!prefs.history.length} onPress={()=>{setPanel(null);showDialog('Clear command history?','Saved commands and terminal output remain unchanged.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>{savePrefs({history:[]});setHistoryIndex(-1);}}]);}}/>:null}{panel==='favorites'?<Action title="Save current command" disabled={!command.trim()} onPress={()=>openFavorite(command)}/>:null}<Action title="Close" onPress={()=>setPanel(null)}/></Surface></ModalFrame></Modal>
  <Modal transparent visible={favoriteEdit!==null} animationType={reduce?'none':'fade'} onRequestClose={()=>setFavoriteEdit(null)}><ModalFrame sheet>{favoriteEdit?<Surface><Copy style={{fontWeight:'600',fontSize:18}}>Saved command</Copy><ToolInput value={favoriteEdit.name} onChangeText={v=>setFavoriteEdit(old=>old?{...old,name:v}:old)} placeholder="Name"/><ToolInput value={favoriteEdit.command} onChangeText={v=>setFavoriteEdit(old=>old?{...old,command:v}:old)} placeholder="Command" multiline/><Action title="Save command" primary disabled={!favoriteEdit.name.trim()||!favoriteEdit.command.trim()} onPress={saveFavorite}/>{favoriteEdit.index>=0?<Action title="Delete saved command" onPress={()=>{savePrefs({favorites:prefsRef.current.favorites.filter((_,i)=>i!==favoriteEdit.index)});setFavoriteEdit(null);}}/>:null}<Action title="Cancel" onPress={()=>setFavoriteEdit(null)}/></Surface>:null}</ModalFrame></Modal>
 </KeyboardAvoidingView>;
}
