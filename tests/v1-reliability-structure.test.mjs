import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const server=read('native/QToolsDaemonMain.kt'), client=read('native/DaemonClient.kt');
const gate=read('native/DaemonExclusiveWork.kt');
const bulk=server.slice(server.indexOf('}else if(op.startsWith("package.")'),server.indexOf('}else if(op=="hardware"'));
assert.ok(bulk.includes('exclusive({validate();renewExpiry()})'));
for(const op of ['package.','game.','ram.boost','network.'])assert.ok(bulk.includes(op));
assert.ok(gate.includes('try{return action()}finally{synchronized(lock){active=false}}'));
assert.ok(server.includes('Semaphore(8)')&&server.includes('ThreadPoolExecutor(0,16,'));
assert.ok(server.includes('if(bulkAcquired)bulkSlots.release()'));
assert.ok(server.includes('!exclusiveWork.busy()&&!fileBusy')&&server.includes('!monitoring&&!exclusiveWork.busy()'));
assert.ok(client.includes('"frame.heartbeat"->framePool')&&client.includes(')toolPool else pool'));
console.log('PASS: Domain slow-work admission, separate client heartbeat and bounded sockets');

const transformed=read('native/PackagePolicy.kt').replaceAll('com.qtools.originos','com.qtools');
assert.ok(transformed.includes('"com.qtools"+".originos"'));
assert.ok(read('native/AppCompilerEngine.kt').includes('require(!PackagePolicy.inherentlyProtected(pkg))'));
console.log('PASS: generated package self-protection and shared compiler guard');

const settings=read('native/FrameEngineSettings.kt'), journal=read('native/FrameEngineJournal.kt'), monitor=read('native/FrameEngineMonitorService.kt');
assert.ok(settings.includes('if(!retry.ready())return false')&&settings.includes('retry.failed()')&&settings.includes('retry.connected()'));
assert.ok(!settings.includes('attempted'));
assert.ok(journal.includes('DaemonContinuity.installed().uid')&&journal.includes('FrameEngineJournalOwner.accepts'));
assert.ok(journal.includes('channel.tryLock()')&&journal.includes('FrameEnginePolicy.validJournalRequest(key,req)'));
assert.ok(monitor.includes('stopRequested.getAndSet(false)')&&monitor.includes('stopRequested.set(true);throw e'));
assert.ok(monitor.includes('while(!destroyed&&wakeups.consume())tick()')&&monitor.includes('wakeups.pending())enqueueKick()'));
console.log('PASS: Binder retry, validated journal migration, event drain and atomic stop');

const gpu=read('native/HardwareProbe.kt'), tweaks=read('native/TweaksService.kt');
assert.ok(gpu.includes('listOf("0","0")')&&gpu.includes('sampledAt-it.at in 0L..3000L')&&gpu.includes('r.times.put("gpuUsage",held.at)'));
assert.ok(tweaks.includes('original.replace(":","\\\\:")'));
console.log('PASS: bounded GPU sample and escaped retired settings restoration');
