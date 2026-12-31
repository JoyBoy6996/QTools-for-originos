// Derive the only current setup step from verified Android/Domain state.
export function domainSetupStep(domain:{connected:boolean}|null,adb:{developer:boolean;debugging:boolean;saved:boolean;running:boolean;phase?:string}|null):number {
 if(domain?.connected)return 4;
 if(!adb?.developer)return 0;
 if(!adb.debugging)return 1;
 if(!adb.saved||adb.running||adb.phase==='starting')return 2;
 return 3;
}
