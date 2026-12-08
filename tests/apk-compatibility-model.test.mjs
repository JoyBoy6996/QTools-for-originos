import assert from 'node:assert/strict';
import {reportText} from '../src/ApkCompatibilityModel.ts';
const r=reportText({status:'warnings',title:'Test',from:'com.example.app',to:'com.example.clone',authorities:['a → b'],permissions:['p → q'],warnings:['Runtime not guaranteed'],hits:['classes.dex']});
for(const s of ['com.example.app → com.example.clone','Provider authorities','a → b','Custom permission references','Runtime not guaranteed','Executable byte matches'])assert.ok(r.includes(s));
assert.ok(reportText({status:'warnings',title:'Test',warnings:Array.from({length:10},(_,i)=>String(i))}).includes('2 more'));
console.log('PASS: APK compatibility report formatting');
