import React,{useRef,useState} from 'react';
import {View} from 'react-native';
import {Action,Copy,ErrorText,useUI} from './Design';
import {TextInput} from './Fonts';
import {RangeSlider} from './RangeSlider';
import {customOverlayHex,hexToHsv,hsvToHex,overlayColorHex,type HSV} from './OverlayColorModel';

export function OverlayColorPicker({color,disabled,onDrag,onApply,onCancel}:{color:string;disabled:boolean;onDrag:(active:boolean)=>void;onApply:(hex:string)=>Promise<boolean>;onCancel:()=>void}){
 const {p}=useUI();
 const [input,setInput]=useState(()=>overlayColorHex(color)),[hsv,setHsv]=useState(()=>hexToHsv(color)),[saving,setSaving]=useState(false),[failed,setFailed]=useState(false);
 const latest=useRef(hsv),pending=useRef(false);
 const valid=customOverlayHex(input),preview=valid??hsvToHex(hsv),locked=disabled||saving;
 function update(key:keyof HSV,value:number){
  const next={...latest.current,[key]:key==='h'?value*3.6:value};
  latest.current=next;setHsv(next);setInput(hsvToHex(next));setFailed(false);
 }
 function edit(value:string){
  setInput(value);setFailed(false);
  const hex=customOverlayHex(value);
  if(hex){const next=hexToHsv(hex);latest.current=next;setHsv(next);}
 }
 async function apply(){
  if(!valid||locked||pending.current)return;
  pending.current=true;setSaving(true);setFailed(false);
  try{if(!await onApply(valid))setFailed(true);}
  catch{setFailed(true);}
  finally{pending.current=false;setSaving(false);}
 }
 return <View style={{gap:10}}>
  <View style={{backgroundColor:'#141415',borderRadius:16,padding:12,alignItems:'center',gap:4}}>
   <Copy style={{color:preview,fontSize:26,fontWeight:'600'}}>120 FPS</Copy>
   <Copy style={{color:'#AAAAAA',fontSize:11}}>Overlay preview</Copy>
  </View>
  <RangeSlider label="Hue" value={Math.round(hsv.h/3.6)} formatValue={n=>Math.round(n*3.6)+'°'} disabled={locked} onDrag={onDrag} onPreview={n=>update('h',n)} onCommit={n=>update('h',n)}/>
  <RangeSlider label="Saturation" value={Math.round(hsv.s)} disabled={locked} onDrag={onDrag} onPreview={n=>update('s',n)} onCommit={n=>update('s',n)}/>
  <RangeSlider label="Brightness" value={Math.round(hsv.v)} disabled={locked} onDrag={onDrag} onPreview={n=>update('v',n)} onCommit={n=>update('v',n)}/>
  <TextInput value={input} onChangeText={edit} editable={!locked} accessibilityLabel="HEX overlay colour" placeholder="#RRGGBB" placeholderTextColor={p.muted} autoCapitalize="characters" autoCorrect={false} maxLength={7} style={{color:p.ink,backgroundColor:p.raised,borderRadius:999,paddingHorizontal:16,minHeight:48,textAlign:'center'}}/>
  {!valid?<ErrorText text="Enter a six-digit HEX colour: #RRGGBB."/>:null}
  {failed?<ErrorText text="Colour could not be saved. Try again."/>:null}
  <Action title="Apply colour" primary disabled={locked||!valid} onPress={()=>void apply()}/>
  <Action title="Cancel" disabled={saving} onPress={onCancel}/>
 </View>;
}
