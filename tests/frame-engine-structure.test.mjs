import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const app=read('src/App.tsx'),screen=read('src/FrameEngineScreen.tsx'),settings=read('native/FrameEngineSettings.kt'),engine=read('native/FrameEngineController.kt'),journal=read('native/FrameEngineJournal.kt'),service=read('native/FrameEngineMonitorService.kt'),bootstrap=read('scripts/bootstrap.sh'),wire=read('native/DaemonWire.kt'),server=read('native/QToolsDaemonMain.kt'),module=read('native/FrameEngineModule.kt');
assert.ok(app.includes('<Stack.Screen name="FrameEngine"')&&read('src/Screens.tsx').includes("nav.navigate('FrameEngine')"));
assert.ok(settings.includes('insert!!.invoke')&&settings.includes('"/system/bin/content","insert"'));
assert.ok(!settings.includes('"/system/bin/settings","put"')&&!settings.includes('"/system/bin/content","update"'));
assert.ok(engine.includes('now()+20000')&&engine.includes('stoppedEpoch')&&engine.includes('lastRequest'));
assert.ok(journal.includes('channel.tryLock()')&&journal.includes('AtomicFile')&&journal.includes('LinkOption.NOFOLLOW_LINKS'));
assert.ok(service.includes('FrameEngineRuntime.settled')&&service.includes('isKeyguardLocked')&&service.includes('heartbeat(previous,cfg.copy(enabled=false),false)'));
assert.ok(wire.includes('"frame.heartbeat"')&&server.includes('engine.heartbeat(a.getString("config"),a.getBoolean("interactive"))'));
assert.ok(bootstrap.includes('FrameEngineMonitorService')&&bootstrap.includes('FrameEngineBootReceiver'));
assert.ok(module.includes('ApplicationInfo.FLAG_SYSTEM')&&module.includes('Intent.CATEGORY_HOME'));
assert.ok(screen.includes('Last verified request (historical)')&&screen.includes('Actual generated frames'));
console.log('PASS: Frame Engine fixed INSERT path, scoped user app picker, provider lease, boot, durable recovery and historical request UI');


