import assert from 'node:assert/strict';
import {efficiencyModes,qualityPreferences,dashboardPeriod,hardwarePeriod,qualityStatusPeriod} from '../src/QualityModel.ts';
import {adaptivePollPeriod,visiblePolling} from '../src/VisiblePolling.ts';
import {sameRamProcesses} from '../src/RamModel.ts';
import {retainedLoader} from '../src/SessionDetailCache.ts';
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

let detailLoads=0;
const details=retainedLoader(async key=>({key,load:++detailLoads}));
const first=details.acquire('session'),second=details.acquire('session');
assert.equal(first.promise,second.promise);assert.equal(await first.promise,await second.promise);assert.equal(detailLoads,1);
first.release();const third=details.acquire('session');assert.equal(third.promise,second.promise);
second.release();third.release();const fourth=details.acquire('session');assert.equal((await fourth.promise).load,2);
details.invalidate('session');const fresh=details.acquire('session');fourth.release();assert.equal((await fresh.promise).load,3);
const joined=details.acquire('session');assert.equal(joined.promise,fresh.promise);fresh.release();joined.release();
let attempts=0;const retryDetails=retainedLoader(async()=>{if(++attempts===1)throw Error('retry');return attempts;});
const failed=retryDetails.acquire('x');await assert.rejects(failed.promise);const succeeded=retryDetails.acquire('x');failed.release();assert.equal(await succeeded.promise,2);succeeded.release();
console.log('PASS: retained session data, reference cleanup, invalidation and failed-load retry');
