/** All choices share the same width; long labels or large system fonts enable scrolling. */
export function segmentedLayout(viewport:number,items:readonly string[],fontScale:number,measuredLabelWidth=0){
 const count=items.length;
 const fontSize=count>=5?12:13;
 const scale=Number.isFinite(fontScale)&&fontScale>0?Math.max(1,fontScale):1;
 const longest=items.reduce((n,item)=>Math.max(n,Array.from(item).length),0);
 const measured=Number.isFinite(measuredLabelWidth)?Math.max(0,measuredLabelWidth):0;
 const minCell=Math.max(48,Math.ceil((longest*fontSize*.55+10)*scale),Math.ceil(measured+10));
 const available=Number.isFinite(viewport)?Math.max(0,viewport):0;
 const cell=count?Math.max(minCell,available/count):0;
 return {cell,fontSize,scrollable:count*cell>available+.5,contentWidth:count*cell};
}
export function segmentedScrollOffset(index:number,cell:number,viewport:number,count:number){
 if(count<=0||cell<=0||viewport<=0)return 0;
 const selected=Math.max(0,Math.min(count-1,index));
 return Math.max(0,Math.min(count*cell-viewport,(selected+.5)*cell-viewport/2));
}
