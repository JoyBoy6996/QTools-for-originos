export const releaseRepo='JoyBoy6996/QTools-for-originos';
export const repositoryPage='https://github.com/'+releaseRepo;
export const releasePage=repositoryPage+'/releases';
export const releaseApi='https://api.github.com/repos/'+releaseRepo+'/releases?per_page=30';
export const cloudBase='https://ktsynolgzdkysyrkrmwk.supabase.co/functions/v1/qtools-cloud';
export const cacheTtlMs=86400000;
type Version={parts:number[];pre:string[]};
export type Release={tag:string;versionCode:number|null;notes:string;url:string;apk:{id:number;name:string;url:string;digest:string|null}|null;prerelease:boolean};
function parseVersion(raw:string):Version|null{
 let v=raw.trim().toLowerCase().replace(/^qtools[\s_-]+/,'').replace(/^v(?=\d)/,'');
 v=v.replace(/^(beta|alpha|rc)[\s_-]+(\d+\.\d+\.\d+(?:\.\d+)?)/,'$2-$1');
 const m=/^(\d+\.\d+\.\d+(?:\.\d+)?)(?:[-\s._]?(alpha|beta|rc)(?:[-. ]?(\d+))?)?(?:\+[a-z0-9.-]+)?$/.exec(v);
 if(!m)return null;
 const parts=m[1].split('.').map(Number);
 if(parts.some(n=>!Number.isSafeInteger(n)))return null;
 return {parts,pre:m[2]?[m[2],m[3]??'0']:[]};
}
export function compareVersions(a:string,b:string):number|null{
 const x=parseVersion(a),y=parseVersion(b);if(!x||!y)return null;
 for(let i=0;i<Math.max(x.parts.length,y.parts.length);i++){const d=(x.parts[i]??0)-(y.parts[i]??0);if(d)return Math.sign(d);}
 if(!x.pre.length||!y.pre.length)return Math.sign(y.pre.length-x.pre.length);
 const order=['alpha','beta','rc'],d=order.indexOf(x.pre[0])-order.indexOf(y.pre[0]);
 return d?Math.sign(d):Math.sign(Number(x.pre[1])-Number(y.pre[1]));
}
function safeReleaseUrl(url:unknown):url is string{return typeof url==='string'&&url.startsWith(releasePage+'/tag/')&&!/[\r\n]/.test(url);}
function safeApkUrl(url:unknown):url is string{return typeof url==='string'&&url.startsWith(releasePage+'/download/')&&!/[\r\n]/.test(url);}
function obj(x:unknown):x is Record<string,unknown>{return !!x&&typeof x==='object'&&!Array.isArray(x);}
export function parseReleases(raw:unknown):Release[]{
 if(!Array.isArray(raw))throw Error('Invalid GitHub release response');
 return raw.flatMap((v):Release[]=>{
   if(!obj(v)||v.draft!==false||typeof v.tag_name!=='string'||!safeReleaseUrl(v.html_url)||!parseVersion(v.tag_name))return [];
   const notes=typeof v.body==='string'?v.body:'',match=/^\s*version[-_ ]?code\s*[:=]\s*(\d+)\s*$/im.exec(notes);
   const code=match?Number(match[1]):null;
   const assets=(Array.isArray(v.assets)?v.assets:[]).filter(a=>obj(a)&&typeof a.name==='string'&&/\.apk$/i.test(a.name)&&typeof a.id==='number'&&Number.isSafeInteger(a.id)&&a.id>0&&safeApkUrl(a.browser_download_url));
   // Prefer arm64/universal builds; never offer x86-only builds on OriginOS phones.
   const a=assets.find(a=>/arm64|aarch64/i.test(String(a.name)))??assets.find(a=>/universal/i.test(String(a.name)))??assets.find(a=>!/x86|armeabi|armv7/i.test(String(a.name)));
   const apk=a?{id:Number(a.id),name:String(a.name),url:String(a.browser_download_url),digest:typeof a.digest==='string'&&/^sha256:[a-f0-9]{64}$/i.test(a.digest)?a.digest:null}:null;
   return [{tag:v.tag_name,versionCode:code!==null&&Number.isSafeInteger(code)&&code>0?code:null,notes:notes.slice(0,4000),url:v.html_url,apk,prerelease:v.prerelease===true}];
 });
}
export function findUpdate(releases:Release[],installed:string,installedCode:number):Release|null{
 const allowBeta=!!parseVersion(installed)?.pre.length;
 const candidates=releases.filter(r=>(allowBeta||!r.prerelease&&!parseVersion(r.tag)?.pre.length)&&
   (r.versionCode!==null?r.versionCode>installedCode:compareVersions(r.tag,installed)===1));
 return candidates.sort((a,b)=>a.versionCode!==null&&b.versionCode!==null?b.versionCode-a.versionCode:(compareVersions(b.tag,a.tag)??0))[0]??null;
}
export function trackedDownload(id:number):string{
 if(!Number.isSafeInteger(id)||id<=0)throw Error('Invalid release asset');
 return cloudBase+'/download/'+id;
}
