import {diagnosticEvent} from './DiagnosticsClient';
import {ROOT_HEADER_FADE_HEIGHT} from './UIModel';
import React,{useState,useRef,useCallback,useEffect,useMemo} from 'react';
import {AppState,DeviceEventEmitter,FlatList,View,Pressable,Share} from 'react-native';
import {Text} from './Fonts';
import {useFocusEffect} from '@react-navigation/native';
import type {NativeStackScreenProps} from '@react-navigation/native-stack';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {useQ} from './Controller';
import {Action,Copy,Divider,ErrorText,Glyph,Loading,Row,Section,Surface,useUI,ScreenContext,FloatingPanel} from './Design';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import type {Routes} from './Routes';
import {AppAction,AppRow,Inventory,Operation,AppPrefs,actionDenied,actionTitles,appPrefs,dateText,filters,risks,sorts,riskColor,selectApps,sizeText,valueText,unavailable,storageBreakdown} from './ToolsModel';
import {tools,bridge,ensureFolder,errorText,useToolVisible,ToolConnection,ToolInput,Chip,ToolIcon} from './ToolCommon';
import {SegmentedPill} from './SegmentedPill';

type InstallStatus={state?:string;message?:string;package?:string;versionCode?:number};
function RiskLabel({app}:{app:AppRow}){const {p}=useUI(),color=riskColor(app.risk,p.light);return <View style={{flexDirection:'row',alignItems:'center',gap:5}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:color}}/><Copy style={{fontSize:12,color,fontWeight:'600'}}>{app.risk}{app.risk==='Critical'?' · Protected':''}</Copy></View>;}
function AppLine({app,selected,multi,onPress,onLongPress}:{app:AppRow;selected:boolean;multi:boolean;onPress:()=>void;onLongPress:()=>void}){
 const {p}=useUI();return <Pressable accessibilityRole="button" accessibilityState={multi?{selected}:undefined} onPress={onPress} onLongPress={onLongPress} style={({pressed})=>({flexDirection:'row',alignItems:'center',gap:10,paddingVertical:7,paddingHorizontal:8,backgroundColor:selected?p.raised:p.surface,borderRadius:14,opacity:pressed ? .7 : 1})}>
  {multi?<View style={{width:23,height:23,borderRadius:6,borderWidth:1,borderColor:selected?p.accent:p.line,backgroundColor:selected?p.accent:p.surface,alignItems:'center',justifyContent:'center'}}>{selected?<Glyph name="check" size={16} color={p.onAccent}/>:null}</View>:null}
  <GameIcon pkg={app.pkg} label={app.label} size={36}/><View style={{flex:1,minWidth:0,gap:2}}><Text numberOfLines={2} style={{fontSize:14,fontWeight:'600',color:p.ink}}>{app.label}</Text><Text numberOfLines={1} style={{fontSize:12,color:p.muted}}>{app.pkg}</Text><RiskLabel app={app}/><Copy muted style={{fontSize:12}}>{app.system?'System':'User'} · {!app.installed?'Removed':app.enabled?'Enabled':'Disabled'}</Copy></View>
  <View style={{alignItems:'flex-end',gap:6}}><Copy style={{fontSize:12}}>{sizeText(app.apkBytes)}</Copy>{!multi?<Glyph name={app.risk==='Critical'?'shield':'next'} size={16} color={app.risk==='Critical'?p.danger:p.muted}/>:null}</View>
 </Pressable>;
}
function confirmMessage(action:AppAction,app:AppRow){
 const prefix=app.label+'\n'+app.pkg+'\nRisk: '+app.risk;
 if(action==='uninstall')return prefix+'\n\nRemove this app for the current Android user. App data may be deleted. System APKs remain on firmware, but restoration is not guaranteed.';
 if(action==='disable')return prefix+'\n\nThe application will stop functioning until enabled again. No automatic data clearing.'+(app.risk==='Expert'||app.risk==='Advanced'?'\nThis may affect other device features.':'');
 if(action==='clearData')return prefix+'\n\nPermanently erase app data, accounts and settings. This cannot be undone.';
 if(action==='forceStop')return prefix+'\n\nStop the application. Android may restart it later.';
 return prefix+'\n\n'+(action==='restore'?'Restore the system package for the current user. Deleted data will not be restored.':'Enable the application again.');
}
export function AppManagerPage({navigation}:NativeStackScreenProps<Routes,'AppManager'>){
 useToolVisible('AppManager');const {p,showDialog}=useUI(),inset=useSafeAreaInsets(),q=useQ();
 const daemon=q.connection?.provider==='daemon';
 const [data,setData]=useState<Inventory|null>(null),[prefs,setPrefs]=useState<AppPrefs>(appPrefs(null)),[query,setQuery]=useState(''),[busy,setBusy]=useState(false),[error,setError]=useState(''),[selected,setSelected]=useState<string[]>([]),[multi,setMulti]=useState(false),[progress,setProgress]=useState('');
 const live=useRef(false),request=useRef(false),batch=useRef(false),prefsRef=useRef(prefs);prefsRef.current=prefs;
 const [panel,setPanel]=useState<'filters'|'actions'|null>(null),afterPanel=useRef<(()=>void)|null>(null);
 const prefsQueue=useRef<Promise<void>>(Promise.resolve()),prefsVersion=useRef(0);
 useEffect(()=>{if(!panel&&afterPanel.current){const run=afterPanel.current;afterPanel.current=null;if(live.current)run();}},[panel]);
 const closePanel=(next?:()=>void)=>{afterPanel.current=next??null;setPanel(null);};
 const refresh=useCallback(async()=>{if(request.current||batch.current)return;request.current=true;setBusy(true);setError('');try{const next=JSON.parse(await tools.inventory()) as Inventory;if(live.current)setData(next);}catch(e){if(live.current){setError(errorText(e));setData(null);}}finally{request.current=false;if(live.current)setBusy(false);}},[]);
 useFocusEffect(useCallback(()=>{live.current=true;tools.watchPackages(true);const token=prefsVersion.current;void prefsQueue.current.then(()=>tools.loadToolPrefs()).then((raw:string)=>{if(live.current&&token===prefsVersion.current){const next=appPrefs(JSON.parse(raw).manager);prefsRef.current=next;setPrefs(next);}}).catch(()=>{});void refresh();const sub=AppState.addEventListener('change',state=>{if(state==='active'&&live.current)void refresh();});return()=>{live.current=false;afterPanel.current=null;setPanel(null);sub.remove();tools.watchPackages(false);};},[refresh]));
 useEffect(()=>{const sub=DeviceEventEmitter.addListener('qtools.packagesChanged',()=>{if(live.current&&!batch.current&&AppState.currentState==='active')void refresh();});return()=>sub.remove();},[refresh]);
 const updatePrefs=(patch:Partial<AppPrefs>)=>{prefsVersion.current++;const next={...prefsRef.current,...patch};prefsRef.current=next;setPrefs(next);prefsQueue.current=prefsQueue.current.catch(()=>{}).then(async()=>{await tools.saveToolPrefs(JSON.stringify({manager:next}));}).catch((e:unknown)=>{if(live.current)setError(errorText(e));});};
 const rows=data?.rows??[];
 const shown=useMemo(()=>selectApps(rows,prefs.filter,prefs.risk,query,prefs.sort,prefs.descending),[rows,prefs,query]);
 const installed=rows.filter(a=>a.installed),chosen=rows.filter(a=>selected.includes(a.pkg));
 const select=(pkg:string)=>setSelected(old=>old.includes(pkg)?old.filter(x=>x!==pkg):[...old,pkg]);
 const performBatch=async(action:AppAction,eligible:AppRow[])=>{
  if(batch.current)return;batch.current=true;setBusy(true);setError('');
  const results:string[]=[];
  try{
   if(action==='backup'&&!await ensureFolder())return;
   for(let i=0;i<eligible.length;i++){
    if(!live.current||AppState.currentState!=='active'){results.push('Remaining actions cancelled because App Manager is not active');break;}
    const app=eligible[i];setProgress((i+1)+' / '+eligible.length+' · '+app.label);
    try{
     const result=action==='backup'?{ok:true,message:await tools.backupApk(app.pkg)}:JSON.parse(await tools.packageAction(app.pkg,action,app.risk));
     diagnosticEvent('AppManager','operation',result.ok?'success':'failure');results.push((result.ok?'✓ ':'✕ ')+app.label+' — '+result.message);
    }catch(e){diagnosticEvent('AppManager','operation','failure');results.push('✕ '+app.label+' — '+errorText(e));}
   }
   if(live.current){setSelected([]);setMulti(false);showDialog('Operation results',results.join('\n\n'));}
  }catch(e){setError(errorText(e));}finally{batch.current=false;setProgress('');setBusy(false);if(live.current)void refresh();}
 };
 function batchMenu(action:AppAction){
  if(chosen.length>50){showDialog('Batch limit','Select up to 50 applications per operation so the affected packages can be reviewed.');return;}
  const eligible=chosen.filter(a=>actionDenied(a,action,true)==null),restricted=chosen.filter(a=>actionDenied(a,action,true)!=null);
  const message=eligible.length+' eligible · '+restricted.length+' restricted\n\n'+eligible.map(a=>a.label+' · '+a.risk).join('\n')+(restricted.length?'\n\nSkipped:\n'+restricted.map(a=>a.label+' — '+actionDenied(a,action,true)).join('\n'):'')+'\n\nNative protection and dependency checks are repeated for every package.'+(action==='uninstall'?'\nApp data may be permanently deleted.':'');
  showDialog(actionTitles[action]+' selected apps?',message,[{text:'Cancel',style:'cancel'},...(eligible.length?[{text:actionTitles[action]+' '+eligible.length,onPress:()=>void performBatch(action,eligible),style:action==='uninstall'?'destructive' as const:'default' as const}]:[])]);
 }
 const updateDatabase=()=>showDialog('Update package database?','Fetch the current UAD-ng database from its official source. Schema and Git blob checksum are verified; bundled risk levels cannot be reduced.',[{text:'Cancel',style:'cancel'},{text:'Update',onPress:()=>{if(batch.current||request.current)return;batch.current=true;setBusy(true);setProgress('Updating UAD-ng…');void tools.databaseUpdate().then(()=>showDialog('Database updated','The verified database is now active.')).catch((e:unknown)=>setError(errorText(e))).finally(()=>{batch.current=false;setBusy(false);setProgress('');void refresh();});}}]);
 const databaseMenu=()=>showDialog('Package database','UAD-ng classifications are advisory. Unknown system packages and critical components are protected. No recommendation guarantees safety.',[{text:'Update database',onPress:updateDatabase},{text:'Open-source notices',onPress:()=>void tools.databaseNotice().then((s:string)=>showDialog('Open-source notices',s)).catch((e:unknown)=>setError(errorText(e)))},{text:'Close',style:'cancel'}],'menu');
 const filterMenu=()=>setPanel('filters');
 const overflow=()=>setPanel('actions');
 const panelActions=[
  {title:'UAD-ng protection',icon:'shield',run:databaseMenu},
  {title:'Install APKs',icon:'download',run:()=>navigation.navigate('ApkInstall')},
  {title:'Operation history',icon:'note',run:()=>navigation.navigate('AppHistory')},
  {title:multi?'Exit selection':'Select apps',icon:'check',run:()=>{setMulti(v=>!v);setSelected([]);}},
 ];
 const wrap={flexDirection:'row' as const,flexWrap:'wrap' as const,justifyContent:'center' as const,gap:6};
 const header=<View style={{gap:8}}>
  <ScreenContext icon="package">Review installed applications, classifications and available management actions.</ScreenContext>
  <ToolConnection daemon={daemon} uid={data?.uid} onRefresh={()=>void refresh()}/>
  <Surface style={{padding:8,borderRadius:14}}><View style={{flexDirection:'row',alignItems:'center'}}>{([['Installed',installed.length],['User',installed.filter(a=>!a.system).length],['System',installed.filter(a=>a.system).length]] as [string,number][]).map(([label,count])=><View key={label} style={{flex:1,alignItems:'center',gap:1}}><Copy style={{fontSize:20,fontWeight:'600',color:p.accent}}>{data?count:unavailable}</Copy><Copy muted style={{fontSize:12}}>{label}</Copy></View>)}<ToolIcon icon="menu" label="App Manager actions" onPress={overflow}/></View></Surface>
  <View style={{flexDirection:'row',alignItems:'center',gap:6}}><View style={{flex:1}}><ToolInput value={query} onChangeText={setQuery} placeholder="Search apps" pill/></View><ToolIcon icon="sliders" label="Filter and sort" onPress={filterMenu}/></View>
  <SegmentedPill items={filters} selected={prefs.filter} onSelect={filter=>updatePrefs({filter})}/>
  <ErrorText text={error}/>{progress?<Loading text={progress}/>:null}
  {multi?<Surface><Row title={selected.length+' selected'} tail={<Chip title="Select visible" onPress={()=>setSelected(old=>[...new Set([...old,...shown.map(a=>a.pkg)])])}/>}/><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{(['disable','enable','uninstall','restore','backup'] as AppAction[]).map(action=><Chip key={action} title={actionTitles[action]} onPress={()=>{if(!busy&&selected.length)batchMenu(action);}}/>)}</View><Chip title="Clear selection" onPress={()=>setSelected([])}/></Surface>:null}
 </View>;
 return <View style={{flex:1,paddingHorizontal:16}}><FlatList ListHeaderComponent={header} data={shown} keyExtractor={a=>a.pkg} contentContainerStyle={{paddingTop:ROOT_HEADER_FADE_HEIGHT,paddingBottom:inset.bottom+16,gap:3}} keyboardShouldPersistTaps="handled" refreshing={busy&&!progress} onRefresh={()=>void refresh()} initialNumToRender={12} windowSize={7}
  renderItem={({item})=><AppLine app={item} multi={multi} selected={selected.includes(item.pkg)} onPress={()=>{if(busy)return;if(multi)select(item.pkg);else navigation.navigate('AppDetails',{pkg:item.pkg});}} onLongPress={()=>{if(!busy){setMulti(true);select(item.pkg);}}}/>} ListEmptyComponent={!data&&busy?<Loading/>:<Copy muted>{data?'No matching applications':daemon?'Activate QTools Domain to load applications': 'Connect Shizuku to load applications'}</Copy>}/>
 {panel==='filters'?<FloatingPanel title="Filter & sort" onDismiss={()=>closePanel()}>
  <Copy muted style={{textAlign:'center',fontSize:13}}>Risk classification</Copy>
  <View style={wrap}>{risks.map(r=><Chip key={r} title={r} active={prefs.risk===r} onPress={()=>updatePrefs({risk:r})}/>)}</View>
  <Divider/><Copy muted style={{textAlign:'center',fontSize:13}}>Sort by</Copy>
  <View style={wrap}>{sorts.map(sort=><Chip key={sort} title={sort} active={prefs.sort===sort} onPress={()=>updatePrefs({sort})}/>)}</View>
  <Divider/><SegmentedPill items={['Ascending','Descending'] as const} selected={prefs.descending?'Descending':'Ascending'} onSelect={order=>updatePrefs({descending:order==='Descending'})}/>
  <Action title="Reset filters" onPress={()=>updatePrefs(appPrefs(null))}/><Action title="Close" onPress={()=>closePanel()}/>
 </FloatingPanel>:null}
 {panel==='actions'?<FloatingPanel title="App Manager" onDismiss={()=>closePanel()}>
  <View style={wrap}>{panelActions.map(a=><Pressable key={a.title} accessibilityRole="button" accessibilityLabel={a.title} onPress={()=>closePanel(a.run)} style={({pressed})=>({flexBasis:'22%',flexGrow:1,minWidth:68,minHeight:68,paddingVertical:8,paddingHorizontal:3,alignItems:'center',justifyContent:'center',gap:5,borderRadius:24,opacity:pressed ? .65 : 1})}><Glyph name={a.icon} size={23} color={p.accent}/><Copy style={{fontSize:12,textAlign:'center'}}>{a.title}</Copy></Pressable>)}</View>
  <Action title="Close" onPress={()=>closePanel()}/>
 </FloatingPanel>:null}</View>;
}
export function AppDetailsPage({route,navigation}:NativeStackScreenProps<Routes,'AppDetails'>){
 useToolVisible('AppDetails');const {p,showDialog}=useUI(),[app,setApp]=useState<AppRow|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[perms,setPerms]=useState(false),[parts,setParts]=useState(false),[infoOpen,setInfoOpen]=useState(false),[message,setMessage]=useState('');
 const lock=useRef(false),live=useRef(false),reading=useRef(false),repeat=useRef(false),pkg=route.params.pkg;
 const load=useCallback(async()=>{if(reading.current){repeat.current=true;return;}reading.current=true;try{do{repeat.current=false;try{const next=JSON.parse(await tools.inspectPackage(pkg)) as AppRow;if(live.current){setApp(next);setError('');navigation.setOptions({title:next.label});}}catch(e){if(live.current)setError(errorText(e));}}while(live.current&&repeat.current);}finally{reading.current=false;}},[pkg,navigation]);
 useFocusEffect(useCallback(()=>{live.current=true;void load();const sub=AppState.addEventListener('change',state=>{if(state==='active'&&live.current&&!lock.current)void load();});return()=>{live.current=false;sub.remove();};},[load]));
 const act=async(action:AppAction,a:AppRow)=>{if(lock.current)return;lock.current=true;setBusy(true);setError('');setMessage('');try{
  if(action==='backup'){if(!await ensureFolder())return;setMessage('Saved · '+await tools.backupApk(a.pkg));diagnosticEvent('AppManager','operation','success');}
  else{const result=JSON.parse(await tools.packageAction(a.pkg,action,a.risk));diagnosticEvent('AppManager','operation',result.ok?'success':'failure');if(result.ok){setMessage(result.message);if(action==='uninstall'&&!a.system)showDialog('Application removed',result.message,[{text:'Done',onPress:()=>navigation.goBack()}]);}else setError(result.message);}
 }catch(e){diagnosticEvent('AppManager','operation','failure');setError(errorText(e));}finally{lock.current=false;setBusy(false);if(live.current)void load();}};
 if(!app)return <PageScroll><ErrorText text={error}/>{error?<Action title="Retry" onPress={()=>void load()}/>:<Loading/>}</PageScroll>;
 const a=app,storage=storageBreakdown(a.storage);
 function ask(action:AppAction){const reason=actionDenied(a,action);if(reason){showDialog('Operation restricted',reason+(a.description?'\n\n'+a.description:''));return;}
  if(action==='backup'){void act(action,a);return;}
  const execute=()=>void act(action,a),extra=action==='disable'&&(a.risk==='Expert'||a.risk==='Advanced');
  showDialog(actionTitles[action]+' application?',confirmMessage(action,a),[{text:'Cancel',style:'cancel'},{text:extra?'Review risk':actionTitles[action],style:action==='uninstall'||action==='clearData'?'destructive':'default',onPress:extra?()=>showDialog('Confirm '+a.risk.toLowerCase()+' risk','Disabling may break important functions. Recovery is not guaranteed. Continue only if you understand the package description.',[{text:'Cancel',style:'cancel'},{text:'Disable app',style:'destructive',onPress:execute}]):execute}]);
 }
 const fields:[string,string][]=[['Version',valueText(a.version)],['Version code',valueText(a.versionCode)],['Target SDK',valueText(a.targetSdk)],['Minimum SDK',valueText(a.minSdk)],['Architecture',a.architectures===null||a.architectures===undefined?unavailable:a.architectures.length?a.architectures.join(', '):'No native libraries detected'],['APK size',sizeText(a.apkBytes)],['Installer',valueText(a.installer)],['Installed',dateText(a.installedAt)],['Updated',dateText(a.updatedAt)]];
 const report=()=>JSON.stringify(a,null,2);
 const invoke=(fn:()=>Promise<unknown>)=>{setError('');void fn().catch(e=>setError(errorText(e)));};
 return <PageScroll><Surface style={{padding:16,gap:12}}><View style={{flexDirection:'row',alignItems:'center',gap:12}}><GameIcon pkg={a.pkg} label={a.label}/><View style={{flex:1,gap:4}}><Copy style={{fontSize:19,fontWeight:'600'}}>{a.label}</Copy><Copy muted style={{fontSize:12}}>{a.pkg}</Copy><RiskLabel app={a}/><Copy muted style={{fontSize:12}}>{a.system?'System app':'User app'} · {!a.installed?'Removed':a.enabled?'Enabled':'Disabled'}</Copy></View></View>
 <View style={{flexDirection:'row',flexWrap:'wrap',justifyContent:'center',alignItems:'stretch',gap:6}}>{a.launchable&&a.enabled?<View style={{flexBasis:'29%',flexGrow:1,minWidth:90}}><Chip fill title="Launch" onPress={()=>invoke(()=>bridge.launchApp(a.pkg))}/></View>:null}{a.installed?<><View style={{flexBasis:'29%',flexGrow:1,minWidth:90}}><Chip fill title="Force stop" disabled={busy} onPress={()=>ask('forceStop')}/></View><View style={{flexBasis:'29%',flexGrow:1,minWidth:90}}><Chip fill title="App info" onPress={()=>invoke(()=>tools.openAppInfo(a.pkg))}/></View></>:null}</View></Surface>
 <Surface><Copy style={{fontWeight:'600',color:riskColor(a.risk,p.light)}}>{a.risk==='Critical'?'Protected package':a.risk+' classification'}</Copy>{a.upstreamRisk&&a.upstreamRisk!==a.risk?<Copy muted>Upstream: {a.upstreamRisk}</Copy>:null}<Copy>{a.risk==='Critical'?'Native protection takes precedence over upstream recommendations. '+(a.description??''):a.description||'No upstream description is available. Unclassified system packages are not assumed safe.'}</Copy>{a.neededBy?.length?<Copy style={{color:p.warning}}>Required by installed packages: {a.neededBy.join(', ')}</Copy>:null}{a.dependencies?.length?<Copy muted>Known dependencies: {a.dependencies.join(', ')}</Copy>:null}</Surface>
 <Surface style={{padding:10,gap:4}}><Row title="Application information" subtitle={infoOpen?'Tap to collapse':a.version??unavailable} onPress={()=>setInfoOpen(v=>!v)}/>{infoOpen?fields.map(([label,v],i)=><React.Fragment key={label}>{i>0?<Divider/>:null}<View style={{flexDirection:'row',alignItems:'center',gap:12,paddingVertical:5}}><Copy muted style={{flex:1,fontSize:12}}>{label}</Copy><Copy style={{maxWidth:'65%',textAlign:'right',fontSize:13}}>{v}</Copy></View></React.Fragment>):null}</Surface>
 <Section>Storage</Section><Surface style={{padding:16,gap:8}}>
 <View style={{flexDirection:'row',alignItems:'center',justifyContent:'space-between'}}><View><Copy muted style={{fontSize:12}}>Total storage</Copy><Copy style={{fontSize:24,fontWeight:'600'}}>{sizeText(storage?.total)}</Copy></View><ToolIcon icon="storage" label="Refresh storage statistics" onPress={()=>void load()}/></View>
 {storage&&storage.total>0?<View style={{height:8,borderRadius:4,overflow:'hidden',flexDirection:'row',backgroundColor:p.raised}}>{([['app',p.accent],['data',p.good],['cache',p.warning]] as const).map(([key,color])=><View key={key} style={{flex:storage[key],backgroundColor:color}}/>)}</View>:null}
 {([['App size',storage?.app,p.accent],['User data',storage?.data,p.good],['Cache',storage?.cache,p.warning]] as const).map(([label,value,color])=><View key={label} style={{flexDirection:'row',alignItems:'center',gap:7}}><View style={{width:7,height:7,borderRadius:4,backgroundColor:color}}/><Copy muted style={{flex:1,fontSize:13}}>{label}</Copy><Copy style={{fontSize:13}}>{sizeText(value)}</Copy></View>)}
 <Copy muted style={{fontSize:12}}>{storage?'Source: '+(a.storageSource??'Android'):(a.storageError??'Storage statistics unavailable')}</Copy>
 {!storage&&a.storageAccessRequired?<><Copy muted style={{fontSize:12}}>Optional Usage Access lets QTools read app storage totals. Grant it in Android settings, then return here.</Copy><Action title="Allow Usage Access" onPress={()=>invoke(()=>tools.usageAccessSettings())}/></>:null}
 {a.installed?<Row title="Manage storage & cache" subtitle="Android app settings" onPress={()=>invoke(()=>tools.openAppInfo(a.pkg))}/>:null}</Surface>
 <Surface style={{padding:10,gap:4}}><Row title="APK components" subtitle={a.parts?String(a.parts.length)+' files · '+sizeText(a.apkBytes):unavailable} onPress={()=>setParts(v=>!v)}/>{parts?a.parts?.map(f=><Row key={f.name} title={f.name} tail={<Copy>{sizeText(f.bytes)}</Copy>}/>):null}</Surface>
 <Surface style={{padding:10,gap:4}}><Row title="Permissions" icon="shield" subtitle={a.permissions?String(a.permissions.length)+' declared':unavailable} onPress={()=>setPerms(v=>!v)}/>{perms?a.permissions?.map((v,i)=><View key={i} style={{gap:3}}><Copy style={{fontSize:12}}>{v.name}</Copy><Copy style={{fontSize:12,color:v.granted===true?p.good:v.granted===false?p.muted:p.warning}}>{v.granted===null?unavailable:v.granted?'Granted':'Not granted'}</Copy></View>):null}</Surface>
 <Section>Management</Section><Surface style={{padding:12,gap:8}}>{(a.installed?['backup',a.enabled?'disable':'enable','clearData','uninstall']:['restore']).map(raw=>{const action=raw as AppAction,denied=actionDenied(a,action);return <Row key={action} title={actionTitles[action]} icon={action==='backup'?'download':action==='uninstall'?'trash':action==='enable'||action==='restore'?'check':'shield'} subtitle={denied??(action==='uninstall'&&a.system?'Current user only':undefined)} tail={action==='uninstall'||action==='clearData'?<Glyph name="trash" size={18} color={p.danger}/>:null} disabled={busy} onPress={()=>ask(action)}/>})}<Divider/><Row title="Copy package name" onPress={()=>invoke(async()=>{await tools.copyText(a.pkg);setMessage('Package name copied');})}/><Row title="Share application information" onPress={()=>invoke(()=>Share.share({message:report()}))}/><Row title="Save application report" onPress={()=>invoke(async()=>{if(await ensureFolder())setMessage('Saved · '+await tools.exportToolText('App Reports',report()));})}/></Surface>
 {busy?<Loading text="Working…"/>:null}<ErrorText text={error}/>{message?<Surface><Copy style={{color:p.good}}>{message}</Copy></Surface>:null}<Copy muted style={{fontSize:12}}>{unavailable} — reading unavailable. Package removal is device-specific.</Copy></PageScroll>;
}
export function AppHistoryPage(){
 useToolVisible('AppHistory');const {p,showDialog}=useUI(),[rows,setRows]=useState<Operation[]>([]),[error,setError]=useState(''),[busy,setBusy]=useState(false);
 const load=useCallback(()=>{setBusy(true);void tools.packageHistory().then((s:string)=>setRows(JSON.parse(s))).catch((e:unknown)=>setError(errorText(e))).finally(()=>setBusy(false));},[]);
 useFocusEffect(useCallback(()=>{load();},[load]));
 const recover=(r:Operation)=>{const action=r.action==='disable'?'enable':'restore';showDialog(actionTitles[action]+' package?',r.pkg+'\nRestoration does not recover erased data.',[{text:'Cancel',style:'cancel'},{text:actionTitles[action],onPress:()=>{setBusy(true);void tools.inspectPackage(r.pkg).then((raw:string)=>{const app=JSON.parse(raw) as AppRow;return tools.packageAction(app.pkg,action,app.risk);}).then((raw:string)=>{const result=JSON.parse(raw);showDialog(result.ok?'Recovery completed':'Recovery failed',result.message);}).catch((e:unknown)=>setError(errorText(e))).finally(load);}}]);};
 return <PageScroll><ScreenContext icon="note">Review previous package operations and available recovery actions.</ScreenContext><Action title="Clear history" disabled={busy} onPress={()=>showDialog('Clear operation history?','This removes recovery references, not installed packages.',[{text:'Cancel',style:'cancel'},{text:'Clear',style:'destructive',onPress:()=>void tools.clearPackageHistory().then(load).catch((e:unknown)=>setError(errorText(e)))}])}/><ErrorText text={error}/>{busy?<Loading/>:null}{rows.map((r,i)=><Surface key={r.at+':'+i}><Copy style={{fontWeight:'600'}}>{actionTitles[r.action]??(String(r.action)==='install'?'Install APKs':r.action)} · {r.pkg}</Copy><Copy muted style={{fontSize:12}}>{dateText(r.at)} · User {r.user}</Copy><Copy style={{color:r.result.ok?p.good:p.danger}}>{r.result.message}</Copy>{r.result.ok&&(r.action==='disable'||r.action==='uninstall'&&r.result.before?.system)?<Action title={r.action==='disable'?'Re-enable':'Restore'} disabled={busy} onPress={()=>recover(r)}/>:null}</Surface>)}{!busy&&!rows.length?<Copy muted>No package operations yet.</Copy>:null}</PageScroll>;
}
export function ApkInstallPage(){
 useToolVisible('ApkInstall');const {p,showDialog}=useUI(),[status,setStatus]=useState<InstallStatus>({}),[busy,setBusy]=useState(false),[error,setError]=useState('');
 const read=useCallback(()=>tools.installationStatus().then((s:string)=>setStatus(JSON.parse(s))).catch((e:unknown)=>setError(errorText(e))),[]);
 const pending=status.state==='submitted'||status.state==='confirmation';
 useFocusEffect(useCallback(()=>{let alive=true;let timer:ReturnType<typeof setTimeout>|undefined;let reading=false;async function poll(){if(!alive||reading||AppState.currentState!=='active')return;reading=true;try{await read();}finally{reading=false;if(alive&&pending&&AppState.currentState==='active')timer=setTimeout(poll,1200);}}void poll();const sub=AppState.addEventListener('change',state=>{if(timer)clearTimeout(timer);if(state==='active')void poll();});return()=>{alive=false;if(timer)clearTimeout(timer);sub.remove();};},[read,pending]));
 const choose=()=>showDialog('Install APK files?','Select a trusted base APK and all required split APK files together. Android verifies signatures and asks for installation confirmation. System package updates are blocked.',[{text:'Cancel',style:'cancel'},{text:'Choose files',onPress:()=>{setBusy(true);setError('');void tools.chooseInstall().then((raw:string|null)=>{if(raw)setStatus(JSON.parse(raw));}).catch((e:unknown)=>setError(errorText(e))).finally(()=>{setBusy(false);void read();});}}]);
 return <PageScroll><ScreenContext icon="download">Android verifies the files and asks for installation confirmation.</ScreenContext><Surface><Glyph name="download" size={20}/><Copy style={{fontSize:20,fontWeight:'600'}}>Install APKs</Copy><Copy muted>Supports single APKs and split installation sessions. Select all required files together. QTools does not bypass Android signature or installation protections.</Copy><Action title="Allow app installation" onPress={()=>void tools.installerSettings().catch((e:unknown)=>setError(errorText(e)))}/><Action title="Choose APK files" primary disabled={busy||pending} onPress={choose}/></Surface>{status.state?<Surface><Copy style={{fontWeight:'600',color:status.state==='installed'?p.good:status.state==='failed'?p.danger:p.accent}}>{status.state==='installed'?'Installed and verified':status.state==='confirmation'?'Confirm installation':status.state==='submitted'?'Awaiting installer':'Installation not completed'}</Copy><Copy>{status.package??unavailable}</Copy><Copy muted>{status.message}</Copy>{status.state==='confirmation'?<Action title="Continue in Android installer" primary onPress={()=>void tools.continueInstall().catch((e:unknown)=>setError(errorText(e)))}/>:null}{pending?<Action title="Cancel installation" onPress={()=>void tools.cancelInstall().then((raw:string)=>setStatus(JSON.parse(raw))).catch((e:unknown)=>setError(errorText(e)))}/>:null}</Surface>:null}{busy?<Loading text="Preparing installation…"/>:null}<ErrorText text={error}/></PageScroll>;
}
