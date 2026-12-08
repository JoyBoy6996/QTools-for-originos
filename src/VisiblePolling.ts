/** Single-flight visibility-aware polling. No periodic timer while inactive.
 * Reuses an in-flight read on resume instead of overlapping it. */
export function visiblePolling(read:()=>Promise<void>,period:number,initiallyActive:boolean){
 let active=initiallyActive,closed=false,busy=false,timer:ReturnType<typeof setTimeout>|undefined;
 const clear=()=>{if(timer!==undefined){clearTimeout(timer);timer=undefined;}};
 const schedule=()=>{clear();if(active&&!closed&&!busy)timer=setTimeout(()=>{timer=undefined;void run();},period);};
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
