import assert from 'node:assert/strict';
import {reportText} from '../src/ApkCompatibilityModel.ts';
const r=reportText({status:'warnings',title:'Test',from:'com.example.app',to:'com.example.clone',authorities:['a → b'],permissions:['p → q'],warnings:['Runtime not guaranteed'],hits:['classes.dex']});
for(const s of ['com.example.app → com.example.clone','Provider authorities','a → b','Custom permission references','Runtime not guaranteed','Executable byte matches'])assert.ok(r.includes(s));
assert.ok(reportText({status:'warnings',title:'Test',warnings:Array.from({length:10},(_,i)=>String(i))}).includes('2 more'));
console.log('PASS: APK compatibility report formatting');

const multi=reportText({status:'blocked',title:'Merge',warnings:[],checks:[{name:'Manifest: config.en',status:'blocked',detail:'bad metadata'},{name:'DEX',status:'blocked',detail:'duplicate class'},{name:'Archive',status:'passed',detail:'ok'},{name:'Build',status:'skipped',detail:'blocked'}]});
for(const s of ['2 blocking checks','1 passed','bad metadata','duplicate class','SKIPPED','Passed checks:\nArchive'])assert.ok(multi.includes(s));
