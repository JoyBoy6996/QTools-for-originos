// Stable primary HUD geometry; mirrors native/HudPolicy.kt.
// No measurements, telemetry or session state are modified here.
export const MAIN_BATTERY_GROUP='batteryGroup';
export const MAIN_TEXT_SIZE=12, MAIN_FPS_SIZE=16, MAIN_LABEL_SIZE=11;
export const MAIN_SEPARATOR=10, MAIN_DIVIDER_HEIGHT=12, MAIN_PADDING_X=8, MAIN_PADDING_Y=5;
export const MAIN_ROW_HEIGHT=22, MAIN_MIN_HEIGHT=32, MAIN_LABEL_GAP=3, MAIN_MULTI_RADIUS=18;
export function mainHudSlot(id:string,labels:boolean):number{
 const values:Record<string,number>={fps:31,average:25,low:25,cpuUsage:64,gpuUsage:64,ramPercent:30,batteryC:35,batteryPowerW:45,batteryGroup:81};
 const names:Record<string,number>={fps:20,average:23,low:20,cpuUsage:23,gpuUsage:23,ramPercent:24,batteryC:36,batteryPowerW:23,batteryGroup:36};
 const label=labels?(names[id]??0):0;
 return (values[id]??0)+label+(label>0?MAIN_LABEL_GAP:0)+MAIN_SEPARATOR;
}
export function mainRowWidth(row:readonly string[],slot:(id:string)=>number):number{
 return Math.max(0,row.reduce((n,id)=>n+slot(id),0)-(row.length?MAIN_SEPARATOR:0));
}
export function mainRadius(width:number,height:number,layout:string,rowCount:number,graphCount:number):number{
 const half=Math.max(0,Math.min(width,height))/2;
 return layout==='pill'&&rowCount===1&&graphCount===0?half:Math.min(half,MAIN_MULTI_RADIUS);
}
export function mainRows(ids:readonly string[],layout:string,maxWidth:number,slot:(id:string)=>number):string[][]{
 const groups=layout==='stacked'?[['fps','average','low'],['cpuUsage','gpuUsage'],['ramPercent','batteryC','batteryPowerW',MAIN_BATTERY_GROUP]].map(group=>group.filter(id=>ids.includes(id))):[Array.from(ids)];
 return groups.flatMap(group=>{
  const rows:string[][]=[];let row:string[]=[],width=0;
  for(const id of group){const next=slot(id);if(row.length&&width+next>maxWidth){rows.push(row);row=[];width=0;}row.push(id);width+=next;}
  if(row.length)rows.push(row);return rows;
 });
}
export function mainHudHeight(rowCount:number,graphCount:number):number{
 return Math.max(MAIN_MIN_HEIGHT,rowCount*MAIN_ROW_HEIGHT+MAIN_PADDING_Y*2+graphCount*32);
}
