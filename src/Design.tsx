import {accessMessage} from './UIModel';
import {modernIcon} from './ModernIcons';
import {Text} from './Fonts';
import React,{createContext,useContext,useEffect,useState,useRef,useCallback} from 'react';
import {AccessibilityInfo,NativeModules,Pressable,View,StyleSheet,useColorScheme,ActivityIndicator,StyleProp,ViewStyle,TextStyle,Modal,ScrollView,useWindowDimensions} from 'react-native';
import {useSafeAreaInsets} from 'react-native-safe-area-context';
import Svg,{Path} from 'react-native-svg';
import {defaults,preferences,palette,Preferences} from './UIModel';
import {qualityDefaults,qualityPreferences,QualityPreferences} from './QualityModel';
type Palette=ReturnType<typeof palette>;
const native=NativeModules.QTools;
type DialogAction={text:string;style?:'cancel'|'destructive'|'default';icon?:string;onPress?:()=>void};
type DialogRequest={title:string;message:string;actions:DialogAction[];layout:'confirm'|'menu'|'file-menu'};
type ShowDialog=(title:string,message?:string,actions?:DialogAction[],layout?:'confirm'|'menu'|'file-menu')=>void;
type ThemeState={showDialog:ShowDialog;quality:QualityPreferences;saveQuality:(patch:Partial<QualityPreferences>|((current:QualityPreferences)=>Partial<QualityPreferences>))=>void;p:Palette;prefs:Preferences;ready:boolean;reduce:boolean;error:string;save:(patch:Partial<Preferences>)=>void;tap:()=>void};
const ThemeContext=createContext<ThemeState|null>(null);
export function useUI(){const value=useContext(ThemeContext);if(!value)throw Error('Missing theme');return value;}
export function DesignProvider({children}:{children:React.ReactNode}){
 const [prefs,setPrefs]=useState(defaults),[ready,setReady]=useState(false),[reduce,setReduce]=useState(true),[error,setError]=useState('');
 const [quality,setQuality]=useState(qualityDefaults),qualityRef=useRef(qualityDefaults);
 const qualityQueue=useRef<Promise<void>>(Promise.resolve());
 const [dialog,setDialog]=useState<DialogRequest|null>(null);
 const dialogRef=useRef<DialogRequest|null>(null),afterDialog=useRef<(()=>void)|null>(null);
 const showDialog=useCallback<ShowDialog>((title,message='',actions=[{text:'OK'}],layout='confirm')=>{const next={title,message,actions,layout};dialogRef.current=next;setDialog(next);},[]);
 function closeDialog(request:DialogRequest,action?:DialogAction){if(dialogRef.current!==request)return;dialogRef.current=null;afterDialog.current=action?.onPress??null;setDialog(null);}
 // Unmount the modal before its action opens another sheet or navigates.
 useEffect(()=>{if(!dialog&&afterDialog.current){const run=afterDialog.current;afterDialog.current=null;run();}},[dialog]);
 const scheme=useColorScheme();
 const ref=useRef(defaults);
 const queue=useRef<Promise<void>>(Promise.resolve());
 useEffect(()=>{let alive=true;Promise.all([Promise.resolve().then(()=>native.getUiPreferences()).then((raw:string)=>{if(alive){ref.current=preferences(JSON.parse(raw));setPrefs(ref.current);}}).catch(()=>{if(alive)setError('Could not load appearance preferences.');}),Promise.resolve().then(()=>native.getQualityPreferences()).then((raw:string)=>{if(alive){qualityRef.current=qualityPreferences(JSON.parse(raw));setQuality(qualityRef.current);}}).catch(()=>{if(alive)setError('Could not load quality preferences.');})]).finally(()=>{if(alive)setReady(true);});
 AccessibilityInfo.isReduceMotionEnabled().then(v=>{if(alive)setReduce(v);}).catch(()=>{});
 const sub=AccessibilityInfo.addEventListener('reduceMotionChanged',setReduce);return()=>{alive=false;sub.remove();};},[]);
 function save(patch:Partial<Preferences>){const next=preferences({...ref.current,...patch});ref.current=next;setPrefs(next);setError('');
 queue.current=queue.current.catch(()=>{}).then(async()=>{try{await native.saveUiPreferences(JSON.stringify(next));}catch{setError('Appearance changed, but could not be saved.');}});}
 const saveQuality=useCallback((patch:Partial<QualityPreferences>|((current:QualityPreferences)=>Partial<QualityPreferences>))=>{const current=qualityRef.current,next=qualityPreferences({...current,...(typeof patch==='function'?patch(current):patch)});qualityRef.current=next;setQuality(next);setError('');qualityQueue.current=qualityQueue.current.catch(()=>{}).then(async()=>{try{await native.saveQualityPreferences(JSON.stringify(next));}catch{setError('Could not save preferences.');}});},[]);
 function tap(){if(ref.current.haptics)native?.uiHaptic?.();}
 const p=React.useMemo(()=>palette(prefs,scheme==='light'),[prefs,scheme]);
 return <ThemeContext.Provider value={{p,prefs,quality,saveQuality,ready,reduce,error,save,tap,showDialog}}>{children}{dialog?<ThemedDialog request={dialog} onClose={action=>closeDialog(dialog,action)}/>:null}</ThemeContext.Provider>;
}
const paths:Record<string,string>={
 history:'M3 12a9 9 0 1 0 3-6.7L3 8 M3 3v5h5 M12 7v5l4 2',
 doubleRight:'M5 6l6 6-6 6 M13 6l6 6-6 6',
 clock:'M12 8v4l3 2 M12 3a9 9 0 1 0 0 18a9 9 0 0 0 0-18',
 reset:'M3 7 V12 H8 M3 12 A9 9 0 1 1 6 19',
 wrench:'M14 6 A5 5 0 0 0 8 12 L3 17 A2.8 2.8 0 0 0 7 21 L12 16 A5 5 0 0 0 18 10 L15 13 L11 9 L14 6 Z',
 refresh:'M20 7v5h-5 M20 12a8 8 0 1 0-2 6 M20 12l-3-3',
 more:'M12 5 H12.1 M12 12 H12.1 M12 19 H12.1',
 About:'M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 M12 11 V17 M12 7 H12.1',
 code:'M8 6 L2 12 L8 18 M16 6 L22 12 L16 18 M14 3 L10 21',
 user:'M12 3 A4 4 0 1 0 12 11 A4 4 0 1 0 12 3 M4 21 V18 Q4 14 12 14 Q20 14 20 18 V21',
 users:'M16 21 V18 Q16 14 10 14 Q4 14 4 18 V21 M10 3 A4 4 0 1 0 10 11 A4 4 0 1 0 10 3 M17 4 Q22 5 20 10 M18 14 Q22 15 22 19 V21',
 send:'M22 2 L9 15 M22 2 L15 22 L9 15 L2 9 Z',
 heart:'M12 21 L3 12 Q-1 5 5 3 Q9 1 12 6 Q15 1 19 3 Q25 5 21 12 Z',
 flame:'M12 22 C5 22 3 17 6 12 C7 15 9 15 9 11 C9 7 13 5 13 2 C19 7 21 12 20 16 C19 20 16 22 12 22 Z M12 22 C8 19 10 16 13 13 C13 17 17 18 12 22',
 leaf:'M20 4 C5 4 2 10 6 17 C12 22 20 14 20 4 Z M5 20 L16 9',balance:'M12 3 V20 M5 20 H19 M3 7 H21 M6 7 L2 15 H10 Z M18 7 L14 15 H22 Z',
 gauge:'M4 18 A9 9 0 1 1 20 18 M4 18 H20 M12 14 L17 8 M12 14 H12.1 M6 12 H7 M12 6 V7 M17 12 H18',
 zap:'M13 2 L4 14 H11 L10 22 L20 10 H13 Z',
 Home:'M3 10 L12 3 L21 10 V21 H15 V14 H9 V21 H3 Z',
 Tools:'M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z',
 FPS:'M2 12 H6 L9 5 L14 19 L17 12 H22',
 Settings:'M10 2 H14 L14.6 5.1 L16.5 6.2 L19.5 5.2 L21.5 8.7 L19.2 10.8 V13.2 L21.5 15.3 L19.5 18.8 L16.5 17.8 L14.6 18.9 L14 22 H10 L9.4 18.9 L7.5 17.8 L4.5 18.8 L2.5 15.3 L4.8 13.2 V10.8 L2.5 8.7 L4.5 5.2 L7.5 6.2 L9.4 5.1 Z M12 9 A3 3 0 1 0 12 15 A3 3 0 1 0 12 9',
 close:'M6 6 L18 18 M18 6 L6 18',
 selectall:'M3 3 H7 M3 3 V7 M17 3 H21 V7 M3 17 V21 H7 M17 21 H21 V17 M7 7 H17 V17 H7 Z',
 cut:'M6 3 A3 3 0 1 0 6 9 A3 3 0 1 0 6 3 M6 15 A3 3 0 1 0 6 21 A3 3 0 1 0 6 15 M8 8 L21 21 M8 16 L21 3',
 paste:'M9 4 H6 A2 2 0 0 0 4 6 V20 H20 V6 A2 2 0 0 0 18 4 H15 M9 2 H15 V6 H9 Z',
 video:'M3 5 H21 V19 H3 Z M3 9 H21 M7 5 L10 9 M14 5 L17 9 M10 12 L15 15 L10 18 Z',
 audio:'M9 18 V5 L20 3 V15 M9 8 L20 6 M9 18 A3 2 0 1 1 3 18 A3 2 0 1 1 9 18 M20 15 A3 2 0 1 1 14 15 A3 2 0 1 1 20 15',
 font:'M3 5 H17 M10 5 V20 M6 20 H14 M15 12 H22 M18.5 12 V20',
 up:'M12 19 V5 M5 12 L12 5 L19 12',down:'M12 5 V19 M5 12 L12 19 L19 12',
 back:'M19 12 H5 M5 12 L12 5 M5 12 L12 19',next:'M9 5 L16 12 L9 19',
 battery:'M3 6 H19 V18 H3 Z M21 10 V14 M6 9 H15 V15 H6',
 memory:'M4 5 H20 V19 H4 Z M8 9 H16 V15 H8 M2 8 H4 M2 12 H4 M2 16 H4 M20 8 H22 M20 12 H22 M20 16 H22',
 storage:'M3 4 H21 V20 H3 Z M3 15 H21 M7 17 H9',
 thermal:'M10 4 A2 2 0 0 1 14 4 V14 A5 5 0 1 1 10 14 Z M12 9 V17',
 cpu:'M5 5 H19 V19 H5 Z M9 9 H15 V15 H9 Z M8 2 V5 M16 2 V5 M8 19 V22 M16 19 V22 M2 8 H5 M2 16 H5 M19 8 H22 M19 16 H22',
 display:'M3 3 H21 V17 H3 Z M12 17 V21 M7 21 H17',
 hz:'M3 5 V19 M10 5 V19 M3 12 H10 M13 10 H21 L13 19 H21',
 frameGraph:'M3 4 V20 H22 M6 15 L10 10 L14 13 L20 5 M16 5 H20 V9',
 layers:'M12 3 L22 8 L12 13 L2 8 Z M2 12 L12 17 L22 12 M2 16 L12 21 L22 16',
 wifi:'M2 8 Q12 0 22 8 M5 12 Q12 6 19 12 M8 16 Q12 13 16 16 M12 20 H12.1',
 network:'M2 8 Q12 0 22 8 M5 12 Q12 6 19 12 M9 16 Q12 13 15 16 M12 20 H12.1',
 package:'M3 7 L12 2 L21 7 V17 L12 22 L3 17 Z M3 7 L12 12 L21 7 M12 12 V22 M7 4.5 L16 9.5',
 folder:'M3 5 H10 L12 8 H21 V20 H3 Z',file:'M5 3 H14 L20 9 V21 H5 Z M14 3 V9 H20',image:'M3 4 H21 V20 H3 Z M3 17 L9 11 L14 16 L17 13 L21 17 M15 8 H16',archive:'M3 4 H21 V8 H3 Z M5 8 V21 H19 V8 M10 12 H14',transfer:'M3 7 H21 L17 3 M21 7 L17 11 M21 17 H3 L7 13 M3 17 L7 21',search:'M15 15 L21 21 M17 10 A7 7 0 1 1 3 10 A7 7 0 1 1 17 10',
 terminal:'M3 4 H21 V20 H3 Z M6 8 L10 12 L6 16 M12 16 H18',
 bookmark:'M6 3 H18 V21 L12 17 L6 21 Z',
 games:'M7 7 H17 Q21 7 22 16 Q22 20 18 17 L15 14 H9 L6 17 Q2 20 2 16 Q3 7 7 7 Z M6 11 H10 M8 9 V13 M16 10 H16.1 M19 12 H19.1',
 sliders:'M4 6 H20 M4 12 H20 M4 18 H20 M9 3 V9 M15 9 V15 M7 15 V21',
 shield:'M12 2 L21 6 V12 Q21 18 12 22 Q3 18 3 12 V6 Z M8 12 L11 15 L16 9',
 palette:'M12 3 A9 9 0 1 0 12 21 H14 Q17 21 15 17 Q14 14 18 14 H20 Q22 12 20 8 Q18 3 12 3 Z M7 9 H7.1 M12 7 H12.1 M17 9 H17.1',
 info:'M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 M12 11 V17 M12 7 H12.1',
 expand:'M8 3 H3 V8 M16 3 H21 V8 M3 16 V21 H8 M21 16 V21 H16',
 compare:'M4 5 H10 V19 H4 Z M14 5 H20 V19 H14 Z',
 share:'M6 12 L18 5 M6 12 L18 19 M4 12 A2 2 0 1 0 8 12 A2 2 0 1 0 4 12 M16 5 A2 2 0 1 0 20 5 A2 2 0 1 0 16 5 M16 19 A2 2 0 1 0 20 19 A2 2 0 1 0 16 19',
 download:'M12 3 V15 M7 10 L12 15 L17 10 M4 16 V21 H20 V16',
 copy:'M8 8 H21 V21 H8 Z M16 8 V3 H3 V16 H8',
 trash:'M3 6 H21 M9 6 V3 H15 V6 M5 6 L6 21 H18 L19 6 M10 10 V17 M14 10 V17',
 note:'M4 20 L5 15 L16 4 L20 8 L9 19 Z M14 6 L18 10',
 menu:'M5 12 H5.1 M12 12 H12.1 M19 12 H19.1',
 play:'M7 4 L20 12 L7 20 Z',stop:'M6 6 H18 V18 H6 Z',
 check:'M5 12 L10 17 L20 7',plus:'M12 5 V19 M5 12 H19',
};
export function Glyph({name,size=20,color}:{name:string;size?:number;color?:string}){const {p}=useUI(),modern=modernIcon(name);if(modern){const tint=color??p.accent;return <Svg width={size} height={size} viewBox="0 0 256 256"><Path d={modern[0]} fill={tint} opacity={0.2}/><Path d={modern[1]} fill={tint}/></Svg>;}return <Svg width={size} height={size} viewBox="0 0 24 24"><Path d={paths[name]??paths.info} fill="none" stroke={color??p.muted} strokeWidth={1.8} strokeLinecap="round" strokeLinejoin="round"/></Svg>;}
export function Copy({children,muted=false,style}:{children:React.ReactNode;muted?:boolean;style?:StyleProp<TextStyle>}){const {p}=useUI();return <Text style={[{fontSize:15,color:muted?p.muted:p.ink},style]}>{children}</Text>;}
export function Section({children}:{children:React.ReactNode}){return <Copy style={{fontSize:18,fontWeight:'600',marginTop:8}}>{children}</Copy>;}
export function Surface({children,style}:{children:React.ReactNode;style?:StyleProp<ViewStyle>}){const {p}=useUI();return <View style={[{backgroundColor:p.surface,borderRadius:16,padding:16,gap:12},style]}>{children}</View>;}
export function Action({title,onPress,disabled=false,primary=false,icon,iconColor}:{title:string;onPress:()=>void;disabled?:boolean;primary?:boolean;icon?:string;iconColor?:string}){const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({minHeight:48,justifyContent:'center',alignItems:'center',flexDirection:'row',gap:8,paddingHorizontal:16,paddingVertical:12,borderRadius:999,backgroundColor:primary?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1})}>{icon?<Glyph name={icon} color={iconColor??(primary?p.onAccent:p.muted)}/>:null}<Copy style={{fontWeight:'600',color:primary?p.onAccent:p.ink,flexShrink:1,textAlign:'center'}}>{title}</Copy></Pressable>;}
export function Row({title,subtitle,icon,iconColor,onPress,tail,disabled=false,accessibilityLabel}:{title:string;subtitle?:string;icon?:string;iconColor?:string;onPress?:()=>void;tail?:React.ReactNode;disabled?:boolean;accessibilityLabel?:string}){const {p,tap}=useUI();const content=<>{icon?<Glyph name={icon} color={iconColor}/>:null}<View style={{flex:1,minWidth:0,gap:4}}><Copy style={{fontWeight:'500'}}>{title}</Copy>{subtitle?<Copy muted style={{fontSize:13,lineHeight:18}}>{subtitle}</Copy>:null}</View>{tail}{onPress?<Glyph name="next" size={18} color={p.muted}/>:null}</>;return onPress?<Pressable accessibilityRole="button" accessibilityLabel={accessibilityLabel} accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>[styles.row,{opacity:disabled ? .45 : pressed ? .65 : 1}]}>{content}</Pressable>:<View style={styles.row}>{content}</View>;}
/** Compact context for a tool, without repeating the navigation title. */
export function ScreenContext({icon,children}:{icon:string;children:React.ReactNode}){
 const {p}=useUI();return <View style={{flexDirection:'row',alignItems:'flex-start',gap:12,paddingVertical:4}}><View style={{width:36,height:36,borderRadius:10,backgroundColor:p.raised,alignItems:'center',justifyContent:'center'}}><Glyph name={icon} size={18}/></View><Copy muted style={{flex:1,fontSize:13,lineHeight:20}}>{children}</Copy></View>;
}
/** Shared frame for app-owned dialogs and sheets. Android system screens stay native. */
export function ModalFrame({children,sheet=false,onDismiss}:{children:React.ReactNode;sheet?:boolean;onDismiss?:()=>void}){
 const inset=useSafeAreaInsets(),screen=useWindowDimensions();
 return <View style={{flex:1,justifyContent:sheet?'flex-end':'center',alignItems:'center',paddingHorizontal:16,paddingTop:inset.top+12,paddingBottom:inset.bottom+16,backgroundColor:'#0009'}}>{onDismiss?<Pressable accessibilityRole="button" accessibilityLabel="Dismiss dialog" onPress={onDismiss} style={StyleSheet.absoluteFillObject}/>:null}<View accessibilityViewIsModal style={{width:'100%',maxWidth:480,maxHeight:Math.max(120,screen.height-inset.top-inset.bottom-40),flexShrink:1}}>{children}</View></View>;
}
/** Translucent action panel; navigation dock uses an opaque surface. */
export function FloatingPanel({title,children,onDismiss,opaque=false}:{title:string;children:React.ReactNode;onDismiss:()=>void;opaque?:boolean}){
 const {p,reduce}=useUI(),inset=useSafeAreaInsets(),screen=useWindowDimensions();
 const tint=opaque?p.surface:p.light?'rgba(255,255,255,0.92)':p.bg==='#000000'?'rgba(20,20,20,0.86)':'rgba(34,34,34,0.90)';
 return <Modal transparent visible animationType={reduce?'none':'fade'} statusBarTranslucent onRequestClose={onDismiss}>
  <View style={{flex:1,justifyContent:'flex-end',alignItems:'center',paddingHorizontal:16,paddingTop:inset.top+12,paddingBottom:inset.bottom+20}}>
   <Pressable accessibilityRole="button" accessibilityLabel="Dismiss panel" onPress={onDismiss} style={[StyleSheet.absoluteFillObject,{backgroundColor:p.light?'#0002':'#0003'}]}/>
   <View accessibilityViewIsModal style={{width:'100%',maxWidth:480,maxHeight:Math.max(160,screen.height-inset.top-inset.bottom-52),flexShrink:1,backgroundColor:tint,borderRadius:32,overflow:'hidden'}}>
    <ScrollView keyboardShouldPersistTaps="handled" showsVerticalScrollIndicator={false} contentContainerStyle={{padding:16,gap:12}}>
     <Copy style={{fontSize:19,fontWeight:'600',textAlign:'center'}}>{title}</Copy>{children}
    </ScrollView>
   </View>
  </View>
 </Modal>;
}
export function Divider(){const {p}=useUI();return <View style={{height:StyleSheet.hairlineWidth,backgroundColor:p.line}}/>;}
export function Loading({text='Loading…'}:{text?:string}){const {p}=useUI();return <View style={{padding:24,gap:10,alignItems:'center'}}><ActivityIndicator color={p.accent}/><Copy muted>{text}</Copy></View>;}
export function ErrorText({text}:{text?:string|null}){const {p}=useUI();return text?<Copy style={{color:p.danger}}>{accessMessage(text)}</Copy>:null;}
const styles=StyleSheet.create({row:{minHeight:52,flexDirection:'row',alignItems:'center',gap:12,paddingVertical:8}});

