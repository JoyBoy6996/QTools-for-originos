import React,{createContext,useContext,useEffect,useState,useCallback} from 'react';
import {NativeModules,Text as NativeText,TextInput as NativeTextInput,type TextProps,type TextInputProps} from 'react-native';
import {Text as NativeSvgText} from 'react-native-svg';

export type AppFont={id:string;label:string;pdfAllowed:boolean;builtIn:boolean;previewOnly?:boolean};
export type FontSelection={id:string;label:string;pdfAllowed:boolean};
const system:FontSelection={id:'system',label:'System Default',pdfAllowed:true};
type FontContextValue={ready:boolean;selected:FontSelection;fontFamily:string|undefined;selectFont:(id:string)=>Promise<void>};
const FontContext=createContext<FontContextValue>({ready:true,selected:system,fontFamily:undefined,selectFont:async()=>{}});
const native=NativeModules.QToolsFonts as {restore():Promise<string>;catalog():Promise<string>;select(id:string):Promise<string>;importFonts():Promise<string|null>};
export const fontApi=native;
export function useAppFont(){return useContext(FontContext);}
export function FontProvider({children}:{children:React.ReactNode}){
 const [selected,setSelected]=useState<FontSelection>(system),[ready,setReady]=useState(false);
 useEffect(()=>{let active=true;void Promise.resolve().then(()=>native.restore()).then(raw=>{if(active)setSelected(JSON.parse(raw) as FontSelection);}).catch(()=>{}).finally(()=>{if(active)setReady(true);});return()=>{active=false;};},[]);
 const selectFont=useCallback(async(id:string)=>{const result=JSON.parse(await native.select(id)) as FontSelection;setSelected(result);},[]);
 const value=React.useMemo(()=>({ready,selected,fontFamily:selected.id==='system'?undefined:selected.id,selectFont}),[ready,selected,selectFont]);
 return <FontContext.Provider value={value}>{children}</FontContext.Provider>;
}
// Explicit fontFamily overrides (e.g. ADB code in monospace) keep their intended face.
export const Text=React.forwardRef<React.ElementRef<typeof NativeText>,TextProps>(function AppText({style,...props},ref){
 const {fontFamily}=useAppFont();
 return <NativeText {...props} ref={ref} style={[fontFamily?{fontFamily}:undefined,style]}/>;
});
export const TextInput=React.forwardRef<React.ElementRef<typeof NativeTextInput>,TextInputProps>(function AppTextInput({style,...props},ref){
 const {fontFamily}=useAppFont();
 return <NativeTextInput {...props} ref={ref} style={[fontFamily?{fontFamily}:undefined,style]}/>;
});
export function FontSvgText(props:React.ComponentProps<typeof NativeSvgText>){
 const {fontFamily}=useAppFont();
 return <NativeSvgText {...props} fontFamily={props.fontFamily??fontFamily}/>;
}
