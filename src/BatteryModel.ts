export type BatteryTab='Health'|'Charging'|'Usage'|'Info'|'Settings';
export type BatteryMode='off'|'continuous';
export type BatteryOptions={mode:BatteryMode;overlay?:boolean;referenceMah?:number};
export type LiveBattery={batteryPercent?:number|null;batteryMa?:number|null;batteryVoltage?:number|null;batteryC?:number|null;batteryPowerW?:number|null;batteryChargeMah?:number|null;batteryCycles?:number|null;batteryTechnology?:string|null;batteryHealth?:string|null;batteryStatus?:string|null;plugged?:number|null;interactive?:boolean;sampledAt?:number;wall?:number};
export type BatterySnapshot={live:LiveBattery;options:BatteryOptions;tracking:boolean;service:boolean;notice?:{title:string;body:string}|null;notificationsAllowed?:boolean;error?:string|null;deviceModel?:string;device?:string;brand?:string};
export type BatterySession={id:string;plugged:number;startWall:number;endWall:number;startPct:number|null;endPct:number|null;startMah:number|null;endMah:number|null;onMs:number;offMs:number;sleepMs:number;onPct:number;offPct:number;pctCoverageMs:number;chargeMah:number;chargeCoverageMs:number;onChargeMah?:number;offChargeMah?:number;onChargeMs?:number;offChargeMs?:number;energyWh:number;powerMs:number;peakW:number|null;tempMax:number|null;state:string;estimate:number|null;summary?:string;gapCount?:number;gapMs?:number;gapReason?:string|null;canRefreshUsage?:boolean;appUsage?:SessionAppUsage};
export type AppProcessState={mah?:number;ms?:number};
export type AppProcessStates=Partial<Record<'fg'|'bg'|'fgs'|'cached',AppProcessState>>&{otherMah?:number;inconsistent?:boolean};
export type SessionAppRow={uid:string;label:string;packageName?:string;mah:number;share:number;states?:AppProcessStates};
export type SessionAppUsage={status:"ready"|"unavailable";reason?:string;rows?:SessionAppRow[];from?:number;to?:number;final?:boolean;revised?:number;unmatched?:number;total?:number};
export type BatteryPoint={elapsed:number;wall:number;level:number|null;watts:number|null;temp:number|null;screenOn:number;segment?:string};
export type BatteryHistory={sessions:BatterySession[];selected:BatterySession|null;points:BatteryPoint[];pointLimit:number};
export type BatteryEstimate={startWall:number;estimate:number};
export type BatteryOSSummary={batteryMs?:number;batteryAwakeMs?:number;offMs?:number;offAwakeMs?:number;screenOnMs?:number;dozeMs?:number;remainingMs?:number;osProjectedOnMs?:number;startClock?:string;dischargeMah?:number;onMah?:number;offMah?:number;lowerPct?:number;upperPct?:number;onPct?:number;offPct?:number;accountingCapacityMah?:number;computedMah?:number;actualMah?:number};
export type BatteryUsage={rows:{uid:string;label?:string;packageName?:string;mah:number}[];period:string;available:boolean;summary?:BatteryOSSummary;components?:{name:string;mah:number}[];readAt?:number;omitted?:number};
export function batteryProfile(snapshot:BatterySnapshot|null){
 const id=snapshot?.deviceModel?.toUpperCase();
 return id==='I2405'?{name:'iQOO Neo 10',typicalEquivalent:7000,ratedEquivalent:6800,typicalPack:3500,ratedPack:3400,nominalWh:26.95,source:'iQOO published specifications · I2405'}:null;
}
export function osUsage(s:BatteryOSSummary){
 const off=finite(s.offMs)&&s.offMs>=0?s.offMs:null;
 const awake=off!==null&&finite(s.offAwakeMs)&&s.offAwakeMs>=0&&s.offAwakeMs<=off?s.offAwakeMs:null;
 const sleep=off!==null&&awake!==null?off-awake:null;
 const on=finite(s.screenOnMs)&&s.screenOnMs>=0?s.screenOnMs:null;
 const total=finite(s.batteryMs)&&s.batteryMs>0?s.batteryMs:null;
 const onRate=rate(s.onPct,on),offRate=rate(s.offPct,off);
 return {on,off,awake,sleep,total,onRate,offRate,sleepPercent:off&&sleep!==null?sleep*100/off:null,projectedOn:onRate&&onRate>0?360000000/onRate:null};
}
export const finite=(x:unknown):x is number=>typeof x==='number'&&Number.isFinite(x);
export const number=(x:unknown,unit='',digits=1)=>finite(x)?x.toFixed(digits)+unit:'Unavailable';
export function duration(ms:unknown){if(!finite(ms)||ms<0)return 'Unavailable';const minutes=Math.floor(ms/60000);return Math.floor(minutes/60)+'h '+String(minutes%60).padStart(2,'0')+'m';}
export function shortDuration(ms:unknown){if(!finite(ms)||ms<0)return '—';if(ms>0&&ms<1000)return '<1s';if(ms<60000)return Math.floor(ms/1000)+'s';if(ms<3600000)return Math.floor(ms/60000)+'m';return duration(ms);}
export function rate(delta:unknown,ms:unknown){return finite(delta)&&delta>=0&&finite(ms)&&ms>=300000?delta*3600000/ms:null;}
export function sleepShare(s:BatterySession){return s.offMs>0&&s.sleepMs>=0&&s.sleepMs<=s.offMs?s.sleepMs*100/s.offMs:null;}
export function averagePower(s:BatterySession){return s.powerMs>0?s.energyWh*3600000/s.powerMs:null;}
export function coverage(s:BatterySession){const total=s.onMs+s.offMs;return total>0?Math.max(0,Math.min(100,s.powerMs*100/total)):null;}
function median(values:number[]){const a=values.slice().sort((x,y)=>x-y);if(!a.length)return null;const mid=Math.floor(a.length/2);return a.length%2?a[mid]:(a[mid-1]+a[mid])/2;}
export function capacityEvidence(rows:BatteryEstimate[]){const values=rows.map(r=>r.estimate).filter(v=>finite(v)&&v>=500&&v<=30000);const first=median(values);const accepted=first===null?[]:values.filter(v=>Math.abs(v-first)<=first*.1);const estimate=median(accepted);const spread=estimate&&accepted.length>1?(Math.max(...accepted)-Math.min(...accepted))/estimate:null;return {estimate,count:accepted.length,confidence:accepted.length>=5&&spread!==null&&spread<=.06?'High':accepted.length>=3?'Moderate':accepted.length?'Low':'Unavailable'};}
export function medianCapacity(rows:BatteryEstimate[]){return capacityEvidence(rows).estimate;}
export function plot(points:BatteryPoint[],metric:'level'|'watts',width=300,height=116){
 const rows=points.filter(p=>finite(p.elapsed)&&p.elapsed>=0).slice(-500).sort((a,b)=>a.elapsed-b.elapsed);
 const start=rows[0]?.elapsed??0,end=rows.at(-1)?.elapsed??start,span=Math.max(1,end-start);
 const value=(p:BatteryPoint)=>metric==='level'?p.level:finite(p.watts)&&p.watts>=0?p.watts:null;
 const max=metric==='level'?100:Math.max(1,...rows.map(value).filter(finite));
 const x=(p:BatteryPoint)=>24+(p.elapsed-start)*width/span,y=(v:number)=>8+height*(1-v/max);
 let path='',prior:BatteryPoint|undefined;
 const bands:{x:number;width:number}[]=[];
 for(const p of rows){
  const v=value(p);
  if(prior&&prior.segment===p.segment&&prior.screenOn===1&&p.elapsed>prior.elapsed)bands.push({x:x(prior),width:x(p)-x(prior)});
  if(finite(v)&&v>=0&&v<=max){
   const contiguous=prior&&prior.segment===p.segment&&finite(value(prior))&&(metric==='level'||p.elapsed-prior.elapsed<=60000);
   path+=contiguous?(metric==='level'?' H '+x(p)+' V '+y(v):' L '+x(p)+' '+y(v)):' M '+x(p)+' '+y(v);
  }
  prior=p;
 }
 return {path,bands,start,end,max};
}

