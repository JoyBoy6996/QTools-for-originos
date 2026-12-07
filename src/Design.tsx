import React,{createContext,useContext,useEffect,useState,useRef,useCallback} from 'react';
import {AccessibilityInfo,NativeModules,Pressable,Text,View,StyleSheet,useColorScheme,ActivityIndicator,StyleProp,ViewStyle,TextStyle} from 'react-native';
import Svg,{Path} from 'react-native-svg';
import {defaults,preferences,palette,Preferences} from './UIModel';
import {qualityDefaults,qualityPreferences,QualityPreferences} from './QualityModel';
type Palette=ReturnType<typeof palette>;
const native=NativeModules.QTools;
type ThemeState={quality:QualityPreferences;saveQuality:(patch:Partial<QualityPreferences>|((current:QualityPreferences)=>Partial<QualityPreferences>))=>void;p:Palette;prefs:Preferences;ready:boolean;reduce:boolean;error:string;save:(patch:Partial<Preferences>)=>void;tap:()=>void};
const ThemeContext=createContext<ThemeState|null>(null);
export function useUI(){const value=useContext(ThemeContext);if(!value)throw Error('Missing theme');return value;}
export function DesignProvider({children}:{children:React.ReactNode}){
 const [prefs,setPrefs]=useState(defaults),[ready,setReady]=useState(false),[reduce,setReduce]=useState(true),[error,setError]=useState('');
 const [quality,setQuality]=useState(qualityDefaults),qualityRef=useRef(qualityDefaults);
 const qualityQueue=useRef<Promise<void>>(Promise.resolve());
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
 return <ThemeContext.Provider value={{p,prefs,quality,saveQuality,ready,reduce,error,save,tap}}>{children}</ThemeContext.Provider>;
}
const paths:Record<string,string>={
 Home:'M3 10 L12 3 L21 10 V21 H15 V14 H9 V21 H3 Z',
 Tools:'M3 3 H10 V10 H3 Z M14 3 H21 V10 H14 Z M3 14 H10 V21 H3 Z M14 14 H21 V21 H14 Z',
 FPS:'M2 12 H6 L9 5 L14 19 L17 12 H22',
 Settings:'M12 8 A4 4 0 1 0 12 16 A4 4 0 1 0 12 8 M12 2 V5 M12 19 V22 M2 12 H5 M19 12 H22 M5 5 L7 7 M17 17 L19 19 M5 19 L7 17 M17 7 L19 5',
 back:'M19 12 H5 M5 12 L12 5 M5 12 L12 19',next:'M9 5 L16 12 L9 19',
 battery:'M3 6 H19 V18 H3 Z M21 10 V14 M6 9 H15 V15 H6',
 memory:'M4 5 H20 V19 H4 Z M8 9 H16 V15 H8 M2 8 H4 M2 12 H4 M2 16 H4 M20 8 H22 M20 12 H22 M20 16 H22',
 storage:'M3 4 H21 V20 H3 Z M3 15 H21 M7 17 H9',
 thermal:'M10 4 A2 2 0 0 1 14 4 V14 A5 5 0 1 1 10 14 Z M12 9 V17',
 cpu:'M5 5 H19 V19 H5 Z M9 9 H15 V15 H9 Z M8 2 V5 M16 2 V5 M8 19 V22 M16 19 V22 M2 8 H5 M2 16 H5 M19 8 H22 M19 16 H22',
 display:'M3 3 H21 V17 H3 Z M12 17 V21 M7 21 H17',
 network:'M2 8 Q12 0 22 8 M5 12 Q12 6 19 12 M9 16 Q12 13 15 16 M12 20 H12.1',
 games:'M7 7 H17 Q21 7 22 16 Q22 20 18 17 L15 14 H9 L6 17 Q2 20 2 16 Q3 7 7 7 Z M6 11 H10 M8 9 V13 M16 10 H16.1 M19 12 H19.1',
 sliders:'M4 6 H20 M4 12 H20 M4 18 H20 M9 3 V9 M15 9 V15 M7 15 V21',
 shield:'M12 2 L21 6 V12 Q21 18 12 22 Q3 18 3 12 V6 Z M8 12 L11 15 L16 9',
 palette:'M12 3 A9 9 0 1 0 12 21 H14 Q17 21 15 17 Q14 14 18 14 H20 Q22 12 20 8 Q18 3 12 3 Z M7 9 H7.1 M12 7 H12.1 M17 9 H17.1',
 info:'M12 2 A10 10 0 1 0 12 22 A10 10 0 1 0 12 2 M12 11 V17 M12 7 H12.1',
 expand:'M8 3 H3 V8 M16 3 H21 V8 M3 16 V21 H8 M21 16 V21 H16',
 compare:'M4 5 H10 V19 H4 Z M14 5 H20 V19 H14 Z',
 share:'M6 12 L18 5 M6 12 L18 19 M4 12 A2 2 0 1 0 8 12 A2 2 0 1 0 4 12 M16 5 A2 2 0 1 0 20 5 A2 2 0 1 0 16 5 M16 19 A2 2 0 1 0 20 19 A2 2 0 1 0 16 19',
 download:'M12 3 V15 M7 10 L12 15 L17 10 M4 16 V21 H20 V16',
 note:'M4 20 L5 15 L16 4 L20 8 L9 19 Z M14 6 L18 10',
 menu:'M5 12 H5.1 M12 12 H12.1 M19 12 H19.1',
 play:'M7 4 L20 12 L7 20 Z',stop:'M6 6 H18 V18 H6 Z',
 check:'M5 12 L10 17 L20 7',plus:'M12 5 V19 M5 12 H19',
};
export function Glyph({name,size=22,color}:{name:string;size?:number;color?:string}){const {p}=useUI();return <Svg width={size} height={size} viewBox="0 0 24 24"><Path d={paths[name]??paths.info} fill="none" stroke={color??p.accent} strokeWidth={1.8} strokeLinecap="round" strokeLinejoin="round"/></Svg>;}
export function Copy({children,muted=false,style}:{children:React.ReactNode;muted?:boolean;style?:StyleProp<TextStyle>}){const {p}=useUI();return <Text style={[{fontSize:15,color:muted?p.muted:p.ink},style]}>{children}</Text>;}
export function Section({children}:{children:React.ReactNode}){return <Copy style={{fontSize:19,fontWeight:'700',marginTop:8}}>{children}</Copy>;}
export function Surface({children,style}:{children:React.ReactNode;style?:StyleProp<ViewStyle>}){const {p}=useUI();return <View style={[{backgroundColor:p.surface,borderRadius:20,padding:16,gap:10},style]}>{children}</View>;}
export function Action({title,onPress,disabled=false,primary=false,icon}:{title:string;onPress:()=>void;disabled?:boolean;primary?:boolean;icon?:string}){const {p,tap}=useUI();return <Pressable accessibilityRole="button" accessibilityState={{disabled}} disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>({minHeight:48,justifyContent:'center',alignItems:'center',flexDirection:'row',gap:9,paddingHorizontal:15,paddingVertical:12,borderRadius:24,backgroundColor:primary?p.accent:p.raised,opacity:disabled ? .45 : pressed ? .75 : 1})}>{icon?<Glyph name={icon} color={primary?p.onAccent:p.accent}/>:null}<Copy style={{fontWeight:'700',color:primary?p.onAccent:p.ink,flexShrink:1,textAlign:'center'}}>{title}</Copy></Pressable>;}
export function Row({title,subtitle,icon,onPress,tail,disabled=false}:{title:string;subtitle?:string;icon?:string;onPress?:()=>void;tail?:React.ReactNode;disabled?:boolean}){const {p,tap}=useUI();const content=<>{icon?<Glyph name={icon}/>:null}<View style={{flex:1,gap:3}}><Copy style={{fontWeight:'600'}}>{title}</Copy>{subtitle?<Copy muted style={{fontSize:12}}>{subtitle}</Copy>:null}</View>{tail}{onPress?<Glyph name="next" size={18} color={p.muted}/>:null}</>;return onPress?<Pressable accessibilityRole="button" disabled={disabled} onPress={()=>{tap();onPress();}} style={({pressed})=>[styles.row,{opacity:disabled ? .45 : pressed ? .65 : 1}]}>{content}</Pressable>:<View style={styles.row}>{content}</View>;}
export function Divider(){const {p}=useUI();return <View style={{height:StyleSheet.hairlineWidth,backgroundColor:p.line}}/>;}
export function Loading({text='Loading…'}:{text?:string}){const {p}=useUI();return <View style={{padding:24,gap:10,alignItems:'center'}}><ActivityIndicator color={p.accent}/><Copy muted>{text}</Copy></View>;}
export function ErrorText({text}:{text?:string|null}){const {p}=useUI();return text?<Copy style={{color:p.danger}}>{text}</Copy>:null;}
const styles=StyleSheet.create({row:{minHeight:52,flexDirection:'row',alignItems:'center',gap:12,paddingVertical:8}});
