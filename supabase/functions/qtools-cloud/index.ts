// No SDK or external dependencies. The service secret is only read in this runtime.
const endpoint = Deno.env.get("SUPABASE_URL")!;
const service = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const rest = endpoint + "/rest/v1";
const repo = "JoyBoy6996/QTools-for-originos";
const github = "https://api.github.com/repos/" + repo;
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
const tokenPattern = /^[0-9a-f]{64}$/;
const maxPdf = 2097152;
const baseHeaders = {"Cache-Control":"no-store","X-Content-Type-Options":"nosniff","Referrer-Policy":"no-referrer"};
const json = (data: unknown, status=200) => new Response(JSON.stringify(data),{status,headers:{...baseHeaders,"Content-Type":"application/json"}});
const error = (message:string,status:number) => json({error:message},status);
const hex = (b:ArrayBuffer) => Array.from(new Uint8Array(b),x=>x.toString(16).padStart(2,"0")).join("");
const sha = async (v:string) => hex(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(v)));
async function db(path:string,method="GET",body?:unknown){
  const res=await fetch(rest+path,{method,headers:{apikey:service,Authorization:"Bearer "+service,"Content-Type":"application/json",Prefer:method==="DELETE"?"return=minimal":"return=representation"},body:body===undefined?undefined:JSON.stringify(body),signal:AbortSignal.timeout(10000)});
  if(!res.ok)throw new Error("Database request failed");
  return res.status===204?null:await res.json();
}
const rpc=(name:string,body:unknown)=>db("/rpc/"+name,"POST",body);
async function allowed(req:Request,kind:"write"|"read"|"download"){
  const limits={write:[250,12],read:[5000,150],download:[1500,60]}[kind];
  if(!await rpc("qtools_allow_request",{p_scope:"global:"+kind,p_limit:limits[0]}))return false;
  const address=(req.headers.get("x-real-ip")??req.headers.get("x-forwarded-for")??"unknown").split(",")[0].trim().slice(0,128);
  const hash=await sha(service+":"+Math.floor(Date.now()/3600000)+":"+address);
  return !!await rpc("qtools_allow_request",{p_scope:kind+":"+hash,p_limit:limits[1]});
}
async function readBody(req:Request){
  const limit=2800000;
  if(Number(req.headers.get("content-length")??0)>limit)throw new RangeError("Report too large");
  if(!req.body)throw new SyntaxError("Missing body");
  const reader=req.body.getReader();let size=0;const chunks:Uint8Array[]=[];
  try{
    for(;;){const {done,value}=await reader.read();if(done)break;size+=value.length;if(size>limit)throw new RangeError("Report too large");chunks.push(value);}
  }finally{await reader.cancel().catch(()=>{});reader.releaseLock();}
  const all=new Uint8Array(size);let off=0;for(const c of chunks){all.set(c,off);off+=c.length;}
  return JSON.parse(new TextDecoder().decode(all));
}
function pdfBytes(raw:unknown):Uint8Array<ArrayBuffer>|null{
  if(typeof raw!=="string"||raw.length>2796204||raw.length%4!==0||!/^[A-Za-z0-9+/]+={0,2}$/.test(raw))return null;
  try{
    const text=atob(raw);if(text.length>maxPdf||!text.startsWith("%PDF-")||!text.slice(-1024).includes("%%EOF"))return null;
    return Uint8Array.from(text,c=>c.charCodeAt(0));
  }catch{return null;}
}
async function share(req:Request,revoke:boolean){
  if(!await allowed(req,"write"))return error("Too many requests. Try again later.",429);
  const body=await readBody(req);
  if(!body||typeof body.id!=="string"||!uuid.test(body.id)||typeof body.token!=="string"||!tokenPattern.test(body.token))return error("Invalid share credentials",400);
  const hash=await sha(body.token);
  const path="/qtools_shared_reports?id=eq."+body.id+"&token_hash=eq."+hash;
  if(revoke){await db(path,"DELETE");return json({revoked:true});}
  let pdf:string|null=null;
  if(body.pdf!==undefined){if(!pdfBytes(body.pdf))return error("Invalid or oversized PDF",400);pdf=body.pdf;}
  const status=await rpc("qtools_create_share",{p_id:body.id,p_hash:hash,p_pdf:pdf});
  if(status==="missing")return error("Report has not been shared",404);
  if(status==="capacity")return error("Cloud report storage is full",507);
  if(status==="conflict")return error("Share credentials do not match",409);
  if(status!=="created"&&status!=="existing")throw new Error("Unexpected share status");
  if(status==="created")await rpc("qtools_record_share_activity",{p_event:"created"}).catch(()=>{});
  return json({id:body.id});
}
async function report(req:Request,id:string){
  if(!uuid.test(id))return error("Report not found",404);
  if(!await allowed(req,"read"))return error("Too many requests",429);
  const rows=await db("/qtools_shared_reports?select=pdf_base64&id=eq."+id+"&expires_at=gt."+encodeURIComponent(new Date().toISOString())+"&limit=1");
  const bytes=pdfBytes(rows?.[0]?.pdf_base64);
  if(!bytes)return error("Report not found or expired",404);
  await rpc("qtools_record_share_activity",{p_event:"viewed"}).catch(()=>{});
  return new Response(bytes,{headers:{...baseHeaders,"Content-Type":"application/pdf","Content-Disposition":"inline; filename=\"QTools-session.pdf\"","Content-Security-Policy":"sandbox; default-src 'none'"}});
}
async function download(req:Request,id:string){
  if(!/^[1-9][0-9]{0,15}$/.test(id)||!Number.isSafeInteger(Number(id)))return error("Asset not found",404);
  if(!await allowed(req,"download"))return error("Too many requests",429);
  // Only assets from published public GitHub releases are allowed; arbitrary redirects are impossible.
  const res=await fetch(github+"/releases?per_page=100",{headers:{Accept:"application/vnd.github+json","User-Agent":"QTools-Cloud","X-GitHub-Api-Version":"2022-11-28"},signal:AbortSignal.timeout(10000)});
  if(!res.ok)return error("GitHub releases unavailable",503);
  const releases=await res.json();
  for(const release of Array.isArray(releases)?releases:[]){
    if(release.draft||typeof release.tag_name!=="string"||!Array.isArray(release.assets))continue;
    const a=release.assets.find((v:any)=>String(v.id)===id&&typeof v.name==="string"&&/\.apk$/i.test(v.name));
    if(!a)continue;
    const url=new URL(a.browser_download_url);
    if(url.origin!=="https://github.com"||!url.pathname.startsWith("/"+repo+"/releases/download/"))return error("Invalid asset",502);
    if(!Number.isSafeInteger(a.download_count)||a.download_count<0)return error("Invalid release metadata",502);
    await rpc("qtools_record_download",{p_asset:a.id,p_tag:release.tag_name.slice(0,200),p_name:a.name.slice(0,200),p_count:a.download_count});
    return new Response(null,{status:302,headers:{...baseHeaders,Location:url.href}});
  }
  return error("APK asset not found",404);
}
Deno.serve(async(req:Request)=>{
  try{
    const path=new URL(req.url).pathname.replace(/^.*\/qtools-cloud(?=\/|$)/,"").split("/").filter(Boolean);
    if(req.method==="GET"&&path.length===1&&path[0]==="health")return json({ok:true});
    if(req.method==="POST"&&path.length===1&&(path[0]==="share"||path[0]==="revoke"))return await share(req,path[0]==="revoke");
    if(req.method==="GET"&&path.length===2&&path[0]==="report")return await report(req,path[1]);
    if(req.method==="GET"&&path.length===2&&path[0]==="download")return await download(req,path[1]);
    return error("Not found",404);
  }catch(e){if(e instanceof RangeError)return error("Report too large",413);if(e instanceof SyntaxError)return error("Invalid request",400);return error("Cloud service unavailable",503);}
});
