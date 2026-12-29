export type Candidate={packageName:string;label:string;state:string;canLaunch?:boolean;consentToken?:string};
export type Session={packageName:string;id?:string;grantId?:string;pid?:number;authorized?:boolean;delivering?:boolean;state:'awaiting_attach'|'attached'|'pending'|'allowed'|'authorized_disconnected'|'connecting'|'revoked'};
export type Filter='All apps'|'Authorized'|'Available';
export type AppRow=Candidate&{authorized:boolean;connected:boolean;connecting:boolean;grantId?:string};
export function bridgeRows(apps:Candidate[],sessions:Session[]):AppRow[]{
 const candidates=[...apps];
 for(const s of sessions)if(!candidates.some(a=>a.packageName===s.packageName))candidates.push({packageName:s.packageName,label:s.packageName,state:'unknown'});
 return candidates.map(app=>{
  const entries=sessions.filter(s=>s.packageName===app.packageName);
  const authorized=entries.some(s=>s.authorized===true||(s.authorized===undefined&&(s.state==='allowed'||s.state==='authorized_disconnected')));
  return {...app,authorized,connected:entries.some(s=>s.state==='allowed'&&s.authorized!==false),connecting:entries.some(s=>s.delivering||s.state==='connecting'),grantId:entries.find(s=>s.grantId)?.grantId||entries.find(s=>s.id)?.id};
 });
}
export function filterBridgeRows(rows:AppRow[],filter:Filter,query:string):AppRow[]{
 const needle=query.trim().toLocaleLowerCase();
 return rows.filter(a=>(!needle||a.label.toLocaleLowerCase().includes(needle)||a.packageName.toLocaleLowerCase().includes(needle))&&
  (filter==='All apps'||filter==='Authorized'&&a.authorized||filter==='Available'&&!a.authorized&&a.state==='candidate'));
}
