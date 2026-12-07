export const MONSTER_DURATION=20000;
export const MONSTER_URL='https://youtu.be/QDia3e12czc';
export const MONSTER_STAGES=['Initializing Monster Engine…','Analyzing application profile…','Optimizing CPU scheduling…','Unlocking GPU performance…','Calibrating thermal engine…','Optimizing memory allocation…','Synchronizing frame pipeline…','Activating Ultra Monster Mode…','Finalizing optimization…','Activation successful!'];
export function monsterProgress(elapsed:number){
 const pct=Math.max(0,Math.min(100,Math.floor((Number.isFinite(elapsed)?elapsed:0)*100/MONSTER_DURATION)));
 return {pct,stage:MONSTER_STAGES[Math.min(MONSTER_STAGES.length-1,Math.floor(pct/10))]!,done:pct===100};
}
