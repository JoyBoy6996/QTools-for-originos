import assert from 'node:assert/strict';
import {appPrefs,selectApps,actionDenied,sizeText,valueText,unavailable,shellPrefs,rememberCommand,appendConsole,emptyConsole,utf8Length,potentiallyMutating,shellStatus} from '../src/ToolsModel.ts';
import {readFileSync} from 'node:fs';
import {createHash} from 'node:crypto';
const example=(pkg,risk,system=true,rest={})=>({pkg,label:pkg,risk,system,installed:true,enabled:true,launchable:false,...rest});
const rec=example('com.example.rec','Recommended'),critical=example('com.android.systemui','Critical'),unsafe=example('com.example.unsafe','Unsafe'),expert=example('com.example.expert','Expert'),unknown=example('com.example.unknown','Unknown'),user=example('com.example.user','Unclassified',false),removed=example('com.example.removed','Recommended',true,{installed:false,enabled:false}),off=example('com.example.off','Advanced',true,{enabled:false});
for(const row of [critical,unsafe,unknown])for(const action of ['disable','uninstall','clearData','forceStop'])assert.ok(actionDenied(row,action));
assert.equal(actionDenied(rec,'disable'),null);assert.equal(actionDenied(rec,'uninstall'),null);
assert.equal(actionDenied(user,'uninstall'),null);assert.equal(actionDenied(expert,'disable'),null);assert.ok(actionDenied(expert,'disable',true));assert.ok(actionDenied(expert,'uninstall'));
assert.equal(actionDenied(removed,'restore'),null);assert.equal(actionDenied(off,'enable'),null);assert.ok(actionDenied({...rec,neededBy:['com.example.dependent']},'disable'));
const rows=[rec,critical,unsafe,expert,unknown,user,removed,off];
assert.deepEqual(selectApps(rows,'Removed','All risks','','Name',false),[removed]);
assert.deepEqual(selectApps(rows,'User','All risks','','Name',false),[user]);
assert.deepEqual(selectApps(rows,'Disabled','All risks','','Name',false),[off]);
assert.deepEqual(selectApps(rows,'All','Critical','systemui','Name',false),[critical]);
assert.equal(selectApps([{...rec,apkBytes:null},{...user,apkBytes:0},{...off,apkBytes:12}],'All','All risks','','APK size',true).at(-1).pkg,rec.pkg);
assert.equal(sizeText(0),'0 MB');assert.equal(sizeText(null),unavailable);assert.equal(sizeText(NaN),unavailable);assert.equal(valueText(0),'0');
assert.equal(appPrefs({risk:'fake',sort:'bad'}).risk,'All risks');
assert.equal(shellPrefs({history:Array.from({length:400},(_,i)=>'cmd'+i)}).history.length,200);
assert.deepEqual(rememberCommand(['id','wm size'],'wm size'),['wm size','id']);
assert.equal(utf8Length('A√−1🌚'),12);
const old=appendConsole(emptyConsole,[{kind:'stdout',text:'a'},{kind:'stdout',text:'b'},{kind:'stderr',text:'err'}]);assert.equal(old.lines[0].text,'ab');assert.equal(old.bytes,5);
const bounded=appendConsole(old,[{kind:'stdout',text:'z'.repeat(20)}],8);assert.ok(bounded.bytes<=8&&bounded.truncated);assert.equal(old.bytes,5);
assert.ok(potentiallyMutating('pm uninstall com.example.test'));assert.ok(potentiallyMutating('settings put global example 1'));assert.ok(!potentiallyMutating('getprop ro.product.model'));
assert.equal(shellStatus({state:'finished',exit:0,durationMs:1200}),'Exit 0 · 1.20s');
const raw=readFileSync(new URL('../assets/uad/uad_lists.json',import.meta.url));
const hash=createHash('sha1').update('blob '+raw.length+'\0').update(raw).digest('hex');
assert.equal(hash,'20d344aacb4ce1eea89f31ecb24015afaa8d363c');
const db=JSON.parse(raw);assert.equal(Object.keys(db).length,5399);
assert.ok(Object.values(db).every(v=>['Recommended','Advanced','Expert','Unsafe'].includes(v.removal)&&Array.isArray(v.dependencies)&&Array.isArray(v.neededBy)));
console.log('PASS: package eligibility, filters, real upstream database integrity, missing values, command history and bounded console');

