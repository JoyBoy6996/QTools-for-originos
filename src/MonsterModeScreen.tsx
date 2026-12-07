import React,{useCallback,useRef,useState} from 'react';
import {AppState,Linking,NativeModules,Pressable,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,ErrorText,Glyph,Surface,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {GameIcon} from './GameIcon';
import {ToolAppPicker,type PickApp} from './ToolAppPicker';
import {errorText,useToolVisible} from './ToolCommon';
import {monsterProgress,MONSTER_URL} from './MonsterModel';
export function MonsterModePage(){
 useToolVisible('MonsterMode');const {p,tap}=useUI();
 const [apps,setApps]=useState<PickApp[]>([]),[selected,setSelected]=useState<PickApp|null>(null),[picker,setPicker]=useState(false),[loading,setLoading]=useState(false),[running,setRunning]=useState(false),[progress,setProgress]=useState<number|null>(null),[error,setError]=useState(''),[revealed,setRevealed]=useState(false);
 const focused=useRef(false),timer=useRef<ReturnType<typeof setInterval>|null>(null),activation=useRef(false),generation=useRef(0);
 const cancel=useCallback(()=>{generation.current++;activation.current=false;if(timer.current!==null){clearInterval(timer.current);timer.current=null;}setRunning(false);setProgress(null);},[]);
 const load=useCallback(async()=>{setLoading(true);try{const list=JSON.parse(await NativeModules.QToolsGameMode.installedApps()) as PickApp[];if(focused.current){setApps(list);setSelected(old=>old&&!list.some(a=>a.packageName===old.packageName)?null:old);}}catch(e){if(focused.current)setError(errorText(e));}finally{if(focused.current)setLoading(false);}},[]);
 useFocusEffect(useCallback(()=>{focused.current=true;void load();const sub=AppState.addEventListener('change',s=>{if(s!=='active'&&activation.current)cancel();});return()=>{focused.current=false;cancel();sub.remove();};},[cancel,load]));
 function activate(){
  if(!selected||!focused.current||activation.current||AppState.currentState!=='active'||!apps.some(a=>a.packageName===selected.packageName))return;
  activation.current=true;const token=++generation.current;const started=performance.now();setError('');setRevealed(false);setRunning(true);setProgress(0);
  timer.current=setInterval(()=>{
   if(!focused.current||token!==generation.current||AppState.currentState!=='active'){cancel();return;}
   const next=monsterProgress(performance.now()-started);setProgress(next.pct);
   if(next.done){if(timer.current!==null){clearInterval(timer.current);timer.current=null;}activation.current=false;setRunning(false);setRevealed(true);
    // Only the fixed user-provided link; no commands, app launch or system writes.
    void Linking.openURL(MONSTER_URL).catch(e=>{if(focused.current)setError('Could not open the video: '+errorText(e));});
   }
  },50);
 }
 const stage=progress===null?null:monsterProgress(progress*200).stage;
 return <PageScroll>
  <View style={{alignItems:'center',paddingVertical:30,gap:10}}><View style={{backgroundColor:p.surface,borderRadius:40,width:80,height:80,alignItems:'center',justifyContent:'center'}}><Glyph name="flame" size={46}/></View><Copy style={{fontSize:26,fontWeight:'700'}}>Ultra Monster</Copy><Copy muted>Advanced performance optimization</Copy></View>
  <Surface><Copy muted style={{fontSize:12}}>Select application</Copy><Pressable accessibilityRole="button" disabled={running||loading} onPress={()=>{tap();setPicker(true);}} style={{flexDirection:'row',alignItems:'center',gap:12,minHeight:48}}>
  {selected?<GameIcon pkg={selected.packageName} label={selected.label} size={46}/>:<Glyph name="package" size={34}/>}<View style={{flex:1,gap:3}}><Copy style={{fontWeight:'700'}}>{selected?.label??(loading?'Loading applications…':'Choose installed app')}</Copy>{selected?<Copy muted style={{fontSize:11}}>{selected.packageName}</Copy>:null}</View><Glyph name="next"/></Pressable></Surface>
  {progress!==null?<Surface><View style={{flexDirection:'row',alignItems:'center',gap:8}}><Copy style={{color:p.accent,flex:1,fontSize:13}}>{stage}</Copy><Copy style={{fontWeight:'700',fontVariant:['tabular-nums']}}>{progress}%</Copy></View><View accessibilityRole="progressbar" accessibilityValue={{min:0,max:100,now:progress}} style={{height:7,borderRadius:7,backgroundColor:p.line,overflow:'hidden'}}><View style={{height:7,borderRadius:7,backgroundColor:p.accent,width:(progress+'%') as `${number}%`}}/></View><Copy muted style={{fontSize:11}}>{revealed?'You got Rickrolled! No system settings were changed.':'Please do not close QTools'}</Copy></Surface>:null}
  <Action title={running?'Activating…':'Activate'} icon="zap" primary disabled={running||!selected||loading} onPress={activate}/>
  {running?<Action title="Cancel" onPress={cancel}/>:null}
  {revealed?<Action title="Open video again" onPress={()=>void Linking.openURL(MONSTER_URL).catch(e=>setError(errorText(e)))}/>:null}
  <ErrorText text={error}/><ToolAppPicker visible={picker} apps={apps} onClose={()=>setPicker(false)} onPick={app=>{setPicker(false);setSelected(app);setProgress(null);setRevealed(false);setError('');}}/>
 </PageScroll>;
}
