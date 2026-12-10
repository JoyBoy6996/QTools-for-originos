import assert from 'node:assert/strict';
import {plot,rate,duration,medianCapacity,capacityEvidence,chargeEta,sleepShare,averagePower,coverage} from '../src/BatteryModel.ts';
assert.equal(duration(8*3600000+42*60000),'8h 42m');
assert.equal(rate(60,8*3600000),7.5);
assert.equal(rate(1,1000),null);
assert.equal(medianCapacity([{estimate:5900},{estimate:6000},{estimate:6100}]),6000);
assert.equal(medianCapacity([{estimate:NaN}]),null);
const s={onMs:1000,offMs:1000,sleepMs:750,energyWh:.001,powerMs:1000};
assert.equal(sleepShare(s),75);assert.equal(averagePower(s),3.6);assert.equal(coverage(s),50);
const points=[{elapsed:0,screenOn:1,level:100,watts:2},{elapsed:1000,screenOn:0,level:99,watts:3},{elapsed:100000,screenOn:0,level:98,watts:4}];
assert.equal(plot(points,'level').bands.length,1);assert.equal(plot(points,'watts').path.match(/ M /g).length,2);
assert.equal(capacityEvidence([{estimate:6000},{estimate:6010},{estimate:5990},{estimate:9000}]).count,3);
assert.equal(chargeEta({state:'active',plugged:1},50,80,[{elapsed:0,level:45},{elapsed:300000,level:50}]),1800000);
assert.equal(chargeEta({state:'active',plugged:1},50,80,[{elapsed:0,level:49},{elapsed:1000,level:50}]),null);
assert.equal(plot([{elapsed:0,level:80,screenOn:1,segment:'a'},{elapsed:1000,level:79,screenOn:0,segment:'b'}],'level').path.match(/ M /g).length,2);
console.log('PASS: battery rates, sleep, energy coverage, capacity evidence, charge ETA and chart gaps');

import {osUsage,batteryProfile} from '../src/BatteryModel.ts';
const os=osUsage({batteryMs:60545752,offMs:41417209,offAwakeMs:6101569,screenOnMs:19128543,onPct:43,offPct:14});
assert.equal(os.sleep,35315640);assert.ok(os.sleepPercent>85&&os.sleepPercent<86);assert.equal(osUsage({offMs:10,offAwakeMs:20}).sleep,null);
assert.equal(batteryProfile({deviceModel:'I2405'}).ratedPack,3400);assert.equal(batteryProfile({deviceModel:'unknown'}),null);

import {consumptionShares,learnedHealth,sessionDrain,shortDuration} from '../src/BatteryModel.ts';
const shares=consumptionShares([{mah:60},{mah:40},{mah:NaN},{mah:-5}]);
assert.deepEqual(shares.map(x=>x.share),[60,40]);
assert.equal(consumptionShares([{mah:0}])[0].share,null);
assert.equal(learnedHealth(3300,0,null),null);
const profile=batteryProfile({deviceModel:'I2405'});
assert.deepEqual(learnedHealth(3300,3400,profile),{percent:100*3300/3400,capacity:6600,original:6800,equivalent:true});
assert.equal(learnedHealth(3300,3400,null).capacity,3300);
assert.equal(sessionDrain({onMs:3600000,offMs:3600000,onPct:8,offPct:2,pctCoverageMs:0}).active,null);
assert.equal(sessionDrain({onMs:3600000,offMs:3600000,onPct:8,offPct:2,pctCoverageMs:7200000}).active,8);
assert.equal(shortDuration(25000),'25s');

assert.equal(learnedHealth(6800,3400,profile),null);
assert.equal(chargeEta({state:'active',plugged:1},50,101,[{elapsed:0,level:45},{elapsed:300000,level:50}]),null);
assert.equal(chargeEta({state:'active',plugged:1},50,80,[{elapsed:0,level:45},{elapsed:350000,level:49},{elapsed:300000,level:50}]),null);

import {drainReading,drainLabel,etaLabel} from '../src/BatteryModel.ts';
assert.equal(drainLabel(drainReading(810000,0,true,40,true,3400)),'~5.23%/h');
assert.equal(drainLabel(drainReading(810000,0,true,40,true,null)),'No 1% drop');
assert.equal(drainLabel(drainReading(810000,0,true,40,false,3400)),'No 1% drop');
assert.equal(drainLabel(drainReading(0,0,true,0,true,3400)),'Learning');
assert.equal(drainLabel(drainReading(810000,0,false,40,false,3400)),'Insufficient data');
assert.equal(etaLabel(1910000),'~32 min');
assert.equal(shortDuration(200),'<1s');

import {appStateRows,appStateDuration,appStateMah} from '../src/BatteryModel.ts';
assert.deepEqual(appStateRows({fg:{mah:0,ms:0},bg:{mah:2,ms:3000}}).map(r=>[r.mah,r.ms]),[[0,0],[2,3000],[null,null],[null,null]]);
assert.equal(appStateRows({fg:{mah:2,ms:1000},inconsistent:true})[0].mah,null);
assert.equal(appStateRows()[0].ms,null);
assert.equal(appStateDuration(312200),'5m 12s');assert.equal(appStateDuration(null),'—');assert.equal(appStateMah(0),'0 mAh');assert.equal(appStateMah(undefined),'—');

assert.deepEqual(appStateRows().map(r=>[r.mah,r.ms]),[[null,null],[null,null],[null,null],[null,null]]);
assert.deepEqual(appStateRows({fg:{mah:NaN,ms:-1},bg:{mah:-1,ms:Infinity}}).slice(0,2).map(r=>[r.mah,r.ms]),[[null,null],[null,null]]);
assert.deepEqual(appStateRows({fg:{ms:10},bg:{mah:2}}).slice(0,2).map(r=>[r.mah,r.ms]),[[null,10],[2,null]]);