const {storageBreakdown}=await import('../src/ToolsModel.ts');
assert.deepEqual(storageBreakdown({appBytes:100,dataBytes:80,cacheBytes:20}),{app:100,data:60,cache:20,total:180});
assert.equal(storageBreakdown({appBytes:100,dataBytes:5,cacheBytes:20}),null);
assert.equal(storageBreakdown(undefined),null);


// RAM totals never mix RSS and PSS and never treat unavailable readings as zero.
const {ramGroups,ramBytes}=await import('../src/RamModel.ts');
const ramRow=(pid,extra={})=>({pid,uid:10123,name:'com.example',rssKiB:200,pssKiB:100,packageName:'com.example',label:'Example',system:false,...extra});
const ramRows=[ramRow(1),ramRow(2,{name:'com.example:remote',pssKiB:null,rssKiB:300}),ramRow(3,{name:'init',packageName:null,label:'init',system:true,pssKiB:null,rssKiB:null})];
assert.deepEqual(ramBytes(ramRows.slice(0,2)),{bytes:500*1024,metric:'RSS'});
assert.deepEqual(ramBytes([ramRows[0]]),{bytes:100*1024,metric:'PSS'});
assert.deepEqual(ramBytes([ramRows[2]]),{bytes:null,metric:null});
assert.equal(ramGroups([...ramRows,ramRows[0]],'All','')[0].rows.length,2);
assert.equal(ramGroups(ramRows,'Apps','2').length,1);
assert.equal(ramGroups(ramRows,'System','')[0].label,'init');
assert.equal(ramGroups(ramRows,'All','does not exist').length,0);
console.log('PASS: RAM grouping, PID search, filters, deduplication and memory metric fallbacks');

const large=appendConsole(emptyConsole,Array.from({length:1000},()=>({kind:'stdout',text:'x'.repeat(2048)})));assert.ok(large.bytes<=262144&&large.lines.length<=320&&large.truncated);

const {moveShellHistory,insertShellClipboard,searchConsole,library}=await import('../src/ToolsModel.ts');
assert.deepEqual(moveShellHistory(['id','uptime'],-1,1,'draft',''),{index:0,draft:'draft',command:'id'});
assert.deepEqual(moveShellHistory(['id','uptime'],0,-1,'id','draft'),{index:-1,draft:'draft',command:'draft'});
assert.equal(moveShellHistory([], -1,1,'draft','').command,'draft');
assert.equal(insertShellClipboard('abc','X',{start:1,end:2}),'aXc');
assert.equal(insertShellClipboard('abc','X',{start:3,end:3}),'abcX');
assert.equal(insertShellClipboard('a'.repeat(16384),'X',{start:0,end:0}),null);
assert.equal(insertShellClipboard('','a\0b',{start:0,end:0}),null);
const split=appendConsole(emptyConsole,[{kind:'stdout',text:'a'.repeat(2048)+'hel'},{kind:'stdout',text:'lo'},{kind:'stderr',text:'unrelated'}]);
assert.equal(searchConsole(split,'HELLO').length,2);
assert.equal(searchConsole(split,'unrelated').length,1);
assert.equal(searchConsole(split,'').length,3);
assert.equal(searchConsole(split,'not present').length,0);
for(const name of ['Battery','Storage','CPU','Memory','Thermal','Display','Network'])assert.ok(library[name].length);
console.log('PASS: draft recovery, bounded clipboard insert, cross-chunk search and read-only command categories');
