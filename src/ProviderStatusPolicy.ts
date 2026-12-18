/** The shared access indicator is visible on every root tab. Access owns its own
 * detailed status flow; other routes request a status read only when needed. */
export function providerStatusMode(route:string):'periodic'|'once'|'idle'{
 if(route==='PrivilegeProvider')return 'once';
 return ['Home','Tools','FPS','Settings','GameMode'].includes(route)?'periodic':'idle';
}

/** Verify access on resume even when returning from a native activity or a
 * route with no periodic status reads. Consecutive non-active events represent
 * a single background transition. */
export function providerForegroundHandler(initiallyActive:boolean,invalidate:()=>void,refresh:()=>void){
 let active=initiallyActive;
 return (state:string)=>{
  const next=state==='active';
  if(next===active)return;
  active=next;
  if(active)refresh();else invalidate();
 };
}
