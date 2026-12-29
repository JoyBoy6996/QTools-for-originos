export const verificationSteps=['support','channel','repository'] as const;
export type VerificationStep=typeof verificationSteps[number];
export type VerificationState={install:string;version:string;opened:number;completed:boolean};
export const verificationMask=7;
export function decodeVerification(raw:string):VerificationState{
 const v=JSON.parse(raw) as Partial<VerificationState>|null;
 if(!v||typeof v.install!=='string'||!v.install||typeof v.version!=='string'||typeof v.opened!=='number'||!Number.isInteger(v.opened)||v.opened<0||v.opened>verificationMask||typeof v.completed!=='boolean'||(v.completed&&v.opened!==verificationMask))throw Error('Invalid verification status');
 return {install:v.install,version:v.version,opened:v.opened,completed:v.completed};
}
export function stepOpened(state:VerificationState,step:VerificationStep){
 return (state.opened&(1<<verificationSteps.indexOf(step)))!==0;
}
export function openedCount(state:VerificationState){
 return verificationSteps.filter(step=>stepOpened(state,step)).length;
}
export function canContinueVerification(state:VerificationState|null){
 return state!==null&&state.opened===verificationMask;
}
