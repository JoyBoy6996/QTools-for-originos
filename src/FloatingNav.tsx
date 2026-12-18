import React,{useMemo,useRef,useState} from 'react';
import {Animated,PanResponder,Pressable,StyleSheet,View} from 'react-native';
import {Copy,Glyph,useUI} from './Design';
import {swipeIntent} from './TabSwipeModel';
export const tabs=['Home','Tools','FPS','Settings'] as const;
export type Tab=typeof tabs[number];
// The dock sits inside RootPage's safe area; keep scroll content clear of its raised position.
export const DOCK_BOTTOM_GAP=20;
export const DOCK_CONTENT_PADDING=122;
type DockGesture={canDrag:()=>boolean;begin:(span:number)=>boolean;move:(dx:number)=>void;finish:(dx:number,vx:number,cancelled?:boolean)=>void};
type DockControl<T extends string>={selected:T;onSelect:(tab:T)=>void;position:Animated.Value;gesture:DockGesture};
export function FloatingNav(props:DockControl<Tab>){return <FloatingDock items={tabs} {...props}/>;}
export function FloatingDock<T extends string>({items,selected,onSelect,position,gesture,icons,bottom=DOCK_BOTTOM_GAP}:DockControl<T>&{items:readonly T[];icons?:readonly string[];bottom?:number}){
 const {p}=useUI();
 const [width,setWidth]=useState(0),cell=width/items.length;
 const dragging=useRef(false),blocked=useRef(false);
 const latest=useRef({cell,onSelect,gesture});latest.current={cell,onSelect,gesture};
 const x=useMemo(()=>Animated.multiply(position,cell),[position,cell]);
 const pan=useRef(PanResponder.create({
  onStartShouldSetPanResponderCapture:e=>{blocked.current=e.nativeEvent.touches.length!==1;return false;},
  onMoveShouldSetPanResponderCapture:(_,g)=>{
   const a=latest.current;if(blocked.current||a.cell<=0||g.numberActiveTouches!==1||!a.gesture.canDrag())return false;
   const intent=swipeIntent(g.dx,g.dy);if(intent==='vertical')blocked.current=true;
   return intent==='horizontal';
  },
  onPanResponderGrant:(_,g)=>{const a=latest.current;dragging.current=a.gesture.begin(a.cell);if(dragging.current)a.gesture.move(g.dx);},
  onPanResponderMove:(_,g)=>{if(!dragging.current)return;if(g.numberActiveTouches!==1){dragging.current=false;latest.current.gesture.finish(0,0,true);return;}latest.current.gesture.move(g.dx);},
  onPanResponderRelease:(_,g)=>{if(!dragging.current)return;dragging.current=false;latest.current.gesture.finish(g.dx,g.vx);},
  onPanResponderTerminate:()=>{if(!dragging.current)return;dragging.current=false;latest.current.gesture.finish(0,0,true);},
  onPanResponderTerminationRequest:()=>true,
 })).current;
 return <View pointerEvents="box-none" style={{position:'absolute',left:16,right:16,bottom,zIndex:10}}>
  <View style={{backgroundColor:p.light?'rgba(255,255,255,0.92)':p.bg==='#000000'?'rgba(20,20,20,0.86)':'rgba(34,34,34,0.90)',borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,borderRadius:999,padding:5}}>
   <View onLayout={e=>{const next=e.nativeEvent.layout.width;if(next!==width){if(dragging.current){dragging.current=false;latest.current.gesture.finish(0,0,true);}setWidth(next);}}} style={{flexDirection:'row',alignItems:'stretch'}} {...pan.panHandlers}>
    {cell>0?<Animated.View pointerEvents="none" style={{position:'absolute',top:0,bottom:0,left:0,width:cell,transform:[{translateX:x}],backgroundColor:p.light?'rgba(0,0,0,0.08)':'rgba(255,255,255,0.13)',borderRadius:999}}/>:null}
    {items.map((tab,i)=><Pressable key={tab} accessibilityRole="tab" accessibilityState={{selected:selected===tab}} onPress={()=>{if(!dragging.current)onSelect(tab);}} style={{flex:1,minHeight:58,minWidth:0,alignItems:'center',justifyContent:'center',gap:3,paddingVertical:6}}><Glyph name={icons?.[i]??tab} size={items.length>4?22:24} color={selected===tab?p.accent:p.muted}/><Copy style={{fontSize:items.length>4?10:12,lineHeight:16,fontWeight:selected===tab?'600':'500',color:selected===tab?p.accent:p.muted}}>{tab}</Copy></Pressable>)}
   </View>
  </View>
 </View>;
}
