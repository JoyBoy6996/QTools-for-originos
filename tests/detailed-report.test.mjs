import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {fpsSeries,hasDetailedFps,fpsResolution,pointAt,tooltipPointAt,connected,renderRuns,domains,chartTicks,reportSummary,analysis}=await import('../src/ReportModel.ts');
const item={id:'new',packageName:'game',startedAt:0,updatedAt:5000,historyStatus:'completed',recordingElapsedMs:5000,detailVersion:1,detailThrough:5,detailStoredThrough:5,detailLimitMs:7200000,sampleStatistics:{count:3,minimum:30,maximum:120,jitter:18},frameStatistics:{jitter:55,low5:22},minimum:3,maximum:130,minimumKind:'interval',points:[{ms:500,fps:60,startMs:0,endMs:1000}],fpsDetail:[
 [0,120,1000,8,16,0,1000,1000,0,true,'game'],
 [1,30,1000,8,300,1000,2000,1000,0,true],
 [2,4,100,8,50,2000,2100,100,0,false],
 [4,60,1000,8,20,4000,5000,1000,1,true]
]};
assert.ok(hasDetailedFps(item));
const fps=fpsSeries(item),interval=fpsSeries(item,true);
assert.deepEqual(fps.points.map(p=>p.avg),[120,30,60]);
assert.equal(interval.points[1].max,300);
assert.equal(fps.points[0].sourcePackage,'game');
assert.equal(interval.points.length,4);
assert.equal(pointAt(fps,2500),undefined);
assert.equal(pointAt(fps,5000).avg,60);
assert.equal(pointAt(interval,2500),undefined);
assert.equal(connected(fps.points[1],fps.points[2]),false);
assert.deepEqual(renderRuns(fps,{start:0,end:5000},1).map(r=>r.map(p=>p.avg)),[[120,30],[60]]);
assert.equal(reportSummary(item)[1].value,'30.0');
assert.equal(reportSummary(item)[3].value,'18.0');
assert.equal(reportSummary(item)[4].value,'22.0');
assert.equal(fps.min,30);assert.equal(fps.max,120);
assert.equal(fpsSeries({...item,sampleStatistics:undefined}).min,30);
assert.equal(fpsSeries({...item,sampleStatistics:undefined}).max,120);
assert.equal(fpsSeries({...item,sampleStatistics:{count:0,minimum:null,maximum:null}}).min,30);
assert.equal(fpsSeries({...item,sampleStatistics:{count:0,minimum:null,maximum:null}}).max,120);
assert.equal(interval.min,8);assert.equal(interval.max,300);
const partial={...item,detailStoredThrough:2};
assert.equal(hasDetailedFps(partial),false);
assert.equal(fpsSeries(partial).points[0].avg,60);
assert.ok(fpsResolution(partial).includes('Compact'));
assert.deepEqual(domains([fps],{start:1000,end:2000}).FPS,[0,120]);
assert.deepEqual(chartTicks('FPS',0,123),[0,30,60,90,120,144]);
const points=Array.from({length:7200},(_,i)=>({start:i*1000,end:(i+1)*1000,avg:i===99?2:i===100?125:60,min:i===99?2:60,max:i===100?125:60,count:60,segment:0}));
const run=renderRuns({...fps,points},{start:0,end:7200000},100).flat();
assert.ok(run.length<=600);assert.ok(run.some(p=>p.avg===2));assert.ok(run.some(p=>p.avg===125));
assert.ok(run.every((p,i)=>i===0||p.start>run[i-1].start));
console.log('PASS: 1s detail, invalid/missing windows, legacy fallback, sampled stats, visible axis, extrema-preserving rendering');

const fine={...item,recordingElapsedMs:1000,detailVersion:2,detailThrough:4,detailStoredThrough:4,fpsDetail:[[0,15,250,16,17,0,250,250,0,true,'game'],[1,5,250,16,100,250,500,250,0,true,'game'],[3,15,250,16,17,750,1000,250,1,true,'game']]};
assert.ok(hasDetailedFps(fine));assert.ok(fpsResolution(fine).includes('250ms'));
assert.deepEqual(fpsSeries(fine).points.map(p=>p.avg),[60,20,60]);
assert.equal(fpsSeries(fine,true).points[1].max,100);
assert.equal(pointAt(fpsSeries(fine),625),undefined);
assert.equal(renderRuns(fpsSeries(fine),{start:0,end:1000},1).length,2);
assert.equal(tooltipPointAt(fpsSeries(fine),625),undefined);
assert.equal(tooltipPointAt(fpsSeries(fine),375).point.avg,20);
const temperature={id:'batteryC',label:'Battery',unit:'°C',color:'#fff',expectedMs:1000,points:[{start:0,end:500,avg:40,min:40,max:40,count:1,sampleStart:200,sampleEnd:200},{start:1000,end:1500,avg:41,min:41,max:41,count:1,sampleStart:1200,sampleEnd:1200}]};
assert.equal(tooltipPointAt(temperature,250).nearest,false);
assert.equal(tooltipPointAt(temperature,750).point.avg,41);
assert.equal(tooltipPointAt(temperature,750).sampleAt,1200);
assert.equal(tooltipPointAt(temperature,750).nearest,true);
assert.equal(tooltipPointAt(temperature,3000),undefined);
assert.equal(tooltipPointAt({...temperature,expectedMs:undefined},750),undefined);
assert.equal(renderRuns(temperature,{start:0,end:1500},10).length,1);
assert.equal(renderRuns({...temperature,expectedMs:100},{start:0,end:1500},10).length,2);
assert.equal(fpsSeries({...fine,detailStoredThrough:2}).points[0].avg,60);

