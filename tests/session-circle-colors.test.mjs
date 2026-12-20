import assert from 'node:assert/strict';
import {registerHooks} from 'node:module';
registerHooks({resolve(specifier,context,nextResolve){
 if(context.parentURL?.endsWith('/src/ReportModel.ts')&&specifier==='./UIModel')return nextResolve(specifier+'.ts',context);
 return nextResolve(specifier,context);
}});
const {summaryCircleColors,summaryStatusColor}=await import('../src/ReportModel.ts');
const {accentColor}=await import('../src/UIModel.ts');
for(const [label,accent] of [['Avg FPS','Rose'],['5% Low','Amber'],['Jitter','Mint']]){
 for(const light of [false,true])for(const status of ['green','orange','red','neutral']){
  const color=accentColor(accent,light);
  assert.deepEqual(summaryCircleColors({label,value:'69',unit:'FPS',status},light,'#999999'),{ring:color,value:color});
  assert.deepEqual(summaryCircleColors({label,value:'-',unit:'FPS',status},light,'#999999'),{ring:'#999999',value:'#999999'});
 }
}
assert.equal(summaryStatusColor('green',false,'#999999'),'#B2D780');
console.log('PASS: metric-specific shared accents, light/dark colours, missing values and unchanged status headings');
