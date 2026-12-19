import React,{useMemo} from 'react';
import {View,useWindowDimensions} from 'react-native';
import Svg,{Circle} from 'react-native-svg';
import {FontSvgText as SvgText} from './Fonts';
import {Copy,Surface,useUI} from './Design';
import {GameIcon} from './GameIcon';
import {ReportSession,sessionSummary,SummaryCircle as CircleMetric,summaryStatusColor,summaryCircleColors} from './ReportModel';
import {sessionHeading} from './ReportPresentation';

type Metric={label:string;value:string;unit:string};

function SummaryCircle({metric,size}:{metric:CircleMetric;size:number}){
 const {p}=useUI(),color=summaryCircleColors(metric.status,p.light,p.muted);
 const meaning=metric.status==='green'?'Good':metric.status==='orange'?'Moderate':metric.status==='red'?'Poor':'Not rated';
 return <View accessible accessibilityLabel={metric.label+' '+metric.value+', '+metric.unit+', '+meaning} style={{flex:1,minWidth:0,alignItems:'center',gap:6}}>
   <Svg width={size} height={size} viewBox="0 0 100 100">
     <Circle cx={50} cy={50} r={44} stroke={color.ring} strokeWidth={5} fill="none"/>
     <SvgText x={50} y={58} fill={color.value} fontSize={metric.value.length>6?17:metric.value.length>5?20:24} fontWeight="600" textAnchor="middle">{metric.value}</SvgText>
   </Svg>
   <Copy muted style={{fontSize:12,textAlign:'center',fontWeight:'500'}}>{metric.label}</Copy>
 </View>;
}

function MetricCard({title,items,wide,compact}:{title:string;items:Metric[];wide:boolean;compact:boolean}){
 return <Surface style={{flex:wide?1:undefined,minWidth:0,padding:compact?10:14,borderRadius:22,gap:14}}>
   <Copy muted style={{fontSize:12,fontWeight:'600',letterSpacing:.3}}>{title}</Copy>
   <View style={{gap:14}}>
     {[items.slice(0,2),items.slice(2)].filter(row=>row.length>0).map((row,i)=><View key={i} style={{flexDirection:'row',gap:compact?6:12,alignItems:'flex-start'}}>
       {row.map(m=><View key={m.label} style={{flex:1,minWidth:0,gap:3}}>
         <Copy muted style={{fontSize:12}}>{m.label}</Copy>
         <Copy style={{fontSize:compact?17:20,fontWeight:'600',fontVariant:['tabular-nums']}}>{m.value}</Copy>
         <Copy muted style={{fontSize:10}}>{m.unit}</Copy>
       </View>)}
     </View>)}
   </View>
 </Surface>;
}
export const SessionSummary=React.memo(function SessionSummary({item,game,label,customName}:{item:ReportSession;game:string;label:string;customName:string}){
 const {p}=useUI(),{width,fontScale}=useWindowDimensions();
 const summary=useMemo(()=>sessionSummary(item),[item]);
 const heading=sessionHeading(item,game,label,customName,summary);
 const [measuredWidth,setMeasuredWidth]=React.useState(0);
 const available=measuredWidth||Math.max(0,width-32);
 const wide=available>=318&&fontScale<=1.15,compact=wide&&available<430;
 const circlePadding=available<340?10:16;
 const ring=Math.max(1,Math.min(116,Math.floor((available-2*circlePadding-24)/3))); // Account for card borders and row gaps.
 const accent=summaryStatusColor(summary.status,p.light,p.muted);

 return <View style={{gap:12}} onLayout={e=>{const w=e.nativeEvent.layout.width;setMeasuredWidth(old=>old===w?old:w);}}>
   <View style={{flexDirection:'row',alignItems:'center',gap:12,padding:4}}>
     <GameIcon pkg={item.packageName} label={game}/>
     <View style={{flex:1,minWidth:0,gap:4}}>
       <Copy style={{fontSize:19,fontWeight:'600'}}>{heading.title}</Copy>
       {customName?<Copy muted style={{fontSize:12}}>{heading.subtitle}</Copy>:null}
       <Copy muted style={{fontSize:12}}>{heading.details}</Copy>
       <Copy muted style={{fontSize:12}}>{heading.status}</Copy>
       <Copy muted style={{fontSize:12}}>{heading.cap}</Copy>
     </View>
   </View>
   <Surface style={{padding:circlePadding,borderRadius:24,gap:12}}>
     <View style={{flexDirection:'row',gap:8,alignItems:'flex-start'}}>
       {summary.circles.map(metric=><SummaryCircle key={metric.label} metric={metric} size={ring}/>)}
     </View>
     <View style={{height:1,backgroundColor:p.line}}/>
     <View style={{gap:5,alignItems:'center'}}>
       <Copy style={{fontSize:18,fontWeight:'600',color:accent,textAlign:'center'}}>{summary.title}</Copy>
       <Copy muted style={{fontSize:12,lineHeight:18,textAlign:'center'}}>{summary.description}</Copy>
       <Copy muted style={{fontSize:11,textAlign:'center'}}>{summary.circles[2].value==='-'?'Jitter unavailable':summary.circles[2].unit}</Copy>
     </View>
   </Surface>
   <View style={{flexDirection:wide?'row':'column',gap:8,alignItems:'stretch'}}>
     <MetricCard title="PERFORMANCE" items={summary.performance} wide={wide} compact={compact}/>
     <MetricCard title="THERMAL & POWER" items={summary.thermal} wide={wide} compact={compact}/>
   </View>
 </View>;
});
