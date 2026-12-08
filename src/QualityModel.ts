export const exportFormats=['pdf','png','csv','json'] as const;
export type ExportFormat=typeof exportFormats[number];
export type ExportDestination='save'|'share';
export type OverlayUnit='°C'|'%'|'none';
export type Visibility={hidden:string[];known:string[];overlayUnit?:OverlayUnit};
export const efficiencyModes=['eco','balanced','precision'] as const;
export type EfficiencyMode=typeof efficiencyModes[number];
export function efficiencyMode(raw:unknown):EfficiencyMode{return raw==='eco'||raw==='precision'?raw:'balanced';}
export function dashboardPeriod(mode:EfficiencyMode):number{return mode==='eco'?3000:mode==='precision'?500:1000;}
export function hardwarePeriod(mode:EfficiencyMode,group:string):number{
 const base=group==='processor'?500:group==='display'?2000:1000;
 return mode==='eco'?Math.max(2000,base*2):mode==='precision'?base:Math.max(1000,base);
}
export function qualityStatusPeriod(mode:EfficiencyMode):number{return mode==='eco'?10000:mode==='precision'?3000:5000;}
export type QualityPreferences={efficiencyMode:EfficiencyMode;exportFormat:ExportFormat;exportDestination:ExportDestination;rememberExport:boolean;individualCpu:boolean;keepAwake:boolean;recordingNotifications:boolean;hiddenSeries:Record<string,Visibility>};
export const qualityDefaults:QualityPreferences={efficiencyMode:'balanced',exportFormat:'pdf',exportDestination:'save',rememberExport:true,individualCpu:false,keepAwake:false,recordingNotifications:true,hiddenSeries:{}};
const strings=(v:unknown)=>Array.isArray(v)?[...new Set(v.filter((x):x is string=>typeof x==='string'&&x.length<=96))].slice(0,128):[];
export function qualityPreferences(raw:unknown):QualityPreferences{
 const v=(raw&&typeof raw==='object'?raw:{}) as Partial<QualityPreferences>;
 const hiddenSeries:Record<string,Visibility>={};
 if(v.hiddenSeries&&typeof v.hiddenSeries==='object'){
  for(const [key,val] of Object.entries(v.hiddenSeries).slice(0,40)){
   if(!/^[A-Za-z][A-Za-z0-9:]{0,47}$/.test(key)||!val||typeof val!=='object')continue;
   const known=strings(val.known),hidden=strings(val.hidden).filter(x=>known.includes(x));
   const overlayUnit=val.overlayUnit==='°C'||val.overlayUnit==='%'||val.overlayUnit==='none'?val.overlayUnit:undefined;
   hiddenSeries[key]={known,hidden,overlayUnit};
  }
 }
 return {efficiencyMode:efficiencyMode(v.efficiencyMode),exportFormat:exportFormats.includes(v.exportFormat as ExportFormat)?v.exportFormat!:qualityDefaults.exportFormat,
 exportDestination:v.exportDestination==='share'?'share':'save',rememberExport:typeof v.rememberExport==='boolean'?v.rememberExport:true,
 individualCpu:v.individualCpu===true,keepAwake:v.keepAwake===true,recordingNotifications:v.recordingNotifications!==false,hiddenSeries};
}
type Line={id:string;unit:string};
export function rememberedHidden(series:Line[],stored:Visibility|undefined,defaults:string[],exclusive:boolean):string[]{
 if(!stored)return defaults;
 const hidden=series.filter(s=>stored.known.includes(s.id)?stored.hidden.includes(s.id):defaults.includes(s.id)).map(s=>s.id);
 if(exclusive&&stored.overlayUnit){
  for(const s of series){if(s.unit==='FPS')continue;if(s.unit!==stored.overlayUnit){if(!hidden.includes(s.id))hidden.push(s.id);}else if(!stored.known.includes(s.id)){const index=hidden.indexOf(s.id);if(index>=0)hidden.splice(index,1);}}
  return hidden;
 }
 if(exclusive){
  // Prefer an explicitly selected unit to a newly encountered sensor's default.
  const preferred=series.find(s=>s.unit!=='FPS'&&stored.known.includes(s.id)&&!hidden.includes(s.id))?.unit
      ??series.find(s=>s.unit!=='FPS'&&!hidden.includes(s.id))?.unit;
  if(preferred)for(const s of series)if(s.unit!=='FPS'&&s.unit!==preferred&&!hidden.includes(s.id))hidden.push(s.id);
 }
 return hidden;
}
export function mergeVisibility(old:Visibility|undefined,ids:string[],hidden:string[],overlayUnit?:OverlayUnit):Visibility{
 const known=[...new Set([...(old?.known??[]),...ids])].slice(-128);
 const next=[...new Set([...(old?.hidden??[]).filter(x=>!ids.includes(x)),...hidden])].filter(x=>known.includes(x));
 return {known,hidden:next,overlayUnit:overlayUnit??old?.overlayUnit};
}
export type TrendPoint={at:number;value:number|null};
export function appendTrend(old:TrendPoint[],at:number,value:unknown):TrendPoint[]{
 if(!Number.isFinite(at))return old;
 const last=old[old.length-1];
 const valid=typeof value==='number'&&Number.isFinite(value)&&value>=0&&value<=100?value:null;
 if(last&&at===last.at)return old;
 const reset=!!last&&(at<last.at||at-last.at>30000);
 return [...(reset?[]:old.filter(x=>x.at>=at-30000).slice(-79)),{at,value:valid}];
}
export function trendPath(points:TrendPoint[]):string{
 const end=points[points.length-1]?.at??0;
 let path='',last:TrendPoint|undefined;
 for(const v of points){
  if(v.value===null){last=undefined;continue;}
  const x=Math.max(0,Math.min(140,(v.at-end+30000)/30000*140)),y=30-v.value*.28;
  path+=(last&&v.at-last.at<=6000?' L':' M')+x.toFixed(2)+' '+y.toFixed(2);last=v;
 }
 return path;
}
export function trendDots(points:TrendPoint[]):{at:number;x:number;y:number}[]{
 const end=points[points.length-1]?.at??0;
 return points.flatMap((v,i)=>{if(v.value===null)return [];const prev=points[i-1],next=points[i+1];const before=prev&&prev.value!==null&&v.at-prev.at<=6000,after=next&&next.value!==null&&next.at-v.at<=6000;return before||after?[]:[{at:v.at,x:Math.max(0,Math.min(140,(v.at-end+30000)/30000*140)),y:30-v.value*.28}];});
}
export function overlayChoice(series:Line[],hidden:string[],old?:OverlayUnit):OverlayUnit{
 const visible=series.find(s=>s.unit!=='FPS'&&!hidden.includes(s.id));
 if(visible?.unit==='°C'||visible?.unit==='%')return visible.unit;
 return series.some(s=>s.unit!=='FPS')?'none':old??'none';
}
export function sessionLabel(item:{customName?:string;packageName:string},labels:Record<string,string>):string{
 return item.customName?.trim()||labels[item.packageName]||(item.packageName==='android'?'System':item.packageName);
}
