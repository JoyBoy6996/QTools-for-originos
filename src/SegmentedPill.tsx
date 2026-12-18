import React,{useEffect,useMemo,useRef,useState} from 'react';
import {Animated,Pressable,ScrollView,StyleSheet,View,useWindowDimensions} from 'react-native';
import {useUI} from './Design';
import {Text} from './Fonts';
import {segmentedLayout,segmentedScrollOffset} from './SegmentedPillModel';

/** A single theme-aware dock for mutually exclusive selections. Actions remain separate buttons. */
export function SegmentedPill<T extends string>({items,selected,onSelect,disabled=false}:{items:readonly T[];selected:T;onSelect:(item:T)=>void;disabled?:boolean}){
 const {p,tap,reduce}=useUI(),window=useWindowDimensions();
 const [viewport,setViewport]=useState(0),[labelWidths,setLabelWidths]=useState<Record<string,number>>({});
 const index=Math.max(0,items.indexOf(selected));
 // Measure the actual available track width, not the physical screen width.
 const available=viewport||Math.max(0,window.width-48);
 const measured=items.reduce((max,item)=>Math.max(max,labelWidths[item]??0),0);
 const {cell,fontSize,scrollable}=segmentedLayout(available,items,window.fontScale,measured);
 const position=useRef(new Animated.Value(index)).current;
 const x=useMemo(()=>Animated.multiply(position,cell),[position,cell]);
 const scroll=useRef<ScrollView>(null);
 useEffect(()=>{
  if(reduce){position.setValue(index);return;}
  const animation=Animated.timing(position,{toValue:index,duration:200,useNativeDriver:true});
  animation.start();
  return ()=>animation.stop();
 },[index,position,reduce]);
 const offset=segmentedScrollOffset(index,cell,available,items.length);
 useEffect(()=>{scroll.current?.scrollTo({x:offset,animated:!reduce});},[offset,reduce]);
 return <View style={{alignSelf:'stretch',borderRadius:999,borderWidth:StyleSheet.hairlineWidth,borderColor:p.line,backgroundColor:p.surface,padding:4,overflow:'hidden',opacity:disabled ? .65 : 1}}>
  {/* Measure the actual selected font independently of the cell widths, including custom fonts. */}
  <View pointerEvents="none" accessibilityElementsHidden importantForAccessibility="no-hide-descendants" style={{position:'absolute',top:0,left:0,width:4096,opacity:0,alignItems:'flex-start'}}>
   {items.map(item=><Text key={item} style={{fontSize,fontWeight:'600'}} onLayout={e=>{const width=e.nativeEvent.layout.width;setLabelWidths(old=>old[item]===width?old:{...old,[item]:width});}}>{item}</Text>)}
  </View>
  <ScrollView ref={scroll} horizontal scrollEnabled={scrollable} showsHorizontalScrollIndicator={false} keyboardShouldPersistTaps="handled"
   onLayout={e=>{const next=e.nativeEvent.layout.width;if(next>0)setViewport(old=>old===next?old:next);}}
   onContentSizeChange={()=>{scroll.current?.scrollTo({x:offset,animated:false});}}>
   <View style={{flexDirection:'row',alignItems:'stretch',position:'relative'}}>
    {items.length?<Animated.View pointerEvents="none" style={{position:'absolute',left:0,top:1,bottom:1,width:cell,borderRadius:999,backgroundColor:p.raised,transform:[{translateX:x}]}}/>:null}
    {items.map(item=><Pressable key={item} accessibilityRole="tab" accessibilityState={{selected:item===selected,disabled}} disabled={disabled}
     onPress={()=>{if(item!==selected){tap();onSelect(item);}}}
     hitSlop={{top:4,bottom:4}} style={({pressed})=>({width:cell,minHeight:40,paddingHorizontal:4,paddingVertical:7,alignItems:'center',justifyContent:'center',opacity:pressed ? .7 : 1})}>
     <Text numberOfLines={1} style={{textAlign:'center',fontSize,fontWeight:item===selected?'600':'500',color:item===selected?p.accent:p.muted}}>{item}</Text>
    </Pressable>)}
   </View>
  </ScrollView>
 </View>;
}
