export type CompatibilityReport={status:string;title:string;from?:string;to?:string;authorities?:string[];permissions?:string[];warnings:string[];hits?:string[]};
export function reportText(r:CompatibilityReport):string{
 const sections:string[]=[];
 if(r.from&&r.to)sections.push(r.from+' → '+r.to);
 for(const [title,items] of [['Provider authorities',r.authorities],['Custom permission references',r.permissions],['Warnings',r.warnings],['Executable byte matches (not proof of breakage)',r.hits]] as [string,string[]|undefined][]){
  if(!items?.length)continue;
  sections.push(title+':\n'+items.slice(0,8).join('\n')+(items.length>8?'\n… '+(items.length-8)+' more':''));
 }
 return sections.join('\n\n');
}
