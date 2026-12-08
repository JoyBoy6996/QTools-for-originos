export type CompatibilityReport={status:string;title:string;from?:string;to?:string;authorities?:string[];permissions?:string[];warnings:string[];hits?:string[];checks?:{name:string;status:string;detail:string}[]};
export function reportText(r:CompatibilityReport):string{
 const sections:string[]=[];
 if(r.from&&r.to)sections.push(r.from+' → '+r.to);
 if(r.checks?.length){const blocked=r.checks.filter(c=>c.status==='blocked');sections.push(blocked.length+' blocking checks · '+r.checks.filter(c=>c.status==='passed').length+' passed');for(const c of r.checks.filter(c=>c.status!=='passed'))sections.push(c.status.toUpperCase()+' — '+c.name+'\n'+c.detail);const passed=r.checks.filter(c=>c.status==='passed');if(passed.length)sections.push('Passed checks:\n'+passed.map(c=>c.name).join('\n'));}
 for(const [title,items] of [['Provider authorities',r.authorities],['Custom permission references',r.permissions],['Warnings',r.warnings],['Executable byte matches (not proof of breakage)',r.hits]] as [string,string[]|undefined][]){
  if(!items?.length)continue;
  sections.push(title+':\n'+items.slice(0,8).join('\n')+(items.length>8?'\n… '+(items.length-8)+' more':''));
 }
 return sections.join('\n\n');
}
