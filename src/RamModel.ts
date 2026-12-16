export type RamSummary={totalBytes:number;availableBytes:number};
export type RamProcess={pid:number;uid:number|null;name:string;rssKiB:number|null;pssKiB:number|null;packageName:string|null;label:string;system:boolean};
export type RamGroup={key:string;packageName:string|null;label:string;system:boolean;rows:RamProcess[];bytes:number|null;metric:'PSS'|'RSS'|null};
export type RamFilter='All'|'Apps'|'System';
export type RamBoost={beforeBytes:number;afterBytes:number};
const valid=(v:unknown):v is number=>typeof v==='number'&&Number.isFinite(v)&&v>=0;
export function ramBytes(rows:RamProcess[]):{bytes:number|null;metric:RamGroup['metric']}{
 if(rows.length&&rows.every(r=>valid(r.pssKiB)))return {bytes:rows.reduce((sum,r)=>sum+r.pssKiB!*1024,0),metric:'PSS'};
 if(rows.length&&rows.every(r=>valid(r.rssKiB)))return {bytes:rows.reduce((sum,r)=>sum+r.rssKiB!*1024,0),metric:'RSS'};
 return {bytes:null,metric:null};
}
export function ramGroups(rows:RamProcess[],filter:RamFilter,query:string):RamGroup[]{
 const groups=new Map<string,RamGroup>();
 const seen=new Set<number>();
 for(const row of rows){
  if(!Number.isInteger(row.pid)||row.pid<=0||seen.has(row.pid))continue;
  seen.add(row.pid);
  const key=row.packageName?'app:'+row.packageName:'pid:'+row.pid;
  const previous=groups.get(key);
  if(previous)previous.rows.push(row);
  else groups.set(key,{key,packageName:row.packageName,label:row.label,system:row.system,rows:[row],bytes:null,metric:null});
 }
 const q=query.trim().toLowerCase();
 return [...groups.values()].filter(g=>(filter==='All'||(filter==='System'?g.system:!g.system))&&(!q||[g.label,g.packageName??'',...g.rows.map(r=>r.name+' '+r.pid)].join(' ').toLowerCase().includes(q)))
  .map(g=>({...g,...ramBytes(g.rows),rows:[...g.rows].sort((a,b)=>(ramBytes([b]).bytes??-1)-(ramBytes([a]).bytes??-1)||a.pid-b.pid)}))
  .sort((a,b)=>(b.bytes??-1)-(a.bytes??-1)||a.label.localeCompare(b.label)||a.key.localeCompare(b.key));
}

/** Exact equality only: don't hide a changed process, label, or RAM reading. */
export function sameRamProcesses(a:RamProcess[]|null,b:RamProcess[]):boolean{
 return a!==null&&a.length===b.length&&a.every((x,i)=>{const y=b[i];return x.pid===y.pid&&x.uid===y.uid&&x.name===y.name&&x.rssKiB===y.rssKiB&&x.pssKiB===y.pssKiB&&x.packageName===y.packageName&&x.label===y.label&&x.system===y.system;});
}

export type RamDiagnostics={swapTotalKiB:number|null;swapUsedKiB:number|null;zramPhysicalKiB:number|null;zramLogicalKiB:number|null;zramTotalKiB:number|null;factor:string|null;counters:Record<string,number>;sampledElapsedMs:number};

export type RamCleanMode='smart'|'deep';
export type RamCandidate={pkg:string;label:string;uid:number;rssKiB:number|null};
export type RamCleanRecord={pkg:string|null;mode:'quick'|RamCleanMode;at:number;status:string;message:string;beforeBytes?:number;afterBytes?:number};
export type RamCleanerState={apps:{pkg:string;label:string}[];protected:string[];history:RamCleanRecord[]};
