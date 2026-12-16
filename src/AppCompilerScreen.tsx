import React,{useCallback,useMemo,useRef,useState} from 'react';
import {FlatList,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import {Action,Copy,ErrorText,Surface,useUI} from './Design';
import {Chip,errorText,ToolInput,useToolVisible} from './ToolCommon';
import {useQ} from './Controller';

type Mode='speed-profile'|'speed'|'verify'|'reset';
type App={pkg:string;label:string;version:string;updated:number;game:boolean};
type Result={pkg:string;mode:Mode;version:string;updated:number;at:number;state:string;detail:string;rows?:string[];after?:{statuses:{abi:string;filter:string}[]}};
type State={busy:boolean;current:string;note:string;completed:number;total:number;pending?:{pkg:string;provider:string};history:Result[]};
type Cap={supported:boolean;safety:string|null;provider:string};
type Inspection={pkg:string;statuses:{abi:string;filter:string}[];available:boolean};
const native=NativeModules.QToolsAppCompiler as {
 inventory():Promise<string>;state():Promise<string>;capabilities():Promise<string>;inspect(pkg:string):Promise<string>;
 start(raw:string,mode:Mode,consent:boolean):Promise<string>;cancel():Promise<boolean>;recover():Promise<string>
};
export function AppCompilerPage(){
 useToolVisible('AppCompiler');const q=useQ(),{showDialog,p}=useUI(),inset=useSafeAreaInsets();
 const [apps,setApps]=useState<App[]>([]),[state,setState]=useState<State>({busy:false,current:'',note:'',completed:0,total:0,history:[]});
 const [cap,setCap]=useState<Cap|null>(null),[mode,setMode]=useState<Mode>('speed-profile'),[query,setQuery]=useState('');
 const [filter,setFilter]=useState('All'),[selected,setSelected]=useState<string[]>([]),[error,setError]=useState(''),[working,setWorking]=useState(false),[inspection,setInspection]=useState<Inspection|null>(null),[showHistory,setShowHistory]=useState(false);
 const live=useRef(false),reading=useRef(false),task=useRef(false);
 const refresh=useCallback(async()=>{if(!live.current||reading.current)return;reading.current=true;try{const next=JSON.parse(await native.state()) as State;if(live.current)setState(next);}catch(e){if(live.current)setError(errorText(e));}finally{reading.current=false;}},[]);
 const load=useCallback(async()=>{try{const rows=JSON.parse(await native.inventory()) as App[];if(live.current)setApps(rows);}catch(e){if(live.current)setError(errorText(e));}},[]);
 const action=useCallback(async(fn:()=>Promise<unknown>)=>{if(task.current)return;task.current=true;setWorking(true);setError('');try{await fn();}catch(e){if(live.current)setError(errorText(e));}finally{task.current=false;if(live.current){setWorking(false);void refresh();}}},[refresh]);
 useFocusEffect(useCallback(()=>{live.current=true;setWorking(task.current);void refresh();void load();const timer=setInterval(()=>void refresh(),1000);return()=>{live.current=false;clearInterval(timer);void native.cancel().catch(()=>{});};},[refresh,load]));
 const latest=useMemo(()=>{const map=new Map<string,Result>();for(const r of state.history)if(!map.has(r.pkg))map.set(r.pkg,r);return map;},[state.history]);
 const updated=(a:App)=>{const r=latest.get(a.pkg);return !!r&&(r.version!==a.version||r.updated!==a.updated);};
 const games=new Set(q.included.map(a=>a.packageName));
 const visible=apps.filter(a=>(filter==='All'||filter==='Games'&&(a.game||games.has(a.pkg))||filter==='Updated'&&updated(a))&&(a.label+' '+a.pkg).toLowerCase().includes(query.toLowerCase()));
 const busy=working||state.busy;
 const blocked=busy||q.running||!!state.pending;
 function toggle(pkg:string){setSelected(old=>old.includes(pkg)?old.filter(x=>x!==pkg):old.length<50?[...old,pkg]:old);}
 function confirm(targets:string[],chosen:Mode){
  if(!targets.length||blocked)return;
  const detail=chosen==='reset'?'Reset local ART optimization and profiles for the selected app. This is not a restoration of its previous compilation state.':('Compile '+targets.length+' selected app(s) in '+chosen+' mode. Speed can use substantial storage. Jobs may take time and heat the device.');
  showDialog(chosen==='reset'?'Reset ART optimization?':'Start ART compilation?',detail,[{text:'Cancel',style:'cancel'},{text:chosen==='reset'?'Reset':'Compile',style:chosen==='reset'?'destructive':'default',onPress:()=>void action(async()=>{await native.start(JSON.stringify(targets),chosen,true);})}]);
 }
 return <FlatList data={visible} keyExtractor={a=>a.pkg} contentContainerStyle={{padding:16,paddingBottom:inset.bottom+30,gap:10}}
 ListHeaderComponent={<View style={{gap:12}}>
 <Surface><Copy style={{fontSize:20,fontWeight:'700'}}>App Compiler</Copy><Copy muted>Domain first · Explicit Shizuku fallback. ART optimization is not an FPS guarantee. Only enabled user apps are eligible.</Copy>
 <Action title="Check selected provider" disabled={busy} onPress={()=>void action(async()=>setCap(JSON.parse(await native.capabilities()) as Cap))}/>
 {cap?<Copy style={{color:cap.supported&&!cap.safety?p.good:p.ink}}>{cap.provider==='daemon'?'Domain':'Shizuku'} · {cap.supported?'ART supported':'Unsupported ART commands'}{cap.safety?' · '+cap.safety:''}</Copy>:null}
 <Copy muted>Requires 30% battery, below 40°C and at least 1 GiB free. No forced compilation or automatic compilation.</Copy>
 </Surface>
 {state.pending?<Surface><Copy>Unfinished ART job: {state.pending.pkg}</Copy><Copy muted>Review with the original provider. If the outcome cannot be verified, reboot before clearing the pending journal.</Copy><Action title="Recover pending job" disabled={busy} onPress={()=>void action(()=>native.recover())}/></Surface>:null}
 <Surface><Copy>Progress: {state.completed}/{state.total} {state.current}</Copy><Copy muted>{state.note}</Copy>{state.busy||working?<Action title="Request cancellation" onPress={()=>void native.cancel()}/>:null}</Surface>
 <ErrorText text={error}/>
 <Surface><Copy style={{fontWeight:'700'}}>Compilation mode</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{(['speed-profile','speed','verify'] as Mode[]).map(m=><Chip key={m} title={m} active={mode===m} onPress={()=>{if(!busy)setMode(m);}}/>)}</View>
 <Copy muted>{mode==='speed-profile'?'Recommended: profile-guided optimization.':mode==='speed'?'More extensive compilation; may take considerable space.':'Verification mode; not a performance boost.'}</Copy>
 <Action title={'Compile selected ('+selected.length+')'} primary disabled={blocked||!selected.length} onPress={()=>confirm(selected,mode)}/>
 <Action title="Select visible (up to 50)" disabled={blocked} onPress={()=>setSelected(visible.slice(0,50).map(a=>a.pkg))}/><Action title="Clear selection" disabled={busy} onPress={()=>setSelected([])}/>
 </Surface>
 <View style={{flexDirection:'row',gap:6}}>{['All','Games','Updated'].map(f=><Chip key={f} title={f} active={f===filter} onPress={()=>setFilter(f)}/>)}</View>
 <ToolInput value={query} onChangeText={setQuery} placeholder="Search applications"/><Action title="Refresh applications" disabled={busy} onPress={()=>void load()}/>
 {inspection?<Surface><Copy>{inspection.pkg}</Copy><Copy muted>{inspection.available?inspection.statuses.map(s=>s.abi+': '+s.filter).join(' · '):'ART status unavailable'}</Copy></Surface>:null}
 <Action title={showHistory?'Hide history':'Show history ('+state.history.length+')'} onPress={()=>setShowHistory(v=>!v)}/>
 {showHistory?state.history.map((r,i)=><Surface key={r.at+':'+i}><Copy>{r.pkg} · {r.state}</Copy><Copy muted>{r.mode} · {new Date(r.at).toLocaleString()} · {r.detail}</Copy>{r.after?.statuses?.length?<Copy muted>{r.after.statuses.map(s=>s.abi+': '+s.filter).join(' · ')}</Copy>:null}{r.rows?.map((row,k)=><Copy key={k} muted style={{fontSize:11}}>{row}</Copy>)}</Surface>):null}
 </View>}
 renderItem={({item:a})=><Surface><Copy style={{fontWeight:'700'}}>{a.label}</Copy><Copy muted>{a.pkg}{updated(a)?' · Updated since last attempt':''}</Copy>
 {latest.has(a.pkg)?<Copy muted>Last attempt: {latest.get(a.pkg)?.state}</Copy>:null}
 <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}><Chip title={selected.includes(a.pkg)?'Selected':'Select'} active={selected.includes(a.pkg)} onPress={()=>{if(!blocked)toggle(a.pkg);}}/>
 <Chip title="Inspect ART" onPress={()=>{if(!busy)void action(async()=>setInspection(JSON.parse(await native.inspect(a.pkg)) as Inspection));}}/>
 <Chip title="Compile" onPress={()=>confirm([a.pkg],mode)}/><Chip title="Reset" onPress={()=>confirm([a.pkg],'reset')}/></View></Surface>}/>;
}