assert.equal(hasDetailedFps({...fine,detailThrough:28801,detailStoredThrough:28801}),false);
assert.equal(hasDetailedFps({...fine,detailThrough:-1,detailStoredThrough:-1}),false);
const fineLong={...fps,points:Array.from({length:28800},(_,i)=>({start:i*250,end:(i+1)*250,avg:i===12345?8:120,min:i===12345?8:120,max:i===12345?8:120,count:30,segment:0}))};
const reduced=renderRuns(fineLong,{start:0,end:7200000},100).flat();
assert.ok(reduced.some(p=>p.avg===8));assert.ok(reduced.length<=600);

const beforeFill=JSON.stringify(fps);
const filled=renderRuns(fps,{start:0,end:5000},500,true);
assert.equal(filled.length,2);
assert.ok(filled.flat().every(p=>p.count>0));
assert.equal(JSON.stringify(fps),beforeFill);
for(const [peak,max] of [[30,60],[60,90],[90,120],[120,144],[144,165],[165,185],[185,185],[199,210]]){
 const ticks=chartTicks('FPS',0,peak);
 assert.equal(ticks.at(-1),max);
 assert.ok(ticks.every((t,i)=>i===0||t>ticks[i-1]));
}

// Actual cadence tolerates a late sample, never a prolonged outage or source change.
const gapPoint=(at,segment)=>({start:at,end:at+500,sampleStart:at,sampleEnd:at,avg:40,min:40,max:40,count:1,...(segment===undefined?{}:{segment})});
assert.equal(connected(gapPoint(513),gapPoint(4088),2000),true);
assert.equal(connected(gapPoint(19363),gapPoint(21111),1000),true);
assert.equal(connected(gapPoint(0),gapPoint(5001),2000),false);
assert.equal(connected(gapPoint(0,0),gapPoint(500,1),2000),false);
assert.equal(renderRuns({...temperature,points:[gapPoint(513),gapPoint(4088)],expectedMs:2000},{start:0,end:5000},100).length,1);

// A displayed cursor value must come from an actual recorded point for every metric.
for(const unit of ['%','MHz','W','°C','GB','MB/s','mA','V','Hz','level','ratio']){
 const samples={...temperature,unit,expectedMs:1000,durationMs:4000,points:[gapPoint(1000),gapPoint(3200)]};
 const v=tooltipPointAt(samples,2100);
 assert.ok(v?.nearest);assert.ok(samples.points.includes(v.point));assert.equal(v.sampleAt,1000);
 assert.equal(tooltipPointAt(samples,4001),undefined);
 const disconnected={...samples,points:[gapPoint(1000),gapPoint(4500)],durationMs:6000};
 assert.equal(tooltipPointAt(disconnected,2700),undefined);
}
// A frame cursor may use a nearby recorded part of its own valid bucket, not another segment.
const partialFrame={...fps,points:[{...fps.points[0],start:0,end:1000,sampleStart:100,sampleEnd:1000}]};
assert.equal(tooltipPointAt(partialFrame,50)?.point,partialFrame.points[0]);
assert.equal(tooltipPointAt(partialFrame,1001),undefined);
assert.equal(tooltipPointAt(fpsSeries(fine,true),625),undefined);
assert.equal(tooltipPointAt(fpsSeries(fine),625),undefined);
assert.equal(tooltipPointAt({...temperature,points:[{...temperature.points[0],sampleStart:100,sampleEnd:400}]},250).sampleAt,250);
console.log('PASS: shared cursor for recorded metric families, bounded gaps, real frame windows and sample timestamps');

const diagnosticNotes=analysis({...item,captureDiagnostics:{overlapLosses:2}});
assert.ok(diagnosticNotes.some(note=>note.includes('incomplete or mixed-source')));
assert.ok(diagnosticNotes.some(note=>note.includes('Missing frames are not estimated')));
assert.ok(!analysis({...item,fpsDetail:item.fpsDetail.filter(p=>p[9])}).some(note=>note.includes('incomplete or mixed-source')));
console.log('PASS: measured intervals outside qualified FPS windows and rollover diagnostics are disclosed');
