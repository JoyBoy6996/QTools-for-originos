export type CpuApp={packageName:string;label:string;percent:number};
export type CpuAppSample={rows:CpuApp[];intervalMs:number;ageMs:number;cores:number;provider:'Domain'|'Shizuku';source:'top'|'cpuinfo'};
export function cpuAppSample(raw:unknown):CpuAppSample{
 if(!raw||typeof raw!=='object')throw Error('Invalid CPU accounting response');
 const s=raw as CpuAppSample;
 if(!Array.isArray(s.rows)||!Number.isFinite(s.intervalMs)||s.intervalMs<=0||s.intervalMs>600000||!Number.isFinite(s.ageMs)||s.ageMs<0||s.ageMs>300000||!Number.isInteger(s.cores)||s.cores<1||s.cores>256||!['Domain','Shizuku'].includes(s.provider)||!['top','cpuinfo'].includes(s.source)||(s.source==='top'&&(s.intervalMs!==1000||s.ageMs!==0)))throw Error('CPU accounting unavailable');
 const seen=new Set<string>();const rows:CpuApp[]=[];
 for(const r of s.rows){
  if(!r||typeof r.packageName!=='string'||!r.packageName||typeof r.label!=='string'||!Number.isFinite(r.percent)||r.percent<=0||r.percent>100||seen.has(r.packageName))continue;
  seen.add(r.packageName);rows.push({packageName:r.packageName,label:r.label||r.packageName,percent:r.percent});
 }
 rows.sort((a,b)=>b.percent-a.percent||a.packageName.localeCompare(b.packageName));
 return {...s,rows};
}
export const cpuAppPage=(rows:CpuApp[],limit:number)=>rows.slice(0,Math.max(10,limit));
export function cpuAppPercent(v:number):string{return v<0.1?'<0.1%':v.toFixed(1)+'%';}

export function cpuAppSource(s:CpuAppSample):string{
 if(s.source==='top')return s.provider+' · Live CPU sample · ~1s window';
 return s.provider+' · OS accounting · '+(s.intervalMs/1000).toFixed(1)+'s window'+(s.ageMs>0?' · '+Math.ceil(s.ageMs/1000)+'s old':' · recent');
}
