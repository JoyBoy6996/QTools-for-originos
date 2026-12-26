import React,{useMemo,useState,useRef,useEffect} from 'react';
import {View,Pressable,StyleSheet,GestureResponderEvent,useWindowDimensions} from 'react-native';
import Svg,{Path,Line,Circle,Defs,ClipPath,Rect,G} from 'react-native-svg';
import {FontSvgText as SvgText} from './Fonts';
import {Copy,Surface,useUI,Glyph} from './Design';
import {rememberedHidden,mergeVisibility,overlayChoice} from './QualityModel';
import {chartTimeLabel,compactPlotHeight,plotMargins,timeTicks} from './ReportPresentation';
import {Series,Window,domains,tooltipPointAt,pointPlotTime,normalizeWindow,zoomWindow,fmt,chartTicks,chartPosition,frameTimeLog,showCpuTickLabel,renderRuns,defaultHidden,toggleSeries,reportColor} from './ReportModel';
type Props={series:Series[];total:number;cursor:number|null;setCursor:(at:number|null)=>void;window:Window;setWindow:(w:Window)=>void;onDrag?:(active:boolean)=>void;tall?:boolean;indices?:boolean;title?:string;onFull?:()=>void;spikes?:boolean;peakLine?:boolean;footer?:string;exclusiveOverlay?:boolean;bucketPeak?:boolean;preferenceKey?:string};
export const ReportChart=React.memo(function ReportChart({series,total,cursor,setCursor,window,setWindow,onDrag,tall=false,indices=false,title,onFull,spikes=false,peakLine=false,footer,exclusiveOverlay=false,bucketPeak=true,preferenceKey}:Props){
 const {p,tap,quality,saveQuality}=useUI(),screen=useWindowDimensions(),[width,setWidth]=useState(0),[localHidden,setLocalHidden]=useState<string[]>(()=>defaultHidden(series,exclusiveOverlay)),[plotHeight,setPlotHeight]=useState(0);
 const hidden=useMemo(()=>preferenceKey?rememberedHidden(series,quality.hiddenSeries[preferenceKey],defaultHidden(series,exclusiveOverlay),exclusiveOverlay):localHidden,[series,quality.hiddenSeries,preferenceKey,exclusiveOverlay,localHidden]);
 const touch=useRef<{x:number;y:number;localX:number;moved:boolean}|null>(null);
 const gesture=useRef<{origin:number;distance:number;window:Window;center:number;initialX:number}|null>(null);
 const active=useMemo(()=>series.filter(s=>s.points.length>0&&!hidden.includes(s.id)).map(s=>({...s,color:reportColor(s.color,p.light,p.ink)})),[series,hidden,p.light,p.ink]);
 const cpuFrequency=active.some(s=>s.cpuAxisMax!==undefined);
 const axisGroups=useMemo(()=>{
  const fixedUnits=new Set(active.filter(s=>s.unit==='FPS'||s.cpuAxisMax!==undefined).map(s=>s.unit));
  return {fixed:domains(active.filter(s=>fixedUnits.has(s.unit))),dynamic:active.filter(s=>!fixedUnits.has(s.unit))};
 },[active]);
 const scales=useMemo(()=>{const raw={...domains(axisGroups.dynamic),...axisGroups.fixed,...domains(axisGroups.dynamic,window)};return Object.fromEntries(Object.entries(raw).map(([u,[lo,hi]])=>[u,chartTicks(u,lo,hi,cpuFrequency)]));},[axisGroups,window,cpuFrequency]);
 const minimumWindow=useMemo(()=>indices?1:series.some(s=>s.points.some(p=>p.end-p.start<=250&&p.coverageMs!==undefined))?250:1000,[indices,series]);
 const units=Object.keys(scales),first=units[0]??'',second=units[1],height=tall?Math.max(68,plotHeight):compactPlotHeight(cpuFrequency,scales.MHz?.length??0),{left,right,top,bottom}=plotMargins(cpuFrequency,!!second);
 const pw=Math.max(1,width-left-right),ph=height-top-bottom,span=Math.max(1,window.end-window.start);
 const rendered=useMemo(()=>active.map(s=>({s,runs:renderRuns(s,window,pw)})),[active,window,pw]);
 const x=(t:number)=>left+(t-window.start)/span*pw;
 const y=(v:number,unit:string)=>{const ticks=scales[unit]??[0,1];return top+(1-chartPosition(v,unit,ticks))*ph;};
 const at=(px:number)=>Math.max(window.start,Math.min(window.end,window.start+(px-left)/pw*span));
 function distance(e:GestureResponderEvent){const a=e.nativeEvent.touches;return a.length<2?0:Math.hypot(a[0].pageX-a[1].pageX,a[0].pageY-a[1].pageY);}
 function grant(e:GestureResponderEvent){
   const origin=e.nativeEvent.pageX-e.nativeEvent.locationX;
   gesture.current={origin,distance:distance(e),window,center:at(e.nativeEvent.locationX),initialX:e.nativeEvent.pageX};
   onDrag?.(true);
 }
 function move(e:GestureResponderEvent){
   const g=gesture.current;if(!g||!tall)return;const d=distance(e);
   if(d>0){if(g.distance<=0){g.distance=d;g.window=window;g.center=at(e.nativeEvent.pageX-g.origin);}else setWindow(zoomWindow(g.window,total,d/g.distance,g.center,minimumWindow));}
   else if(g.distance>0){g.distance=0;g.window=window;g.initialX=e.nativeEvent.pageX;}
   else {const delta=(g.initialX-e.nativeEvent.pageX)/pw*(g.window.end-g.window.start);setWindow(normalizeWindow({start:g.window.start+delta,end:g.window.end+delta},total,minimumWindow));}
 }
 function finish(){gesture.current=null;touch.current=null;onDrag?.(false);}
 useEffect(()=>()=>{if(gesture.current)onDrag?.(false);},[onDrag]);
 const tickLabel=(v:number)=>indices?String(Math.round(v)):chartTimeLabel(v,span);
 const toggle=(id:string)=>{if(!preferenceKey){setLocalHidden(old=>toggleSeries(series,old,id,exclusiveOverlay));return;}
   saveQuality(current=>{const stored=current.hiddenSeries[preferenceKey],old=rememberedHidden(series,stored,defaultHidden(series,exclusiveOverlay),exclusiveOverlay),next=toggleSeries(series,old,id,exclusiveOverlay);return {hiddenSeries:{...current.hiddenSeries,[preferenceKey]:mergeVisibility(stored,series.map(s=>s.id),next,exclusiveOverlay?overlayChoice(series,next,stored?.overlayUnit):undefined)}};});};
 const showAll=()=>{tap();if(!preferenceKey){setLocalHidden([]);return;}
  saveQuality(current=>({hiddenSeries:{...current.hiddenSeries,[preferenceKey]:mergeVisibility(current.hiddenSeries[preferenceKey],series.map(s=>s.id),[])}}));};
 const selected=cursor!==null&&cursor>=window.start&&cursor<=window.end;
 const readings=useMemo(()=>new Map(active.map(s=>[s.id,cursor===null?undefined:tooltipPointAt(s,cursor)])),[active,cursor]);
 const hasNearby=active.some(s=>readings.get(s.id)?.nearest);
 const sampleLabel=(v:number)=>indices?String(Math.round(v)):(v/1000).toFixed(2)+'s';
 // Plot actual measurements; missing buckets are not zero.
 return <Surface style={{padding:tall?6:16,gap:tall?3:8,...(tall?{flex:1}: {})}}>
  <View style={{flexDirection:'row',alignItems:'center',gap:6}}>
   <Copy style={{fontSize:14,fontWeight:'600',flex:1,paddingRight:tall?48:0}}>{title??'Timeline'}</Copy>

   {!exclusiveOverlay&&hidden.some(id=>series.some(s=>s.id===id&&s.points.length))?<Pressable accessibilityRole="button" accessibilityLabel="Show all recorded series" onPress={showAll} style={{padding:8}}><Copy style={{fontSize:12,color:p.ink}}>Show all</Copy></Pressable>:null}
   {onFull?<Pressable accessibilityLabel="Fullscreen graph" accessibilityRole="button" onPress={onFull} hitSlop={6} style={{minWidth:48,minHeight:48,alignItems:'center',justifyContent:'center'}}><Glyph name="expand" size={17} color={p.muted}/></Pressable>:null}
  </View>
  {active.length?<View style={tall?{flex:1,minHeight:68}:{height}} onLayout={e=>{setWidth(e.nativeEvent.layout.width);if(tall)setPlotHeight(e.nativeEvent.layout.height);}}
    accessible accessibilityRole="adjustable" accessibilityLabel="Session timeline"
    accessibilityValue={{min:0,max:Math.max(1,Math.round(total)),now:Math.round(cursor??0),text:cursor==null?'No selection':tickLabel(cursor)}}
    accessibilityActions={[{name:'increment'},{name:'decrement'}]} onAccessibilityAction={e=>setCursor(Math.max(window.start,Math.min(window.end,(cursor??window.start)+(e.nativeEvent.actionName==='increment'?1:-1)*span/20)))}
    onTouchStart={e=>{if(!touch.current)touch.current={x:e.nativeEvent.pageX,y:e.nativeEvent.pageY,localX:e.nativeEvent.locationX,moved:false};}} onTouchMove={e=>{const t=touch.current;if(t&&(Math.abs(e.nativeEvent.pageX-t.x)>7||Math.abs(e.nativeEvent.pageY-t.y)>7))t.moved=true;}} onTouchEnd={()=>{const t=touch.current;if(!gesture.current&&t&&!t.moved)setCursor(at(t.localX));if(!gesture.current)touch.current=null;}} onTouchCancel={finish}
    onStartShouldSetResponder={e=>tall&&e.nativeEvent.touches.length>1} onMoveShouldSetResponder={e=>{const t=touch.current;return tall&&(e.nativeEvent.touches.length>1||!!t&&Math.abs(e.nativeEvent.pageX-t.x)>8&&Math.abs(e.nativeEvent.pageX-t.x)>Math.abs(e.nativeEvent.pageY-t.y)*1.2);}} onResponderGrant={grant} onResponderMove={move} onResponderRelease={finish} onResponderTerminate={finish} onResponderTerminationRequest={()=>false}>
    {width>left+right?<View pointerEvents="none" style={StyleSheet.absoluteFillObject}>
    <Svg width={width} height={height}>
     <Defs><ClipPath id="plot"><Rect x={left} y={top} width={pw} height={ph}/></ClipPath></Defs>
     {(scales[first]??[]).map((v,i)=><React.Fragment key={'y'+i}><Line x1={left} x2={width-right} y1={y(v,first)} y2={y(v,first)} stroke={p.line} strokeDasharray="2 3"/>{!cpuFrequency||first!=='MHz'||showCpuTickLabel(scales[first],i,ph)?<SvgText x={left-4} y={y(v,first)+3} textAnchor="end" fill={p.muted} fontSize={10}>{cpuFrequency&&first==='MHz'?Number(v.toFixed(3)):Number(v.toPrecision(4))}</SvgText>:null}</React.Fragment>)}
     {second?(scales[second]??[]).map((v,i)=><SvgText key={'r'+i} x={width-right+4} y={y(v,second)+3} fill={p.muted} fontSize={10}>{Number(v.toPrecision(4))}</SvgText>):null}
     {timeTicks(window.start,window.end,pw,screen.fontScale,indices).map((tick,i,all)=>{const xx=x(tick.at);return <React.Fragment key={'x'+i}><Line x1={xx} x2={xx} y1={top} y2={height-bottom} stroke={p.line} opacity={.55}/><SvgText x={xx} y={height-10} fill={p.muted} fontSize={10} textAnchor={i===0?'start':i===all.length-1?'end':'middle'}>{tick.label}</SvgText></React.Fragment>;})}
     <SvgText x={left} y={11} fill={p.muted} fontSize={10}>{first+(frameTimeLog(first,scales[first]?.[scales[first].length-1]??0)?" · log scale":"")}</SvgText>
     {second?<SvgText x={width-right} y={11} textAnchor="end" fill={p.muted} fontSize={10}>{second}</SvgText>:null}
     <G clipPath="url(#plot)">{rendered.map(({s,runs})=>{
       let d='',extrema='',fill='';
       const dots:{x:number;y:number}[]=[];
       for(const run of runs)for(const [i,point] of run.entries()){
         const mid=Math.max(window.start,Math.min(window.end,pointPlotTime(point))),xx=x(mid),yy=y(peakLine?point.max:point.avg,s.unit);
         const linked=i>0;
         if(spikes){const l=x(Math.max(window.start,point.start)),r=x(Math.min(window.end,point.end)),base=y(0,s.unit);fill+=' M'+l+' '+base+' V'+yy+' H'+r+' V'+base+' Z';// Anchor the peak stem at zero: sub-pixel average bars must never leave floating peaks.
           extrema+=' M'+xx.toFixed(2)+' '+base.toFixed(2)+' V'+y(point.max,s.unit).toFixed(2);}
         else {d+=(linked?' L':' M')+xx.toFixed(2)+' '+yy.toFixed(2);
           if(!linked)dots.push({x:xx,y:yy});}
       }
       const value=readings.get(s.id);
       return <React.Fragment key={s.id}>
        {fill?<Path d={fill} fill={s.color}/>:null}
        {extrema?<Path d={extrema} stroke={s.color} strokeWidth={1.5} fill="none"/>:null}
        {d?<Path d={d} stroke={s.color} strokeWidth={1.4} fill="none" strokeLinejoin="round" strokeDasharray={s.dash?'6 4':undefined}/>:null}
        {dots.map((v,i)=><Circle key={i} cx={v.x} cy={v.y} r={1.4} fill={s.color}/>)}
        {selected&&value?<Circle cx={x(value.sampleAt)} cy={y(spikes||peakLine?value.point.max:value.point.avg,s.unit)} r={3} fill={s.color}/>:null}
       </React.Fragment>;
     })}{selected&&cursor!==null?<Line x1={x(cursor)} x2={x(cursor)} y1={top} y2={height-bottom} stroke={p.ink} strokeDasharray="4 3"/>:null}</G>
    </Svg></View>:null}
  </View>:<Copy muted style={{fontSize:12}}> {series.some(s=>s.points.length)?'All series hidden':'No recorded samples'}</Copy>}
  <View style={{flexDirection:'row',flexWrap:'wrap',justifyContent:'flex-start',gap:8}}>{series.filter(s=>s.points.length).map(s=>{
   const v=!hidden.includes(s.id),color=reportColor(s.color,p.light,p.ink);
   return <Pressable key={s.id} accessibilityRole="checkbox" accessibilityState={{checked:v}} onPress={()=>{tap();toggle(s.id);}} style={{flexDirection:'row',alignItems:'center',gap:6,minHeight:tall?28:44,paddingHorizontal:4,opacity:v?1:.5}}><View style={{width:7,height:7,borderRadius:1,backgroundColor:color}}/><Copy style={{fontSize:12,color}}>{s.label}</Copy></Pressable>;
  })}</View>
  {footer&&!tall?<Copy muted style={{fontSize:12,textAlign:'center'}}>{footer}</Copy>:null}
  {selected&&cursor!==null?<View style={{gap:4}}><View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}><Copy muted style={{fontSize:12}}>{tickLabel(cursor)}</Copy>{active.map(s=>{const v=readings.get(s.id);return <Copy key={s.id} style={{fontSize:12,color:s.color}}>{s.label}: {v?fmt(spikes||peakLine?v.point.max:v.point.avg)+' '+s.unit:'- (missing)'}{v?.nearest?' · '+sampleLabel(v.sampleAt):''}</Copy>;})}</View>{hasNearby?<Copy muted style={{fontSize:11}}>Nearest recorded samples · times shown</Copy>:null}</View>:null}
  {tall?<Pressable accessibilityRole="button" onPress={()=>{setWindow({start:0,end:total});setCursor(null);}}><Copy muted style={{fontSize:12}}>Reset zoom</Copy></Pressable>:null}
  {units.length>2?<Copy muted style={{fontSize:12}}>Other scales: {units.slice(2).map(u=>u+' '+scales[u][0]+'–'+scales[u][scales[u].length-1]).join(' · ')}</Copy>:null}

 </Surface>;
});
