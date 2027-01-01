export const featureIds=['boost','enhancedTouch','clock','icons','rotation','animation','brightness','timeout','dpi'] as const;
export type Feature=typeof featureIds[number];
export type SettingFeature=Exclude<Feature,'enhancedTouch'>;
export type FeatureState={supported:boolean;backup?:boolean;pending?:boolean;external?:boolean;journalError?:string;reason?:string;canReset?:boolean};
export type TweaksState={uid:number;daemon:boolean;values:Record<string,string|null>;features:Record<Feature,FeatureState>;retiredTouchBackup?:boolean;retiredTouchCanReset?:boolean;legacyTouch?:{backup:boolean;external?:boolean;journalError?:string};enhancedTouch?:{supported:boolean;backup:boolean;status:string;capability:number|null;game:string|null;reason:string|null;canEnable:boolean;canDisable:boolean;backend:string|null;sameBackend:boolean;canReset?:boolean}};
export const iconSlots=[['performance_mode','Boost Mode'],['monster_mode','Monster Mode'],['mute','Silent Mode'],['volume','Vibration'],['wifi','Wi-Fi'],['alarm_clock','Alarm'],['vpn','VPN'],['vivo_headset','Wired Headset'],['no_sim','No SIM'],['zen','Do Not Disturb'],['hd','HD / VoLTE']] as const;
export const animationKeys=['WINDOW','TRANSITION','ANIMATOR'] as const;
export const animationNames=['Window animation','Transition animation','Animator duration'] as const;
export const toggleTargets={boost:{POWER_TYPE:'5',GAME_PLUS:'1',POWER_SYSTEM:'8',POWER_SECURE:'8'},clock:{CLOCK:'1'},rotation:{ROTATION:'0'},brightness:{BRIGHTNESS:'9999'}} as const;
export type ToggleFeature=keyof typeof toggleTargets;
export function toggleState(state:TweaksState|null,id:ToggleFeature):'on'|'off'|'partial'|'unknown'{
 if(!state||!state.features[id]?.supported)return 'unknown';
 const entries=Object.entries(toggleTargets[id]);
 const matched=entries.filter(([key,value])=>state.values[key]===value).length;
 if(matched===entries.length)return 'on';
 return matched>0?'partial':'off';
}
export function hiddenSlots(value:string|null|undefined):Set<string>{return new Set((value==null||value==='null'?'':value).split(',').map(x=>x.trim()).filter(Boolean));}
export function validScale(s:string){return /^[0-9]{1,2}(\.[0-9]{1,2})?$/.test(s)&&Number(s)>=0&&Number(s)<=10;}
export function timeoutMs(minutes:string,seconds:string):number|null{
 if(!/^\d{1,8}$/.test(minutes)||!/^\d{1,2}$/.test(seconds))return null;
 const m=Number(minutes),s=Number(seconds),ms=(m*60+s)*1000;
 return s<60&&Number.isSafeInteger(ms)&&ms>=1000&&ms<=2147483647?ms:null;
}
export function durationText(raw:string|null|undefined):string{
 if(raw==null||!/^\d+$/.test(raw))return 'Not set';
 const ms=Number(raw);if(!Number.isSafeInteger(ms)||ms<=0)return 'Unavailable';
 const seconds=ms/1000;
 if(seconds<60)return seconds+' sec';
 const min=Math.floor(seconds/60),rest=seconds%60;
 return min+' min'+(rest?' '+rest+' sec':'');
}

/** Provider connection is independent of a settings operation or its snapshot. */
export function verifiedProviderUid(provider:{connected:boolean;authorized:boolean;uid?:number|null;provider:string}|null|undefined,selected:string|undefined):number|undefined{
 return provider?.connected&&provider.authorized&&provider.provider===selected&&provider.uid===2000?2000:undefined;
}

export const dpiMin=320,dpiMax=600;
export function validDpi(raw:string){return /^[0-9]{3}$/.test(raw)&&Number(raw)>=dpiMin&&Number(raw)<=dpiMax;}
export function densityValue(values:Record<string,string|null>|undefined):string|null{
 const physical=values?.DPI_PHYSICAL;
 if(!physical||!/^\d+$/.test(physical)||Number(physical)<72||Number(physical)>2000)return null;
 const override=values?.DPI;
 if(override!=null&&(!/^\d+$/.test(override)||Number(override)<72||Number(override)>2000))return null;
 return override??physical;
}
export const dpiFromPercent=(n:number)=>Math.round(dpiMin+Math.max(0,Math.min(100,n))*(dpiMax-dpiMin)/100);
export const dpiToPercent=(n:number)=>Math.max(0,Math.min(100,(n-dpiMin)*100/(dpiMax-dpiMin)));
