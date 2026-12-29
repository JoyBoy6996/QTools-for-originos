import assert from 'node:assert/strict';
import {bridgeRows,filterBridgeRows} from '../src/AppBridgeUiModel.ts';
const apps=[
 {packageName:'com.gama',label:'GAMA',state:'candidate'},
 {packageName:'com.probe',label:'QProbe',state:'candidate'},
 {packageName:'com.unsupported',label:'Unsupported',state:'invalid_provider'},
 {packageName:'com.available',label:'Available',state:'candidate'}
];
const sessions=[
 {packageName:'com.gama',id:'pid1',grantId:'grant-gama',pid:1,state:'allowed',authorized:true},
 {packageName:'com.gama',id:'pid2',grantId:'grant-gama',pid:2,state:'allowed',authorized:true},
 {packageName:'com.probe',id:'grant-probe',state:'authorized_disconnected',authorized:true,delivering:true},
 {packageName:'com.hidden',id:'grant-hidden',state:'authorized_disconnected',authorized:true}
];
const rows=bridgeRows(apps,sessions);
assert.equal(rows.length,5);
assert.equal(rows.filter(x=>x.authorized).length,3);
assert.equal(rows[0].grantId,'grant-gama');
assert.equal(rows[0].connected,true);
assert.equal(rows[1].connected,false);
assert.equal(rows[1].connecting,true);
assert.deepEqual(filterBridgeRows(rows,'Authorized','').map(x=>x.packageName),['com.gama','com.probe','com.hidden']);
assert.deepEqual(filterBridgeRows(rows,'Available','').map(x=>x.packageName),['com.available']);
assert.equal(filterBridgeRows(rows,'All apps',' GAMa ').length,1);
assert.equal(filterBridgeRows(rows,'All apps','com.probe').length,1);
assert.equal(filterBridgeRows(rows,'Authorized','available').length,0);
assert.equal(bridgeRows(apps,[]).filter(x=>x.authorized).length,0);
assert.equal(bridgeRows(apps,[{packageName:'com.gama',state:'revoked',authorized:false}])[0].authorized,false);
assert.equal(bridgeRows(apps,[{packageName:'com.gama',state:'allowed',authorized:false}])[0].authorized,false);
console.log('Bridge app grouping, grant identity, search, filter, disconnect and revoke model: passed');
