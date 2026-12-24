// Public ingestion only; no read endpoint and no credentials sent to the app.
const endpoint=Deno.env.get("SUPABASE_URL")!,secret=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const tools=new Set(["FPS","Hardware","CoreSync","SystemTweaks","AppManager","AppCompiler","Shell","NetworkLock","RefreshRate","GameMode","FrameEngine","MonsterMode","RamMonitor","BatteryMonitor","ApkEditor","FileManager","PrivilegeProvider","none"]);
const crashKinds=new Set(["null_pointer","illegal_state","illegal_argument","security","out_of_memory","javascript","other"]);
const headers={"Cache-Control":"no-store","Content-Type":"application/json","X-Content-Type-Options":"nosniff"};
const reply=(status:number)=>new Response(JSON.stringify({ok:status===200}),{status,headers});
const keys=(v:any,allowed:string[])=>v&&typeof v==="object"&&!Array.isArray(v)&&Object.keys(v).length===allowed.length&&allowed.every(k=>Object.hasOwn(v,k));
const int=(v:any,min:number,max:number)=>Number.isInteger(v)&&v>=min&&v<=max;
function valid(b:any):boolean{
 if(!keys(b,["version","model","sdk","origin","events"])||typeof b.version!=="string"||b.version.length>40||!/^(?:[0-9]+(?:\.[0-9]+){1,3}(?:[- ][a-z0-9.]{1,20})?|unknown)$/.test(b.version)||typeof b.model!=="string"||!/^(?:[IV][0-9]{4}[A-Z]{0,3}|vivo-other|other)$/.test(b.model)||!int(b.sdk,16,100)||!int(b.origin,0,30)||!Array.isArray(b.events)||b.events.length<1||b.events.length>64)return false;
 const seen=new Set<string>();
 return b.events.every((e:any)=>{
  if(!keys(e,["tool","event","outcome","count"])||!tools.has(e.tool)||!int(e.count,1,100))return false;
  const k=[e.tool,e.event,e.outcome].join("|");if(seen.has(k))return false;seen.add(k);
  return e.event==="open"?e.tool!=="none"&&e.outcome==="opened":
   e.event==="operation"?e.tool!=="none"&&["success","failure","unverified","cancelled"].includes(e.outcome):
   e.event==="activation"?e.tool==="PrivilegeProvider"&&["success","failure"].includes(e.outcome):
   e.event==="provider"?e.tool==="PrivilegeProvider"&&["domain","shizuku"].includes(e.outcome):
   e.event==="crash"&&crashKinds.has(e.outcome);
 });
}
async function rpc(name:string,body:unknown){
 const res=await fetch(endpoint+"/rest/v1/rpc/"+name,{method:"POST",headers:{apikey:secret,Authorization:"Bearer "+secret,"Content-Type":"application/json"},body:JSON.stringify(body),signal:AbortSignal.timeout(5000)});
 if(!res.ok)throw Error("Database unavailable");return res.json();
}
async function allowed(req:Request){
 if(!await rpc("qtools_allow_request",{p_scope:"global:diagnostics",p_limit:300}))return false;
 const address=(req.headers.get("x-real-ip")??req.headers.get("x-forwarded-for")??"unknown").split(",")[0].trim().slice(0,128);
 const hash=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(secret+":"+Math.floor(Date.now()/3600000)+":"+address))),x=>x.toString(16).padStart(2,"0")).join("");
 return !!await rpc("qtools_allow_request",{p_scope:"diagnostics:"+hash,p_limit:20});
}
async function read(req:Request){
 if(Number(req.headers.get("content-length")??0)>16384||!req.body)throw new RangeError();
 const reader=req.body.getReader();let size=0;const chunks:Uint8Array[]=[];
 try{for(;;){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>16384)throw new RangeError();chunks.push(value);}}
 finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
 const bytes=new Uint8Array(size);let offset=0;for(const chunk of chunks){bytes.set(chunk,offset);offset+=chunk.length;}
 return JSON.parse(new TextDecoder().decode(bytes));
}
Deno.serve(async(req:Request)=>{
 if(req.method!=="POST")return reply(405);
 try{
  const data=await read(req);if(!valid(data))return reply(400);
  if(!await allowed(req))return reply(429);
  const ok=await rpc("qtools_record_diagnostics",{p_version:data.version,p_model:data.model,p_sdk:data.sdk,p_origin:data.origin,p_events:data.events});
  return reply(ok===true?200:507);
 }catch(e){return reply(e instanceof RangeError?413:e instanceof SyntaxError?400:503);}
});