export function chargeEta(session:BatterySession,level:unknown,target:number,points:BatteryPoint[]){
 if(!finite(level)||level<0||!finite(target)||target>100||level>=target||session.state!=='active'||session.plugged!==1)return null;
 const rows=points.filter(p=>finite(p.level)&&p.level>=0&&p.level<=100&&finite(p.elapsed)&&p.elapsed>=0);const last=rows.at(-1);
 if(!last||!finite(last.level)||Math.abs(last.level-level)>1)return null;
 const first=rows.find(p=>p.elapsed>=last.elapsed-15*60000);
 if(!first||!finite(first.level)||last.elapsed-first.elapsed<5*60000||last.level-first.level<3||rows.some((r,i)=>i>0&&r.elapsed<rows[i-1].elapsed))return null;
 return (target-level)*(last.elapsed-first.elapsed)/(last.level-first.level);
}

/** Percentage of the returned estimates, never a percentage of battery charge. */
export function consumptionShares<T extends {mah:number}>(rows:T[]){
 const valid=rows.filter(r=>finite(r.mah)&&r.mah>=0);
 const sum=valid.reduce((a,r)=>a+r.mah,0);
 return valid.slice().sort((a,b)=>b.mah-a.mah).map(r=>({...r,share:sum>0&&finite(sum)?100*r.mah/sum:null}));
}
export function learnedHealth(estimate:unknown,reference:unknown,profile:ReturnType<typeof batteryProfile>){
 if(!finite(estimate)||estimate<=0||!finite(reference)||reference<=0||estimate/reference>1.2||estimate/reference<0.3)return null;
 const equivalent=profile!==null&&(reference===profile.ratedPack||reference===profile.typicalPack);
 return {percent:100*estimate/reference,capacity:equivalent?estimate*2:estimate,original:equivalent?reference*2:reference,equivalent};
}
export type DrainReading={rate:number|null;reason:string;source?:'counter'|'level'};
export function drainReading(ms:unknown,pct:unknown,pctCovered:boolean,mah:unknown,chargeCovered:boolean,reference:unknown):DrainReading{
 if(!finite(ms)||ms<300000)return {rate:null,reason:'Learning'};
 if(finite(reference)&&reference>=500&&reference<=30000&&chargeCovered&&finite(mah)&&mah>=0){
  const value=100*mah/reference*3600000/ms;
  if(finite(value)&&value>=0&&value<=100)return value>0?{rate:value,reason:'Estimated',source:'counter'}:{rate:null,reason:'No counter change',source:'counter'};
 }
 if(!pctCovered||!finite(pct)||pct<0)return {rate:null,reason:'Insufficient data'};
 if(pct===0)return {rate:null,reason:'No 1% drop',source:'level'};
 const value=pct*3600000/ms;
 return finite(value)?{rate:value,reason:'Observed',source:'level'}:{rate:null,reason:'Insufficient data'};
}
export function drainLabel(d:DrainReading|null|undefined){return d?(d.rate===null?d.reason:(d.source==='counter'?'~':'')+d.rate.toFixed(2)+'%/h'):'Learning';}
export function sessionDrain(s:BatterySession,reference?:number){
 const total=s.onMs+s.offMs,covered=total>0&&s.pctCoverageMs>=total;
 const on=drainReading(s.onMs,s.onPct,covered,s.onChargeMah,finite(s.onChargeMs)&&s.onChargeMs>=s.onMs,reference);
 const off=drainReading(s.offMs,s.offPct,covered,s.offChargeMah,finite(s.offChargeMs)&&s.offChargeMs>=s.offMs,reference);
 return {total,active:on.rate,idle:off.rate,on,off};
}
export function etaLabel(ms:unknown){return finite(ms)&&ms>0?'~'+Math.ceil(ms/60000)+' min':'Learning';}


export function appStateRows(states?:AppProcessStates){
 const labels=[['fg','Foreground'],['bg','Background'],['fgs','Foreground service'],['cached','Cached']] as const;
 return labels.map(([key,label])=>{
  const row=states?.[key];
  return {key,label,mah:!states?.inconsistent&&finite(row?.mah)&&row.mah>=0?row.mah:null,ms:finite(row?.ms)&&row.ms>=0?row.ms:null};
 });
}
export function appStateDuration(ms:number|null){
 if(!finite(ms)||ms<0)return '—';
 if(ms>0&&ms<1000)return '<1s';
 const s=Math.floor(ms/1000),h=Math.floor(s/3600),m=Math.floor(s%3600/60);
 return (h?h+'h ':'')+(m||h?m+'m ':'')+s%60+'s';
}
export function appStateMah(mah:number|null|undefined){
 return finite(mah)&&mah>=0?Number(mah.toPrecision(3))+' mAh':'—';
}
