export type HardwareGroup='processor'|'memory'|'storage'|'battery'|'display'|'network';
export type GraphKind=import('./ReportModel').ReportKind;
export type Routes={
  Root:undefined; AppManager:undefined; AppDetails:{pkg:string}; AppHistory:undefined; ApkInstall:undefined; Shell:undefined; AndroidShell:undefined; SystemShellAccess:undefined; NetworkLock:undefined; RefreshRate:undefined; GameMode:undefined; FrameEngine:undefined; FrameProfile:{pkg:string}; FrameThermal:undefined; FrameDiagnostics:undefined; MonsterMode:undefined; SystemTweaks:undefined; CoreSync:undefined; CoreSyncHistory:undefined; RamMonitor:{boost?:boolean}|undefined; AppCompiler:undefined; BatteryMonitor:undefined; ApkEditor:undefined; ApkSetEditor:undefined; FileManager:undefined; Hardware:{group:HardwareGroup}; Games:undefined; Session:{id:string};
  ReportDetails:{id:string}; Compare:{id:string}; Graph:{id:string;kind:GraphKind;cursor?:number|null;window?:import('./ReportModel').Window}; Overlay:undefined;
  Appearance:undefined; Fonts:undefined; Permissions:undefined; PrivilegeProvider:undefined; Diagnostics:undefined; About:undefined;
};
