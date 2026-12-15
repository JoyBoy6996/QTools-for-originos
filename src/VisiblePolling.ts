/** Single-flight visibility-aware polling. No periodic timer while inactive.
 * Reuses an in-flight read on resume instead of overlapping it. */
export function visiblePolling(read:()=>Promise<unknown>,period:number|(()=>number),initiallyActive:boolean){
 let active=initiallyActive,closed=false,busy=false,timer:ReturnType<typeof setTimeout>|undefined;
 const clear=()=>{if(timer!==undefined){clearTimeout(timer);timer=undefined;}};
 const schedule=()=>{clear();if(active&&!closed&&!busy)timer=setTimeout(()=>{timer=undefined;void run();},typeof period==='number'?period:period());};
 async function run(){
  if(closed||!active||busy)return;
  clear();busy=true;
  try{await read();}catch{}finally{busy=false;schedule();}
 }
 function setActive(next:boolean){if(closed)return;const changed=active!==next;active=next;if(!next)clear();else if(changed)void run();}
 function dispose(){closed=true;active=false;clear();}
 if(active)void run();
 return {setActive,dispose};
}

/** Back off expensive process scans when stable or failing, without changing FPS/telemetry cadence. */
export function adaptivePollPeriod(base:number,failures:number,unchanged:number):number{
 const factor=failures>0?2**Math.min(3,failures):unchanged>=2?2:1;
 return Math.max(base,Math.min(30000,base*factor));
}
