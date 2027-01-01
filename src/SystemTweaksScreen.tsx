import {diagnosticEvent} from './DiagnosticsClient';
import React,{useCallback,useEffect,useRef,useState} from 'react';
import {AppState,Modal,NativeModules,Pressable,ScrollView,View} from 'react-native';
import {useFocusEffect} from '@react-navigation/native';
import {Action,Copy,Divider,ErrorText,Loading,ModalFrame,Row,Section,Surface,ThemedSwitch,useUI} from './Design';
import {PageScroll} from './HistoryScreen';
import {useQ} from './Controller';
import {Chip,ToolConnection,ToolInput,errorText,useToolVisible} from './ToolCommon';
import {TextInput} from './Fonts';
import {RangeSlider} from './RangeSlider';
import {animationKeys,animationNames,densityValue,dpiFromPercent,dpiToPercent,durationText,featureIds,timeoutMs,toggleState,validDpi,validScale,verifiedProviderUid,type SettingFeature,type ToggleFeature,type TweaksState} from './TweaksModel';

const native=NativeModules.QToolsTweaks;
type Request={feature:Exclude<SettingFeature,'icons'|'dpi'>;enabled?:boolean;values?:string[];ms?:string};
const vendorToggles:ToggleFeature[]=['boost','brightness'];
const descriptions:Record<ToggleFeature,[string,string,string]>={
 boost:['BOOST+','Request the OriginOS performance profile','flame'],
 clock:['Clock Seconds','Show seconds in the status bar','clock'],
 rotation:['Disable Rotation Suggestions','Hide the rotation suggestion button','display'],
 brightness:['Full Brightness','Request the vendor brightness override','display']
};
function CompactPreset({title,active,disabled,onPress}:{title:string;active:boolean;disabled:boolean;onPress:()=>void}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="button" accessibilityState={{selected:active,disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({flexGrow:1,minWidth:34,minHeight:44,paddingHorizontal:3,justifyContent:'center',alignItems:'center',borderRadius:999,backgroundColor:active?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1})}><Copy style={{fontSize:12,fontWeight:'600',color:active?p.onAccent:p.ink}}>{title}</Copy></Pressable>;
}
export function SystemTweaksPage(){
 useToolVisible('SystemTweaks');
 const q=useQ(),{p,showDialog,reduce}=useUI();
 const [state,setState]=useState<TweaksState|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [technical,setTechnical]=useState(''),[detailsOpen,setDetailsOpen]=useState(false);
 const [sheet,setSheet]=useState<'animation'|'dpi'|null>(null),[density,setDensity]=useState(''),[timeoutOpen,setTimeoutOpen]=useState(false),[drag,setDrag]=useState(false);
 const [scales,setScales]=useState<string[]>(['1','1','1']),[minutes,setMinutes]=useState('0'),[seconds,setSeconds]=useState('30');
 const live=useRef(false),working=useRef(false);
 const selected=q.providerStatus?.provider??q.connection?.provider;
 const authorized=!!q.providerStatus?.connected&&!!q.providerStatus?.authorized&&q.providerStatus.provider===selected;
 const providerRef=useRef(selected);providerRef.current=selected;
 const authorizedRef=useRef(authorized);authorizedRef.current=authorized;
 const applyState=useCallback((next:TweaksState)=>{
  if(next.uid!==2000||!next.features||!next.values)throw Error('Invalid settings response');
  setState(next);
  setScales(animationKeys.map(k=>next.values[k]??'1'));
  setDensity(densityValue(next.values)??'');
  const raw=next.values.TIMEOUT,ms=raw==null?NaN:Number(raw);
  if(Number.isFinite(ms)&&ms>0){setMinutes(String(Math.floor(ms/60000)));setSeconds(String(Math.floor(ms/1000)%60));}else{setMinutes('');setSeconds('');}
 },[]);
 const refreshProvider=q.refreshProviderStatus;
 const execute=useCallback(async(action:()=>Promise<string>,message='',isRead=false,featureName='System Tweaks')=>{
  if(working.current||!live.current||AppState.currentState!=='active'||!authorizedRef.current)return;
  working.current=true;setBusy(true);setError('');setNotice('');setTechnical('');setDetailsOpen(false);
  const provider=providerRef.current;
  try{
   const next=JSON.parse(await action()) as TweaksState;
   if(!isRead)diagnosticEvent('SystemTweaks','operation',next.daemon===(provider==='daemon')?'success':'unverified');
   if(live.current&&providerRef.current===provider&&next.daemon===(provider==='daemon')){applyState(next);setNotice(message);}
  }catch(e){
   if(!isRead)diagnosticEvent('SystemTweaks','operation','failure');
   if(live.current&&providerRef.current===provider){
    const detail=errorText(e);
    setState(null);setTechnical(detail);
    const summary=detail.includes('previous settings restored')?'Previous settings restored.':detail.includes('recovery required')?'Recovery required.':'';
    setError(isRead?'Unable to read settings.':'Unable to apply '+featureName+'.'+(summary?' '+summary:''));
    if(!isRead&&AppState.currentState==='active'&&authorizedRef.current){
     try{
      const next=JSON.parse(await native.status()) as TweaksState;
      if(live.current&&providerRef.current===provider&&next.daemon===(provider==='daemon'))applyState(next);
     }catch(refreshError){
      if(live.current&&providerRef.current===provider){setTechnical(detail+'\nRefresh: '+errorText(refreshError));void refreshProvider(true);}
     }
    }else if(isRead){void refreshProvider(true);}
   }
  }
  finally{working.current=false;if(live.current)setBusy(false);}
 },[applyState,refreshProvider]);
 const read=useCallback(()=>execute(()=>native.status(),'',true),[execute]);
 const refresh=useCallback(()=>{void q.refreshProviderStatus(true).then(ok=>{if(ok)void read();});},[q.refreshProviderStatus,read]);
 useFocusEffect(useCallback(()=>{
  live.current=true;setBusy(working.current);void q.refreshProviderStatus();
  if(authorizedRef.current)void read();
  const sub=AppState.addEventListener('change',s=>{if(s==='active'){void q.refreshProviderStatus();if(authorizedRef.current)void read();}});
  return()=>{live.current=false;sub.remove();setSheet(null);setDrag(false);};
 },[q.refreshProviderStatus,read]));
 useEffect(()=>{setState(null);setNotice('');setSheet(null);setDrag(false);if(authorized&&live.current)void read();},[selected,authorized,read]);
 const available=authorized&&!!state&&state.daemon===(selected==='daemon')&&!busy;
 function allowed(id:SettingFeature){const f=state?.features[id];return available&&!!f?.supported&&!f.pending&&!f.external&&!f.journalError;}
 function request(data:Request){
  const name=data.feature==='animation'?'Animation Speed':data.feature==='timeout'?'Screen Timeout':descriptions[data.feature][0];
  void execute(()=>native.apply(JSON.stringify(data)),'Settings readback confirmed. Device behavior depends on firmware.',false,name);
 }
 function restore(id:SettingFeature|'all'|'touch'|'retiredTouch'){
  setSheet(null);setDrag(false);
  showDialog('Restore original settings?','Only saved QTools settings will be restored. External changes will not be overwritten.',[
   {text:'Cancel',style:'cancel'},{text:'Restore',onPress:()=>void execute(()=>native.restore(id),'Original settings restored.')}
  ]);
 }
 function toggle(id:ToggleFeature,on:boolean){
  if(!allowed(id))return;
  if(vendorToggles.includes(id)&&!on&&!state?.features[id].backup)return;
  if(on&&(id==='boost'||id==='brightness')){
   const messages={boost:'This vendor profile may increase heat and power use. Performance improvements are not guaranteed.',brightness:'High brightness can increase heat, power consumption and OLED wear. Use briefly and restore when finished.'};
   showDialog('Enable '+descriptions[id][0]+'?',messages[id],[{text:'Cancel',style:'cancel'},{text:'Enable',onPress:()=>request({feature:id,enabled:true})}]);
  }else request({feature:id,enabled:on});
 }
 function issue(id:SettingFeature){
  const f=state?.features[id];
  if(!f)return null;
  const message=f.journalError??(f.pending?'Recovery required. Restore original settings before editing.':f.external?'Settings changed externally. Restore only if ownership can be confirmed.':!f.supported?(f.reason??'Setting unavailable on this device.'):null);
  return message?<Copy muted style={{fontSize:12,lineHeight:17}}>{message}</Copy>:null;
 }
 function resetBackup(id:SettingFeature|'touch'|'retiredTouch'|'enhancedTouch'){
  setSheet(null);setDrag(false);
  showDialog('Reset recovery record?','The existing backup will be archived privately. This does not restore any settings or turn off a system effect. Use only when restoration is unavailable.',[
   {text:'Cancel',style:'cancel'},{text:'Reset backup',style:'destructive',onPress:()=>void execute(()=>native.resetBackup(id),'Recovery record archived. Current system settings unchanged.')}
  ]);
 }
 function restoreRow(id:SettingFeature){
  const f=state?.features[id];
  return f?.backup?<><Action title="Restore original" disabled={!available||!!f.journalError} onPress={()=>restore(id)}/>{f.canReset?<Action title="Reset backup" disabled={!available} onPress={()=>resetBackup(id)}/>:null}</>:null;
 }
 function toggleRow(id:ToggleFeature){
  const [title,subtitle,icon]=descriptions[id];const status=toggleState(state,id);
  const externalOn=vendorToggles.includes(id)&&status==='on'&&!state?.features[id]?.backup;
  return <View style={{gap:5}}>
   <Row title={title} subtitle={status==='partial'?subtitle+' · Partial profile':externalOn?subtitle+' · No original backup':subtitle} icon={icon}
    tail={<ThemedSwitch accessibilityLabel={title} value={status==='on'} disabled={!allowed(id)||externalOn} onValueChange={on=>toggle(id,on)}/>}/>
   {issue(id)}{restoreRow(id)}
  </View>;
 }
 const enhanced=state?.enhancedTouch;
 const enhancedOn=enhanced?.status==='1';
 function toggleEnhanced(on:boolean){
  if(!available||!(on?enhanced?.canEnable:enhanced?.canDisable))return;
  const change=()=>void execute(()=>native.enhancedTouch(on),'High-rate service status verified.',false,'Enhanced Touch');
  if(on)showDialog('Enable Enhanced Touch?','Requests the supported high-rate mode with no time limit. Higher power use is possible. OriginOS may override the request. Turn it off when finished.',[{text:'Cancel',style:'cancel'},{text:'Enable',onPress:change}]);
  else change();
 }
 const currentDpi=densityValue(state?.values);
 function openSheet(kind:'animation'|'dpi'){
  if(!available)return;
  setScales(animationKeys.map(k=>state?.values[k]??'1'));
  setDensity(currentDpi??'');setDrag(false);setSheet(kind);void read();
 }
 function closeSheet(){if(!working.current){setSheet(null);setDrag(false);}}
 function applyDpi(value:string|null){
  if(!allowed('dpi')||!currentDpi||(value!==null&&!validDpi(value)))return;
  void execute(()=>native.apply(JSON.stringify({feature:'dpi',density:value,expected:state?.values.DPI??null})),value===null?'Factory DPI restored.':'Display density verified.',false,'Display Density');
 }
 const timeout=timeoutMs(minutes,seconds);
 const anyBackup=!!state&&(featureIds.some(id=>state.features[id]?.backup)||!!state.legacyTouch?.backup||!!state.retiredTouchBackup);
 const animationSummary=state?animationKeys.map(k=>state.values[k]===null?'Not set':state.values[k]+'×').join(' / '):'Adjust system animations';
 const updateScale=(i:number,v:string)=>setScales(old=>old.map((x,n)=>n===i?v:x));
 const preset=(v:string)=>{if(allowed('animation'))setScales([v,v,v]);};
 return <><PageScroll scrollEnabled={!drag}>
  <ToolConnection uid={verifiedProviderUid(q.providerStatus,selected)} daemon={selected==='daemon'} checking={busy&&!state} reason={q.providerStatus?.reason} detail={q.providerStatus?.detail||q.providerStatusError} onRefresh={refresh}/>
  <Action title="Refresh settings" icon="refresh" disabled={!authorized||busy} onPress={()=>void read()}/>
  {busy?<Loading text="Reading or applying settings…"/>:null}
  <ErrorText text={error}/>
  {technical?<Surface style={{padding:10}}>
    <Row title="Technical details" onPress={()=>setDetailsOpen(v=>!v)}/>
    {detailsOpen?<><Copy muted style={{fontSize:12}}>Provider: {'Domain'}</Copy><Copy style={{fontSize:12,lineHeight:18}}>{technical}</Copy></>:null}
  </Surface>:null}
  {notice?<Copy muted style={{fontSize:13}}>{notice}</Copy>:null}
  <Section>Gaming &amp; performance</Section>
  <Surface>{toggleRow('boost')}<Divider/>
   <Row title="Enhanced Touch" subtitle="High-rate touch mode · Manual ON/OFF" icon="sliders" tail={<ThemedSwitch accessibilityLabel="Enhanced Touch" value={enhancedOn} disabled={!available||!(enhancedOn?enhanced?.canDisable:enhanced?.canEnable)} onValueChange={toggleEnhanced}/>}/>
   {enhanced?.backup&&enhancedOn&&!enhanced.sameBackend?<Copy muted style={{fontSize:12}}>Reconnect the original provider on this device to turn off this request.</Copy>:null}
   {enhanced?.game?<Copy muted style={{fontSize:12}}>Close games before changing Enhanced Touch.</Copy>:null}
   {enhancedOn&&!enhanced?.backup?<Copy muted style={{fontSize:12}}>External high-rate mode is active; QTools will not reset it.</Copy>:null}
   {enhanced?.canReset?<Action title="Reset Enhanced Touch backup" disabled={!available} onPress={()=>resetBackup('enhancedTouch')}/>:null}
   {enhanced?.reason?<Copy muted style={{fontSize:12}}>{enhanced.reason}</Copy>:enhanced&&!enhanced.supported?<Copy muted style={{fontSize:12}}>High-rate capability is unavailable on this device.</Copy>:enhanced&&enhanced.status!=='0'&&enhanced.status!=='1'?<Copy muted style={{fontSize:12}}>High-rate service state is unknown. Refresh before retrying.</Copy>:null}
  </Surface>
  <Section>System customization</Section>
  <Surface>
   {toggleRow('clock')}<Divider/>{toggleRow('rotation')}<Divider/>
   <Row title="Animation Speed" subtitle={animationSummary} icon="sliders" disabled={!available} onPress={()=>openSheet('animation')}/>
   {issue('animation')}
  </Surface>
  <Section>Display</Section>
  <Surface>
   {toggleRow('brightness')}<Divider/>
   <Row title="Display Density" subtitle={currentDpi?currentDpi+' DPI · Default '+state?.values.DPI_PHYSICAL+' DPI':'Adjust display DPI'} icon="display" disabled={!available} onPress={()=>openSheet('dpi')}/>
   {issue('dpi')}<Divider/>
   <Row title="Screen Timeout" subtitle={state?durationText(state.values.TIMEOUT):'Screen inactivity duration'} icon="clock" onPress={()=>setTimeoutOpen(v=>!v)}/>
   {issue('timeout')}
   {timeoutOpen?<View style={{gap:10}}>
    <View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{[15,30,60,120,300,600,1800].map(s=><Chip key={s} title={durationText(String(s*1000))} active={timeout===s*1000} onPress={()=>{if(allowed('timeout')){setMinutes(String(Math.floor(s/60)));setSeconds(String(s%60));}}}/>)}</View>
    <View style={{flexDirection:'row',gap:8}}><View style={{flex:1,gap:4}}><Copy muted>Minutes</Copy><ToolInput value={minutes} onChangeText={v=>{if(allowed('timeout'))setMinutes(v);}} placeholder="Minutes"/></View><View style={{flex:1,gap:4}}><Copy muted>Seconds</Copy><ToolInput value={seconds} onChangeText={v=>{if(allowed('timeout'))setSeconds(v);}} placeholder="Seconds"/></View></View>
    <Action title="Apply screen timeout" primary disabled={!allowed('timeout')||timeout===null} onPress={()=>{if(timeout!==null)request({feature:'timeout',ms:String(timeout)});}}/>
    {restoreRow('timeout')}
   </View>:null}
  </Surface>
  {state?.legacyTouch?.backup?<Surface>
   <Row title="Previous touch profile recovery" subtitle="Restore the old System Tweaks profile if needed."/>
   {state.legacyTouch.journalError||state.legacyTouch.external?<Copy muted>{state.legacyTouch.journalError??'External changes detected; the old backup is retained.'}</Copy>:null}
   <Action title="Restore previous touch profile" disabled={!available||!!state.legacyTouch.journalError||!!state.legacyTouch.external} onPress={()=>restore('touch')}/>
   {state.legacyTouch.journalError||state.legacyTouch.external?<Action title="Reset backup" disabled={!available} onPress={()=>resetBackup('touch')}/>:null}
  </Surface>:null}
  {state?.retiredTouchBackup?<Surface><Row title="Legacy touch settings recovery"/><Action title="Restore legacy touch settings" disabled={!available} onPress={()=>restore('retiredTouch')}/>{state.retiredTouchCanReset?<Action title="Reset backup" disabled={!available} onPress={()=>resetBackup('retiredTouch')}/>:null}</Surface>:null}
  <Action title="Restore Original Settings" icon="reset" disabled={!available||!anyBackup} onPress={()=>restore('all')}/>
 </PageScroll>
 {sheet?<Modal transparent visible animationType={reduce?'none':'slide'} statusBarTranslucent onRequestClose={closeSheet}>
  <ModalFrame sheet onDismiss={closeSheet}>
   <Surface style={{padding:0,gap:0,borderRadius:24,overflow:'hidden',flexShrink:1}}>
    <ScrollView keyboardShouldPersistTaps="handled" scrollEnabled={!drag} showsVerticalScrollIndicator={false} style={{flexShrink:1}} contentContainerStyle={{padding:16,gap:10}}>
     <View style={{width:34,height:4,borderRadius:4,backgroundColor:p.line,alignSelf:'center'}}/>
     <Copy style={{fontSize:20,fontWeight:'600'}}>{sheet==='animation'?'Animation Speed':'Display Density'}</Copy>
     {busy?<Copy muted>Reading or applying settings…</Copy>:null}
     <ErrorText text={error}/>{notice?<Copy muted>{notice}</Copy>:null}
     {sheet==='animation'?<>
      <View style={{flexDirection:'row',flexWrap:'wrap',gap:4}}>{['0','0.25','0.5','0.75','1','1.5','2'].map(v=><CompactPreset key={v} title={v==='0'?'Off':v+'×'} active={scales.every(s=>s!==''&&Number(s)===Number(v))} disabled={!allowed('animation')} onPress={()=>preset(v)}/>)}</View>
      {animationNames.map((name,i)=><View key={name} style={{gap:2}}>
       <View style={{flexDirection:'row',alignItems:'center',gap:8}}>
        <Copy style={{flex:1}}>{name}</Copy>
        <TextInput accessibilityLabel={name} keyboardType="decimal-pad" editable={allowed('animation')} value={scales[i]??''} onChangeText={v=>updateScale(i,v)} style={{width:76,minHeight:42,padding:8,borderRadius:10,backgroundColor:p.raised,color:p.ink,textAlign:'center'}}/>
       </View>
       <RangeSlider compact hideLabel label={name} value={Math.max(0,Math.min(100,Math.round((Number(scales[i])||0)*50)))} disabled={!allowed('animation')} formatValue={n=>(n/50).toFixed(2)+'×'} onDrag={setDrag} onPreview={n=>updateScale(i,String(n/50))} onCommit={n=>updateScale(i,String(n/50))}/>
      </View>)}
      {issue('animation')}
      <Action title="Apply" primary disabled={!allowed('animation')||!scales.every(validScale)} onPress={()=>request({feature:'animation',values:scales})}/>
      <Action title="Reset to 1×" disabled={!allowed('animation')} onPress={()=>request({feature:'animation',values:['1','1','1']})}/>
      {restoreRow('animation')}
     </>:<>
      <View style={{flexDirection:'row',gap:8}}>{[['Current DPI',currentDpi],['Factory DPI',state?.values.DPI_PHYSICAL]].map(([label,value])=><View key={label} style={{flex:1,backgroundColor:p.raised,borderRadius:12,padding:12,gap:3}}><Copy muted>{label}</Copy><Copy style={{fontSize:22,fontWeight:'600'}}>{value??'—'}</Copy></View>)}</View>
      <View style={{flexDirection:'row',flexWrap:'wrap',gap:4}}>{[360,400,450,480,520].map(v=><CompactPreset key={v} title={String(v)} active={density===String(v)} disabled={!allowed('dpi')} onPress={()=>setDensity(String(v))}/>)}</View>
      <RangeSlider compact label="Custom DPI" value={dpiToPercent(Number(density)||400)} formatValue={n=>String(dpiFromPercent(n))+' DPI'} disabled={!allowed('dpi')} onDrag={setDrag} onPreview={n=>setDensity(String(dpiFromPercent(n)))} onCommit={n=>setDensity(String(dpiFromPercent(n)))}/>
      <View style={{flexDirection:'row',justifyContent:'space-between'}}><Copy muted style={{fontSize:12}}>Smaller UI</Copy><Copy muted style={{fontSize:12}}>Larger UI</Copy></View>
      <TextInput accessibilityLabel="Custom DPI" keyboardType="number-pad" editable={allowed('dpi')} value={density} onChangeText={setDensity} placeholder="320–600" placeholderTextColor={p.muted} style={{minHeight:44,padding:10,borderRadius:10,backgroundColor:p.raised,color:p.ink}}/>
      {!validDpi(density)&&density!==currentDpi?<Copy muted>Enter a DPI between 320 and 600.</Copy>:null}
      {issue('dpi')}
      <Action title="Apply DPI" primary disabled={!allowed('dpi')||!validDpi(density)||!currentDpi||density===state?.values.DPI} onPress={()=>applyDpi(density)}/>
      <Action title="Reset to factory DPI" disabled={!allowed('dpi')||!currentDpi||state?.values.DPI==null} onPress={()=>applyDpi(null)}/>
      {restoreRow('dpi')}
     </>}
    </ScrollView>
   </Surface>
  </ModalFrame>
 </Modal>:null}
 </>;
}
