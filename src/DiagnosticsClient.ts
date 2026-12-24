import {AppState,DeviceEventEmitter,NativeModules} from 'react-native';
const native=NativeModules.QToolsDiagnostics;
export type DiagnosticTool='FPS'|'Hardware'|'CoreSync'|'SystemTweaks'|'AppManager'|'AppCompiler'|'Shell'|'NetworkLock'|'RefreshRate'|'GameMode'|'FrameEngine'|'MonsterMode'|'RamMonitor'|'BatteryMonitor'|'ApkEditor'|'FileManager'|'PrivilegeProvider';
const tools=new Set<string>(['FPS','Hardware','CoreSync','SystemTweaks','AppManager','AppCompiler','Shell','NetworkLock','RefreshRate','GameMode','FrameEngine','MonsterMode','RamMonitor','BatteryMonitor','ApkEditor','FileManager','PrivilegeProvider']);
let current='none';
export function diagnosticRoute(route:string|undefined){
 const parent:Record<string,string>={AppDetails:'AppManager',AppHistory:'AppManager',ApkInstall:'AppManager',FrameProfile:'FrameEngine',FrameThermal:'FrameEngine',FrameDiagnostics:'FrameEngine',CoreSyncHistory:'CoreSync',ApkSetEditor:'ApkEditor',Session:'FPS',ReportDetails:'FPS',Compare:'FPS',Graph:'FPS'};
 const resolved=route?(parent[route]??route):'none';
 const tool=tools.has(resolved)?resolved:'none';
 if(tool===current)return;
 current=tool;
 try{native?.route(tool);if(tool!=='none'){native?.record(tool,'open','opened');flushDiagnostics();}}catch{}
}
export function diagnosticEvent(tool:DiagnosticTool,event:'operation'|'activation'|'provider',outcome:'success'|'failure'|'unverified'|'cancelled'|'domain'|'shizuku'){
 try{native?.record(tool,event,outcome);flushDiagnostics();}catch{}
}
export function flushDiagnostics(force=false){try{if(AppState.currentState==='active')native?.flush(force);}catch{}}
export async function diagnosticsEnabled():Promise<boolean>{try{return await native?.enabled()===true;}catch{return false;}}
export type DiagnosticDecision='undecided'|'allowed'|'declined';
export const diagnosticConsentEvent='qtools.diagnosticsConsentChanged';
export async function diagnosticsDecision():Promise<DiagnosticDecision|null>{try{const value=await native?.consentDecision();return value==='undecided'||value==='allowed'||value==='declined'?value:null;}catch{return null;}}
export async function setDiagnosticsEnabled(value:boolean):Promise<boolean>{if(!native)throw Error('Diagnostics unavailable');const saved=await native.setEnabled(value);if(saved!==value)throw Error('Unable to save diagnostic preference');DeviceEventEmitter.emit(diagnosticConsentEvent,saved);return saved;}
