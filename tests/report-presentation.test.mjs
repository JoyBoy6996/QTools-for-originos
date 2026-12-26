import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
// Metro resolves extensionless TS imports; restrict the equivalent test resolution to this pure model.
const hook=registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 if(context.parentURL?.endsWith('/src/ReportPresentation.ts')&&['./ReportModel','./QualityModel','./UIModel'].includes(specifier))return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {buildReportPresentation,sessionChart,sessionHeading}=await import('../src/ReportPresentation.ts');
const {sessionSummary,primaryKinds,compactSeries}=await import('../src/ReportModel.ts');
const {qualityDefaults}=await import('../src/QualityModel.ts');
const theme={light:false,bg:'#000000',surface:'#141414',raised:'#242424',ink:'#F5F5F5',muted:'#A8A8AD',line:'#373737',warning:'#FFD28A'};
const track=(avg,min=avg,max=avg)=>({points:[[0,avg,min,max,1,100,100],[4,avg,min,max,1,2100,2100]],count:2,avg,min,max,first:avg,last:avg,coveredMs:1000,expectedMs:1000});
const item={id:'test',packageName:'game',startedAt:0,updatedAt:10000,historyStatus:'completed',average:119.2,minimum:108,maximum:121,observedMs:9500,recordingElapsedMs:10000,bucketMs:1000,points:[{ms:500,fps:120,count:120,peakMs:66,minMs:8},{ms:2500,fps:110,count:110,peakMs:80,minMs:8}],frameStatistics:{low5:115.5,jitter:2},telemetry:{version:2,bucketMs:500,averageDischargeW:3.74,clusters:{0:'policy0',1:'policy0'},series:{cpuUsage:track(54),core0Usage:track(20),core1Usage:track(30),core0MHz:track(1000),core1MHz:track(1200),gpuUsage:track(89),batteryC:track(31),batteryPowerW:track(-3.74,-7.86,2),batteryPercent:track(65),cpuTemperature:track(78.9,64.2,104.2)}}};
const before=JSON.stringify(item),layout=buildReportPresentation(item,'Game','Custom','Custom','Note',theme,qualityDefaults,393,1);
assert.equal(layout.width,393);
assert.equal(layout.theme.bg,'#000000');
assert.equal(layout.heading.title,'Custom');
assert.equal(layout.heading.subtitle,'Game');
assert.equal(layout.note,'Note');
assert.deepEqual(layout.summary.circles.map(({color,valueColor,...m})=>m),sessionSummary(item).circles);
assert.deepEqual(layout.summary.performance,sessionSummary(item).performance);
assert.deepEqual(layout.charts.map(c=>c.title),primaryKinds.filter(k=>compactSeries(item,k).length).map(k=>sessionChart(item,k).title));
assert.equal(layout.charts[0].rendered[0].color,'#2196F3');
assert.ok(layout.charts[0].legend.some(l=>l.label==='GPU utilization'&&!l.visible));
assert.deepEqual(layout.charts[0].legend.map(l=>l.label),['FPS','GPU utilization','Battery temp']);
assert.ok(layout.charts[0].axes.every(a=>a.unit!=='MHz'));
assert.ok(layout.charts[3].axes.some(a=>a.unit==='MHz'));
assert.ok(layout.charts[1].spikes);
for(const c of layout.charts)for(const series of c.rendered)for(const run of series.runs)for(const pt of run)assert.ok(pt.length===6&&pt.every(v=>Number.isFinite(v)&&v>=0&&v<=1));
const light={...theme,light:true,bg:'#F6F6F7',ink:'#171717',surface:'#FFFFFF'};
const hidden={...qualityDefaults,individualCpu:true,hiddenSeries:{overview:{known:['fps','cpuUsage','gpuUsage','batteryC'],hidden:['cpuUsage','gpuUsage','batteryC'],overlayUnit:'none'}}};
const second=buildReportPresentation(item,'Game','Game','','',light,hidden,320,1.4);
assert.equal(second.theme.bg,'#F6F6F7');
assert.equal(second.charts[0].rendered[0].color,'#1565C0');
assert.equal(second.charts[0].rendered.length,1);
assert.deepEqual(second.charts[2].legend.map(l=>l.label),['CPU 0,1']);
assert.equal(second.charts[0].fpsNote,'');
const migrated=buildReportPresentation(item,'Game','Game','','',theme,{...qualityDefaults,hiddenSeries:{overview:{known:['fps','policy0Usage','gpuUsage','batteryC'],hidden:['gpuUsage','batteryC'],overlayUnit:'%'}}},393,1);
assert.deepEqual(migrated.charts[0].rendered.map(s=>s.id),['fps']);
const oldCpuOnly=buildReportPresentation(item,'Game','Game','','',theme,{...qualityDefaults,hiddenSeries:{overview:{known:['fps','cpuUsage','gpuUsage','batteryC'],hidden:['gpuUsage','batteryC'],overlayUnit:'%'}}},393,1);
assert.deepEqual(oldCpuOnly.charts[0].rendered.map(s=>s.id),['fps']);
assert.deepEqual(oldCpuOnly.charts[0].legend.map(l=>l.label),['FPS','GPU utilization','Battery temp']);
assert.ok(migrated.charts[0].axes.every(a=>a.unit!=='MHz'));
assert.equal(sessionChart(item,'coreUsage').actual,'cpuUsage');
assert.equal(sessionChart(item,'coreFrequency').actual,'cpuFrequency');
const empty=buildReportPresentation({id:'empty',packageName:'game',startedAt:0,updatedAt:0,historyStatus:'interrupted'},'Game','Game','','',theme,qualityDefaults,320,1);
assert.equal(empty.charts.length,0);assert.equal(empty.summary.circles[0].value,'-');assert.equal(empty.summary.circles[0].color,theme.muted);
assert.equal(JSON.stringify(item),before,'Export must not mutate recorded telemetry');
// Modern PNG/PDF share this exact presentation palette and the same normalized peak.
const policyTopology={0:'a',1:'a',2:'b',3:'b',4:'b',5:'c',6:'c',7:'d'};
const clusterItem={...item,telemetry:{...item.telemetry,clusters:policyTopology,series:{...item.telemetry.series,...Object.fromEntries(Object.keys(policyTopology).flatMap(id=>[['core'+id+'MHz',track(1000+Number(id)*300)],['core'+id+'Usage',track(20+Number(id))]]))}}};
const clusterBefore=JSON.stringify(clusterItem);
const paletteLayout=buildReportPresentation(clusterItem,'Game','Game','','',theme,qualityDefaults,393,1);
const frequency=paletteLayout.charts.find(c=>c.title==='CPU frequency (MHz)');
assert.deepEqual(frequency.legend.map(l=>l.color),['#ABE0F6','#C6AEFF','#91E5C3','#FF9CB7']);
assert.deepEqual(frequency.rendered.map(l=>l.color),frequency.legend.map(l=>l.color));
const paletteLight=buildReportPresentation(clusterItem,'Game','Game','','',light,qualityDefaults,393,1);
assert.deepEqual(paletteLight.charts.find(c=>c.title==='CPU frequency (MHz)').legend.map(l=>l.color),['#28627A','#6743A7','#00694F','#A32B54']);
assert.equal(JSON.stringify(clusterItem),clusterBefore);
assert.equal(paletteLayout.charts[1].rendered[0].base,1);
assert.equal(paletteLayout.charts[1].spikes,true);
hook.deregister();
console.log('PASS: report presentation fixture, shared summary, chart order, hidden series, theme, normalized plots, missing data and immutable source');