/** A shared app-owned dialog. Android permission and file-picker screens remain system-owned. */
function ThemedDialog({request,onClose}:{request:DialogRequest;onClose:(action?:DialogAction)=>void}){
 const {p,tap,reduce}=useUI(),inset=useSafeAreaInsets(),screen=useWindowDimensions();
 const menu=request.layout==='menu'||request.layout==='file-menu',cancel=request.actions.find(a=>a.style==='cancel'),options=request.actions.filter(a=>a.style!=='cancel');
 const fileMenu=request.layout==='file-menu',quickOrder=['Copy','Move','Rename','Delete'];
 const quick=fileMenu?options.filter(a=>quickOrder.includes(a.text)).sort((a,b)=>quickOrder.indexOf(a.text)-quickOrder.indexOf(b.text)):[],remaining=fileMenu?options.filter(a=>!quick.includes(a)):options;
 const red=p.light?'#B91C1C':'#EF5350';
 const choose=(action?:DialogAction)=>{tap();onClose(action);};
 const dismiss=()=>onClose(cancel);
 return <Modal transparent visible animationType={reduce?'none':'fade'} onRequestClose={dismiss} statusBarTranslucent>
   <View style={{flex:1,justifyContent:menu?'flex-end':'center',alignItems:'center',paddingHorizontal:18,paddingTop:inset.top+12,paddingBottom:inset.bottom+16}}>
    <Pressable accessibilityRole="button" accessibilityLabel="Dismiss dialog" onPress={dismiss} style={[StyleSheet.absoluteFillObject,{backgroundColor:'#0009'}]}/>
    <View accessibilityViewIsModal style={{width:'100%',maxWidth:480,maxHeight:Math.max(120,screen.height-inset.top-inset.bottom-40),backgroundColor:p.surface,borderRadius:16,padding:20,gap:16}}>
     {menu?<View style={{width:34,height:4,borderRadius:4,backgroundColor:p.line,alignSelf:'center'}}/>:null}
     <Copy style={{fontSize:20,fontWeight:'600'}}>{request.title}</Copy>
     <ScrollView bounces={false} keyboardShouldPersistTaps="handled" style={{flexGrow:0,flexShrink:1}} contentContainerStyle={{gap:10}}>
      {request.message?<Copy muted style={{fontSize:14,lineHeight:21}}>{request.message}</Copy>:null}
      {fileMenu&&quick.length?<View style={{flexDirection:'row',gap:6}}>{quick.map(a=><Pressable key={a.text} accessibilityRole="button" onPress={()=>choose(a)} style={({pressed})=>({flex:1,minWidth:0,minHeight:62,alignItems:'center',justifyContent:'center',gap:4,paddingVertical:8,borderRadius:10,backgroundColor:p.raised,opacity:pressed ? .72 : 1})}>{a.icon?<Glyph name={a.icon} color={a.style==='destructive'?red:p.accent}/>:null}<Copy style={{fontSize:12,fontWeight:'600',textAlign:'center',color:a.style==='destructive'?red:p.ink}}>{a.text}</Copy></Pressable>)}</View>:null}
      {menu?<View style={{gap:4}}>{remaining.map((a,i)=><Pressable key={i} accessibilityRole="button" onPress={()=>choose(a)} style={({pressed})=>({minHeight:fileMenu?48:52,flexDirection:'row',alignItems:'center',gap:12,paddingHorizontal:12,paddingVertical:fileMenu?6:10,borderRadius:14,backgroundColor:fileMenu?'transparent':p.raised,opacity:pressed ? .72 : 1})}>
       {a.icon?<Glyph name={a.icon} size={20} color={a.style==='destructive'?p.danger:p.accent}/>:null}<Copy style={{flex:1,fontWeight:'600',color:a.style==='destructive'?p.danger:p.ink}}>{a.text}</Copy>{!fileMenu?<Glyph name="next" size={16} color={a.style==='destructive'?p.danger:p.muted}/>:null}
      </Pressable>)}</View>:null}
     </ScrollView>
     {menu?<Action title={cancel?.text??'Cancel'} onPress={()=>choose(cancel)}/>:<View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>
      {request.actions.map((a,i)=>{const destructive=a.style==='destructive',primary=a.style!=='cancel';return <Pressable key={i} accessibilityRole="button" onPress={()=>choose(a)} style={({pressed})=>({flexGrow:1,flexBasis:100,minHeight:48,borderRadius:10,paddingHorizontal:16,paddingVertical:12,justifyContent:'center',alignItems:'center',backgroundColor:destructive?p.raised:primary?p.accent:p.raised,borderWidth:destructive?1:0,borderColor:p.danger,opacity:pressed ? .72 : 1})}><Copy style={{textAlign:'center',fontWeight:'600',color:destructive?p.danger:primary?p.onAccent:p.ink}}>{a.text}</Copy></Pressable>;})}
     </View>}
    </View>
   </View>
 </Modal>;
}
export function ThemedSwitch({value,onValueChange,disabled=false,accessibilityLabel}:{value:boolean;onValueChange:(next:boolean)=>void;disabled?:boolean;accessibilityLabel:string}){
 const {p,tap}=useUI();
 return <Pressable accessibilityRole="switch" accessibilityLabel={accessibilityLabel} accessibilityState={{checked:value,disabled}} disabled={disabled} onPress={()=>{tap();onValueChange(!value);}} style={({pressed})=>({minWidth:52,minHeight:48,justifyContent:'center',alignItems:'center',opacity:disabled ? .45 : pressed ? .72 : 1})}>
  <View style={{width:44,height:26,borderRadius:13,padding:3,backgroundColor:value?p.accent:p.raised,borderWidth:value?0:1,borderColor:p.line,justifyContent:'center',alignItems:value?'flex-end':'flex-start'}}>
   <View style={{width:20,height:20,borderRadius:10,backgroundColor:value?p.onAccent:p.muted}}/>
  </View>
 </Pressable>;
}
