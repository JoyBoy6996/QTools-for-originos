export const unavailable='-';
export type Risk='Recommended'|'Advanced'|'Expert'|'Unsafe'|'Critical'|'Unknown'|'Unclassified';
export type AppRow={pkg:string;label:string;system:boolean;installed:boolean;enabled:boolean;risk:Risk;upstreamRisk?:string|null;version?:string|null;versionCode?:number|null;installedAt?:number|null;updatedAt?:number|null;apkBytes?:number|null;launchable:boolean;description?:string|null;dependencies?:string[];neededBy?:string[];targetSdk?:number|null;minSdk?:number|null;installer?:string|null;parts?:{name:string;bytes:number}[]|null;architectures?:string[]|null;permissions?:{name:string;granted:boolean|null}[]|null;storage?:{appBytes:number;dataBytes:number;cacheBytes:number};storageSource?:string;storageError?:string;storageAccessRequired?:boolean};
export type Inventory={user:number;uid:number;revision:string;count:number;rows:AppRow[]};
export type AppAction='disable'|'enable'|'uninstall'|'restore'|'forceStop'|'clearData'|'backup';
export type Operation={pkg:string;action:AppAction;user:number;at:number;result:{ok:boolean;verified?:boolean;message:string;before?:AppRow;after?:AppRow}};
export const filters=['All','User','System','Disabled','Removed'] as const;
export const risks=['All risks','Recommended','Advanced','Expert','Unsafe','Critical','Unknown','Unclassified'] as const;
export const sorts=['Name','APK size','Installed date','Updated date'] as const;
export type Filter=typeof filters[number];export type RiskFilter=typeof risks[number];export type Sort=typeof sorts[number];
export const riskColor=(risk:Risk,light:boolean)=>({Recommended:light?'#00694F':'#86D8A6',Advanced:light?'#805100':'#EAC66B',Expert:light?'#98500B':'#ED9B55',Unsafe:light?'#AE2340':'#F08090',Critical:light?'#AE2340':'#FF6379',Unknown:light?'#59595F':'#A8A8AD',Unclassified:light?'#59595F':'#A8A8AD'}[risk]);
export const finite=(v:unknown):v is number=>typeof v==='number'&&Number.isFinite(v);
export function storageBreakdown(storage:AppRow['storage']){
 if(!storage)return null;
 const {appBytes,dataBytes,cacheBytes}=storage;
 if(![appBytes,dataBytes,cacheBytes].every(v=>finite(v)&&v>=0)||cacheBytes>dataBytes)return null;
 return {app:appBytes,data:dataBytes-cacheBytes,cache:cacheBytes,total:appBytes+dataBytes};
}
export function sizeText(value:unknown):string{
 if(!finite(value)||value<0)return unavailable;
 if(value>=1073741824)return (value/1073741824).toFixed(2)+' GiB';
 if(value>=1048576)return (value/1048576).toFixed(1)+' MiB';
 if(value>=1024)return (value/1024).toFixed(1)+' KiB';
 return Math.round(value)+' B';
}
export const valueText=(value:unknown)=>value===null||value===undefined||value===''?unavailable:String(value);
export const dateText=(value:unknown)=>finite(value)&&value>0?new Date(value).toLocaleString():unavailable;
export function selectApps(rows:AppRow[],filter:Filter,risk:RiskFilter,query:string,sort:Sort,descending:boolean):AppRow[]{
 const q=query.trim().toLowerCase();
 const match=rows.filter(a=>(filter==='All'||filter==='User'&&a.installed&&!a.system||filter==='System'&&a.installed&&a.system||filter==='Disabled'&&a.installed&&!a.enabled||filter==='Removed'&&!a.installed&&a.system)&&(risk==='All risks'||a.risk===risk)&&(!q||(a.label+' '+a.pkg).toLowerCase().includes(q)));
 const key=sort==='APK size'?'apkBytes':sort==='Installed date'?'installedAt':'updatedAt';
 return match.sort((a,b)=>{
  if(sort==='Name')return (descending?-1:1)*a.label.localeCompare(b.label)||a.pkg.localeCompare(b.pkg);
  const x=a[key],y=b[key];
  if(!finite(x)||!finite(y))return finite(x)?-1:finite(y)?1:a.pkg.localeCompare(b.pkg);
  return (descending?-1:1)*(x-y)||a.label.localeCompare(b.label);
 });
}
export function actionDenied(a:AppRow,action:AppAction,batch=false):string|null{
 if(action==='backup')return a.installed?null:'Not installed';
 if(action==='restore')return !a.installed&&a.system?null:'Not restorable';
 if(action==='enable')return a.installed&&!a.enabled?null:'Not disabled';
 if(!a.installed)return 'Not installed';
 if(a.risk==='Critical'||a.risk==='Unsafe')return 'Protected';
 if(a.neededBy?.length)return 'Installed dependencies';
 if(a.system&&a.risk==='Unknown')return 'Unknown system package';
 if(action==='disable'&&!a.enabled)return 'Already disabled';
 if(a.risk==='Advanced'||a.risk==='Expert')return batch||action!=='disable'?'Restricted to individual disable':null;
 return null;
}
export const actionTitles:Record<AppAction,string>={disable:'Disable',enable:'Enable',uninstall:'Uninstall',restore:'Restore',forceStop:'Force stop',clearData:'Clear app data',backup:'Extract APK'};
export type AppPrefs={filter:Filter;risk:RiskFilter;sort:Sort;descending:boolean};
export function appPrefs(raw:unknown):AppPrefs{
 const p=(raw&&typeof raw==='object'?raw:{}) as Partial<AppPrefs>;
 return {filter:filters.includes(p.filter as Filter)?p.filter!:'All',risk:risks.includes(p.risk as RiskFilter)?p.risk!:'All risks',sort:sorts.includes(p.sort as Sort)?p.sort!:'Name',descending:p.descending===true};
}
export type Favorite={name:string;command:string};
export type ShellPrefs={history:string[];favorites:Favorite[];acknowledged:boolean};
export function shellPrefs(raw:unknown):ShellPrefs{
 const p=(raw&&typeof raw==='object'?raw:{}) as Partial<ShellPrefs>;
 let chars=0;
 const history=(Array.isArray(p.history)?p.history:[]).filter((v):v is string=>typeof v==='string'&&v.trim().length>0&&v.length<=16384).slice(0,200).filter(v=>{chars+=v.length;return chars<=200000;});
 chars=0;
 const favorites=(Array.isArray(p.favorites)?p.favorites:[]).filter(v=>v&&typeof v.name==='string'&&typeof v.command==='string'&&v.command.trim().length>0&&v.command.length<=16384).slice(0,100).map(v=>({name:v.name.trim().slice(0,80)||v.command.slice(0,80),command:v.command})).filter(v=>{chars+=v.name.length+v.command.length;return chars<=100000;});
 return {history,favorites,acknowledged:p.acknowledged===true};
}
export function rememberCommand(history:string[],command:string){return shellPrefs({history:[command,...history.filter(x=>x!==command)]}).history;}
export function moveShellHistory(history:string[],index:number,delta:number,command:string,draft:string){
 const next=Math.max(-1,Math.min(history.length-1,index+delta));
 return {index:next,draft:index===-1?command:draft,command:next===-1?(index===-1?command:draft):history[next]??''};
}
export function insertShellClipboard(command:string,clip:string,selection:{start:number;end:number}){
 if(!clip||clip.includes('\0'))return null;
 const lo=Math.max(0,Math.min(command.length,Math.min(selection.start,selection.end)));
 const hi=Math.max(lo,Math.min(command.length,Math.max(selection.start,selection.end)));
 const value=command.slice(0,lo)+clip+command.slice(hi);
 return value.length<=16384?value:null;
}

