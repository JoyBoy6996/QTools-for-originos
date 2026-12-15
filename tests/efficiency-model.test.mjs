import assert from 'node:assert/strict';
import {efficiencyModes,qualityPreferences,dashboardPeriod,hardwarePeriod,qualityStatusPeriod} from '../src/QualityModel.ts';
import {adaptivePollPeriod,visiblePolling} from '../src/VisiblePolling.ts';
import {sameRamProcesses} from '../src/RamModel.ts';
assert.equal(qualityPreferences(null).efficiencyMode,'balanced');
assert.equal(qualityPreferences({efficiencyMode:'invalid'}).efficiencyMode,'balanced');
for(const mode of efficiencyModes)assert.equal(qualityPreferences(JSON.parse(JSON.stringify({efficiencyMode:mode}))).efficiencyMode,mode);
assert.deepEqual(efficiencyModes.map(dashboardPeriod),[3000,1000,500]);
assert.deepEqual(efficiencyModes.map(qualityStatusPeriod),[10000,5000,3000]);
for(const group of ['processor','memory','storage','battery','display','network']){
 const [eco,balanced,precision]=efficiencyModes.map(m=>hardwarePeriod(m,group));
 assert.ok(eco>=balanced&&balanced>=precision&&precision>=500);
}
let calls=0,release;
const loop=visiblePolling(()=>{calls++;return new Promise(resolve=>{release=resolve;});},10000,false);
assert.equal(calls,0);loop.setActive(true);assert.equal(calls,1);
loop.setActive(false);loop.setActive(true);assert.equal(calls,1);
loop.setActive(false);release();await Promise.resolve();await Promise.resolve();
assert.equal(calls,1);loop.setActive(true);assert.equal(calls,2);
loop.dispose();release();await Promise.resolve();loop.setActive(true);assert.equal(calls,2);
console.log('PASS: persisted mode defaults, cadence ordering, inactive polling and single-flight resume');

assert.equal(adaptivePollPeriod(5000,0,0),5000);
assert.equal(adaptivePollPeriod(5000,0,2),10000);
assert.equal(adaptivePollPeriod(5000,1,0),10000);
assert.equal(adaptivePollPeriod(5000,3,2),30000);
assert.equal(adaptivePollPeriod(10000,3,0),30000);
const row={pid:2,uid:2000,name:'shell',rssKiB:100,pssKiB:50,packageName:null,label:'shell',system:true};
assert.equal(sameRamProcesses(null,[row]),false);
assert.equal(sameRamProcesses([row],[{...row}]),true);
assert.equal(sameRamProcesses([row],[{...row,pssKiB:51}]),false);
assert.equal(sameRamProcesses([row],[]),false);
console.log('PASS: bounded adaptive process polling and exact process equality');
