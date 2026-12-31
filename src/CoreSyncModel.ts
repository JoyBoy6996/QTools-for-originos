export const coreProfiles=['Max'] as const;
const legacyProfiles=['Low','Medium','High','Max'] as const;
export type HistoricalCoreProfile=typeof legacyProfiles[number];
export type CoreProfile=typeof coreProfiles[number];
export type CoreResource={id:string;name:string;cpu:boolean};
export const coreColors=[
 {color:'#82B6F2',light:'#245B9C'},
 {color:'#F5D17F',light:'#805A07'},
 {color:'#B2D780',light:'#46721A'},
 {color:'#E56680',light:'#B52B48'}
] as const;
export const defaultCoreDuration=30;
export function durationFromPercent(percent:number):number{return 10+5*Math.round(Math.max(0,Math.min(100,Number.isFinite(percent)?percent:0))*16/100);}
export function percentFromDuration(minutes:number):number{return (Math.max(10,Math.min(90,minutes))-10)*100/80;}
export function validCoreDuration(minutes:number):boolean{return Number.isInteger(minutes)&&minutes>=10&&minutes<=90&&minutes%5===0;}
export function coreTime(ms:number):string{
 const sec=Math.max(0,Math.ceil(Number.isFinite(ms)?ms/1000:0));
 return String(Math.floor(sec/60)).padStart(2,'0')+':'+String(sec%60).padStart(2,'0');
}
export function coreMHz(khz:number|undefined):string{return typeof khz==='number'&&Number.isFinite(khz)&&khz>0?(Math.round(khz/100)/10)+' MHz':'—';}
export type CoreStateName='idle'|'pending'|'active'|'stopping'|'unknown'|'verifying';
export type CoreHistory={id:string;profile:HistoricalCoreProfile;minutes:number;startedAt:number;endedAt?:number;elapsedMs:number|null;handle:number|null;status:string;message?:string};
export type CoreState={uid:2000;provider:'Domain'|'Shizuku';supported:boolean;compatibility?:'unchecked'|'supported'|'partial'|'unsupported'|'inconclusive'|'recovery';canTest?:boolean;resources?:CoreResource[];discovered?:CoreResource[];device?:{name:string;model:string;soc:string;platform:string;recognized:boolean;expectedResources:number};state:CoreStateName;sessionId?:string;profile?:HistoricalCoreProfile;ownerProvider?:'Domain'|'Shizuku';minutes?:number;remainingMs?:number;targets?:number[];handle?:number|null;message?:string;history:CoreHistory[]};
export function decodeCore(raw:string):CoreState{
 const s=JSON.parse(raw) as CoreState;
 if(!s||s.uid!==2000||!['Domain','Shizuku'].includes(s.provider)||typeof s.supported!=='boolean'||
 !['idle','pending','active','stopping','unknown','verifying'].includes(s.state)||!Array.isArray(s.history))throw Error('Invalid CoreSync response');
 for(const rows of [s.resources,s.discovered])if(rows!==undefined&&(!Array.isArray(rows)||rows.length>96||rows.some(r=>!r||typeof r.id!=='string'||r.id.length>256||typeof r.name!=='string'||r.name.length>256||typeof r.cpu!=='boolean')||new Set(rows.map(r=>r.id)).size!==rows.length))throw Error('Invalid CoreSync resources');
 if(s.targets&&(!Array.isArray(s.targets)||!s.resources?.length||s.targets.length!==s.resources.length||s.targets.some(n=>!Number.isInteger(n)||n<=0||n>10000000)))throw Error('Invalid CoreSync frequency targets');
 if(s.supported&&(!s.targets||!s.resources?.length))throw Error('Missing verified resources');
 if(s.state!=='idle'&&(!legacyProfiles.includes(s.profile as HistoricalCoreProfile)||!validCoreDuration(s.minutes??0)||!Number.isFinite(s.remainingMs)||!s.targets||
 !['Domain','Shizuku'].includes(s.ownerProvider??'')||typeof s.sessionId!=='string'||!/^[0-9a-f-]{36}$/.test(s.sessionId)))throw Error('Invalid CoreSync session');
 return s;
}
export function canStartCore(s:CoreState|null,profile:CoreProfile,minutes:number):boolean{
 return !!s&&s.state==='idle'&&s.supported&&profile==='Max'&&s.profile===profile&&!!s.targets?.length&&s.targets.length===s.resources?.length&&validCoreDuration(minutes);
}
export function canStopCore(s:CoreState|null):boolean{
 return !!s&&s.state==='active'&&s.ownerProvider===s.provider&&!!s.sessionId&&Number.isInteger(s.handle)&&Number(s.handle)>0&&(s.remainingMs??0)>10000;
}
export function swipeComplete(dx:number,dy:number,travel:number):boolean{
 return Number.isFinite(dx)&&Number.isFinite(dy)&&travel>=48&&dx>=travel*.85&&Math.abs(dy)<=40;
}
