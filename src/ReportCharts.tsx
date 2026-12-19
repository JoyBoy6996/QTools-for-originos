import React,{useMemo,useState,useRef,useEffect} from 'react';
import {View,Pressable,StyleSheet,GestureResponderEvent,useWindowDimensions,Modal,ScrollView} from 'react-native';
import Svg,{Path,Line,Circle,Defs,ClipPath,Rect,G} from 'react-native-svg';
import {FontSvgText as SvgText} from './Fonts';
import {Copy,Surface,useUI,Glyph,Action,Row,ModalFrame} from './Design';
import {rememberedHidden,mergeVisibility,overlayChoice} from './QualityModel';
import {chartTimeLabel,compactPlotHeight,plotMargins} from './ReportPresentation';
import {Series,Window,domains,tooltipPointAt,normalizeWindow,zoomWindow,fmt,chartTicks,showCpuTickLabel,renderRuns,defaultHidden,toggleSeries,reportColor} from './ReportModel';
type Props={series:Series[];total:number;cursor:number|null;setCursor:(at:number|null)=>void;window:Window;setWindow:(w:Window)=>void;onDrag?:(active:boolean)=>void;tall?:boolean;indices?:boolean;showRange?:boolean;title?:string;onFull?:()=>void;onToggleCores?:()=>void;individual?:boolean;spikes?:boolean;footer?:string;exclusiveOverlay?:boolean;bucketPeak?:boolean;preferenceKey?:string};
export const ReportChart=React.memo(function ReportChart({series,total,cursor,setCursor,window,setWindow,onDrag,tall=false,indices=false,showRange=true,title,onFull,onToggleCores,individual,spikes=false,footer,exclusiveOverlay=false,bucketPeak=true,preferenceKey}:Props){
 const {p,tap,quality,saveQuality}=useUI(),screen=useWindowDimensions(),[width,setWidth]=useState(0),[localHidden,setLocalHidden]=useState<string[]>(()=>defaultHidden(series,exclusiveOverlay)),[options,setOptions]=useState(false),[pan,setPan]=useState(false);
 const hidden=useMemo(()=>preferenceKey?rememberedHidden(series,quality.hiddenSeries[preferenceKey],defaultHidden(series,exclusiveOverlay),exclusiveOverlay):localHidden,[series,quality.hiddenSeries,preferenceKey,exclusiveOverlay,localHidden]);
 const touch=useRef<{x:number;y:number;localX:number;moved:boolean}|null>(null);
 const gesture=useRef<{origin:number;distance:number;window:Window;center:number;initialX:number}|null>(null);
 const active=useMemo(()=>series.filter(s=>s.points.length>0&&!hidden.includes(s.id)).map(s=>({...s,color:reportColor(s.color,p.light,p.ink)})),[series,hidden,p.light,p.ink]);
 const cpuFrequency=active.some(s=>s.cpuAxisMax!==undefined);
 const axisGroups=useMemo(()=>{
  const fixedUnits=new Set(active.filter(s=>s.unit==='FPS'||s.cpuAxisMax!==undefined).map(s=>s.unit));
  return {fixed:domains(active.filter(s=>fixedUnits.has(s.unit))),dynamic:active.filter(s=>!fixedUnits.has(s.unit))};
 },[active]);
 const scales=useMemo(()=>{const raw={...axisGroups.fixed,...domains(axisGroups.dynamic,window)};return Object.fromEntries(Object.entries(raw).map(([u,[lo,hi]])=>[u,chartTicks(u,lo,hi,cpuFrequency)]));},[axisGroups,window,cpuFrequency]);
 const minimumWindow=useMemo(()=>indices?1:series.some(s=>s.points.some(p=>p.end-p.start<=250&&p.coverageMs!==undefined))?250:1000,[indices,series]);
 const units=Object.keys(scales),first=units[0]??'',second=units[1],height=Math.max(tall?Math.max(240,Math.min(600,screen.height*.64)):212,compactPlotHeight(cpuFrequency,scales.MHz?.length??0)),{left,right,top,bottom}=plotMargins(cpuFrequency,!!second);
 const pw=Math.max(1,width-left-right),ph=height-top-bottom,span=Math.max(1,window.end-window.start);
 const rendered=useMemo(()=>active.map(s=>({s,runs:renderRuns(s,window,pw)})),[active,window,pw]);
 const x=(t:number)=>left+(t-window.start)/span*pw;
 const y=(v:number,unit:string)=>{const ticks=scales[unit]??[0,1],lo=ticks[0],hi=ticks[ticks.length-1];return top+(1-(v-lo)/Math.max(1e-9,hi-lo))*ph;};
 const at=(px:number)=>Math.max(window.start,Math.min(window.end,window.start+(px-left)/pw*span));
 function distance(e:GestureResponderEvent){const a=e.nativeEvent.touches;return a.length<2?0:Math.hypot(a[0].pageX-a[1].pageX,a[0].pageY-a[1].pageY);}
 function grant(e:GestureResponderEvent){
   const origin=e.nativeEvent.pageX-e.nativeEvent.locationX;
   gesture.current={origin,distance:distance(e),window,center:at(e.nativeEvent.locationX),initialX:e.nativeEvent.pageX};
   onDrag?.(true);if(!pan)setCursor(at(e.nativeEvent.locationX));
 }
 function move(e:GestureResponderEvent){
   const g=gesture.current;if(!g)return;const d=distance(e);
   if(d>0){if(g.distance<=0){g.distance=d;g.window=window;g.center=at(e.nativeEvent.pageX-g.origin);}else setWindow(zoomWindow(g.window,total,d/g.distance,g.center,minimumWindow));}
   else if(g.distance>0){g.distance=0;g.window=window;g.initialX=e.nativeEvent.pageX;}
   else if(pan){const delta=(g.initialX-e.nativeEvent.pageX)/pw*(g.window.end-g.window.start);setWindow(normalizeWindow({start:g.window.start+delta,end:g.window.end+delta},total,minimumWindow));}
   else setCursor(at(e.nativeEvent.pageX-g.origin));
 }
 function finish(){gesture.current=null;touch.current=null;onDrag?.(false);}
 useEffect(()=>()=>{if(gesture.current)onDrag?.(false);},[onDrag]);
 const tickLabel=(v:number)=>indices?String(Math.round(v)):chartTimeLabel(v,span);
 const toggle=(id:string)=>{if(!preferenceKey){setLocalHidden(old=>toggleSeries(series,old,id,exclusiveOverlay));return;}
   saveQuality(current=>{const stored=current.hiddenSeries[preferenceKey],old=rememberedHidden(series,stored,defaultHidden(series,exclusiveOverlay),exclusiveOverlay),next=toggleSeries(series,old,id,exclusiveOverlay);return {hiddenSeries:{...current.hiddenSeries,[preferenceKey]:mergeVisibility(stored,series.map(s=>s.id),next,exclusiveOverlay?overlayChoice(series,next,stored?.overlayUnit):undefined)}};});};
 const resetVisibility=()=>{if(!preferenceKey){setLocalHidden(defaultHidden(series,exclusiveOverlay));return;}saveQuality(current=>{const hiddenSeries={...current.hiddenSeries};delete hiddenSeries[preferenceKey];return {hiddenSeries};});};
 const selected=cursor!==null&&cursor>=window.start&&cursor<=window.end;
 // Graph coordinates are clipped to the plotting rectangle; missing buckets stay gaps.
 return <Surface style={{padding:16,gap:8}}>
  <View style={{flexDirection:'row',alignItems:'center',gap:6}}>
   <Copy style={{fontSize:14,fontWeight:'600',flex:1}}>{title??'Timeline'}</Copy>
   <Pressable accessibilityLabel="Chart options" accessibilityRole="button" onPress={()=>{tap();setOptions(true);}} hitSlop={8} style={{minWidth:48,minHeight:48,alignItems:'center',justifyContent:'center'}}><Glyph name="sliders" size={18} color={p.muted}/></Pressable>
   {onFull?<Pressable accessibilityLabel="Fullscreen graph" accessibilityRole="button" onPress={onFull} hitSlop={6} style={{minWidth:48,minHeight:48,alignItems:'center',justifyContent:'center'}}><Glyph name="expand" size={17} color={p.muted}/></Pressable>:null}
  </View>
  {active.length?<View style={{height}} onLayout={e=>setWidth(e.nativeEvent.layout.width)}
    accessible accessibilityRole="adjustable" accessibilityLabel="Session timeline"
    accessibilityValue={{min:0,max:Math.max(1,Math.round(total)),now:Math.round(cursor??0),text:cursor==null?'No selection':tickLabel(cursor)}}
    accessibilityActions={[{name:'increment'},{name:'decrement'}]} onAccessibilityAction={e=>setCursor(Math.max(window.start,Math.min(window.end,(cursor??window.start)+(e.nativeEvent.actionName==='increment'?1:-1)*span/20)))}
    onTouchStart={e=>{if(!touch.current)touch.current={x:e.nativeEvent.pageX,y:e.nativeEvent.pageY,localX:e.nativeEvent.locationX,moved:false};}} onTouchMove={e=>{const t=touch.current;if(t&&(Math.abs(e.nativeEvent.pageX-t.x)>7||Math.abs(e.nativeEvent.pageY-t.y)>7))t.moved=true;}} onTouchEnd={()=>{const t=touch.current;if(!gesture.current&&t&&!t.moved&&!pan)setCursor(at(t.localX));if(!gesture.current)touch.current=null;}} onTouchCancel={finish}
    onStartShouldSetResponder={e=>e.nativeEvent.touches.length>1} onMoveShouldSetResponder={e=>{const t=touch.current;return e.nativeEvent.touches.length>1||!!t&&Math.abs(e.nativeEvent.pageX-t.x)>8&&Math.abs(e.nativeEvent.pageX-t.x)>Math.abs(e.nativeEvent.pageY-t.y)*1.2;}} onResponderGrant={grant} onResponderMove={move} onResponderRelease={finish} onResponderTerminate={finish} onResponderTerminationRequest={()=>false}>
    {width>left+right?<View pointerEvents="none" style={StyleSheet.absoluteFillObject}>
    <Svg width={width} height={height}>
     <Defs><ClipPath id="plot"><Rect x={left} y={top} width={pw} height={ph}/></ClipPath></Defs>
     {(scales[first]??[]).map((v,i)=><React.Fragment key={'y'+i}><Line x1={left} x2={width-right} y1={y(v,first)} y2={y(v,first)} stroke={p.line} strokeDasharray="2 3"/>{!cpuFrequency||first!=='MHz'||showCpuTickLabel(scales[first],i,ph)?<SvgText x={left-4} y={y(v,first)+3} textAnchor="end" fill={p.muted} fontSize={10}>{cpuFrequency&&first==='MHz'?Number(v.toFixed(3)):Number(v.toPrecision(4))}</SvgText>:null}</React.Fragment>)}
     {second?(scales[second]??[]).map((v,i)=><SvgText key={'r'+i} x={width-right+4} y={y(v,second)+3} fill={p.muted} fontSize={10}>{Number(v.toPrecision(4))}</SvgText>):null}
     {Array.from({length:6},(_,i)=>{const xx=left+pw*i/5;return <React.Fragment key={'x'+i}><Line x1={xx} x2={xx} y1={top} y2={height-bottom} stroke={p.line} opacity={.55}/><SvgText x={xx} y={height-10} fill={p.muted} fontSize={10} textAnchor={i===0?'start':i===5?'end':'middle'}>{tickLabel(window.start+span*i/5)}</SvgText></React.Fragment>;})}
     <SvgText x={left} y={11} fill={p.muted} fontSize={10}>{first}</SvgText>
     {second?<SvgText x={width-right} y={11} textAnchor="end" fill={p.muted} fontSize={10}>{second}</SvgText>:null}
     <G clipPath="url(#plot)">{rendered.map(({s,runs})=>{
       let d='',extrema='',fill='';
       const dots:{x:number;y:number}[]=[];
       for(const run of runs)for(const [i,point] of run.entries()){
         const mid=Math.max(window.start,Math.min(window.end,((point.sampleStart??point.start)+(point.sampleEnd??point.end))/2)),xx=x(mid),yy=y(point.avg,s.unit);
         const linked=i>0;
         if(spikes){const l=x(Math.max(window.start,point.start)),r=x(Math.min(window.end,point.end)),base=y(0,s.unit);fill+=' M'+l+' '+base+' V'+yy+' H'+r+' V'+base+' Z';// Anchor the peak stem at zero: sub-pixel average bars must never leave floating peaks.
           extrema+=' M'+xx.toFixed(2)+' '+base.toFixed(2)+' V'+y(point.max,s.unit).toFixed(2);}
         else {d+=(linked?' L':' M')+xx.toFixed(2)+' '+yy.toFixed(2);
           if((showRange||(exclusiveOverlay&&s.unit!=='FPS'))&&point.max>point.min)extrema+=' M'+xx.toFixed(2)+' '+y(point.min,s.unit).toFixed(2)+' V'+y(point.max,s.unit).toFixed(2);
           if(!linked)dots.push({x:xx,y:yy});}
       }
       const selection=cursor==null?undefined:tooltipPointAt(s,cursor),value=selection?.point;
       return <React.Fragment key={s.id}>
        {fill?<Path d={fill} fill={s.color}/>:null}
        {extrema?<Path d={extrema} stroke={s.color} strokeWidth={spikes?1.5:.7} fill="none"/>:null}
        {d?<Path d={d} stroke={s.color} strokeWidth={1.4} fill="none" strokeLinejoin="round" strokeDasharray={s.dash?'6 4':undefined}/>:null}
        {dots.map((v,i)=><Circle key={i} cx={v.x} cy={v.y} r={1.4} fill={s.color}/>)}
        {selected&&value&&cursor!==null?<Circle cx={x(selection?.sampleAt??cursor)} cy={y(spikes?value.max:value.avg,s.unit)} r={3} fill={s.color}/>:null}
       </React.Fragment>;
     })}{selected&&cursor!==null?<Line x1={x(cursor)} x2={x(cursor)} y1={top} y2={height-bottom} stroke={p.ink} strokeDasharray="4 3"/>:null}</G>
    </Svg></View>:null}
  </View>:<Copy muted style={{fontSize:12}}> {series.some(s=>s.points.length)?'All series hidden':'No recorded samples'}</Copy>}
  <View style={{flexDirection:'row',flexWrap:'wrap',justifyContent:'flex-start',gap:8}}>{series.filter(s=>s.points.length).map(s=>{
   const v=!hidden.includes(s.id),color=reportColor(s.color,p.light,p.ink);
   return <Pressable key={s.id} accessibilityRole="checkbox" accessibilityState={{checked:v}} onPress={()=>{tap();toggle(s.id);}} style={{flexDirection:'row',alignItems:'center',gap:6,minHeight:44,paddingHorizontal:4,opacity:v?1:.5}}><View style={{width:7,height:7,borderRadius:1,backgroundColor:color}}/><Copy style={{fontSize:12,color}}>{s.label}</Copy></Pressable>;
  })}</View>
  {footer?<Copy muted style={{fontSize:12,textAlign:'center'}}>{footer}</Copy>:null}
   {active.some(s=>s.unit==='FPS')?<Copy muted style={{fontSize:11,textAlign:'center'}}>FPS line connects valid samples; gaps are not measured values.</Copy>:null}
  {selected&&cursor!==null?<View style={{backgroundColor:p.raised,borderRadius:10,padding:8,gap:4}}><Copy muted style={{fontSize:12}}>{tickLabel(cursor)}{spikes?(bucketPeak?' · bucket peak':' · bucket average'):''}</Copy><View style={{flexDirection:'row',flexWrap:'wrap',gap:8}}>{active.map(s=>{const selection=tooltipPointAt(s,cursor),v=selection?.point;return <Copy key={s.id} style={{fontSize:12,color:s.color}}>{s.label}: {v?fmt(spikes?v.max:v.avg):'No sample'}{v?' '+s.unit:''}{selection?.nearest&&selection.sampleAt!==undefined?' · nearest sample '+(selection.sampleAt/1000).toFixed(2)+'s':''}{v&&s.unit==='FPS'&&v.coverageMs!==undefined?' · '+v.count+' frames · '+Math.round(100*v.coverageMs/Math.max(1,v.end-v.start))+'% covered'+(v.sourcePackage?' · '+v.sourcePackage:''):''}</Copy>;})}</View></View>:null}
  {units.length>2?<Copy muted style={{fontSize:12}}>Other scales: {units.slice(2).map(u=>u+' '+scales[u][0]+'–'+scales[u][scales[u].length-1]).join(' · ')}</Copy>:null}
  <Modal transparent visible={options} onRequestClose={()=>setOptions(false)} animationType="none"><ModalFrame onDismiss={()=>setOptions(false)}><Surface style={{maxHeight:screen.height*.8}}><ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{gap:8}}><Copy style={{fontWeight:'600',fontSize:20}}>Chart options</Copy><Copy muted style={{fontSize:13}}>Choose visible series and adjust the timeline</Copy>{series.filter(s=>s.points.length).map(s=><Row key={s.id} title={s.label} onPress={()=>toggle(s.id)} tail={<Copy muted>{hidden.includes(s.id)?'Off':'On'}</Copy>}/>)}
  {series.some(s=>s.id==='batteryPowerW'||s.id.endsWith(':batteryPowerW'))?<Copy muted style={{fontSize:12}}>Battery draw is positive when discharging and negative while charging.</Copy>:null}
  {onToggleCores?<Action title={individual?'Show CPU clusters':'Show individual cores'} onPress={()=>{onToggleCores();setOptions(false);}}/>:null}
  <View style={{flexDirection:'row',flexWrap:'wrap',gap:6}}>{[ ['Zoom in',()=>setWindow(zoomWindow(window,total,2,cursor??(window.start+window.end)/2,minimumWindow))],['Zoom out',()=>setWindow(zoomWindow(window,total,.5,cursor??(window.start+window.end)/2,minimumWindow))],[pan?'Inspect mode':'Pan mode',()=>setPan(v=>!v)],['Reset',()=>{setWindow({start:0,end:total});setCursor(null);setPan(false);}]].map(([label,fn])=><Action key={String(label)} title={String(label)} onPress={()=>{(fn as ()=>void)();setOptions(false);}}/>)}</View>
  <Action title="Reset visible series" onPress={resetVisibility}/><Action title="Done" onPress={()=>setOptions(false)}/></ScrollView></Surface></ModalFrame></Modal>
 </Surface>;
});
