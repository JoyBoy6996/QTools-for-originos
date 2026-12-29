import React,{useMemo,useRef,useState,useEffect} from 'react';
import {Animated,Easing,PanResponder,Pressable,View} from 'react-native';
import {Copy,Glyph,useUI} from './Design';
import Svg,{Rect} from 'react-native-svg';
import {swipeIntent} from './TabSwipeModel';
export const tabs=['Home','Tools','FPS','Settings'] as const;
export type Tab=typeof tabs[number];
// The dock sits inside RootPage's safe area; keep scroll content clear of its raised position.
export const DOCK_BOTTOM_GAP=20;
export const DOCK_BASE_HEIGHT=68;
export const DOCK_CONTENT_PADDING=122;
type DockGesture={canDrag:()=>boolean;begin:(span:number)=>boolean;move:(dx:number)=>void;finish:(dx:number,vx:number,cancelled?:boolean)=>void};
type DockControl<T extends string>={selected:T;onSelect:(tab:T)=>void;position:Animated.Value;gesture:DockGesture};
function NavIcon({name,active,color,size,animate}:{name:string;active:boolean;color:string;size:number;animate:boolean}){
 const {reduce}=useUI(),progress=useRef(new Animated.Value(1)).current;
 useEffect(()=>{
  progress.stopAnimation();progress.setValue(1);
  if(!active||!animate||reduce)return;
  progress.setValue(0);
  const motion=Animated.timing(progress,{toValue:1,duration:300,easing:Easing.out(Easing.cubic),useNativeDriver:true});
  motion.start();return()=>motion.stop();
 },[active,animate,reduce,progress]);
 if(name==='Tools'&&animate)return <View style={{width:size,height:size,position:'relative'}}>{[0,1,2,3].map(i=>{
  const dx=i%2===0?-1:1,dy=i<2?-1:1,unit=size*.32;
  return <Animated.View key={i} style={{position:'absolute',width:unit,height:unit,left:size*(i%2===0?.11:.56),top:size*(i<2?.11:.56),transform:[{translateX:progress.interpolate({inputRange:[0,1],outputRange:[dx*3,0]})},{translateY:progress.interpolate({inputRange:[0,1],outputRange:[dy*3,0]})}]}}><Svg width={unit} height={unit}><Rect x={.85} y={.85} width={unit-1.7} height={unit-1.7} rx={1.5} stroke={color} strokeWidth={1.7} fill="none"/></Svg></Animated.View>;
 })}</View>;
 const transform=name==='Settings'?[{rotate:progress.interpolate({inputRange:[0,1],outputRange:['-90deg','0deg']})}]:name==='FPS'?[{scaleY:progress.interpolate({inputRange:[0,.6,1],outputRange:[.55,1.2,1]})}]:[{translateY:progress.interpolate({inputRange:[0,.5,1],outputRange:[0,-3,0]})},{scale:progress.interpolate({inputRange:[0,.5,1],outputRange:[.95,1.1,1]})}];
 return <Animated.View style={{transform}}><Glyph name={name} size={size} color={color}/></Animated.View>;
}
export function FloatingNav(props:DockControl<Tab>&{onHeightChange?:(height:number)=>void;onTopChange?:(top:number)=>void}){return <FloatingDock items={tabs} {...props}/>;}
export function FloatingDock<T extends string>({items,selected,onSelect,position,gesture,icons,bottom=DOCK_BOTTOM_GAP,onHeightChange,onTopChange}:DockControl<T>&{items:readonly T[];icons?:readonly string[];bottom?:number;onHeightChange?:(height:number)=>void;onTopChange?:(top:number)=>void}){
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
 return <View pointerEvents="box-none" onLayout={onTopChange?e=>onTopChange(e.nativeEvent.layout.y):undefined} style={{position:'absolute',left:16,right:16,bottom,zIndex:10}}>
  <View onLayout={onHeightChange?e=>onHeightChange(e.nativeEvent.layout.height):undefined} style={{backgroundColor:p.surface,borderRadius:999,padding:5}}>
   <View onLayout={e=>{const next=e.nativeEvent.layout.width;if(next!==width){if(dragging.current){dragging.current=false;latest.current.gesture.finish(0,0,true);}setWidth(next);}}} style={{flexDirection:'row',alignItems:'stretch'}} {...pan.panHandlers}>
    {cell>0?<Animated.View pointerEvents="none" style={{position:'absolute',top:0,bottom:0,left:0,width:cell,transform:[{translateX:x}],backgroundColor:p.raised,borderRadius:999}}/>:null}
    {items.map((tab,i)=><Pressable key={tab} accessibilityRole="tab" accessibilityState={{selected:selected===tab}} onPress={()=>{if(!dragging.current)onSelect(tab);}} style={{flex:1,minHeight:58,minWidth:0,alignItems:'center',justifyContent:'center',gap:3,paddingVertical:6}}><NavIcon name={icons?.[i]??tab} size={items.length>4?22:24} color={selected===tab?p.accent:p.muted} active={selected===tab} animate={!icons&&items.length===4&&items[0]==='Home'}/><Copy style={{fontSize:items.length>4?10:12,lineHeight:16,fontWeight:selected===tab?'600':'500',color:selected===tab?p.accent:p.muted}}>{tab}</Copy></Pressable>)}
   </View>
  </View>
 </View>;
}
