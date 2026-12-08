import React,{useCallback,useRef,useState} from 'react';
import {AppState,NativeModules,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Loading,Row,Section,Surface,ThemedSwitch,useUI,ScreenContext} from './Design';
import {PageScroll} from './HistoryScreen';
import {errorText,useToolVisible,Chip} from './ToolCommon';
import {visiblePolling} from './VisiblePolling';
import {dashboardPeriod} from './QualityModel';
const native=NativeModules.QToolsRefreshRate;
type Status={service:boolean;compatible:boolean;active:number|null;supported:number[];hardwareModes:number[];selected:number;boot:boolean;pending:string;message:string};
const hz=(n:number|null|undefined)=>typeof n==='number'&&Number.isFinite(n)?n.toFixed(1)+' Hz':'-';
export function RefreshRatePage(){
 useToolVisible('RefreshRate');const {p,showDialog,quality}=useUI();const period=dashboardPeriod(quality.efficiencyMode);
 const [status,setStatus]=useState<Status|null>(null),[choice,setChoice]=useState<number|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[readError,setReadError]=useState('');
 const live=useRef(false),reading=useRef<Promise<void>|null>(null),mutating=useRef(false);
 const refresh=useCallback(()=>{if(reading.current||mutating.current||!live.current||AppState.currentState!=='active')return;
  const task=Promise.resolve().then(async()=>{
   try{const state=JSON.parse(await native.status()) as Status;if(live.current){setReadError('');setStatus(state);setChoice(old=>old!==null&&state.supported.includes(old)?old:state.supported.includes(state.selected)?state.selected:state.supported.at(-1)??null);}}
   catch(e){if(live.current)setReadError(errorText(e));}
  }).finally(()=>{reading.current=null;});
  reading.current=task;return task;
 },[]);
 useFocusEffect(useCallback(()=>{live.current=true;const loop=visiblePolling(async()=>{await refresh();},period,AppState.currentState==='active');const sub=AppState.addEventListener('change',s=>loop.setActive(s==='active'));return()=>{live.current=false;loop.dispose();sub.remove();};},[refresh,period]));
 async function perform(action:()=>Promise<string>){
  if(mutating.current||!live.current||AppState.currentState!=='active')return;
  mutating.current=true;setBusy(true);setError('');
  try{await reading.current;if(!live.current||AppState.currentState!=='active')return;const next=JSON.parse(await action()) as Status;if(live.current){setStatus(next);setReadError('');}}
  catch(e){if(live.current)setError(errorText(e));}
  finally{mutating.current=false;setBusy(false);if(live.current)void refresh();}
 }
 const canApply=!!status?.compatible&&!status.pending&&!busy&&choice!==null&&status.supported.includes(choice);
 const matching=status?.active!=null&&!!status.selected&&Math.abs(status.active-status.selected)<0.6;
 return <PageScroll>
  <ScreenContext icon="display">Request a supported display rate and review the current reading.</ScreenContext>
  <Surface style={{alignItems:'center',padding:20,gap:6}}>
   <Copy muted style={{fontSize:13}}>Active refresh rate · Vivo RMS</Copy>
   <Copy style={{fontSize:42,fontWeight:'600',color:p.accent,fontVariant:['tabular-nums']}}>{hz(status?.active)}</Copy>
   <Copy style={{fontSize:12,color:status?.compatible?p.good:p.warning}}>{status?.compatible?'● Vivo RMS connected':status?.service?'RMS read protocol unavailable':status?'RMS service unavailable':'Checking compatibility…'}</Copy>
   <Divider/><View style={{alignSelf:'stretch',gap:6}}><Row title="Requested rate" tail={<Copy>{status?.selected?status.selected+' Hz':'System default'}</Copy>}/>
   <Row title="Maximum display mode" tail={<Copy>{hz(status?.hardwareModes.at(-1))}</Copy>}/>
   {status?.selected?<Copy muted style={{fontSize:12}}>{matching?'Current reading matches saved request; not proof of exclusive control.':'Current rate may differ from the saved request due to system policy.'}</Copy>:null}</View>
  </Surface>
  <Section>Force refresh rate</Section><Surface>
   {status&&status.supported.length?<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{status.supported.map(rate=><View key={rate} style={{flexBasis:'45%',flexGrow:1}}><Chip title={rate+' Hz'} active={choice===rate} onPress={()=>{if(!busy)setChoice(rate);}}/></View>)}</View>:<Copy muted>{status?'No supported forcehz presets detected.':'Detecting supported display modes…'}</Copy>}
   <Action title={choice===null?'Apply':('Apply '+choice+' Hz')} primary disabled={!canApply} onPress={()=>{if(choice!==null&&canApply)void perform(()=>native.apply(choice));}}/>
   <Action title="Reset to system default" disabled={busy||!status?.service||(!status.selected&&!status.pending)} onPress={()=>showDialog('Release QTools votes?','This releases only QTools’ refresh-rate votes. Other apps and system policy can still affect the display.',[{text:'Cancel',style:'cancel'},{text:'Reset',onPress:()=>void perform(()=>native.reset())}])}/>
   {status?.pending?<Copy style={{color:p.danger}}>Unresolved vote operation. Reset QTools votes before applying another rate or enabling boot restoration.</Copy>:null}
   {status?<Copy muted style={{fontSize:12}}>{status.message}</Copy>:<Loading text="Reading Vivo RMS…"/>}
  </Surface>
  <Surface><Row title="Restore on reboot" subtitle="Reapply saved rate once after Android finishes booting. Off by default." tail={<ThemedSwitch accessibilityLabel="Restore on reboot" value={!!status?.boot} disabled={busy||!status||(!status.boot&&!!status.pending)} onValueChange={v=>{if(v)showDialog('Restore on reboot?','QTools will request the saved refresh rate after a reboot, when Vivo permits auto-start. This can increase battery usage.',[{text:'Cancel',style:'cancel'},{text:'Enable',onPress:()=>void perform(()=>native.setRestoreOnBoot(true))}]);else void perform(()=>native.setRestoreOnBoot(false));}}/>}/></Surface>
  <ErrorText text={error||readError}/>{busy?<Copy muted>Working…</Copy>:null}
  <Copy muted style={{fontSize:12}}>No root or Shizuku required. Vivo RMS is firmware-dependent. Requests may be overridden by thermal or display policy. Higher refresh rates may increase power consumption. Display Hz is not rendered FPS.</Copy>
 </PageScroll>;
}
