import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const boot=read('scripts/bootstrap.sh'),ipc=read('native/QpeProcess.kt'),frame=read('native/FrameEngineRuntime.kt'),client=read('native/DaemonClient.kt');
assert.match(boot,/FrameEngineMonitorService" android:process=":engine"/);
assert.match(boot,/FrameEngineBootReceiver" android:process=":engine"/);
assert.match(boot,/QpeStateProvider"[\s\S]*?android:process=":engine" android:exported="false"/);
assert.match(boot,/p\.write_text\(s\.replace\(closing_tag,[^\n]*\bframe_service\b/);
assert.ok(boot.includes('if (QpeProcess.isEngine(this)) return'));
assert.ok(boot.includes('enableMultiProcessSupport(QpeProcess.isEngine(this))'));
assert.ok(boot.includes('requestBinderForNonProviderProcess(this)'));
assert.ok(ipc.includes('Binder.getCallingUid()==Process.myUid()'));
assert.ok(frame.includes('compareAndSave')&&frame.includes('Configuration changed; refresh and retry'));
assert.ok(client.includes('QpeProcess.call(c,"provider.get")')&&client.includes('QpeProcess.call(c,"provider.set"'));
assert.ok(read('native/FrameEngineController.kt').includes('now()+20000'),'Do not remove shell lease');
console.log('PASS: private engine process, provider ownership, graphics lease and manifest wiring');

const batteryModule=read('native/BatteryMonitorModule.kt'),batteryRpc=read('native/QpeBatteryRpc.kt');
assert.match(boot,/BatteryMonitorService" android:process=":engine"/);
assert.ok(!batteryModule.includes('BatteryEngine.get(')&&batteryRpc.includes('BatteryEngine.get(c)'));
assert.ok(batteryRpc.includes('engine.post{task.run()}')&&batteryRpc.includes('task.cancel(false)'));
assert.ok(ipc.includes('ParcelFileDescriptor.MODE_READ_ONLY')&&ipc.includes('file.delete()'));
for(const op of ['snapshot','visible','configure','history','refreshSessionUsage','estimates','health','period','clear','backup','restore','export'])assert.ok(batteryRpc.includes('"battery.'+op+'"'));
console.log('PASS: one battery engine owner, existing public API and history operations bridged');

const monitor=read('native/QToolsModule.kt'),monitorRpc=read('native/QpeMonitorRpc.kt');
assert.match(boot,/FpsOverlayService"[\s\S]*?android:process=":engine"/);
assert.ok(monitor.includes('rpc("monitorSnapshot",promise)')&&monitor.includes('rpc("controlRecording",promise'));
assert.ok(monitor.includes('check(QpeProcess.isEngine(context));HistoryStore(context)'));
assert.ok(monitor.includes('QpeMonitorRpc.client(context,"historyDetail"'));
assert.ok(monitorRpc.includes('QpeUiProof.verify')&&monitorRpc.includes('future.get(120,TimeUnit.SECONDS)'));
assert.ok(client.includes('file.channel.tryLock()')&&client.includes('gateLock?.release()'));
assert.ok(monitor.includes('historyStore.saveRecording(copy, status,pages)'));
assert.ok(monitor.indexOf('historyStore.saveRecording(copy, status,pages)')<monitor.indexOf('acknowledgeRecordingDetail(id,copy.getInt("detailStoredThrough"))'));
assert.ok(read('native/QToolsDaemonMain.kt').includes('15,TimeUnit.SECONDS'),'Retain daemon FPS lease until an independent persistent owner is validated');
console.log('PASS: independent overlay and recording owner, bounded native IPC, cross-process privilege gate, persistence ordering');

assert.ok(monitor.includes('controlWorker=lane(1,8)')&&monitor.includes('readWorker=lane(2,8)'));
assert.ok(monitorRpc.includes('QpeProcess.readValue(reply)')&&!monitorRpc.includes('JSONObject().put("value",result'));
assert.ok(read('native/RamMonitorModule.kt').includes('QpeProcess.call(react,"monitor.active")'));
assert.ok(read('native/BatteryEngine.kt').includes('Battery engine must run in the native process'));
assert.ok(read('src/Screens.tsx').includes('Engine PSS (MiB)'));
console.log('PASS: bounded read/control lanes, direct typed response, cross-process RAM guard and resource diagnostics');

// Catch omitted bridge operations during future migrations.
const dispatched=[...monitor.matchAll(/rpc\("([^"]+)",promise/g)].map(m=>m[1]);
assert.ok(dispatched.length>=30,'Unexpectedly small bridge surface');
assert.equal(new Set(dispatched).size,dispatched.length,'Duplicate bridge operation');
for(const method of dispatched)assert.ok(monitorRpc.includes('"'+method+'"->'),'Missing engine dispatch: '+method);
assert.ok(!/\bPromise\b/.test(monitor.slice(monitor.indexOf('internal class QToolsRuntime'))),'Engine must not require React promises');
assert.ok(monitor.includes('uiAvailable=false;controlWorker.shutdownNow()'));
assert.ok(boot.includes('android:authorities="${applicationId}.qpe" android:process=":engine" android:exported="false"'));
console.log('PASS: complete native bridge dispatch coverage and same-UID private manifest');
