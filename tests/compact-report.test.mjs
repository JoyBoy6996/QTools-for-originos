import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {primaryKinds,secondaryKinds,reportSummary,sessionSummary,graphSeries,compactSeries,thermalHeadline,axisTicks,defaultHidden,toggleSeries,displayDelta,reportColor}=await import('../src/ReportModel.ts');
const t=(avg,min=avg,max=avg)=>({points:[[0,avg,min,max,1,100,100]],count:1,avg,min,max,first:avg,last:avg,coveredMs:0,expectedMs:1000});
const legacy={id:'legacy',packageName:'game',startedAt:0,updatedAt:10000,historyStatus:'completed',average:119.2,minimum:108,maximum:121,minimumKind:'interval',recordingElapsedMs:10000,bucketMs:1000,points:[{ms:500,fps:120,count:120,peakMs:66,minMs:8}]};
const s={...legacy,frameStatistics:{low5:115.5,jitter:1.1},telemetry:{version:2,bucketMs:500,averageDischargeW:3.74,clusters:{0:'policy0',1:'policy0',2:'policy2'},series:{cpuUsage:t(54),core0Usage:t(20),core1Usage:t(30),core2Usage:t(65),core0MHz:t(1000),core1MHz:t(1200),core2MHz:t(2000),gpuUsage:t(89),cpuTemperature:{...t(78.9,64.2,104.2),above90Ms:22000},gpuTemperature:t(70),batteryC:t(31,30,32.2),batteryPowerW:t(-3.74,-7.86,2),batteryPercent:t(65)}}};
assert.deepEqual(primaryKinds,['overview','interval','cpuUsage','cpuFrequency','power','temperature']);
assert.ok(!secondaryKinds.some(k=>primaryKinds.includes(k)));
assert.equal(reportSummary(s).length,8);
assert.equal(reportSummary(s)[2].value,'119.2');
assert.equal(reportSummary(s)[4].value,'115.5');
assert.equal(reportSummary(s)[5].value,'78.9');
assert.equal(reportSummary(s)[7].value,'3.74');
assert.equal(reportSummary(legacy)[7].value,'-');
assert.equal(reportSummary(legacy)[0].unit,'Interval FPS');
assert.deepEqual(primaryKinds.filter(k=>compactSeries(legacy,k).length),['overview','interval']);
assert.equal(thermalHeadline(legacy),null);
assert.ok(thermalHeadline(s).includes('104.2°C'));
assert.ok(thermalHeadline(s).includes('22s'));
assert.equal(compactSeries(s,'interval')[0].points[0].max,66);
assert.equal(compactSeries(s,'gpuTemperature')[0].label,'GPU temperature');
assert.equal(compactSeries(s,'temperature').length,1);
const use=compactSeries(s,'cpuUsage'),freq=compactSeries(s,'cpuFrequency');
assert.equal(use[0].color,freq[0].color);
assert.equal(use[1].color,freq[1].color);
assert.ok(!use.some(v=>v.id==='cpuUsage'));
assert.deepEqual(compactSeries(s,'overview').map(v=>v.id),['fps','gpuUsage','batteryC']);
assert.deepEqual(graphSeries(s,'overview').map(v=>v.id),['fps','gpuUsage','batteryC']);
assert.equal(s.telemetry.series.cpuUsage.avg,54);
assert.equal(sessionSummary(s).performance.find(v=>v.label==='CPU usage').value,'54.0');
assert.ok(compactSeries(s,'overview').every(v=>v.unit!=='MHz'&&!v.id.startsWith('policy')));
assert.deepEqual(compactSeries(s,'cpuFrequency').map(v=>v.id),['policy0MHz','policy2MHz']);
assert.deepEqual(compactSeries(s,'coreUsage'),use);
assert.deepEqual(compactSeries(s,'coreFrequency'),freq);
assert.ok(!secondaryKinds.includes('coreUsage')&&!secondaryKinds.includes('coreFrequency'));
assert.equal(freq[0].points[0].avg,1100);
const power=compactSeries(s,'power').find(v=>v.id==='batteryPowerW');
assert.equal(power.points[0].avg,3.74);
assert.equal(power.points[0].max,7.86);
assert.equal(power.points[0].min,-2);
assert.equal(s.telemetry.series.batteryPowerW.avg,-3.74);
const overview=compactSeries(s,'overview');
let hidden=defaultHidden(overview,true);
assert.deepEqual(hidden,['gpuUsage']);
hidden=toggleSeries(overview,hidden,'gpuUsage',true);
assert.deepEqual(hidden,['batteryC']);
hidden=toggleSeries(overview,hidden,'batteryC',true);
assert.deepEqual(hidden,['gpuUsage']);
hidden=toggleSeries(overview,hidden,'batteryC',true);
assert.deepEqual(hidden,['gpuUsage','batteryC']);
for(const [lo,hi] of [[0,121],[-2,7.86],[0,3206],[0,.004],[0,100]]){const ticks=axisTicks(lo,hi);assert.ok(ticks[0]<=lo&&ticks.at(-1)>=hi);assert.ok(ticks.every((v,i)=>i===0||v>ticks[i-1]));}
assert.deepEqual(axisTicks(NaN,10),[0,1]);
assert.equal(displayDelta(1,2),'+1.0');
assert.equal(displayDelta(2,1),'-1.0');
assert.equal(displayDelta(undefined,2),'-');
assert.equal(reportColor('#EEEEEE',true,'#000000'),'#000000');
assert.equal(reportColor('#83B9F5',false,'#000000'),'#83B9F5');
console.log('PASS: compact summary, ordered graphs, legacy omission, cluster colors, real spikes, signed power, dual-axis toggles, warning, comparison and theme');

