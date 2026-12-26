import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {fpsSeries,renderRuns,displayPoints,pointAt}=await import('../src/ReportModel.ts');
const full=Array.from({length:66},(_,i)=>({ms:i*1000+500,fps:60,count:60,observedMs:1000}));
const window={start:0,end:66010};
const session=(points,end=window.end)=>({points,bucketMs:1000,recordingElapsedMs:end});
const series=fpsSeries(session(full));
assert.equal(series.points.length,66);
assert.ok(series.points.every(p=>p.count===60&&p.end-p.start===1000));
assert.equal(renderRuns(series,window,1000).length,1);
const sparse=fpsSeries(session(full.filter((_,i)=>i!==33)));
assert.equal(sparse.points.length,65);
assert.equal(sparse.points.reduce((n,p)=>n+p.count,0),3900);
assert.equal(pointAt(sparse,33500),undefined);
assert.equal(renderRuns(sparse,window,1000).length,1); // FPS visually connects observed samples.
assert.equal(renderRuns({...sparse,unit:'MHz'},window,1000).length,2); // Other metrics retain genuine gaps.
const longWindow={start:0,end:25*60*1000};
const long=fpsSeries(session([full[0]],longWindow.end));
assert.equal(long.points.length,1);
assert.equal(renderRuns(long,longWindow,375).flat().length,1);
assert.equal(pointAt(long,longWindow.end-1),undefined);
assert.equal(displayPoints(long,longWindow).length,1);
const endpoint=fpsSeries(session([{ms:66000,startMs:65000,endMs:66000,fps:60,count:2}],66000));
assert.equal(endpoint.points[0].end,66000);
assert.equal(endpoint.points[0].count,2);
assert.deepEqual(fpsSeries(session([],0)).points,[]);
assert.deepEqual(fpsSeries(session([{ms:-1,fps:60},{ms:500,fps:NaN},{ms:500,fps:0},{ms:67000,fps:60}])).points,[]);
console.log('PASS: live report graph buckets, FPS continuity, genuine gaps, idle tails, endpoint and invalid samples');

const {domains,chartTicks,chartPosition}=await import('../src/ReportModel.ts');
const temp={id:'cpuTemperature',unit:'°C',expectedMs:2000,points:[0,2000,4000,10000].map((at,i)=>({start:at,end:at+500,sampleStart:at,sampleEnd:at,avg:60+i,min:60+i,max:60+i,count:1}))};
const sampleWindow={start:0,end:12000};
assert.equal(displayPoints(temp,sampleWindow).length,4);
assert.equal(renderRuns(temp,sampleWindow,350,true).length,2);
assert.ok(domains([temp],sampleWindow)['°C'][0]>50);
const measuredZero={...temp,unit:'%',points:[{...temp.points[0],avg:0,min:0,max:0}]};
assert.equal(displayPoints(measuredZero,sampleWindow)[0].avg,0);
const ticks=chartTicks('ms',0,2750);
assert.equal(ticks[0],0);
assert.ok(ticks.at(-1)>=2750);
assert.ok(chartPosition(16.7,'ms',ticks)>16.7/ticks.at(-1));
assert.equal(chartPosition(ticks.at(-1),'ms',ticks),1);
console.log('PASS: sparse thermal cadence, genuine gaps, observed zero, full-range logarithmic frame-time spike display');
