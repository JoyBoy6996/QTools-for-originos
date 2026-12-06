export type HardwarePoint={at:number;value:number|null};
export type Series=Record<string,HardwarePoint[]>;
export type Core={id:number;online?:boolean|null;mhz?:number|null;minMHz?:number|null;maxMHz?:number|null;usage?:number|null;policy?:string|null;source?:string|null;status?:string};
export type Sensor={name:string;kind:string;c:number;source:string};
export type HardwareSample={values:Record<string,unknown>;sources:Record<string,string>;status:Record<string,string>;shell:string;sampledAt:number};
export const finite=(v:unknown):v is number=>typeof v==='number'&&Number.isFinite(v);
export function appendHardware(old:Series,at:number,values:Record<string,unknown>,interval:number):Series {
 if(!finite(at)||at<0)return old;
 const next:Series={};
 for(const key of new Set([...Object.keys(old),...Object.keys(values)])){
   const past=old[key]??[];
   const last=past[past.length-1];
   const raw=values[key];
   const value:number|null=finite(raw)?raw:null;
   if(last&&at===last.at){next[key]=past;continue;}
   const reset=last&&at<last.at;
   const points=reset?[]:past.filter(p=>at-p.at<=30000).slice(-120);
   if(last&&!reset&&at-last.at>interval*2.5&&points.length)points.push({at:last.at+interval,value:null});
   points.push({at,value});next[key]=points.slice(-122);
 }
 return next;
}
export function validCores(raw:unknown):Core[]{
 if(!Array.isArray(raw))return [];
 const map=new Map<number,Core>();
 for(const v of raw){if(v&&Number.isInteger(v.id)&&v.id>=0&&v.id<=255){map.set(v.id,{...v,mhz:v.online===false?null:finite(v.mhz)&&v.mhz>=0?v.mhz:null});}}
 return [...map.values()].sort((a,b)=>a.id-b.id);
}
export function seriesValues(group:string,values:Record<string,unknown>):Record<string,unknown>{
 const out:Record<string,unknown>={};
 const keys=group==='processor'?['cpuUsage','gpuFrequency','gpuUsage']:group==='memory'?['ramUsed','swapUsed']:group==='storage'?['diskReadMiBs','diskWriteMiBs']:group==='battery'?['batteryMa','batteryPowerW','batteryVoltage','batteryC']:group==='network'?['rxKBps','txKBps']:[];
 for(const k of keys)out[k]=values[k];
 if(group==='processor')for(const c of validCores(values.cores))out['core'+c.id]=c.mhz;
 return out;
}
export function sparkPath(points:HardwarePoint[],min:number,max:number,end:number,width=160,height=42){
 if(!finite(end)||!finite(min)||!finite(max)||max<=min)return {d:'',dots:[] as {x:number;y:number}[]};
 let d='',run:{x:number;y:number}[]=[],dots:{x:number;y:number}[]=[];
 const flush=()=>{if(run.length===1)dots.push(run[0]);if(run.length>1)d+=run.map((p,i)=>(i?' L':' M')+p.x.toFixed(2)+' '+p.y.toFixed(2)).join('');run=[];};
 for(const p of points){
   if(p.value===null||!finite(p.value)){flush();continue;}
   const x=2+Math.max(0,Math.min(1,(p.at-(end-30000))/30000))*(width-4);
   const y=2+(1-Math.max(0,Math.min(1,(p.value-min)/(max-min))))*(height-4);
   run.push({x,y});
 }
 flush();return {d,dots};
}

export function sliderPercent(pageX:number,origin:number,width:number):number|null {
 if(!finite(pageX)||!finite(origin)||!finite(width)||width<=0)return null;
 return Math.max(0,Math.min(100,Math.round((pageX-origin)/width*100)));
}
