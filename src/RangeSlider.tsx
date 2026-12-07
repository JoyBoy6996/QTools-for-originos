import React, {useEffect, useRef, useState} from 'react';
import {View, Text, StyleSheet, GestureResponderEvent} from 'react-native';
import {useUI} from './Design';
import {sliderPercent} from './HardwareModel';

export function RangeSlider({label,value,onCommit,onPreview,onDrag,disabled=false,formatValue}: {label:string;value:number;formatValue?:(value:number)=>string;onCommit:(value:number)=>void|Promise<void>;onPreview?:(value:number)=>void;onDrag?:(active:boolean)=>void;disabled?:boolean}) {
  const {p,tap}=useUI();
  const [width,setWidth] = useState(1);
  const [draft,setDraft] = useState(value);
  const dragging = useRef(false);
  const latest = useRef(value);
  const origin = useRef(0);
  const [saving,setSaving]=useState(false);
  const pending=useRef(false);
  const locked=disabled||saving;
  useEffect(()=>{if(!dragging.current&&!pending.current){latest.current=value;setDraft(value);}},[value,disabled,saving]);
  async function commit(){
    if(pending.current)return;
    pending.current=true;setSaving(true);
    try{await onCommit(latest.current);}catch{/* Parent reports save failure; reconcile with saved value. */}finally{pending.current=false;setSaving(false);}
  }
  function update(event:GestureResponderEvent) {
    if(!dragging.current)return;
    const next=sliderPercent(event.nativeEvent.pageX,origin.current,width);
    if(next==null)return;
    latest.current=next;setDraft(next);onPreview?.(next);
  }
  return <View style={s.wrap}>
    <View style={s.row}><Text style={[s.label,{color:p.ink}]}>{label}</Text><Text style={[s.label,{color:p.ink}]} >{formatValue?formatValue(draft):draft+'%'}</Text></View>
    <View accessible accessibilityRole="adjustable" accessibilityLabel={label}
      accessibilityValue={formatValue?{text:formatValue(draft)}:{min:0,max:100,now:draft}} accessibilityState={{disabled:locked}}
      accessibilityActions={[{name:'increment'},{name:'decrement'}]}
      onAccessibilityAction={e=>{if(locked||pending.current)return;const n=Math.max(0,Math.min(100,latest.current+(e.nativeEvent.actionName==='increment'?1:-1)));latest.current=n;setDraft(n);onPreview?.(n);tap();void commit();}}
      onLayout={e=>setWidth(e.nativeEvent.layout.width)}
      onTouchStart={()=>{if(!locked)onDrag?.(true);}}
      onTouchEnd={()=>{if(!dragging.current)onDrag?.(false);}}
      onTouchCancel={()=>{if(!dragging.current)onDrag?.(false);}}
      onStartShouldSetResponderCapture={()=>!locked} onStartShouldSetResponder={()=>!locked} onMoveShouldSetResponder={()=>false}
      onResponderGrant={e=>{if(locked||pending.current){onDrag?.(false);return;}origin.current=e.nativeEvent.pageX-e.nativeEvent.locationX;dragging.current=true;onDrag?.(true);update(e);}}
      onResponderMove={update}
      onResponderRelease={e=>{if(!dragging.current)return;update(e);dragging.current=false;onDrag?.(false);tap();void commit();}}
      onResponderTerminationRequest={()=>false}
      onResponderTerminate={()=>{if(!dragging.current)return;dragging.current=false;onDrag?.(false);void commit();}}
      style={[s.touch,{opacity:locked ? 0.6 : 1}]}>
      <View pointerEvents="none" style={[s.track,{backgroundColor:p.line}]}>
        <View style={[s.fill,{backgroundColor:p.accent,width:(draft+'%') as `${number}%`}]}/>
        <View style={[s.knob,{backgroundColor:p.accent,left:(draft+'%') as `${number}%`}]}/>
      </View>
    </View>
  </View>;
}
const s=StyleSheet.create({
  wrap:{gap:3},row:{flexDirection:'row',justifyContent:'space-between'},label:{fontWeight:'600'},
  touch:{height:56,justifyContent:'center',marginHorizontal:10},track:{height:5,borderRadius:5},
  fill:{height:5,borderRadius:5},knob:{position:'absolute',top:-7,width:19,height:19,marginLeft:-9.5,borderRadius:12}
});
