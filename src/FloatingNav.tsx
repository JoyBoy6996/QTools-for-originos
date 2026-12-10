import React,{useEffect,useRef,useState} from 'react';
import {Animated,Easing,PanResponder,Pressable,StyleSheet,View} from 'react-native';
import {Copy,Glyph,useUI} from './Design';
export const tabs=['Home','Tools','FPS','Settings'] as const;
export type Tab=typeof tabs[number];
// The dock sits inside RootPage's safe area; keep scroll content clear of its raised position.
export const DOCK_BOTTOM_GAP=20;
export const DOCK_CONTENT_PADDING=122;
export function FloatingNav({selected,onSelect}:{selected:Tab;onSelect:(tab:Tab)=>void}){return <FloatingDock items={tabs} selected={selected} onSelect={onSelect}/>;}
export function FloatingDock<T extends string>({items,selected,onSelect,icons,bottom=DOCK_BOTTOM_GAP}:{items:readonly T[];selected:T;onSelect:(tab:T)=>void;icons?:readonly string[];bottom?:number}){
 const clamp=(v:number)=>Math.max(0,Math.min(items.length-1,v));
 const {p,reduce}=useUI();
 const [width,setWidth]=useState(0),cell=width/items.length;
 const x=useRef(new Animated.Value(0)).current,dragging=useRef(false),start=useRef(0);
 const latest=useRef({cell,selected,onSelect,reduce,items});latest.current={cell,selected,onSelect,reduce,items};
 function snap(index:number){const a=latest.current;x.stopAnimation();if(a.reduce||a.cell<=0)x.setValue(index*a.cell);else Animated.timing(x,{toValue:index*a.cell,duration:280,easing:Easing.out(Easing.cubic),useNativeDriver:true}).start();}
 useEffect(()=>{if(!dragging.current)snap(items.indexOf(selected));},[selected,cell,reduce]);
 useEffect(()=>()=>x.stopAnimation(),[x]);
 const pan=useRef(PanResponder.create({
  onMoveShouldSetPanResponderCapture:(_,g)=>latest.current.cell>0&&g.numberActiveTouches===1&&Math.abs(g.dx)>8&&Math.abs(g.dx)>Math.abs(g.dy),
  onPanResponderGrant:(_,g)=>{dragging.current=true;x.stopAnimation();x.setValue(clamp(start.current+g.dx/latest.current.cell)*latest.current.cell);},
  onPanResponderMove:(_,g)=>{if(g.numberActiveTouches>1){dragging.current=false;snap(latest.current.items.indexOf(latest.current.selected));return;}if(dragging.current&&latest.current.cell>0)x.setValue(clamp(start.current+g.dx/latest.current.cell)*latest.current.cell);},
  onPanResponderRelease:(_,g)=>{if(!dragging.current)return;dragging.current=false;const a=latest.current,index=a.cell>0?Math.round(clamp(start.current+g.dx/a.cell)):a.items.indexOf(a.selected);if(a.items[index]===a.selected)snap(index);else a.onSelect(a.items[index]);},
  onPanResponderTerminate:()=>{dragging.current=false;snap(latest.current.items.indexOf(latest.current.selected));},
  onPanResponderTerminationRequest:()=>true,
 })).current;
 return <View pointerEvents="box-none" style={{position:'absolute',left:16,right:16,bottom,zIndex:10}}>
  <View style={{backgroundColor:p.light?'rgba(255,255,255,0.92)':p.bg==='#000000'?'rgba(20,20,20,0.86)':'rgba(34,34,34,0.90)',borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:999,padding:5}}>
   <View onLayout={e=>{const next=e.nativeEvent.layout.width;if(next!==width){dragging.current=false;setWidth(next);}}} style={{flexDirection:'row',alignItems:'stretch'}} {...pan.panHandlers}>
    {cell>0?<Animated.View pointerEvents="none" style={{position:'absolute',top:0,bottom:0,left:0,width:cell,transform:[{translateX:x}],backgroundColor:p.light?'rgba(0,0,0,0.08)':'rgba(255,255,255,0.13)',borderRadius:999}}/>:null}
    {items.map((tab,i)=><Pressable key={tab} accessibilityRole="tab" accessibilityState={{selected:selected===tab}} onTouchStart={()=>{start.current=i;}} onPress={()=>{if(!dragging.current)onSelect(tab);}} style={{flex:1,minHeight:58,minWidth:0,alignItems:'center',justifyContent:'center',gap:3,paddingVertical:6}}><Glyph name={icons?.[i]??tab} size={items.length>4?22:24} color={selected===tab?p.accent:p.muted}/><Copy style={{fontSize:items.length>4?10:12,lineHeight:16,fontWeight:selected===tab?'600':'500',color:selected===tab?p.accent:p.muted}}>{tab}</Copy></Pressable>)}
   </View>
  </View>
 </View>;
}
