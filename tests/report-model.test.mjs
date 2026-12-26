import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {fpsSeries,graphSeries,pointAt,connected,zoomWindow,normalizeWindow,analysis,efficiency,domains,chartTicks,showCpuTickLabel}=await import('../src/ReportModel.ts');
const track=(points,extra={})=>({points,count:points.length,avg:points[0][1],min:Math.min(...points.map(p=>p[2])),max:Math.max(...points.map(p=>p[3])),first:points[0][1],last:points.at(-1)[1],coveredMs:9000,expectedMs:1000,...extra});
const item={id:'a',packageName:'game.test',startedAt:0,updatedAt:10000,historyStatus:'completed',average:100,observedMs:9000,recordingElapsedMs:10000,bucketMs:1000,points:[{ms:500,fps:100,count:100,peakMs:50,minMs:7},{ms:2500,fps:50,count:50,peakMs:70,minMs:10}],telemetry:{version:2,bucketMs:500,clusters:{'0':'policy0','1':'policy0','2':'policy2'},averageDischargeW:4,dischargeMs:9000,energyWh:.01,series:{
 core0MHz:track([[0,1000,900,1100,1,100,100],[2,1200,1100,1300,1,1100,1100]]),
 core1MHz:track([[0,1200,1000,1400,1,100,100]]),
 core2MHz:track([[0,2000,1900,2100,1,100,100]]),
 cpuTemperature:track([[0,91,90,95,1,100,100]],{above90Ms:2000}),
 gpuUsage:track([[4,95,95,95,1,2200,2200]])
}}};
const fps=fpsSeries(item),interval=fpsSeries(item,true);
assert.equal(interval.points[0].max,50);
assert.equal(pointAt(fps,1500),undefined);
assert.equal(pointAt(fps,2500).avg,50);
const clusters=graphSeries(item,'cpuFrequency');
assert.equal(clusters.length,2);
assert.equal(clusters[0].points[0].avg,1100);
assert.equal(clusters[0].points[0].max,1400);
assert.equal(graphSeries(item,'coreFrequency').length,3);
assert.equal(connected(clusters[0].points[0],clusters[0].points[1],1000),true);
assert.equal(connected(fps.points[0],fps.points[1]),false);
assert.equal(connected({start:0,end:500,sampleEnd:100},{start:3000,end:3500,sampleStart:3100},1000),false);
assert.deepEqual(zoomWindow({start:0,end:10000},10000,2,5000),{start:2500,end:7500});
assert.deepEqual(normalizeWindow({start:-2000,end:3000},10000),{start:0,end:5000});
assert.equal(efficiency(item),25);
assert.equal(efficiency({...item,observedMs:100}),null);
assert.equal(efficiency({...item,telemetry:{...item.telemetry,chargingWh:1}}),null);
assert.ok(analysis(item).some(x=>x.includes('95.0°C')));
assert.ok(analysis(item).some(x=>x.includes('GPU pressure')));
assert.ok(!analysis(item,100,45).some(x=>x.includes('CPU sensor')));
assert.deepEqual(domains(graphSeries(item,'overview'))['%'],[0,100]);
assert.equal(graphSeries({...item,telemetry:undefined},'gpu').length,0);
assert.equal(graphSeries({...item,telemetry:undefined},'fps').length,1);
console.log('PASS: session graph peaks, gaps, policy grouping, zoom, legacy compatibility, warnings and power coverage');

const {transferMiB,energyDelta}=await import('../src/ReportModel.ts');
assert.equal(transferMiB(undefined),'-');
assert.equal(transferMiB(null),'-');
assert.equal(transferMiB(0),'0.00 MB');
assert.equal(transferMiB(1048576),'1.05 MB');
assert.equal(transferMiB(-1),'-');
assert.equal(energyDelta(undefined,1),'-');
assert.equal(energyDelta(1,null),'-');
assert.equal(energyDelta(1,0),'−1.000 Wh'.replace('−','-'));
assert.equal(energyDelta(0,0),'0.000 Wh');
assert.equal(energyDelta(1,NaN),'-');
console.log('PASS: legacy missing telemetry, valid zero transfer, and signed energy differences');

// Fixed report axes are independent of zoom and CPU cluster visibility.
assert.deepEqual(domains([fps],{start:4000,end:5000}).FPS,[0,100]);
assert.deepEqual(chartTicks('FPS',0,144),[0,30,60,90,120,144,165]);
assert.deepEqual(chartTicks('FPS',0,155),[0,30,60,90,120,144,165]);
assert.deepEqual(domains(clusters,{start:5000,end:6000}).MHz,[0,2100]);
assert.deepEqual(domains([clusters[0]]).MHz,[0,2100]);
const capped={...item,telemetry:{...item.telemetry,metadata:{cpuMaxMHz:3210}}};
for(const kind of ['cpuFrequency','coreFrequency'])assert.deepEqual(domains(graphSeries(capped,kind),{start:5000,end:6000}).MHz,[0,3210]);
const legacyLimit={...item,telemetry:{...item.telemetry,series:{...item.telemetry.series,core2Limit:track([[0,3000,3000,3000,1]])}}};
assert.deepEqual(domains(graphSeries(legacyLimit,'cpuFrequency')).MHz,[0,3000]);
assert.deepEqual(chartTicks('MHz',0,3210,true),[0,300,600,900,1200,1500,1800,2100,2400,2700,3000,3210]);
assert.deepEqual(chartTicks('MHz',0,900,true),[0,300,600,900]);
assert.notDeepEqual(chartTicks('MHz',0,900),chartTicks('MHz',0,900,true));
assert.equal(showCpuTickLabel([0,300,600,601],2,165),false);
assert.equal(showCpuTickLabel([0,300,600,601],3,165),true);
console.log('PASS: fixed FPS tiers, CPU ceiling and 300 MHz ticks, zoom/visibility stability');

