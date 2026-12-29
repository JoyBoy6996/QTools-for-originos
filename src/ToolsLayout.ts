/** Pure Tools tab layout helpers. Width is the measured content width in dp. */
export function toolColumnCount(width:number,fontScale:number):1|2{
 return width>=320&&fontScale<=1.3?2:1;
}
/** Reserve equal title space for two-column cards at compact widths or larger fonts. */
export function toolGridTitleLines(width:number,fontScale:number,columns:1|2):1|2{
 const cardWidth=(width-(columns-1)*12)/columns;
 return columns===2&&cardWidth-32<150*fontScale?2:1;
}
export function toolRows<T>(items:readonly T[],columns:1|2):T[][]{
 const rows:T[][]=[];
 for(let i=0;i<items.length;i+=columns)rows.push(items.slice(i,i+columns));
 return rows;
}
export function toolMatches(card:{name:string;subtitle:string;tag?:string},query:string):boolean{
 return (card.name+' '+card.subtitle+' '+(card.tag??'')).toLowerCase().includes(query.trim().toLowerCase());
}

/** Dock and pager positions are relative to the same safe-area parent. */
export const TOOLS_DOCK_GAP=2;
export function toolsSearchBottom(pagerBottom:number|null,dockTop:number|null,fallbackOffset:number):number{
 const offset=pagerBottom!==null&&dockTop!==null?pagerBottom-dockTop:fallbackOffset;
 return Math.max(0,offset+TOOLS_DOCK_GAP);
}
