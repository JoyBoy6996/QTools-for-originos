// All pager coordinates are in tab units, independent of screen and dock widths.
export const TAB_SLIDE_MS=280;
export const SWIPE_EDGE=24;
export const SWIPE_SLOP=12;
export type SwipeSource='page'|'dock';
export type SwipeIntent='pending'|'horizontal'|'vertical';
const clamp=(n:number,min:number,max:number)=>Math.max(min,Math.min(max,n));

export function swipeIntent(dx:number,dy:number):SwipeIntent{
 const x=Math.abs(dx),y=Math.abs(dy);
 if(x>=SWIPE_SLOP&&x>y*1.35)return 'horizontal';
 if(y>=SWIPE_SLOP)return 'vertical';
 return 'pending';
}
export function swipeInside(x:number,width:number){
 return Number.isFinite(x)&&Number.isFinite(width)&&width>SWIPE_EDGE*2&&x>=SWIPE_EDGE&&x<=width-SWIPE_EDGE;
}
export function dragTab(origin:number,dx:number,span:number,count:number,source:SwipeSource){
 if(!Number.isFinite(dx)||!Number.isFinite(span)||span<=0)return origin;
 const lo=source==='page'?Math.max(0,origin-1):0;
 const hi=source==='page'?Math.min(count-1,origin+1):count-1;
 return clamp(origin+(source==='page'?-dx:dx)/span,lo,hi);
}
export function releaseTab(origin:number,dx:number,vx:number,span:number,count:number,source:SwipeSource){
 const position=dragTab(origin,dx,span,count,source);
 if(source==='dock')return Math.round(position);
 const delta=position-origin,velocity=-vx;
 const direction=Math.sign(delta);
 const fling=Number.isFinite(velocity)&&direction===Math.sign(velocity)&&Math.abs(velocity)>=.55&&Math.abs(delta)>=.06;
 return Math.abs(delta)>=.25||fling?clamp(origin+direction,0,count-1):origin;
}
export type SlidePresentation={kind:'track';indices:number[]}|{kind:'pair';from:number;to:number;indices:number[]};
export function trackPresentation(origin:number,count:number,source:SwipeSource):SlidePresentation{
 const indices=Array.from({length:count},(_,i)=>i).filter(i=>source==='dock'||Math.abs(i-origin)<=1);
 return {kind:'track',indices};
}
export function pairPresentation(from:number,to:number):SlidePresentation{
 return {kind:'pair',from,to,indices:[from,to]};
}
// Direct taps slide only the old and new page; skipped tabs never flash between them.
export function pageTranslation(index:number,width:number,presentation:SlidePresentation){
 if(presentation.kind==='pair'){
  const {from,to}=presentation,direction=Math.sign(to-from);
  const start=index===from?0:direction*width,end=index===from?-direction*width:0;
  return from<to?{inputRange:[from,to],outputRange:[start,end]}:{inputRange:[to,from],outputRange:[end,start]};
 }
 return {inputRange:[0,1],outputRange:[index*width,(index-1)*width]};
}
