import React,{useMemo,useState,useRef,useEffect} from 'react';
import {View,Pressable,StyleSheet,GestureResponderEvent,useWindowDimensions} from 'react-native';
import Svg,{Path,Line,Circle,Text as SvgText} from 'react-native-svg';
import {Copy,Surface,useUI} from './Design';
import {Series,Window,domains,pointAt,connected,normalizeWindow,zoomWindow,finite,fmt} from './ReportModel';
type Props={series:Series[];total:number;cursor:number|null;setCursor:(at:number|null)=>void;window:Window;setWindow:(w:Window)=>void;onDrag?:(active:boolean)=>void;tall?:boolean;indices?:boolean;showRange?:boolean};
const time=(n:number)=>{const sec=Math.max(0,Math.round(n/1000)),m=Math.floor(sec/60);return m?m+':'+String(sec%60).padStart(2,'0'):sec+'s';};
export const ReportChart=React.memo(function ReportChart({series,total,cursor,setCursor,window,setWindow,onDrag,tall=false,indices=false,showRange=true}:Props){
 const {p,tap}=useUI(),screen=useWindowDimensions(),[width,setWidth]=useState(0),[hidden,setHidden]=useState<string[]>([]);
 const gesture=useRef<{origin:number;distance:number;window:Window;center:number}|null>(null);
 const active=series.filter(s=>s.points.length>0&&!hidden.includes(s.id));
 const scales=useMemo(()=>domains(active),[active]);
 const units=Object.keys(scales),first=units[0];
 const height=tall?Math.max(240,Math.min(460,screen.height*.58)):216,left=44,right=15,top=14,bottom=35;
 const pw=Math.max(1,width-left-right),ph=height-top-bottom,span=Math.max(1,window.end-window.start);
 const x=(t:number)=>left+(t-window.start)/span*pw;
 const y=(v:number,unit:string)=>{const [lo,hi]=scales[unit]??[0,1];return top+(1-(v-lo)/Math.max(1e-9,hi-lo))*ph;};
 const at=(px:number)=>Math.max(window.start,Math.min(window.end,window.start+(px-left)/pw*span));
 function distance(e:GestureResponderEvent){const a=e.nativeEvent.touches;if(a.length<2)return 0;return Math.hypot(a[0].pageX-a[1].pageX,a[0].pageY-a[1].pageY);}
 function grant(e:GestureResponderEvent){
   const origin=e.nativeEvent.pageX-e.nativeEvent.locationX;
   gesture.current={origin,distance:distance(e),window,center:at(e.nativeEvent.locationX)};
   onDrag?.(true);setCursor(at(e.nativeEvent.locationX));
 }
 function move(e:GestureResponderEvent){
   const g=gesture.current;if(!g)return;
   const d=distance(e);
   if(d>0){
     if(g.distance<=0){g.distance=d;g.window=window;g.center=at(e.nativeEvent.pageX-g.origin);}
     else setWindow(zoomWindow(g.window,total,d/g.distance,g.center,indices?1:1000));
   }else{g.distance=0;setCursor(at(e.nativeEvent.pageX-g.origin));}
 }
 function finish(){gesture.current=null;onDrag?.(false);}
 useEffect(()=>()=>{if(gesture.current)onDrag?.(false);},[onDrag]);
 const tickLabel=(v:number)=>indices?String(Math.round(v)):time(v);
 return <Surface style={{padding:10,gap:8}}>
  {active.length?<>
  <Copy muted style={{fontSize:11}}>{cursor==null?'Drag to inspect · pinch or use zoom':(indices?'Interval '+Math.round(cursor):'Selected '+time(cursor))}{units.length>1?' · separate scales by unit':''}</Copy>
  <View style={{height}} onLayout={e=>setWidth(e.nativeEvent.layout.width)}
    accessible accessibilityRole="adjustable" accessibilityLabel="Session timeline"
    accessibilityValue={{min:0,max:Math.max(1,Math.round(total)),now:Math.round(cursor??0),text:cursor==null?'No selection':tickLabel(cursor)}}
    accessibilityActions={[{name:'increment'},{name:'decrement'}]}
    onAccessibilityAction={e=>setCursor(Math.max(window.start,Math.min(window.end,(cursor??window.start)+(e.nativeEvent.actionName==='increment'?1:-1)*span/20)))}
    onTouchStart={()=>onDrag?.(true)} onTouchEnd={()=>{if(!gesture.current)onDrag?.(false);}} onTouchCancel={finish}
    onStartShouldSetResponder={()=>true} onMoveShouldSetResponder={()=>true}
    onResponderGrant={grant} onResponderMove={move} onResponderRelease={finish} onResponderTerminate={finish} onResponderTerminationRequest={()=>false}>
    {width>left+right?<View pointerEvents="none" style={StyleSheet.absoluteFillObject}>
    <Svg width={width} height={height}>
     {Array.from({length:5},(_,i)=>{const [lo,hi]=scales[first]??[0,1],v=lo+(hi-lo)*i/4,yy=y(v,first);return <React.Fragment key={'y'+i}><Line x1={left} x2={width-right} y1={yy} y2={yy} stroke={p.line} strokeDasharray="3 3"/><SvgText x={left-4} y={yy+3} textAnchor="end" fill={p.muted} fontSize={9}>{fmt(v,Math.abs(hi-lo)>20?0:1)}</SvgText></React.Fragment>;})}
     {Array.from({length:6},(_,i)=>{const xx=left+pw*i/5;return <React.Fragment key={'x'+i}><Line x1={xx} x2={xx} y1={top} y2={height-bottom} stroke={p.line}/><SvgText x={xx} y={height-15} fill={p.muted} fontSize={10} textAnchor={i===0?'start':i===5?'end':'middle'}>{tickLabel(window.start+span*i/5)}</SvgText></React.Fragment>;})}
     <SvgText x={left} y={10} fontSize={9} fill={p.muted}>{first}</SvgText>
     {active.map(s=>{
       let d='',extrema='',previous:typeof s.points[number]|undefined;
       const dots:{x:number;y:number}[]=[];
       for(const point of s.points){
         if(point.end<window.start||point.start>window.end)continue;
         const mid=Math.max(window.start,Math.min(window.end,(point.start+point.end)/2)),xx=x(mid),yy=y(point.avg,s.unit);
         const contiguous=previous!=null&&connected(previous,point,s.expectedMs);
         d+=(contiguous?' L':' M')+xx.toFixed(2)+' '+yy.toFixed(2);
         if(showRange&&point.max>point.min)extrema+=' M'+xx.toFixed(2)+' '+y(point.min,s.unit).toFixed(2)+' V'+y(point.max,s.unit).toFixed(2);
         if(!contiguous)dots.push({x:xx,y:yy});
         previous=point;
       }
       const selected=cursor==null?undefined:pointAt(s,cursor);
       return <React.Fragment key={s.id}>
        {extrema?<Path d={extrema} stroke={s.color} strokeWidth={1} opacity={.6} fill="none"/>:null}
        {d?<Path d={d} stroke={s.color} strokeWidth={1.6} fill="none" strokeLinejoin="round" strokeDasharray={s.dash?'6 4':undefined}/>:null}
        {dots.map((v,i)=><Circle key={i} cx={v.x} cy={v.y} r={1.5} fill={s.color}/>)}
        {selected&&cursor!=null&&cursor>=window.start&&cursor<=window.end?<Circle cx={x(cursor)} cy={y(selected.avg,s.unit)} r={3.5} fill={s.color}/>:null}
       </React.Fragment>;
     })}
     {cursor!=null&&cursor>=window.start&&cursor<=window.end?<Line x1={x(cursor)} x2={x(cursor)} y1={top} y2={height-bottom} stroke={p.ink} strokeDasharray="4 3"/>:null}
    </Svg></View>:null}
  </View>
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>
   {[['−',()=>setWindow(zoomWindow(window,total,.5,cursor??(window.start+window.end)/2,indices?1:1000))],['+',()=>setWindow(zoomWindow(window,total,2,cursor??(window.start+window.end)/2,indices?1:1000))],['‹',()=>setWindow(normalizeWindow({start:window.start-span/2,end:window.end-span/2},total,indices?1:1000))],['›',()=>setWindow(normalizeWindow({start:window.start+span/2,end:window.end+span/2},total,indices?1:1000))],['Reset',()=>{setWindow({start:0,end:total});setCursor(null);}]].map(([label,fn])=><Pressable key={String(label)} accessibilityRole="button" accessibilityLabel={label==='+'?'Zoom in':label==='−'?'Zoom out':label==='‹'?'Earlier':label==='›'?'Later':'Reset zoom'} onPress={()=>{tap();(fn as ()=>void)();}} style={{minHeight:44,minWidth:44,justifyContent:'center',alignItems:'center',borderRadius:14,backgroundColor:p.raised,paddingHorizontal:10}}><Copy>{String(label)}</Copy></Pressable>)}
  </View></>:<Copy muted>{series.some(s=>s.points.length)?'All series hidden. Enable a legend below.':'No samples captured for this graph.'}</Copy>}
  {series.filter(s=>s.points.length).map(s=>{
    const selected=cursor==null?undefined:pointAt(s,cursor),visible=!hidden.includes(s.id),range=scales[s.unit];
    return <Pressable key={s.id} accessibilityRole="checkbox" accessibilityState={{checked:visible}} onPress={()=>{tap();setHidden(old=>visible?[...old,s.id]:old.filter(x=>x!==s.id));}} style={{minHeight:48,flexDirection:'row',alignItems:'center',gap:8,opacity:visible?1:.55,paddingVertical:4}}>
      <View style={{width:12,height:12,borderWidth:1,borderColor:s.color,borderRadius:3,backgroundColor:visible?s.color:'transparent'}}/>
      <View style={{flex:1,gap:3}}><Copy style={{fontSize:13,fontWeight:'600'}}>{s.label} · {s.unit}</Copy>
        <Copy muted style={{fontSize:11}}>{'Min '+fmt(s.min??Math.min(...s.points.map(q=>q.min)))+' · Avg '+fmt(s.avg??s.points.reduce((v,q)=>v+q.avg,0)/s.points.length)+' · Max '+fmt(s.max??Math.max(...s.points.map(q=>q.max)))}{units.length>1&&range?' · scale '+fmt(range[0],0)+'–'+fmt(range[1],0):''}</Copy>
      </View>
      {cursor!=null?<Copy style={{fontSize:13,fontWeight:'700'}}>{selected?fmt(selected.avg):'—'}</Copy>:null}
    </Pressable>;
  })}
  <Copy muted style={{fontSize:11}}>Lines show stored bucket averages; thin vertical ranges preserve extremes. Blank regions mean missing data. Tap legend to toggle a series. Connected points follow the expected sampling cadence.</Copy>
 </Surface>;
});
