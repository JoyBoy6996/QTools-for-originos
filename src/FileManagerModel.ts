export const INTERNAL='/storage/emulated/0';
export const quickAccess=[{name:'Internal',path:INTERNAL,icon:'storage'},{name:'Data',path:INTERNAL+'/Android/data',icon:'folder'},{name:'OBB',path:INTERNAL+'/Android/obb',icon:'games'},{name:'Temp',path:'/data/local/tmp',icon:'folder'},{name:'System',path:'/system',icon:'cpu'},{name:'Root',path:'/',icon:'folder'}] as const;
export const categories=['Images','Videos','APKs','Archives'] as const;
export type Category='All'|typeof categories[number];
export type FileEntry={name:string;path:string;kind:'folder'|'file'|'link'|'special';bytes:number;modified:number;readable:boolean;writable:boolean;permissions?:string|null};
export type FileListing={path:string;rows:FileEntry[];next:number;count:number;total:number;free:number};
export type FileJob={id:string;kind:string;sources:string[];dest:string;state:'queued'|'running'|'completed'|'failed'|'cancelled';bytes:number;total:number;files:number;message:string;created:number;paused:boolean;operation?:string};
export type FilePreferences={hidden:boolean;grid:boolean;compact:boolean;extensions:boolean;sort:'name'|'size'|'date';bookmarks:{name:string;path:string}[];recent:string[];archives:string[]};
export const defaults:FilePreferences={hidden:false,grid:false,compact:true,extensions:true,sort:'name',bookmarks:[{name:'Downloads',path:INTERNAL+'/Download'},{name:'Android Data',path:INTERNAL+'/Android/data'},{name:'Android OBB',path:INTERNAL+'/Android/obb'},{name:'QTools',path:INTERNAL+'/QTools'}],recent:[],archives:[]};
export function preferences(raw:unknown):FilePreferences{
 const o=raw&&typeof raw==='object'?raw as Partial<FilePreferences>:{};
 return {hidden:o.hidden===true,grid:o.grid===true,compact:o.compact!==false,extensions:o.extensions!==false,sort:o.sort==='size'||o.sort==='date'?o.sort:'name',bookmarks:Array.isArray(o.bookmarks)?o.bookmarks.filter(x=>x&&typeof x.name==='string'&&typeof x.path==='string'&&x.path.startsWith('/')).slice(0,50):defaults.bookmarks,recent:Array.isArray(o.recent)?o.recent.filter(x=>typeof x==='string'&&x.startsWith('/')).slice(0,10):[],archives:Array.isArray(o.archives)?o.archives.filter(x=>typeof x==='string'&&x.startsWith('/storage/emulated/0/')).slice(0,10):[]};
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

/** Only navigable ancestors within FileManagerPolicy's existing list scope. */
export function breadcrumbs(path:string):{name:string;path:string}[]{
 const clean=path.replace(/\/+$/,'')||'/';
 const under=(root:string)=>clean===root||clean.startsWith(root+'/');
 const root=under(INTERNAL)?INTERNAL:under('/data/local/tmp')?'/data/local/tmp':null;
 const base=root??'/';
 const out=[{name:root===INTERNAL?'Internal':root?'Temp':'Root',path:base}];
 const tail=base==='/'?clean.slice(1):clean.slice(base.length+1);
 let next=base;
 for(const name of tail.split('/').filter(Boolean)){next=(next==='/'?'':next)+'/'+name;out.push({name,path:next});}
 return out;
}
export function directoryParent(path:string):string|null{
 if(path.replace(/\/+$/,'')===INTERNAL)return null;
 const chain=breadcrumbs(path);
 return chain.length>1?chain[chain.length-2].path:INTERNAL;
}
export function displayFileName(entry:FileEntry,extensions:boolean){
 if(extensions||entry.kind!=='file')return entry.name;
 const dot=entry.name.lastIndexOf('.');
 return dot>0?entry.name.slice(0,dot):entry.name;
}
export function installerMessage(message:string){
 return /INSTALL_FAILED_ABORTED.*(?:user rejected|user denied|cancel)/i.test(message)?'Android reported that installation was declined or cancelled. Review the confirmation and device installation settings before retrying.':message;
}
