import React,{createContext,useCallback,useContext,useEffect,useLayoutEffect,useMemo,useRef,useState} from 'react';
import {Animated,AppState,Easing,Keyboard,PanResponder,View,useWindowDimensions,type LayoutChangeEvent} from 'react-native';
import {tabs,type Tab} from './FloatingNav';
import {dragTab,pageTranslation,pairPresentation,releaseTab,swipeInside,swipeIntent,TAB_SLIDE_MS,trackPresentation,type SlidePresentation,type SwipeSource} from './TabSwipeModel';

type Phase={kind:'idle'}|{kind:'drag';source:SwipeSource;origin:number;span:number;presentation:SlidePresentation}|{kind:'settle';id:number};
type Motion={presentation:SlidePresentation;settle?:{id:number;target:number}};
const count=tabs.length;

// Child controls can reserve their gesture without taking ownership of the responder.
export const TabSwipeGuardContext=createContext<()=>void>(()=>{});
export function TabSwipeGuard({children}:{children:React.ReactNode}){
 const block=useContext(TabSwipeGuardContext);
 return <View onStartShouldSetResponderCapture={()=>{block();return false;}} onTouchStart={block}>{children}</View>;
}

/** The sole progress value drives both the full-page transforms and the dock pill. */
export function useRootTabPager(focused:boolean,reduce:boolean,tap:()=>void){
 const {width:windowWidth}=useWindowDimensions();
 const [tab,setTab]=useState<Tab>('Home'),[visited,setVisited]=useState<number[]>([0]);
 const [width,setWidth]=useState(0),[motion,setMotion]=useState<Motion|null>(null);
 const position=useRef(new Animated.Value(0)).current;
 const committed=useRef(0),widthRef=useRef(0),serial=useRef(0),phase=useRef<Phase>({kind:'idle'});
 const touch=useRef({x:0,blocked:true});
 const latest=useRef({focused,reduce,tap,windowWidth});latest.current={focused,reduce,tap,windowWidth};

 const reset=useCallback(()=>{
  serial.current++;phase.current={kind:'idle'};position.stopAnimation();position.setValue(committed.current);setMotion(null);
 },[position]);
 const complete=useCallback((target:number)=>{
  phase.current={kind:'idle'};position.setValue(target);
  if(target!==committed.current){
   committed.current=target;Keyboard.dismiss();setVisited(old=>old.includes(target)?old:[...old,target]);setTab(tabs[target]);latest.current.tap();
  }
  setMotion(null);
 },[position]);

 function available(){
  return latest.current.focused&&phase.current.kind==='idle'&&AppState.currentState!=='background'&&AppState.currentState!=='inactive';
 }
 function canDrag(){return available()&&widthRef.current>0;}
 function settle(target:number,presentation:SlidePresentation){
  if(latest.current.reduce||widthRef.current<=0){complete(target);return;}
  const id=++serial.current;phase.current={kind:'settle',id};setMotion({presentation,settle:{id,target}});
 }
 function choose(t:Tab){
  if(!available())return;
  const target=tabs.indexOf(t),origin=committed.current;
  if(target<0||target===origin)return;
  settle(target,pairPresentation(origin,target));
 }
 function begin(source:SwipeSource,span:number){
  if(!canDrag()||!Number.isFinite(span)||span<=0)return false;
  const origin=committed.current,presentation=trackPresentation(origin,count,source);
  phase.current={kind:'drag',source,origin,span,presentation};position.stopAnimation();position.setValue(origin);
  if(!latest.current.reduce)setMotion({presentation});
  return true;
 }
 function move(source:SwipeSource,dx:number){
  const drag=phase.current;if(drag.kind!=='drag'||drag.source!==source||latest.current.reduce)return;
  position.setValue(dragTab(drag.origin,dx,drag.span,count,source));
 }
 function finish(source:SwipeSource,dx:number,vx:number,cancelled=false){
  const drag=phase.current;if(drag.kind!=='drag'||drag.source!==source)return;
  const target=cancelled?drag.origin:releaseTab(drag.origin,dx,vx,drag.span,count,source);
  // On release, continue from the actual finger position; canceled gestures keep their current progress.
  if(!cancelled&&!latest.current.reduce)position.setValue(dragTab(drag.origin,dx,drag.span,count,source));
  settle(target,drag.presentation);
 }

 // Begin the native animation only after the required page(s) have been rendered.
 useLayoutEffect(()=>{
  const request=motion?.settle;
  if(!request||phase.current.kind!=='settle'||phase.current.id!==request.id)return;
  if(!latest.current.focused){reset();return;}
  if(latest.current.reduce){complete(request.target);return;}
  const {id,target}=request;
  Animated.timing(position,{toValue:target,duration:TAB_SLIDE_MS,easing:Easing.out(Easing.cubic),useNativeDriver:true}).start(({finished})=>{
   if(serial.current!==id||phase.current.kind!=='settle'||phase.current.id!==id)return;
   if(finished)complete(target);else reset();
  });
 },[motion,position,complete,reset]);
 useLayoutEffect(()=>{if(!focused)reset();},[focused,reset]);
 useLayoutEffect(()=>{if(reduce&&phase.current.kind!=='idle')reset();},[reduce,reset]);
 useEffect(()=>{
  const sub=AppState.addEventListener('change',s=>{if(s!=='active')reset();});
  return()=>{sub.remove();serial.current++;position.stopAnimation();};
 },[position,reset]);
 const onLayout=useCallback((event:LayoutChangeEvent)=>{
  const next=event.nativeEvent.layout.width;
  if(next===widthRef.current)return;
  if(widthRef.current>0&&phase.current.kind!=='idle')reset();
  widthRef.current=next;setWidth(next);
 },[reset]);
 const block=useCallback(()=>{touch.current.blocked=true;},[]);

 const pan=useRef(PanResponder.create({
  onStartShouldSetPanResponderCapture:(e)=>{
   const native=e.nativeEvent;
   if(native.touches.length===1)touch.current={x:native.pageX,blocked:false};else touch.current.blocked=true;
   return false;
  },
  onMoveShouldSetPanResponderCapture:(_,g)=>{
   if(!canDrag()||touch.current.blocked||g.numberActiveTouches!==1||!swipeInside(touch.current.x,latest.current.windowWidth))return false;
   const intent=swipeIntent(g.dx,g.dy);
   if(intent==='vertical')touch.current.blocked=true;
   return intent==='horizontal'&&dragTab(committed.current,g.dx,widthRef.current,count,'page')!==committed.current;
  },
  onPanResponderGrant:(_,g)=>{if(begin('page',widthRef.current))move('page',g.dx);},
  onPanResponderMove:(_,g)=>{if(g.numberActiveTouches!==1){finish('page',0,0,true);return;}move('page',g.dx);},
  onPanResponderRelease:(_,g)=>finish('page',g.dx,g.vx),
  onPanResponderTerminate:()=>finish('page',0,0,true),
  onPanResponderTerminationRequest:()=>true,
 })).current;

 const presentation=motion?.presentation;
 const transforms=useMemo(()=>tabs.map((_,index)=>presentation?.indices.includes(index)&&width>0
  ?position.interpolate(pageTranslation(index,width,presentation)):0),[presentation,width,position]);
 const interactive=motion===null;
 const mounted=tabs.filter((_,i)=>visited.includes(i)||presentation?.indices.includes(i));
 const visible=tabs.filter((t,i)=>t===tab||presentation?.indices.includes(i));
 return {tab,choose,position,mounted,visible,transforms,interactive,onLayout,block,panHandlers:pan.panHandlers,
  dock:{canDrag,begin:(span:number)=>begin('dock',span),move:(dx:number)=>move('dock',dx),finish:(dx:number,vx:number,cancelled=false)=>finish('dock',dx,vx,cancelled)}};
}
