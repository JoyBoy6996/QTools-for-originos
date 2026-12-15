/** Share immutable completed-session details only while screens retain them. */
export function retainedLoader<T>(load:(key:string)=>Promise<T>){
 type Entry={promise:Promise<T>;refs:number};
 const entries=new Map<string,Entry>();
 function invalidate(key:string){entries.delete(key);}
 function acquire(key:string,fresh=false){
  if(fresh)invalidate(key);
  let entry=entries.get(key);
  if(!entry){
   const created:Entry={refs:0,promise:Promise.resolve().then(()=>load(key))};
   entry=created;entries.set(key,created);
   // A failed request is never cached; an old release cannot delete its replacement.
   void created.promise.catch(()=>{if(entries.get(key)===created)entries.delete(key);});
  }
  const retained=entry;retained.refs++;
  let released=false;
  return {promise:retained.promise,release:()=>{if(released)return;released=true;retained.refs--;if(retained.refs===0&&entries.get(key)===retained)entries.delete(key);}};
 }
 return {acquire,invalidate};
}