// Stable cluster colors are derived from recorded membership, even with missing tracks.
const {cpuPolicyColors,compactSeries,renderRuns,reportColor}=await import('../src/ReportModel.ts');
const topology={0:'first',1:'first',2:'middle',3:'middle',4:'middle',5:'big',6:'big',7:'prime'};
const cpuTrack=(v)=>track([[0,v,v,v,1,100,100]]);
const topologySeries=Object.fromEntries(Object.keys(topology).flatMap(id=>[['core'+id+'MHz',cpuTrack(1000+Number(id)*300)],['core'+id+'Usage',cpuTrack(20+Number(id))],['core'+id+'Limit',cpuTrack(1000+Number(id)*300)]]));
const topologyItem={...item,telemetry:{...item.telemetry,series:topologySeries,clusters:topology}};
const {accentColor}=await import('../src/UIModel.ts');
const wanted=['Ice','Violet','Mint','Rose'].map(a=>accentColor(a,false));
assert.deepEqual([...cpuPolicyColors(topologyItem).values()],wanted);
for(const kind of ['cpuFrequency','cpuUsage','limits'])assert.deepEqual(compactSeries(topologyItem,kind).map(s=>s.color),wanted);
assert.deepEqual(graphSeries(topologyItem,'coreFrequency').map(s=>s.color),[wanted[0],wanted[0],wanted[1],wanted[1],wanted[1],wanted[2],wanted[2],wanted[3]]);
const partial={...topologyItem,telemetry:{...topologyItem.telemetry,series:{core2MHz:cpuTrack(2000),core7MHz:cpuTrack(3700)}}};
assert.deepEqual(compactSeries(partial,'cpuFrequency').map(s=>s.color),[wanted[1],wanted[3]]);
assert.deepEqual(compactSeries(partial,'cpuFrequency').map(s=>s.label),['CPU 2,3,4','CPU 7']);
assert.deepEqual(compactSeries({...topologyItem,telemetry:{...topologyItem.telemetry,clusters:{}}},'cpuFrequency'),[]);
const unknown={...topologyItem,telemetry:{...topologyItem.telemetry,series:{core0MHz:cpuTrack(1000),core1MHz:cpuTrack(3700)},clusters:{0:'lower',1:'higher'},metadata:{cpuMaxMHz:4000}}};
assert.ok(![...cpuPolicyColors(unknown).values()].includes(wanted[3]));
assert.equal(cpuPolicyColors({...unknown,telemetry:{...unknown.telemetry,metadata:{cpuMaxMHz:3700}}}).get('higher'),wanted[3]);
assert.equal(new Set(wanted.map(c=>reportColor(c,true,'#171717'))).size,4);
const longInterval={...interval,points:Array.from({length:3340},(_,i)=>({start:i*250,end:(i+1)*250,avg:i===1700?280:8.3,min:8.3,max:i===1700?457.3:8.4,count:1}))};
const reduced=renderRuns(longInterval,{start:0,end:835000},300).flat();
assert.equal(Math.max(...reduced.map(p=>p.max)),457.3);
assert.ok(reduced.some(p=>p.avg===8.3));
assert.equal(longInterval.points.length,3340);
console.log('PASS: stable CPU cluster colors, verified prime fallback, missing tracks and dense frame-time extrema');

// New 2s tracks and old 5s recordings use their own stored cadence; frame data is untouched.
const {tooltipPointAt}=await import('../src/ReportModel.ts');
const sampleTrack=(value,ms)=>track([[0,value,value,value,1,100,100],[ms/500,value+1,value+1,value+1,1,ms+100,ms+100]],{expectedMs:ms});
const oldMemory={...item,telemetry:{...item.telemetry,series:{...item.telemetry.series,ramUsed:sampleTrack(4,5000),rxKBps:sampleTrack(100,5000),memoryFrequency:sampleTrack(2100,5000)}}};
const newMemory={...item,telemetry:{...item.telemetry,series:{...item.telemetry.series,ramUsed:sampleTrack(4,2000),rxKBps:sampleTrack(100,2000),memoryFrequency:sampleTrack(2100,2000),zramMemory:sampleTrack(.5,2000)}}};
for(const [session,cadence] of [[oldMemory,5000],[newMemory,2000]]){
 for(const kind of ['memory','network'])for(const series of graphSeries(session,kind)){
  assert.equal(series.expectedMs,cadence);
  const cursor=tooltipPointAt(series,100+cadence/2);assert.ok(cursor&&series.points.includes(cursor.point));
  assert.equal(renderRuns(series,{start:0,end:10000},100).length,1);
  assert.equal(tooltipPointAt(series,10001),undefined);
 }
 assert.deepEqual(fpsSeries(session),fpsSeries(item));
 assert.deepEqual(fpsSeries(session,true),fpsSeries(item,true));
}
assert.equal(graphSeries(oldMemory,'memory').some(s=>s.id==='zramMemory'),false);
const zram=graphSeries(newMemory,'memory').find(s=>s.id==='zramMemory');
assert.equal(zram.unit,'GB');assert.equal(zram.points[0].avg,.5*1.073741824);
assert.deepEqual(compactSeries(oldMemory,'memory').map(s=>s.color),compactSeries(newMemory,'memory').filter(s=>s.id!=='zramMemory').map(s=>s.color));
console.log('PASS: old/new memory and network cadence, ZRAM units, real cursor readings and unchanged FPS graphs');