const redesigned=sessionSummary({...s,average:116.1,observedMs:9500,sampleStatistics:{count:9,minimum:55.1,maximum:120.3,jitter:6.7},frameStatistics:{low5:69.6},points:[{ms:500,fps:15}],telemetry:{...s.telemetry,hourlyDrainPct:18,hourlyDrainCoverageMs:9000,series:{...s.telemetry.series,cpuTemperature:t(62.2,50,78),batteryC:t(38.7,35,40)}}});
assert.equal(redesigned.title,'Needs optimization');
assert.equal(redesigned.description,'Lowest plotted FPS: 15.0. CPU peaked at 78.0°C.');
assert.equal(redesigned.lowWarning,true);
assert.equal(redesigned.performance[0].value,'55.1');
assert.equal(redesigned.performance[1].value,'120.3');
assert.deepEqual(redesigned.thermal[1],{label:'Battery max',value:'40.0',unit:'°C'});
assert.equal(redesigned.thermal[0].value,'62.2');
assert.equal(redesigned.thermal[2].value,'3.74');
assert.deepEqual(redesigned.thermal[3],{label:'Est. hourly drain',value:'18.0',unit:'%/h'});
assert.equal(sessionSummary(legacy).thermal[3].value,'-');
assert.equal(sessionSummary({...s,telemetry:{...s.telemetry,hourlyDrainPct:18,hourlyDrainCoverageMs:7999}}).thermal[3].value,'-');
assert.equal(sessionSummary({...s,telemetry:{...s.telemetry,hourlyDrainPct:18,hourlyDrainCoverageMs:8000}}).thermal[3].value,'18.0');
assert.equal(sessionSummary(legacy).thermal[1].value,'-');
assert.equal(sessionSummary({...legacy,telemetry:{...s.telemetry,series:{batteryC:{...t(38.7),max:undefined}}}}).thermal[1].value,'-');
assert.equal(sessionSummary({...legacy,average:null}).title,'FPS unavailable');
assert.equal(sessionSummary({...legacy,observedMs:100}).description.includes('Limited FPS coverage'),true);
assert.equal(sessionSummary(legacy).thermal[0].value,'-');
console.log('PASS: redesigned session insights, sampled metrics, battery maximum and missing data');


// Cap inference and threshold grading use valid sampled FPS, not interval spikes or display Hz.
const {inferFpsCap,fpsColorThresholds,averageCpuFrequency}=await import('../src/ReportModel.ts');
const sampled=(max,average=118.6,low5=112.4,jitter=2.1)=>({...s,average,observedMs:9500,
 sampleStatistics:{count:9,minimum:80,maximum:max,jitter},frameStatistics:{low5,jitter:9}});
