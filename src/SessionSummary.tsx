import React,{useMemo} from 'react';
import {View,useWindowDimensions} from 'react-native';
import Svg,{Circle,Text as SvgText} from 'react-native-svg';
import {Copy,Surface,useUI} from './Design';
import {GameIcon} from './GameIcon';
import {ReportSession,sessionSummary} from './ReportModel';
import {duration} from './UIModel';

type Metric={label:string;value:string;unit:string};
function MetricCard({title,items,highlight,wide}:{title:string;items:Metric[];highlight?:boolean;wide:boolean}){
 const {p}=useUI();
 return <Surface style={{flex:wide?1:undefined,minWidth:0,padding:14,borderRadius:22,gap:14}}>
   <Copy muted style={{fontSize:12,fontWeight:'600',letterSpacing:.5}}>{title}</Copy>
   <View style={{gap:14}}>
     {[items.slice(0,2),items.slice(2)].filter(row=>row.length>0).map((row,i)=><View key={i} style={{flexDirection:'row',gap:12,alignItems:'flex-start'}}>
       {row.map(m=><View key={m.label} style={{flex:1,minWidth:0,gap:3}}>
         <Copy muted style={{fontSize:12}}>{m.label}</Copy>
         <Copy style={{fontSize:21,fontWeight:'600',fontVariant:['tabular-nums'],color:highlight&&m.label==='5% low'?p.warning:p.ink}}>{m.value}</Copy>
         <Copy muted style={{fontSize:10}}>{m.unit}</Copy>
       </View>)}
     </View>)}
   </View>
 </Surface>;
}
export const SessionSummary=React.memo(function SessionSummary({item,game,label,customName}:{item:ReportSession;game:string;label:string;customName:string}){
 const {p}=useUI(),{width,fontScale}=useWindowDimensions();
 const summary=useMemo(()=>sessionSummary(item),[item]);
 const meta=item.telemetry?.metadata;
 const version=meta?.appVersion;
 const wide=width>=390&&fontScale<=1.15,heroWide=width>=350&&fontScale<=1.3;
 const ring=heroWide?116:142,accent=summary.hasAverage?(p.light?'#007D68':'#00CDA5'):p.muted;
 const details=[new Date(item.startedAt).toLocaleDateString(),new Date(item.startedAt).toLocaleTimeString([], {hour:'2-digit',minute:'2-digit'}),duration(item.recordingElapsedMs??item.observedMs),meta?.device].filter(v=>v!=null&&v!=='').join(' · ');
 return <View style={{gap:12}}>
   <View style={{flexDirection:'row',alignItems:'center',gap:12,padding:4}}>
     <GameIcon pkg={item.packageName} label={game}/>
     <View style={{flex:1,minWidth:0,gap:4}}>
       <Copy style={{fontSize:19,fontWeight:'600'}}>{label}{!customName&&version?' '+version:''}</Copy>
       {customName?<Copy muted style={{fontSize:12}}>{game}{version?' '+version:''}</Copy>:null}
       <Copy muted style={{fontSize:12}}>{details}</Copy>
       <Copy muted style={{fontSize:12}}>{item.historyStatus==='interrupted'?'Interrupted':item.historyStatus==='recording'?'Recording':'Completed'}{meta?.soc?' · '+meta.soc:''}{meta?.android?' · Android '+meta.android:''}</Copy>
     </View>
   </View>
   <Surface style={{padding:16,borderRadius:24,gap:14,flexDirection:heroWide?'row':'column',alignItems:'center'}}>
     <View accessible accessibilityLabel={summary.average+' average FPS'} style={{width:ring,height:ring,flexShrink:0}}>
       <Svg width={ring} height={ring} viewBox="0 0 120 120">
         <Circle cx={60} cy={60} r={51} stroke={accent} strokeWidth={8} fill="none"/>
         <SvgText x={60} y={61} fill={p.ink} fontSize={summary.average.length>5?25:30} fontWeight="600" textAnchor="middle">{summary.average}</SvgText>
         <SvgText x={60} y={78} fill={p.muted} fontSize={12} textAnchor="middle">avg FPS</SvgText>
       </Svg>
     </View>
     <View style={{flex:heroWide?1:undefined,minWidth:0,alignSelf:heroWide?'center':'stretch',gap:7}}>
       <Copy style={{fontSize:20,fontWeight:'600',color:accent}}>{summary.title}</Copy>
       <Copy muted style={{fontSize:14,lineHeight:21}}>{summary.description}</Copy>
     </View>
   </Surface>
   <View style={{flexDirection:wide?'row':'column',gap:12,alignItems:'stretch'}}>
     <MetricCard title="PERFORMANCE" items={summary.performance} highlight={summary.lowWarning} wide={wide}/>
     <MetricCard title="THERMAL & POWER" items={summary.thermal} wide={wide}/>
   </View>
 </View>;
});