const {accentColor}=await import('../src/UIModel.ts');
for(const [layout,isLight] of [[paletteLayout,false],[paletteLight,true]]){
 for(const [i,accent] of ['Rose','Amber','Mint'].entries()){
  const circle=layout.summary.circles[i];
  assert.equal(circle.color,circle.value==='-'?layout.theme.muted:accentColor(accent,isLight));
  assert.equal(circle.valueColor,circle.color);
 }
 assert.ok(!layout.charts.find(c=>c.title==='CPU usage (%)').legend.some(l=>l.label==='Total'));
}

const {timeTicks}=await import('../src/ReportPresentation.ts');
for(const width of [130,200,300,500,800])for(const scale of [1,1.4,2]){
 const ticks=timeTicks(0,1200000,width,scale);
 assert.ok(ticks.length>=1);
 const sizes=ticks.map(t=>t.label.length*7*scale);
 for(let i=1;i<ticks.length;i++){
  const delta=(ticks[i].at-ticks[i-1].at)/1200000*width;
  assert.ok(delta+1e-6>=(i===1?sizes[i-1]:sizes[i-1]/2)+(i===ticks.length-1?sizes[i]:sizes[i]/2)+12);
 }
}
assert.ok(timeTicks(0,1200000,600).length>timeTicks(0,1200000,200).length);
assert.ok(layout.charts.find(c=>c.title==='Power (W)').legend.some(l=>l.label==='Battery draw'&&l.color===accentColor('Ice',false)));
assert.ok(layout.charts.find(c=>c.title==='Power (W)').legend.some(l=>l.label==='Charge level'&&l.color===accentColor('Mint',false)));
console.log('PASS: responsive time-label spacing and shared power colours');

assert.ok(layout.charts.every(c=>c.rendered.every(s=>s.range===false)));
assert.ok(layout.charts[1].spikes);
