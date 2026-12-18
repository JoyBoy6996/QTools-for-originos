export const overlayPresets={white:'#FFFFFF',mint:'#A9E8CE',cyan:'#67E8F9',amber:'#FFD166'} as const;
export type OverlayPreset=keyof typeof overlayPresets;
export type HSV={h:number;s:number;v:number};
export function customOverlayHex(value:unknown):string|null {
 return typeof value==='string'&&value.length===7&&/^#[0-9a-f]{6}$/i.test(value)?value.toUpperCase():null;
}
export function overlayColorHex(value:string):string {
 return Object.prototype.hasOwnProperty.call(overlayPresets,value)?overlayPresets[value as OverlayPreset]:customOverlayHex(value)??overlayPresets.mint;
}
export function hexToHsv(value:string):HSV {
 const hex=overlayColorHex(value);
 const [r,g,b]=[1,3,5].map(i=>parseInt(hex.slice(i,i+2),16)/255);
 const max=Math.max(r,g,b),min=Math.min(r,g,b),d=max-min;
 let h=0;
 if(d!==0){h=max===r?(g-b)/d:max===g?(b-r)/d+2:(r-g)/d+4;h=((h*60)%360+360)%360;}
 return {h,s:max===0?0:d/max*100,v:max*100};
}
export function hsvToHex({h,s,v}:HSV):string{
 const hue=Number.isFinite(h)?((h%360)+360)%360:0;
 const sat=Number.isFinite(s)?Math.max(0,Math.min(100,s))/100:0;
 const val=Number.isFinite(v)?Math.max(0,Math.min(100,v))/100:0;
 const c=val*sat,x=c*(1-Math.abs(hue/60%2-1)),m=val-c;
 const rgb=hue<60?[c,x,0]:hue<120?[x,c,0]:hue<180?[0,c,x]:hue<240?[0,x,c]:hue<300?[x,0,c]:[c,0,x];
 return '#'+rgb.map(n=>Math.round((n+m)*255).toString(16).padStart(2,'0')).join('').toUpperCase();
}
