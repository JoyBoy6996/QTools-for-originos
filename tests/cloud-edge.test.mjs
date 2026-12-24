import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {stripTypeScriptTypes} from 'node:module';
let handler;
const records=new Map(),calls=[];
const repo='https://github.com/JoyBoy6996/QTools-for-originos/releases/download/v1.0.0/QTools.apk';
const mockFetch=async(input,options={})=>{
 const url=new URL(input),body=options.body?JSON.parse(options.body):null;
 calls.push({url,body});
 if(url.hostname==='api.github.com')return Response.json([{draft:false,tag_name:'v1.0.0',assets:[{id:123,name:'QTools.apk',browser_download_url:repo,download_count:8},{id:124,name:'QTools.apk',browser_download_url:'https://bad.invalid/apk',download_count:9}]}]);
 if(url.pathname.endsWith('/qtools_allow_request'))return Response.json(true);
 if(url.pathname.endsWith('/qtools_create_share')){
  const row=records.get(body.p_id);
  if(row)return Response.json(row.hash===body.p_hash?'existing':'conflict');
  if(!body.p_pdf)return Response.json('missing');
  records.set(body.p_id,{hash:body.p_hash,pdf_base64:body.p_pdf});return Response.json('created');
 }
 if(url.pathname.endsWith('/qtools_record_share_activity'))return new Response(null,{status:204});
 if(url.pathname.endsWith('/qtools_record_download'))return new Response(null,{status:204});
 if(url.pathname.endsWith('/qtools_shared_reports')){
  const id=url.searchParams.get('id').slice(3),row=records.get(id);
  if(options.method==='DELETE'){if(row&&url.searchParams.get('token_hash')==='eq.'+row.hash)records.delete(id);return new Response(null,{status:204});}
  return Response.json(row?[{pdf_base64:row.pdf_base64}]:[]);
 }
 throw Error('unexpected request '+url);
};
const code=stripTypeScriptTypes(readFileSync(new URL('../supabase/functions/qtools-cloud/index.ts',import.meta.url),'utf8'));
new Function('Deno','fetch',code)({env:{get:key=>key==='SUPABASE_URL'?'https://example.supabase.co':'server-only-test-token'},serve:fn=>handler=fn},mockFetch);
const base='https://example.supabase.co/functions/v1/qtools-cloud';
const call=(path,body)=>handler(new Request(base+path,body===undefined?{}:{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)}));
const id='11111111-1111-4111-8111-111111111111',token='a'.repeat(64),c={id,token};
const pdf=Buffer.from('%PDF-1.4\n%%EOF\n');
assert.equal((await call('/health')).status,200);
assert.equal((await call('/share',c)).status,404);
assert.equal((await call('/share',{...c,pdf:'junk'})).status,400);
assert.equal((await call('/share',{...c,pdf:pdf.toString('base64')})).status,200);
assert.equal((await call('/share',c)).status,200);
let res=await call('/report/'+id);
assert.equal(res.headers.get('content-type'),'application/pdf');
assert.deepEqual(Buffer.from(await res.arrayBuffer()),pdf);
assert.equal((await call('/share',{...c,token:'b'.repeat(64)})).status,409);
assert.equal((await call('/revoke',{...c,token:'b'.repeat(64)})).status,200);
assert.equal((await call('/report/'+id)).status,200);
assert.equal((await call('/revoke',c)).status,200);
assert.equal((await call('/report/'+id)).status,404);
res=await call('/download/123');assert.equal(res.status,302);assert.equal(res.headers.get('location'),repo);
assert.equal(calls.find(x=>x.url.pathname.endsWith('/qtools_record_download')).body.p_count,8);
assert.equal((await call('/download/124')).status,502);
assert.equal((await call('/download/125')).status,404);
assert.equal((await call('/download/0')).status,404);
assert.equal((await call('/not-found')).status,404);
assert.equal(calls.filter(x=>x.url.pathname.endsWith('/qtools_record_share_activity')&&x.body.p_event==='created').length,1);
assert.equal(calls.filter(x=>x.url.pathname.endsWith('/qtools_record_share_activity')&&x.body.p_event==='viewed').length,2);
console.log('Cloud edge route/ownership/redirect and aggregate share-count tests passed');
