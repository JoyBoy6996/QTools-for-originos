export type Project={id:string;label:string;packageName:string;bytes:number;cursor:number};
export type Workspace=Project & {originalLabel:string;versionName:string|null;versionCode:number|null;versionCodeMajor:number;minSdk:number|null;targetSdk:number|null;permissions:string[];history:number;changes:string[];built:boolean;certificate?:string|null};
export type ResourceRow={id:number;config:string;name:string;value:string;kind:'color'|'string'};
export type FileRow={path:string;bytes:number;asset:boolean;image:boolean;xml:boolean};
export type XmlRow={node:string;tag:string;index:number;name:string;value:string;kind:string;editable:boolean};
export type Browser='resources'|'files'|'xml';
export function validPackage(s:string){return s.length<=200&&/^[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+$/.test(s);}
export function validVersion(s:string){if(!/^[0-9]{1,19}$/.test(s))return false;const n=s.replace(/^0+/,'');return n.length>0&&(n.length<19||n<='9223372036854775807');}
export function validAsset(s:string){return s.length<=512&&s.startsWith('assets/')&&!s.endsWith('/')&&!/[\x00-\x1f\x7f\\:]/.test(s)&&s.split('/').every(p=>p&&p!=='.'&&p!=='..')&&/\.(txt|json|xml|csv|png|jpe?g|webp|properties)$/i.test(s);}
export function versionDisplay(low:number|null,high:number):string{
 if(low===null)return 'Not set';
 if(high===0)return String(low>>>0);
 const digits=String(high>>>0).split('').reverse().map(Number);
 for(let bit=0;bit<32;bit++){
  let carry=0;
  for(let i=0;i<digits.length;i++){const n=digits[i]*2+carry;digits[i]=n%10;carry=Math.floor(n/10);}
  if(carry)digits.push(carry);
 }
 let carry=low>>>0;
 for(let i=0;carry;i++){const n=(digits[i]??0)+carry;digits[i]=n%10;carry=Math.floor(n/10);}
 return digits.reverse().join('');
}
export function validColor(s:string){return /^#(?:[0-9a-f]{6}|[0-9a-f]{8})$/i.test(s);}
export function valueError(kind:string,v:string):string{
 if(kind==='package'&&!validPackage(v))return 'Invalid application ID';
 if(kind==='versionCode'&&!validVersion(v))return 'Enter a positive 64-bit integer (up to 9223372036854775807)';
 if(kind==='color'&&!validColor(v))return 'Use #RRGGBB or #AARRGGBB';
 if(kind==='BOOLEAN'&&v!=='true'&&v!=='false')return 'Enter true or false';
 if((kind==='DEC'||kind==='HEX')&&(!/^-?[0-9]+$/.test(v)||Number(v)<-2147483648||Number(v)>2147483647))return 'Enter a signed 32-bit integer';
 if((kind==='label'||kind==='versionName')&&(!v.trim()||v.length>200))return 'Enter 1–200 characters';
 if(v.length>4096||/[\x00-\x08\x0b\x0c\x0e-\x1f]/.test(v))return 'Invalid or oversized text';
 return '';
}
