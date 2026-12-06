export type HardwareGroup='processor'|'memory'|'storage'|'battery'|'display'|'network';
export type GraphKind='fps'|'interval'|'recent';
export type Routes={
  Root:undefined; Hardware:{group:HardwareGroup}; Games:undefined; Session:{id:string};
  Compare:{id:string}; Graph:{id:string;kind:GraphKind}; Overlay:undefined;
  Appearance:undefined; Permissions:undefined; Diagnostics:undefined; About:undefined;
};
