import React, {useEffect, useRef, useState} from 'react';
import {View, Text, StyleSheet, GestureResponderEvent} from 'react-native';

export function RangeSlider({label,value,onCommit,disabled=false}: {label:string;value:number;onCommit:(value:number)=>void;disabled?:boolean}) {
  const [width,setWidth] = useState(1);
  const [draft,setDraft] = useState(value);
  const dragging = useRef(false);
  const latest = useRef(value);
  useEffect(()=>{if(!dragging.current){latest.current=value;setDraft(value);}},[value,disabled]);
  function update(event:GestureResponderEvent) {
    const next = Math.max(0,Math.min(100,Math.round(event.nativeEvent.locationX/Math.max(1,width)*100)));
    latest.current=next;setDraft(next);
  }
  return <View style={s.wrap}>
    <View style={s.row}><Text style={s.label}>{label}</Text><Text style={s.label}>{draft}%</Text></View>
    <View accessible accessibilityRole="adjustable" accessibilityLabel={label}
      accessibilityValue={{min:0,max:100,now:draft}} accessibilityState={{disabled}}
      accessibilityActions={[{name:'increment'},{name:'decrement'}]}
      onAccessibilityAction={e=>{if(disabled)return;const n=Math.max(0,Math.min(100,latest.current+(e.nativeEvent.actionName==='increment'?1:-1)));latest.current=n;setDraft(n);onCommit(n);}}
      onLayout={e=>setWidth(e.nativeEvent.layout.width)}
      onStartShouldSetResponder={()=>!disabled} onMoveShouldSetResponder={()=>!disabled}
      onResponderGrant={e=>{dragging.current=true;update(e);}}
      onResponderMove={update}
      onResponderRelease={()=>{dragging.current=false;onCommit(latest.current);}}
      onResponderTerminationRequest={()=>false}
      onResponderTerminate={()=>{dragging.current=false;latest.current=value;setDraft(value);}}
      style={[s.touch,{opacity:disabled ? 0.5 : 1}]}>
      <View pointerEvents="none" style={s.track}>
        <View style={[s.fill,{width:(draft+'%') as `${number}%`}]}/>
        <View style={[s.knob,{left:(draft+'%') as `${number}%`}]}/>
      </View>
    </View>
  </View>;
}
const s=StyleSheet.create({
  wrap:{gap:3},row:{flexDirection:'row',justifyContent:'space-between'},label:{color:'#edf5ff',fontWeight:'600'},
  touch:{height:44,justifyContent:'center',marginHorizontal:10},track:{height:5,borderRadius:5,backgroundColor:'#34465c'},
  fill:{height:5,borderRadius:5,backgroundColor:'#a9e8ce'},knob:{position:'absolute',top:-7,width:19,height:19,marginLeft:-9.5,borderRadius:12,backgroundColor:'#a9e8ce'}
});
