import assert from 'node:assert/strict';
import {readFileSync,readdirSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
for(const name of readdirSync(new URL('../native/',import.meta.url)).filter(n=>n.endsWith('.kt'))){
 const source=read('native/'+name);
 // CoreSync's cache intentionally invalidates on OTA, not device eligibility.
 if(name!=='CoreSyncShell.kt') assert.ok(!/(?:==|!=)\s*Build\.FINGERPRINT|Build\.FINGERPRINT\s*(?:==|!=)/.test(source),name+' has an exact build gate');
 assert.ok(!/\d{6,}:user\/release-keys/.test(source),name+' contains a pinned build');
}
const shell=read('native/CoreSyncShell.kt');
const session=shell.slice(shell.indexOf('private fun reconcile('),shell.indexOf('private fun start('));
assert.ok(session.includes('DeviceCompatibility.sameDevice')&&!session.includes('!=Build.FINGERPRINT'));
assert.ok(shell.includes('cache.optString("fingerprint")!=Build.FINGERPRINT')&&shell.includes('configKey()'));
for(const p of ['native/TweaksJournal.kt','native/RetiredTouchRecovery.kt']) assert.ok(read(p).includes('DeviceCompatibility.sameDevice')&&read(p).includes('getInt("user")'));
const bridge=read('native/TweaksModule.kt'),ui=read('src/SystemTweaksScreen.tsx'),archive=read('native/RecoveryArchive.kt');
assert.ok(bridge.includes('fun resetBackup')&&bridge.includes('store.archive()')&&bridge.includes('TweaksTransaction.recoverable'));
assert.ok(archive.indexOf('out.readFully().contentEquals(bytes)')<archive.indexOf('file.delete()'));
assert.ok(ui.includes('Reset recovery record?')&&ui.includes('native.resetBackup(id)'));
console.log('PASS: no pinned firmware gates, runtime validation, ownership checks, archive-before-reset and cache invalidation');
