export const modes=['AMOLED','Dark','Light','System'] as const;
export type Mode=typeof modes[number];
export const accents=['Monochrome','Ice','Mint','Violet','Amber','Rose'] as const;
export type Accent=typeof accents[number];
export const accentLabel=(accent:Accent)=>accent==='Ice'?'Sky Blue':accent;
// Shared with the main-tab scroll inset so the first row starts below the fade.
export const ROOT_HEADER_FADE_HEIGHT=24;
export const communityLinks={support:'https://t.me/+nTutbLVD6fo3NTZl',channel:'https://t.me/+kvlRCoPVxHVlOTA1',donate:'https://t.me/c/2112511839/1235'} as const;
export const shortcutIds=['Games','BatteryMonitor','RamMonitor','Shell','MonsterMode','NetworkLock','FileManager','AppManager','RefreshRate','GameMode','FrameEngine','ApkEditor','FPS','SystemTweaks','RamBoost'] as const;
export type ShortcutId=typeof shortcutIds[number];
export const defaultShortcuts:ShortcutId[]=['Games','BatteryMonitor','RamMonitor','Shell'];
export function quickShortcuts(raw:unknown):ShortcutId[]{
 if(!Array.isArray(raw))return [...defaultShortcuts];
 return [...new Set(raw.filter((x):x is ShortcutId=>shortcutIds.includes(x as ShortcutId)))].slice(0,4);
}
export type Preferences={mode:Mode;accent:Accent;haptics:boolean;quickAccess?:ShortcutId[]};
export const defaults:Preferences={mode:'AMOLED',accent:'Ice',haptics:true,quickAccess:[...defaultShortcuts]};
export function preferences(raw:unknown):Preferences {
  const v=(raw && typeof raw==='object'?raw:{}) as Partial<Preferences>;
  return {mode:modes.includes(v.mode as Mode)?v.mode!:defaults.mode,accent:accents.includes(v.accent as Accent)?v.accent!:defaults.accent,haptics:typeof v.haptics==='boolean'?v.haptics:defaults.haptics,quickAccess:quickShortcuts(v.quickAccess)};
}
export function accentColor(accent:Accent,light:boolean):string{
  const colors={Monochrome:light?'#171717':'#F5F5F5',Ice:light?'#28627A':'#ABE0F6',Mint:light?'#00694F':'#91E5C3',Violet:light?'#6743A7':'#C6AEFF',Amber:light?'#885000':'#FFD28A',Rose:light?'#A32B54':'#FF9CB7'};
  return colors[accent];
}
export function palette(p:Preferences,systemLight:boolean){
  const light=p.mode==='Light'||(p.mode==='System'&&systemLight);
  const black=p.mode==='AMOLED';
  return {light,bg:light?'#F6F6F7':black?'#000000':'#141414',surface:light?'#FFFFFF':black?'#141414':'#222222',raised:light?'#E9E9EC':black?'#242424':'#303030',ink:light?'#171717':'#F5F5F5',muted:light?'#59595F':'#A8A8AD',line:light?'#D7D7DA':'#373737',accent:accentColor(p.accent,light),onAccent:light?'#FFFFFF':'#101010',danger:light?'#AE2340':'#FF9BAF',good:light?'#00694F':'#91E5C3',warning:light?'#805100':'#FFD28A'};
}
export type LivePoint={at:number;fps:number|null};
export function appendLive(points:LivePoint[],at:number,fps:unknown,reset=false):LivePoint[]{
  const next={at,fps:typeof fps==='number'&&Number.isFinite(fps)&&fps>=0?fps:null};
  const prev=reset?[]:points;
  if(prev.length && at<=prev[prev.length-1].at)return prev;
  const kept=prev.filter(x=>x.at>=at-30000).slice(-79);
  return [...kept,next];
}
export const percent=(used:unknown,total:unknown)=>typeof used==='number'&&typeof total==='number'&&Number.isFinite(used)&&Number.isFinite(total)&&total>0?Math.max(0,Math.min(100,100*used/total)):null;
export const numberText=(v:unknown,digits=1)=>typeof v==='number'&&Number.isFinite(v)?v.toFixed(digits):'-';
// The native dashboard reports capacities in GiB and CPU clock in MHz.
const finiteIn=(v:unknown,min:number,max:number):number|null=>typeof v==='number'&&Number.isFinite(v)&&v>=min&&v<=max?v:null;
function capacityReading(used:unknown,total:unknown){
  const t=finiteIn(total,Number.MIN_VALUE,Number.MAX_SAFE_INTEGER);
  const u=t==null?null:finiteIn(used,0,t);
  return {total:t,used:u,available:t!=null&&u!=null?t-u:null,percent:t!=null&&u!=null?100*(u/t):null};
}
export const gibToGb=(v:number)=>v*1.073741824;
export function hardwareWarning(usage:number|null,availableGb?:number|null){return (usage!=null&&usage>80)||(availableGb!=null&&availableGb<50);}
export function homeHardware(raw:Record<string,unknown>|null|undefined){
  const v=raw??{};
  const clock=finiteIn(v.cpuFrequency,Number.MIN_VALUE,20000);
  const cycles=finiteIn(v.batteryCycles,0,Number.MAX_SAFE_INTEGER);
  return {
    cpu:finiteIn(v.cpuUsage,0,100),clockGHz:clock==null?null:clock/1000,
    memory:{...capacityReading(v.ramUsed,v.ramTotal),installed:finiteIn(v.ramInstalledGB,0.1,100000)},storage:{...capacityReading(v.storageUsed,v.storageTotal),installed:finiteIn(v.storageInstalledGB,0.1,100000)},
    battery:finiteIn(v.batteryPercent,0,100),cycles:cycles!=null&&Number.isInteger(cycles)?cycles:null,
    temperature:finiteIn(v.batteryC,-100,200)
  };
}
export function homeTemperatureColor(value:number|null,light:boolean,neutral:string,muted:string){
  if(value==null||!Number.isFinite(value))return muted;
  if(value>42)return light?'#A92B36':'#F56969';
  if(value<32)return light?'#005D9F':'#83C7FF';
  return neutral;
}
export function homeHardwareColumns(width:number,fontScale:number){
  return Number.isFinite(width)&&width/Math.max(1,Number.isFinite(fontScale)?fontScale:1)>=340?2:1;
}
export function duration(ms:unknown){
  if(typeof ms!=='number'||!Number.isFinite(ms)||ms<0)return '-';
  const n=Math.floor(ms/1000),d=Math.floor(n/86400),h=Math.floor(n/3600)%24,m=Math.floor(n/60)%60,s=n%60;
  return [d?d+'d':'',h?h+'h':'',m?m+'m':'',s||(!d&&!h&&!m)?s+'s':''].filter(Boolean).join(' ');
}

export const accessMessage=(value:string)=>value.replace(/\bQTools daemons?\b/gi,'QTools Domain').replace(/\bdaemon(s)?\b/gi,(_,plural)=>plural?'Domains':'Domain').replace(/\bprivilege provider\b/gi,'Access');
