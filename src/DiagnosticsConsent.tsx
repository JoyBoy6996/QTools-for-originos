import React,{useEffect,useState,useRef} from 'react';
import {DeviceEventEmitter} from 'react-native';
import {Row,Surface,ThemedSwitch,useUI,ErrorText} from './Design';
import {diagnosticsEnabled,setDiagnosticsEnabled,diagnosticConsentEvent} from './DiagnosticsClient';

export function DiagnosticsConsent(){
 const {showDialog}=useUI(),[enabled,setEnabled]=useState(false),[ready,setReady]=useState(false),[error,setError]=useState('');
 const live=useRef(true),busy=useRef(false);
 useEffect(()=>{live.current=true;let changed=false;const sub=DeviceEventEmitter.addListener(diagnosticConsentEvent,(value:boolean)=>{changed=true;if(live.current){setEnabled(value);setReady(true);}});void diagnosticsEnabled().then(value=>{if(live.current&&!changed){setEnabled(value);setReady(true);}});return()=>{live.current=false;sub.remove();};},[]);
 const change=async(value:boolean)=>{if(busy.current)return;busy.current=true;setReady(false);setError('');try{const next=await setDiagnosticsEnabled(value);if(live.current)setEnabled(next);}catch{if(live.current)setError('Could not save diagnostics preference.');}finally{busy.current=false;if(live.current)setReady(true);}};
 return <Surface><Row title="Share anonymous diagnostics" subtitle="Optional · tool usage, failures and compatibility" tail={<ThemedSwitch accessibilityLabel="Share anonymous diagnostics" value={enabled} disabled={!ready} onValueChange={value=>{if(!value){void change(false);return;}showDialog('Share anonymous diagnostics?','Send aggregate tool actions, success/failure counts, coarse crash categories, app version, supported device model code, Android SDK and OriginOS major version when available. No installation IDs, app names, commands, logs, session content or active-user tracking. Turn off any time to discard unsent records. Already uploaded aggregate counts cannot be linked back to you.',[{text:'Cancel',style:'cancel'},{text:'Enable',onPress:()=>void change(true)}]);}}/>}/><ErrorText text={error}/></Surface>;
}
