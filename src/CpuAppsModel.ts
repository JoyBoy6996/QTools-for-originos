export type CpuApp={packageName:string;label:string;percent:number};
export type CpuAppSample={rows:CpuApp[];intervalMs:number;ageMs:number;cores:number;provider:'Domain'|'Shizuku'};
export function cpuAppSample(raw:unknown):CpuAppSample{
 if(!raw||typeof raw!=='object')throw Error('Invalid CPU accounting response');
 const s=raw as CpuAppSample;
 if(!Array.isArray(s.rows)||!Number.isFinite(s.intervalMs)||s.intervalMs<=0||s.intervalMs>120000||!Number.isFinite(s.ageMs)||s.ageMs<0||s.ageMs>15000||!Number.isInteger(s.cores)||s.cores<1||s.cores>256||!['Domain','Shizuku'].includes(s.provider))throw Error('CPU accounting unavailable');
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
