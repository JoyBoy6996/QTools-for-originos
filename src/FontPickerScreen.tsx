import React,{useEffect,useRef,useState} from 'react';
import {View,Pressable} from 'react-native';
import {Action,Copy,ErrorText,Glyph,Loading,Surface,useUI} from './Design';
import {fontApi,useAppFont,type AppFont} from './Fonts';
import {PageScroll} from './HistoryScreen';
import {errorText} from './ToolCommon';

const initial:AppFont[]=[{id:'system',label:'System Default',pdfAllowed:true,builtIn:true}];
export function FontPickerPage(){
 const {p,tap}=useUI(),{selected,selectFont}=useAppFont(),[rows,setRows]=useState(initial),[busy,setBusy]=useState(true),[error,setError]=useState(''),[result,setResult]=useState<{imported:string[];skipped:{name:string;reason:string}[]}|null>(null);
 const live=useRef(false),lock=useRef(false);
 async function refresh(){const next=JSON.parse(await fontApi.catalog()) as AppFont[];if(live.current)setRows(next);}
 useEffect(()=>{live.current=true;void refresh().catch(e=>{if(live.current)setError(errorText(e));}).finally(()=>{if(live.current)setBusy(false);});return()=>{live.current=false;};},[]);
 async function select(id:string){
  if(lock.current||busy)return;lock.current=true;setBusy(true);setError('');
  try{await selectFont(id);}catch(e){if(live.current)setError(errorText(e));}
  finally{lock.current=false;if(live.current)setBusy(false);}
 }
 async function importFonts(){
  if(lock.current||busy)return;lock.current=true;setBusy(true);setError('');setResult(null);
  try{const raw=await fontApi.importFonts();if(raw){const summary=JSON.parse(raw);if(live.current)setResult(summary);await refresh();}}
  catch(e){if(live.current)setError(errorText(e));}finally{lock.current=false;if(live.current)setBusy(false);}
 }
 return <PageScroll>
  <Copy muted>Choose a font for QTools. The phone's system font stays unchanged.</Copy>
  {rows.map(font=><Pressable key={font.id} accessibilityRole="radio" accessibilityLabel={font.label} accessibilityState={{checked:selected.id===font.id,disabled:busy||!!font.previewOnly}} disabled={busy||!!font.previewOnly} onPress={()=>{tap();void select(font.id);}}>
   <Surface style={{padding:13,borderColor:selected.id===font.id?p.accent:p.line}}>
    <View style={{flexDirection:'row',alignItems:'center',gap:12}}><View style={{flex:1,minWidth:0,gap:6}}>
     <Copy style={{fontWeight:'600'}}>{font.label}</Copy>
     <Copy style={{fontFamily:font.id==='system'?'sans-serif':font.id,fontSize:17}}>{font.id==='qtf_wingdings'?'\uF041\uF042\uF043\uF044\uF045':font.id==='qtf_soda'?'The quick brown fox jumps over the lazy dog':'The quick brown fox jumps over the lazy dog. 0123456789'}</Copy>
     {font.previewOnly?<Copy muted style={{fontSize:12}}>Preview only · Incomplete or symbol-only text coverage.</Copy>:!font.pdfAllowed?<Copy muted style={{fontSize:12}}>PDF uses the system font (embedding restricted).</Copy>:null}
    </View>{selected.id===font.id?<Glyph name="check" color={p.accent}/>:null}</View>
   </Surface>
  </Pressable>)}
  <Action title="Import fonts or ZIP" icon="plus" disabled={busy} onPress={()=>void importFonts()}/>
  <Copy muted style={{fontSize:12}}>Select Fonts.zip, a TTF or an OTF file. Fonts stay private to this installation. Import only fonts you have permission to use. Symbol-only fonts are skipped.</Copy>
  {busy?<Loading text="Loading fonts…"/>:null}
  {result?<Surface><Copy style={{fontWeight:'600'}}>Imported {result.imported.length} · Skipped {result.skipped.length}</Copy>{result.skipped.map((s,i)=><Copy key={i} muted style={{fontSize:12}}>{s.name}: {s.reason}</Copy>)}</Surface>:null}
  <ErrorText text={error}/>
 </PageScroll>;
}
