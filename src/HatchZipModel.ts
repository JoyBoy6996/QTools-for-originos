export type ArchiveOperation='inspect'|'plan'|'test'|'extract'|'resume';
export type ArchiveEntry={name:string;path:string;dir:boolean;link:boolean;size:number;files:number};
export type ArchiveInspection={primary:string;format:string;archiveSize:number;totalSize:number;entries:number;encrypted:boolean;output:string;dir:string;rows:ArchiveEntry[];next:number};
export type ArchivePlan={free:number;needed:number;reserve:number;fits:boolean;smartNeeds:number;smartFits:boolean;smartEnabled:boolean;holePunch?:boolean;smartReason?:string};
export type ArchiveRecovery={id:string;archive:string;output:string;keep:boolean};
export function isHatchArchive(name:string){return /\.(?:zip|7z|rar|tar|tgz|tbz2?|txz|tzst|tar\.(?:gz|bz2|xz|zst)|[0-9]{3}|z[0-9]{2}|r[0-9]{2})$/i.test(name);}
export function withinInternal(path:string){return path==='/storage/emulated/0'||path.startsWith('/storage/emulated/0/');}
export function archiveName(path:string){return path.split('/').pop()||path;}
export function defaultDestination(path:string){return path+'-extracted';}
export function requiredSpace(p:ArchivePlan,smart=false){return (smart?p.smartNeeds:p.needed)+p.reserve;}
export function safeSelection(old:string[],path:string){return old.includes(path)?old.filter(p=>p!==path):[...old.filter(p=>!p.startsWith(path+'/')&&!path.startsWith(p+'/')),path].slice(0,100);}
