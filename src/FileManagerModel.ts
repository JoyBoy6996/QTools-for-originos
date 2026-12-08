export const INTERNAL='/storage/emulated/0';
export const quickAccess=[{name:'Internal',path:INTERNAL,icon:'storage'},{name:'Data',path:INTERNAL+'/Android/data',icon:'folder'},{name:'OBB',path:INTERNAL+'/Android/obb',icon:'games'},{name:'Temp',path:'/data/local/tmp',icon:'folder'},{name:'System',path:'/system',icon:'cpu'},{name:'Root',path:'/',icon:'folder'}] as const;
export const categories=['Images','Videos','APKs','Archives'] as const;
export type Category='All'|typeof categories[number];
export type FileEntry={name:string;path:string;kind:'folder'|'file'|'link'|'special';bytes:number;modified:number;readable:boolean;writable:boolean;permissions?:string|null};
export type FileListing={path:string;rows:FileEntry[];next:number;count:number;total:number;free:number};
export type FileJob={id:string;kind:string;sources:string[];dest:string;state:'queued'|'running'|'completed'|'failed'|'cancelled';bytes:number;total:number;files:number;message:string;created:number;paused:boolean;operation?:string};
export type FilePreferences={hidden:boolean;grid:boolean;sort:'name'|'size'|'date';bookmarks:{name:string;path:string}[];recent:string[];archives:string[]};
export const defaults:FilePreferences={hidden:false,grid:false,sort:'name',bookmarks:[{name:'Downloads',path:INTERNAL+'/Download'},{name:'Android Data',path:INTERNAL+'/Android/data'},{name:'Android OBB',path:INTERNAL+'/Android/obb'},{name:'QTools',path:INTERNAL+'/QTools'}],recent:[],archives:[]};
export function preferences(raw:unknown):FilePreferences{
 const o=raw&&typeof raw==='object'?raw as Partial<FilePreferences>:{};
 return {hidden:o.hidden===true,grid:o.grid===true,sort:o.sort==='size'||o.sort==='date'?o.sort:'name',bookmarks:Array.isArray(o.bookmarks)?o.bookmarks.filter(x=>x&&typeof x.name==='string'&&typeof x.path==='string'&&x.path.startsWith('/')).slice(0,50):defaults.bookmarks,recent:Array.isArray(o.recent)?o.recent.filter(x=>typeof x==='string'&&x.startsWith('/')).slice(0,10):[],archives:Array.isArray(o.archives)?o.archives.filter(x=>typeof x==='string'&&x.startsWith('/storage/emulated/0/')).slice(0,10):[]};
}
export function parentPath(path:string){const p=path.replace(/\/+$/,'');return p.substring(0,p.lastIndexOf('/'))||'/';}
export function validName(s:string){return s.trim().length>0&&s.length<=255&&s!=='.'&&s!=='..'&&!/[\/\\\x00-\x1f\x7f]/.test(s)&&!s.startsWith('.qtools-transfer-');}
export function visibleRows(rows:FileEntry[],prefs:FilePreferences,query=''){
 return rows.filter(r=>(prefs.hidden||!r.name.startsWith('.'))&&r.name.toLowerCase().includes(query.toLowerCase())).sort((a,b)=>{
  if((a.kind==='folder')!==(b.kind==='folder'))return a.kind==='folder'?-1:1;
  const by=prefs.sort==='size'?b.bytes-a.bytes:prefs.sort==='date'?b.modified-a.modified:0;
  return by||a.name.localeCompare(b.name);
 });
}
export function progress(j:FileJob){return j.state==='completed'?100:j.total>0?Math.max(0,Math.min(99,Math.floor(j.bytes/j.total*100))):0;}
export function isImage(name:string){return /\.(png|jpe?g|webp|gif|bmp|heic)$/i.test(name);}
export function isText(name:string){return /\.(txt|json|xml|csv|ini|conf|cfg|log|md|html|css|js|ts|kt|java|py|sh|properties|yaml|yml)$/i.test(name);}
export function isApkSet(name:string){return /\.(apks|apkm|xapk)$/i.test(name);}
export function activeJob(j:FileJob){return j.state==='queued'||j.state==='running';}