const toolsScreen=read('src/Screens.tsx');
const toolsTab=toolsScreen.slice(toolsScreen.indexOf('function Tools('),toolsScreen.indexOf('export function GamesPage'));
const cardsLine=toolsTab.split('\n').find(line=>line.includes('const cards='));
const groupsLine=toolsTab.split('\n').find(line=>line.includes('const groups='));
assert.ok(cardsLine&&groupsLine,'Tools registry missing');
const names=Array.from(cardsLine.matchAll(/\{name:'([^']+)',icon:/g),m=>m[1]);
const grouped=Array.from(groupsLine.matchAll(/names:\[([^\]]+)\]/g),m=>m[1]).flatMap(s=>Array.from(s.matchAll(/'([^']+)'/g),m=>m[1]));
assert.ok(names.includes('Frame Interpolation & Super Resolution'),'FI & SR card missing');
assert.equal(names.length,16,'Unexpected number of Tools entries');
assert.equal(names.filter(name=>name==='CoreSync').length,1,'CoreSync must be a single tool');
assert.ok(groupsLine.includes("names:['Force Refresh Rate','Game Mode Editor','Frame Interpolation & Super Resolution','CoreSync']"),'CoreSync must be in Gaming & performance');
assert.equal(names.filter(name=>name==='App Compiler').length,1,'App Compiler must be a single tool');
assert.equal(names.filter(name=>name==='System Tweaks').length,1,'System Tweaks must be a single tool');
assert.deepEqual(grouped.slice(-2),['System Tweaks','QSpoof'],'QSpoof must be the final tool beside System Tweaks');
assert.equal(names.filter(name=>name==='QSpoof').length,1);
assert.ok(cardsLine.includes("name:'QSpoof',icon:'gauge',subtitle:'Performance spoofing · Telegram'")&&cardsLine.includes("Linking.openURL('https://t.me/iqoo_neo10_channel/700')"));
assert.ok(!app.includes('name="QSpoof"')&&!cardsLine.includes("nav.navigate('QSpoof')"));

assert.ok(!names.includes('Games'),'Games must remain outside the Tools tab');
assert.ok(names.includes('APK Editor')&&names.includes('File Manager'),'Existing utilities must remain');
assert.equal(names.filter(name=>name==='Download Manager').length,1,'Download Manager must be a single tool');
assert.ok(app.includes('<Stack.Screen name="DownloadManager"')&&groupsLine.includes("'Download Manager'"),'Download Manager route and group must be registered');
assert.equal(new Set(names).size,names.length,'Duplicate tool card');
assert.equal(new Set(grouped).size,grouped.length,'Duplicate tool category entry');
assert.deepEqual([...grouped].sort(),[...names].sort(),'Tool cards must all appear exactly once in visible categories');
console.log('PASS: every Tools card is visible in exactly one category, including Frame Engine');

assert.ok(cardsLine.includes("name:'Frame Interpolation & Super Resolution',icon:'frameGraph',tag:'EXPERIMENTAL',subtitle:'Native graphics enhancements'"));
assert.ok(read('src/Design.tsx').includes("layers:'M12 3"));
assert.ok(app.includes('title:"Frame Interpolation & Super Resolution"'));
assert.ok(service.includes('QTools · Frame Interpolation & Super Resolution'));
assert.ok(!screen.includes('SolCube documented preset'));
assert.ok(toolsScreen.includes("id==='FrameEngine'?'FI & SR'"));
console.log('PASS: renamed graphics tool, graph icon, wrapping card title and compact shortcut');

for(const route of ['FrameProfile','FrameThermal','FrameDiagnostics'])assert.ok(app.includes('<Stack.Screen name="'+route+'"'));
assert.ok(screen.includes('native.edit(JSON.stringify(action))')&&screen.includes('Changes saved automatically'));
assert.ok(!screen.includes('Save profiles and preferences')&&screen.includes('Ported from SolCube with experimental presets')&&!screen.includes('SOLCUBE'));
assert.ok(screen.includes('Device presets')&&screen.includes('Experimental presets')&&screen.includes('Copy diagnostics'));
assert.ok(module.includes('FrameEngineRuntime.edit(react)')&&!module.includes('cfg.profiles.any{it.fg||it.sr}'));
assert.ok(read('native/FrameEngineEdit.kt').includes('old.copy(profiles=old.profiles.filterNot'));
console.log('PASS: separate profile, thermal and diagnostics routes, native partial autosave, live removal and hidden backend names');

assert.ok(screen.includes('setBusy(working.current)')&&screen.includes('active.current&&g===generation.current'));
assert.ok(screen.includes('Enabled · no active profiles'));

const policy=read('native/FrameEnginePolicy.kt'),cfg=read('native/FrameEngineConfig.kt'),edit=read('native/FrameEngineEdit.kt');
assert.ok(screen.includes('Apply custom preset')&&screen.includes('function parseCustom')&&screen.includes("op:'customPreset'"));
assert.ok(screen.includes('key={a.pkg} f={f} a={a}')&&screen.includes('Configured preset'));
assert.ok(screen.includes('MIN_FPS=10,MAX_FPS=144')&&policy.includes('MIN_FPS=10')&&policy.includes('MAX_FPS=144'));
assert.ok(cfg.includes('validProfileRatio(p.ratio,p.custom)')&&cfg.includes('.put("custom",p.custom)'));
assert.ok(edit.includes('validProfileRatio(r,custom)')&&edit.includes('FrameEngineConfig.fps(a,"source")'));
assert.ok(policy.includes('validProfileRatio(profile.ratio,profile.custom)')&&policy.includes('!validRatio(Ratio(src.toInt(),dst.toInt()))'));
assert.ok(journal.includes('FrameEnginePolicy.validJournalRequest(key,req)'));
console.log('PASS: custom preset editor, persisted mode, shared ratio validation and recovery');


// Frame Engine must not consume the FPS monitor's live state or stop after transient write failures.
const targetPolicy=read('native/FrameEngineTargetPolicy.kt'),runtime=read('native/FrameEngineRuntime.kt');
assert.ok(engine.includes('ForegroundParser::retainedLine')&&targetPolicy.includes('ForegroundParser.observation(input)'));
assert.ok(engine.includes('FrameEngineTargetPolicy.retainUnknown')&&targetPolicy.includes('GRACE_MS=5000L'));
assert.ok(engine.includes('identityAt(t.pkg,t.pid)!=t')&&engine.includes('stat.started'));
assert.ok(!engine.includes('failures>=3')&&engine.includes('hardConflict==next')&&engine.includes('FrameEngineTargetPolicy.retryDelay'));
assert.ok(service.includes('FOREGROUND_SERVICE_IMMEDIATE')&&service.includes('stopSelfResult(latestStartId)'));
assert.ok(runtime.includes('ensureFromApp')&&runtime.includes('try{startMonitor(c)}'));
console.log('PASS: independent target policy, bounded uncertainty, PID identity, retry and notification lifecycle');

assert.ok(screen.includes("Ported from SolCube with experimental presets")&&screen.includes("<Waiting f={f} attribution/>")&&screen.indexOf("<FramePortNote/>",screen.indexOf("export function FrameEnginePage"))<screen.indexOf("<Surface style={{gap:12}}>",screen.indexOf("export function FrameEnginePage")));
