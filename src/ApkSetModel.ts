import type {Workspace} from './ApkEditorModel';
export type Part={index:number;name:string;role:'Base'|'Feature'|'Configuration';bytes:number;depends:string[];configFor:string|null};
export type SetOutput={id:string;merge:boolean;files:{name:string;bytes:number;sha256:string}[];certificate:string};
export type SetProject={id:string;label:string;packageName:string;bytes:number;cursor:number;modules:number};
export type ApkSet=Workspace & {parts:Part[];warnings:string[];extras:{name:string;bytes:number}[];ignored:number;output:SetOutput|null};
export type ModuleInfo=Pick<Workspace,'label'|'packageName'|'versionCode'|'versionCodeMajor'|'versionName'|'minSdk'|'targetSdk'|'permissions'>;
export const moduleTitle=(p:Part)=>p.name||'base.apk';
export const canMerge=(parts:Part[])=>parts.length>1&&parts.filter(p=>p.name==='').length===1;
export const baseModule=(parts:Part[])=>parts.find(p=>p.name==='')?.index??-1;
