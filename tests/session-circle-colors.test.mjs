import assert from 'node:assert/strict';
import {summaryCircleColors,summaryStatusColor} from '../src/ReportModel.ts';
for(const [status,ring] of [['green','#c9ff5e'],['orange','#ffda73'],['red','#f56969']]){
 assert.deepEqual(summaryCircleColors(status,false,'#999999'),{ring,value:ring});
 assert.equal(summaryCircleColors(status,true,'#999999').ring,ring);
 assert.notEqual(summaryCircleColors(status,true,'#999999').value,ring);
}
assert.deepEqual(summaryCircleColors('neutral',false,'#999999'),{ring:'#999999',value:'#999999'});
assert.equal(summaryStatusColor('green',false,'#999999'),'#B2D780');
console.log('PASS: exact requested circle rings in all themes, contrasting light text, neutral and unchanged headings');