for(const [max,cap] of [[28,30],[31.8,30],[45.9,45],[58,60],[61.7,60],[88,90],[92,90],[117,120],[123,120],[141,144],[147,144]]){
 assert.equal(inferFpsCap(sampled(max)),cap);
}
for(const max of [0,NaN,Infinity,27.9,33,50,75,92.1,116.9,123.1,148])assert.equal(inferFpsCap(sampled(max)),null);
assert.equal(inferFpsCap({...s,maximum:120,telemetry:{...s.telemetry,series:{...s.telemetry.series,dashboardDisplayHz:t(120)}}}),null);
assert.equal(inferFpsCap({...sampled(120),sampleStatistics:{count:0,maximum:120}}),null);
assert.equal(inferFpsCap({...sampled(120),apps:['game','chat']}),120);
assert.equal(inferFpsCap({...sampled(120),appStats:[{packageName:'game',frames:100},{packageName:'chat',frames:10}]}),120);
for(const [cap,a,b,l,m] of [[30,29,27,27,25],[45,43,41,41,37],[60,58,55,55,50],[90,87,82,82,75],[120,117,110,110,100],[144,140,132,132,120]]){
 assert.deepEqual(fpsColorThresholds(cap),{avgGreen:a,avgOrange:b,lowGreen:l,lowOrange:m});
 for(const [avg,low,jitter,expected] of [
  [a,l,2.99,['green','green','green']],
  [a-.01,l-.01,3,['orange','orange','orange']],
  [b,m,5,['orange','orange','orange']],
  [b-.01,m-.01,5.01,['red','red','red']],
  [a,m-.01,3,['green','red','orange']]
 ])assert.deepEqual(sessionSummary(sampled(cap,avg,low,jitter)).circles.map(x=>x.status),expected);
}
assert.equal(sessionSummary(sampled(120)).title,'Excellent stability');
assert.equal(sessionSummary(sampled(120,114,105,4)).title,'Good performance');
assert.equal(sessionSummary(sampled(120,118,112,6)).title,'Needs optimization');
assert.equal(sessionSummary({...sampled(120),observedMs:500}).status,'neutral');
const unknown=sessionSummary(sampled(105,100,90,4));
assert.deepEqual(unknown.circles.map(x=>x.status),['neutral','neutral','orange']);
assert.equal(unknown.status,'neutral');
const missing=sessionSummary({...sampled(120),average:null,frameStatistics:{},sampleStatistics:{count:1,maximum:120}});
assert.deepEqual(missing.circles.map(x=>[x.value,x.status]),[['-','neutral'],['-','neutral'],['-','neutral']]);
assert.equal(sessionSummary({...sampled(120),sampleStatistics:{count:1,maximum:120},frameStatistics:{low5:110,jitter:2}}).circles[2].unit,'Frame interval jitter');
assert.equal(sessionSummary(sampled(120)).circles[2].unit,'1s FPS jitter');
assert.equal(sessionSummary(sampled(120)).circles[2].value,'2.1%');
assert.equal(sessionSummary(sampled(120)).performance[2].value,'54.0');
assert.equal(averageCpuFrequency(s),1400);
assert.equal(averageCpuFrequency(legacy),null);
const freqOnly={...s,telemetry:{...s.telemetry,series:{core0MHz:{...t(1000),count:2},core1MHz:{...t(2000),count:6},core2MHz:{...t(3000),count:0},core3MHz:t(-1),core4MHz:t(NaN),core0Limit:t(4000)}}};
assert.equal(averageCpuFrequency(freqOnly),1750);
assert.equal(sessionSummary(freqOnly).performance[3].value,'1750');
assert.equal(sessionSummary(freqOnly).performance[2].value,'-');
assert.equal(sessionSummary(legacy).performance[3].value,'-');
const invalidStats=sessionSummary({...sampled(120),sampleStatistics:{count:0,minimum:100,maximum:120,jitter:1}});
assert.equal(invalidStats.cap,null);
assert.equal(invalidStats.performance[0].value,'-');
assert.equal(invalidStats.performance[1].value,'-');
assert.deepEqual(invalidStats.circles.map(x=>x.status),['neutral','neutral','red']); // Valid interval jitter remains independently graded.

// Regression: reported BGMI session, including multiple applications in history.
const reported={...sampled(120.3,115.4,65.2,7.2),sampleStatistics:{count:300,minimum:24.1,maximum:120.3,jitter:7.2},
 apps:['game','chat'],appStats:[{packageName:'game',frames:40000},{packageName:'chat',frames:100}]};
const fixed=sessionSummary(reported);
assert.equal(fixed.cap,120);
assert.equal(fixed.performance[1].value,'120.3');
assert.deepEqual(fixed.circles.map(x=>x.value),['115.4','65.2','7.2%']);
assert.deepEqual(fixed.circles.map(x=>x.status),['orange','red','red']);
assert.equal(fixed.title,'Needs optimization');
for(const [jitter,expected] of [[0,'green'],[2.99,'green'],[3,'orange'],[5,'orange'],[5.01,'red']]){
 const report=sessionSummary(sampled(105,100,90,jitter));
 assert.equal(report.cap,null);
 assert.deepEqual(report.circles.map(x=>x.status),['neutral','neutral',expected]);
 assert.equal(report.status,'neutral');
}
const legacyJitter=sessionSummary({...legacy,frameStatistics:{jitter:7.2}});
assert.equal(legacyJitter.cap,null);
assert.deepEqual(legacyJitter.circles.map(x=>x.status),['neutral','neutral','red']);
assert.equal(sessionSummary({...sampled(105),sampleStatistics:{count:1,maximum:105},frameStatistics:{}}).circles[2].status,'neutral');
console.log('PASS: inferred cap, floor thresholds, boundary colors, unknown/mixed/legacy data, jitter source and CPU averages');

const {summaryStatusColor}=await import('../src/ReportModel.ts');
assert.equal(summaryStatusColor('green',false,'#888888'),'#B2D780');
assert.equal(summaryStatusColor('orange',false,'#888888'),'#F5D17F');
assert.equal(summaryStatusColor('red',false,'#888888'),'#E56680');
assert.equal(summaryStatusColor('neutral',true,'#595959'),'#595959');
assert.equal(compactSeries(s,'overview')[0].color,'#2196F3');
assert.equal(reportColor('#2196F3',true,'#171717'),'#1565C0');

assert.equal(summaryStatusColor('green',true,'#595959'),'#487C29');
assert.equal(summaryStatusColor('orange',true,'#595959'),'#94651C');
assert.equal(summaryStatusColor('red',true,'#595959'),'#AF3855');