export type Chunk={seq:number;stream:'stdout'|'stderr';text:string};
export type ShellResult={id:string;state:string;exit:number|null;durationMs:number;cursor:number;more:boolean;truncated:boolean;chunks:Chunk[]};
export type ConsoleLine={key:number;kind:'command'|'stdout'|'stderr'|'status';text:string;bytes:number};
export type ConsoleBuffer={lines:ConsoleLine[];bytes:number;next:number;truncated:boolean};
export const emptyConsole:ConsoleBuffer={lines:[],bytes:0,next:0,truncated:false};
export function utf8Length(s:string):number{
 let bytes=0;for(const c of s){const code=c.codePointAt(0)!;bytes+=code<0x80?1:code<0x800?2:code<0x10000?3:4;}return bytes;
}
export function appendConsole(old:ConsoleBuffer,items:{kind:ConsoleLine['kind'];text:string}[],limit=262144):ConsoleBuffer{
 const lines=[...old.lines];let bytes=old.bytes,next=old.next,truncated=old.truncated;
 for(const item of items){
  if(!item.text)continue;
  const n=utf8Length(item.text),last=lines[lines.length-1];
  if(last&&last.kind===item.kind&&item.kind!=='command'&&item.kind!=='status'&&last.text.length+item.text.length<=2048){
   lines[lines.length-1]={...last,text:last.text+item.text,bytes:last.bytes+n};
  }else lines.push({key:++next,...item,bytes:n});
  bytes+=n;
 }
 while(lines.length&&(bytes>limit||lines.length>320)){bytes-=lines.shift()!.bytes;truncated=true;}
 return {lines,bytes,next,truncated};
}
/** Search the retained transcript, including matches across native output chunk boundaries. */
export function searchConsole(buffer:ConsoleBuffer,query:string):ConsoleLine[]{
 const needle=query.trim().slice(0,256).toLowerCase();
 if(!needle)return buffer.lines;
 const chunks=buffer.lines.map(l=>l.text.toLowerCase()),source=chunks.join('');
 const ends:number[]=[];let length=0;
 for(const chunk of chunks){length+=chunk.length;ends.push(length);}
 const matched=new Set<number>();let offset=0,row=0;
 while(offset<source.length){
  const found=source.indexOf(needle,offset);if(found<0)break;
  while(row<ends.length&&ends[row]<=found)row++;
  for(let i=row;i<ends.length&&(i===0?0:ends[i-1])<found+needle.length;i++)matched.add(i);
  offset=found+1;
 }
 return buffer.lines.filter((_,i)=>matched.has(i));
}
export function shellStatus(result:ShellResult):string{
 const label=result.state==='finished'?'Exit '+valueText(result.exit):result.state==='timeout'?'Timed out':result.state==='cancelled'?'Cancelled':result.state==='incomplete'?'Output incomplete':result.state==='failed'?'Execution failed':'Running';
 return label+' · '+(Math.max(0,result.durationMs)/1000).toFixed(2)+'s';
}
export function potentiallyMutating(command:string):boolean{
 return /(?:\b(?:rm|mv|cp|dd|chmod|chown|reboot|shutdown|kill|su|sh|bash|eval|exec|curl|wget|mount|umount)\b|\bpm\s+(?:uninstall|disable|enable|clear|install|grant|revoke)|\bsettings\s+(?:put|delete|reset)|\bam\s+(?:force-stop|kill|start)|\bwm\s+(?:size|density)\s+\S|[<>\x60])/i.test(command);
}
export const library:Record<string,[string,string][]>={
 Device:[['Shell identity','id'],['Device model','getprop ro.product.model'],['Android version','getprop ro.build.version.release'],['Kernel','uname -a'],['Uptime','uptime']],
 Display:[['Resolution','wm size'],['Density','wm density']],
 Battery:[['Battery information','dumpsys battery'],['Thermal information','dumpsys thermalservice'],['Save battery statistics to Download','dumpsys -t 20 batterystats --charged > /sdcard/Download/QTools-batterystats-$(date +%Y%m%d-%H%M%S).txt 2>&1']],
 Apps:[['Installed packages','pm list packages'],['User packages','pm list packages -3'],['Disabled packages','pm list packages -d']],
 Storage:[['Filesystem usage','df -h']],CPU:[['CPU policies','for p in /sys/devices/system/cpu/cpufreq/policy*; do echo "${p##*/}"; cat "$p/related_cpus" "$p/scaling_cur_freq" "$p/scaling_max_freq"; done'],['CPU information','cat /proc/cpuinfo']],Memory:[['Memory information','cat /proc/meminfo'],['Memory summary','dumpsys meminfo']],Thermal:[['Thermal status','dumpsys thermalservice']],Network:[['Interfaces','ip addr'],['Routes','ip route']]
};
