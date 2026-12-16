import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const app=read('src/App.tsx'), screens=read('src/Screens.tsx'), history=read('src/HistoryScreen.tsx'),controller=read('src/Controller.ts');
const routes=['Root','Hardware','AppManager','AppDetails','AppHistory','ApkInstall','Shell','Games','Session','ReportDetails','Compare','Graph','Overlay','Appearance','Permissions','Diagnostics'];
for(const name of routes)assert.ok(app.includes('<Stack.Screen name="'+name+'"'),'Unregistered route '+name);
assert.ok(screens.includes("nav.navigate('Session',{id})"));
assert.ok(history.includes("navigation.navigate('Graph'"));
assert.ok(history.includes("navigation.navigate('Compare'"));
assert.ok(!history.includes('if (selected) return'));
assert.ok(screens.includes('pointerEvents={tab===t?'));
assert.ok(app.includes("animation:reduce?'none'"));
assert.ok(controller.includes("visible.current==='FPS'?500:1500"));
assert.ok(controller.includes("startSystemMonitoring()"));
assert.ok(controller.includes("controlRecording(minutes)"));
console.log('PASS: native route registration, independent session/graph/compare routes, retained root tabs and controller boundaries (static checks)');

const report=read('src/PerformanceReport.tsx'), charts=read('src/ReportCharts.tsx'), main=report.slice(report.indexOf('export function PerformanceReport'),report.indexOf('export function AdvancedReport'));
assert.ok(main.includes('reportSummary(item)'));
assert.ok(main.includes('primaryKinds.filter'));
assert.ok(main.includes('<FlatList'));
assert.ok(!main.includes('<Fold'));
assert.ok(main.includes('More metrics'));
assert.ok(charts.includes('Chart options'));
assert.ok(charts.includes('onMoveShouldSetResponder'));
assert.ok(history.includes("navigation.navigate('ReportDetails'"));
assert.ok(read('native/ReportExport.kt').includes('VisualReport.pdf(context,file,item)'));
assert.ok(read('native/ReportExport.kt').includes('VisualReport.png(context,file,item)'));
console.log('PASS: compact session layout, separate diagnostics route and visual export integration (static checks)');

const module=read('native/QToolsModule.kt'),local=read('native/LocalReports.kt');
assert.ok(screens.includes('label="CPU usage"'));
assert.ok(!screens.includes('<Meter label="Battery"'));
assert.ok(screens.includes('<RefreshControl'));
assert.ok(screens.includes('enabled&&running&&quality.keepAwake'));
assert.ok(module.includes('FLAG_KEEP_SCREEN_ON'));
assert.ok(module.includes('override fun onHostPause(){applyAwake(false)}'));
assert.ok(module.includes('ACTION_OPEN_DOCUMENT_TREE'));
assert.ok(local.includes('takePersistableUriPermission'));
assert.ok(local.includes('primary:QTools'));
assert.ok(!local.includes('MANAGE_EXTERNAL_STORAGE'));
assert.ok(module.includes('CompletionNotice.post(context,copy)'));
assert.ok(app.includes('consumeCompletedSession'));
assert.ok(main.includes('native.renameSession'));
assert.ok(main.includes('native.saveReportToDevice'));
assert.ok(charts.includes('rememberedHidden'));
assert.ok(history.includes('qtools.historyRenamed'));
console.log('PASS: dashboard refresh, CPU card, session rename, SAF export, completion navigation and chart persistence wiring (static checks)');

const design=read('src/Design.tsx');
for(const source of [screens,history,report])assert.ok(!source.includes('Alert.alert('),'Stock alert remains');
assert.ok(design.includes('function ThemedDialog'));
assert.ok(design.includes('function ThemedSwitch'));
assert.ok(design.includes('accessibilityRole="switch"'));
assert.ok(design.includes('backgroundColor:value?p.accent:p.raised'));
assert.ok(main.includes("showDialog('Session actions'"));
assert.ok(!main.includes("text:'More actions'"));
for(const action of ['Rename session','More metrics','Delete session'])assert.ok(main.includes("text:'"+action+"'"));
assert.ok(screens.includes("showDialog('Reset chart preferences?'"));
assert.ok(!screens.includes('GitHub · QTools-for-OriginOS'));
assert.ok(!screens.includes('<Switch '));
assert.ok(!report.includes('<Switch '));
console.log('PASS: shared themed dialogs and switches, flat session actions, chart reset confirmation and About cleanup');

const manager=read('src/AppManager.tsx'),shellScreen=read('src/ShellScreen.tsx'),toolModule=read('native/QToolsUtilities.kt'),policy=read('native/PackagePolicy.kt'),packageService=read('native/PackageService.kt'),shellService=read('native/ShellService.kt'),toolStorage=read('native/ToolStorage.kt'),installer=read('native/ToolInstaller.kt');
assert.ok(screens.includes("nav.navigate('AppManager')")&&screens.includes("nav.navigate('Shell')"));
assert.ok(packageService.includes('PackagePolicy.denied(action,risk,system'));
assert.ok(policy.includes('risk=="Critical"||risk=="Unsafe"'));
assert.ok(packageService.includes('Binder.getCallingUid()==context.applicationInfo.uid'));
assert.ok(packageService.includes('dependencies(pkg,all)'));
assert.ok(manager.includes('actionDenied(a,action,true)'));
assert.ok(manager.includes('tools.databaseUpdate()'));
assert.ok(toolStorage.includes('verify(doc)')&&toolStorage.includes('stillSame()'));
assert.ok(installer.includes('PackageInstaller.SessionParams.MODE_FULL_INSTALL'));
assert.ok(installer.includes('USER_ACTION_REQUIRED'));
assert.ok(shellService.includes('proc.waitFor(30,TimeUnit.SECONDS)'));
assert.ok(shellService.includes('drain(j,"stdout"')&&shellService.includes('drain(j,"stderr"'));
assert.ok(shellScreen.includes('const fixedFont=14'));
assert.ok(!shellScreen.includes('Shell preferences')&&!shellScreen.includes('setFontSize'));
assert.ok(toolModule.includes('packages=ToolsAccess')&&toolModule.includes('shell=ToolsAccess'));
assert.ok(toolModule.includes('releaseShellInternal()'));
assert.ok(read('native/QToolsPackage.kt').includes('QToolsUtilities(context)'));
assert.ok(read('scripts/bootstrap.sh').includes('assets/uad/'));
assert.ok(read('src/UIModel.ts').includes("'-'")&&read('native/VisualReport.kt').includes('"-"'));
console.log('PASS: advanced tool routes, native policy, verified APK backups, installer sessions, fixed shell limits and display-only missing values (static checks)');

const overlayView=read('native/FpsOverlayService.kt'),overlaySettings=read('native/OverlaySettings.kt');
assert.ok(!overlayView.includes('ACTION_LOCK')&&!overlayView.includes('FLAG_NOT_TOUCHABLE'));
assert.ok(!screens.includes('accessibilityLabel="Touch-through"'));
assert.ok(overlaySettings.includes('false,\n                false, false,'));
assert.ok(overlayView.includes('text(fps, baseW / 2f')&&overlayView.includes('text("● " + recTime, baseW / 2f'));
assert.ok(packageService.includes('queryStatsForPackage')&&toolModule.includes('ACTION_USAGE_ACCESS_SETTINGS'));
assert.ok(manager.includes('storageBreakdown(a.storage)')&&manager.includes('Allow Usage Access'));
console.log('PASS: simplified interactive overlay and storage fallback wiring (static checks)');

const networkScreen=read('src/NetworkLockScreen.tsx'),networkModule=read('native/NetworkLockModule.kt'),networkTransaction=read('native/NetworkLockTransaction.kt');
assert.ok(app.includes('<Stack.Screen name="NetworkLock"'));
assert.ok(screens.includes("nav.navigate('NetworkLock')")&&!networkScreen.includes('BETA')&&!app.includes('Network Lock · Beta'));
const networkTargets=read('native/NetworkLockTargets.kt');
assert.ok(networkModule.includes('RAT(NetworkLockTargets.NR)')&&networkModule.includes('BAND(NetworkLockTargets.BAND)')&&networkTargets.includes('NR="RATLockActivity"')&&networkTargets.includes('BAND="BandLockActivity"')&&!networkTargets.includes('BandLockExtActivity'));
assert.ok(networkModule.includes('noBackupFilesDir')&&networkModule.includes('active.compareAndSet(false,true)'));
assert.ok(networkTransaction.includes('finally {cleanup=recover(store)}'));
assert.ok(networkScreen.includes('Restore assistant?')&&networkScreen.includes("run('recover')")&&app.includes('checkNetworkRecovery'));
console.log('PASS: network lock route, fixed targets, serialized transaction and private recovery wiring');

const refresh=read('native/RmsController.kt'),refreshPolicy=read('native/RefreshRatePolicy.kt'),refreshUI=read('src/RefreshRateScreen.tsx'),refreshReceiver=read('native/RefreshRateReceiver.kt');
assert.ok(app.includes('<Stack.Screen name="RefreshRate"')&&screens.includes("nav.navigate('RefreshRate')"));
assert.ok(refresh.includes('TX_ACQUIRE_V2=31')&&refresh.includes('TX_RELEASE=24')&&refresh.includes('TX_GET=26')&&refresh.includes('IBinder.FLAG_ONEWAY'));
assert.ok(refresh.includes('noBackupFilesDir')&&!refresh.includes('ShizukuBinderWrapper'));
assert.ok(refreshPolicy.includes('boot:Boolean=false')&&refreshPolicy.includes('pending="reset"'));
assert.ok(refreshReceiver.includes('Intent.ACTION_BOOT_COMPLETED')&&read('scripts/bootstrap.sh').includes('android:name="com.qtools.RefreshRateReceiver" android:exported="false"'));
assert.ok(refreshUI.includes('Restore on reboot')&&refreshUI.includes('Reset to system default'));
console.log('PASS: refresh-rate route, direct RMS protocol, isolated recovery and opt-in boot wiring');

const gameMode=read('native/GameModeService.kt'),gameModeUI=read('src/GameModeScreen.tsx'),monster=read('src/MonsterModeScreen.tsx');
assert.ok(app.includes('<Stack.Screen name="GameMode"')&&app.includes('<Stack.Screen name="MonsterMode"'));
assert.ok(screens.includes("nav.navigate('GameMode')")&&screens.includes("nav.navigate('MonsterMode')"));
assert.ok(gameMode.includes('listOf("/system/bin/cmd","game")+args')&&!gameMode.includes('/system/bin/sh'));
assert.ok(gameModeUI.includes('FPS override cannot unlock higher in-game FPS.')&&gameModeUI.includes('Reset to default'));
assert.ok(monster.includes('Linking.openURL(MONSTER_URL)')&&monster.includes('clearInterval')&&!monster.includes('native.apply'));
console.log('PASS: game mode and isolated monster prank routes');

const floating=read('src/FloatingNav.tsx');
assert.ok(floating.includes("const tabs=['Home','Tools','FPS','Settings']")&&screens.includes("nav.navigate('About')")&&app.includes('<Stack.Screen name="About"'));
assert.ok(floating.includes('useNativeDriver:true')&&floating.includes('onPanResponderRelease')&&floating.includes('a.reduce'));
assert.ok(screens.includes('<FloatingNav selected={tab}')&&screens.includes('<QuickAccess nav={nav}')&&screens.includes('quickShortcuts(prefs.quickAccess)'));
assert.ok(screens.includes("tag:'BETA'")&&screens.includes("tag:'EXCLUSIVE'")&&!monster.includes('Open video again'));
assert.ok(screens.includes('https://t.me/iqoo_neo10_channel/1235')&&screens.includes("require('./assets/qtools_icon.webp')"));
assert.ok(module.includes('DashboardCpuPolicy.valid(processorSample')&&controller.includes('cpuLoading'));
assert.ok(gameMode.includes('GameModePolicy::validHelp')&&gameMode.includes('GameModePolicy.customMatches'));
console.log('PASS: About tab, tool tags, prank cleanup, dashboard CPU cache and Game Mode help/readback wiring');

const fpsPage=screens.slice(screens.indexOf('function FPS('),screens.indexOf('function Tools('));
assert.ok(fpsPage.includes('Tap the FPS overlay to record or stop recording.'));
assert.ok(!fpsPage.includes('q.record(')&&!fpsPage.includes('<Modal')&&fpsPage.includes('Stop monitoring'));
assert.ok(overlayView.includes('sendRecording(listOf(5,10,15,20)[option])')&&overlayView.includes('sendRecording(-1)'));
assert.ok(read('scripts/bootstrap.sh').includes('18.0.1 init')&&read('scripts/bootstrap.sh').includes('0.1.70-beta'));
console.log('PASS: overlay-only FPS recording UI and release version wiring');

const daemonWire=read('native/DaemonWire.kt'), daemonMain=read('native/QToolsDaemonMain.kt'), daemonClient=read('native/DaemonClient.kt');
assert.ok(app.includes('name="PrivilegeProvider"')&&screens.includes("nav.navigate('PrivilegeProvider')"));
assert.ok(daemonMain.includes('InetAddress.getByAddress(byteArrayOf(127,0,0,1))')&&daemonMain.includes('Process.myUid()!=2000'));
assert.ok(daemonClient.includes('Proxy.NO_PROXY')&&daemonClient.includes('DaemonWire.equal(proof')&&daemonClient.includes('DaemonWire.open(key,"response"'));
assert.ok(daemonMain.includes('DaemonWire.open(key,"request"')&&daemonMain.includes('SynchronousQueue<Runnable>()')&&!daemonMain.includes('LocalServerSocket'));
assert.ok(!daemonWire.includes('"exec"')&&!daemonWire.includes('"shell"'));
assert.ok(module.includes('remoteReady(remote)')&&module.includes('monitorConnectionStatus')&&module.includes('selectDaemon'));
assert.ok(read('scripts/bootstrap.sh').includes('com.qtools.QToolsDaemonMain'));
console.log('PASS: opt-in daemon route, loopback binding, authenticated operation allowlist and provider checks');

const activationService=read('native/DaemonActivationService.kt'), activationPolicy=read('native/DaemonActivationPolicy.kt'), providerUI=read('src/PrivilegeProviderScreen.tsx');
assert.ok(activationService.includes('Binder.getCallingUid()==context.applicationInfo.uid')&&activationService.includes('Process.myUid()==2000'));
assert.ok(activationService.includes('proc.outputStream.use')&&activationService.includes('key.fill(0)')&&!activationService.includes('sh","-c'));
assert.ok(activationPolicy.includes('"--key-stdin"')&&daemonMain.includes('FileDescriptor.`in`'));
assert.ok(module.includes('service.launch(key)')&&module.includes('DaemonProvider.selectActivated(context)')&&module.includes('activationAccess.disconnectAndWait()')&&module.includes('activationAccess.disconnect()'));
assert.ok(!module.includes('fun showDaemonKey')&&!providerUI.includes('showDaemonKey')&&!providerUI.includes('Clipboard'));
assert.ok(providerUI.includes('bridge.startDaemon()')&&providerUI.includes('Grant Shizuku permission'));
console.log('PASS: one-tap activation, fixed launcher, native credential pipe and themed controls');

assert.ok(daemonMain.includes('if(stopAfterReply)closeListener()')&&daemonMain.includes('Daemon busy; request was not executed'));
assert.ok(daemonWire.includes('AES/GCM/NoPadding')&&daemonWire.includes('server-proof')&&daemonWire.includes('VERSION=2'));
assert.ok(read('scripts/bootstrap.sh').includes('android.permission.INTERNET'));
console.log('PASS: protocol v2, encrypted loopback and stop ordering');

const packageProxy=read('native/DaemonPackageProxy.kt'), packageContext=read('native/DaemonPackageContext.kt'), dbUpload=read('native/DaemonDatabaseUpload.kt');
assert.ok(packageService.includes('PackagePolicy.denied(action,risk,system')&&packageService.includes('if(!standalone)check(Binder.getCallingUid()==context.applicationInfo.uid)'));
assert.ok(packageContext.includes('ctx.applicationInfo.uid==owner&&ctx.applicationInfo.sourceDir==apk'));
assert.ok(packageProxy.includes('package.chunk')&&packageProxy.includes('package.dbCommit')&&dbUpload.includes('out.size()==size'));
assert.ok(toolModule.includes('DaemonProvider.selected(context))daemonPackages()')&&toolModule.includes('DaemonProvider.endGame()'));
assert.ok(networkModule.includes('NetworkLockTransaction.launch(store')&&networkModule.includes('NetworkLockTransaction.recover(store)')&&networkModule.includes('call("network.grant")'));
assert.ok(manager.includes('daemon={daemon}')&&networkScreen.includes('status?.connected'));
assert.ok(!daemonWire.includes('"shell"')&&!daemonWire.includes('"exec"'));
console.log('PASS: typed package/network daemon integration and existing protection/recovery paths');

assert.ok(module.includes('private fun withMonitorStart')&&module.includes('DaemonProvider.beginGame()'));
assert.ok(daemonMain.includes('Expected NetworkState assistant is no longer selected')&&daemonMain.includes('packageContext.close()'));
assert.ok(packageService.includes('1048576L')&&packageProxy.includes('1048576'));
assert.ok(toolModule.includes('Daemon database differs from local state')&&toolModule.includes('Open QTools in the foreground to manage applications'));

const recoveryPolicy=read('native/DaemonRecoveryPolicy.kt'),recoveryEngine=read('native/DaemonRecovery.kt'),recoveryAidl=read('native/IDaemonActivationService.aidl');
assert.ok(recoveryAidl.includes('String stopAllDaemons() = 1;')&&activationService.includes('DaemonRecovery.stopAll()'));
assert.ok(recoveryPolicy.includes('processName==name')&&recoveryPolicy.includes('it=="2000"')&&recoveryPolicy.includes('app_process64'));
assert.ok(recoveryEngine.includes('actual==expected')&&recoveryEngine.includes('OsConstants.SIGTERM')&&recoveryEngine.includes('OsConstants.SIGKILL')&&recoveryEngine.includes('survivors.isEmpty()'));
assert.ok(module.includes('forceStopDaemons(consent:Boolean')&&module.includes('check(consent)')&&module.includes('service.stopAllDaemons()')&&module.includes('daemon_activation_v2'));
assert.ok(providerUI.includes('Recover Domain?')&&providerUI.includes('bridge.forceStopDaemons(true)')&&!daemonWire.includes('stopAllDaemons'));
console.log('PASS: explicit, Shizuku-only exact-process daemon recovery');

assert.ok(module.includes('fun selectedProviderStatus')&&controller.includes('refreshProviderStatus')&&gameModeUI.includes('uid={authorized?2000:undefined}')&&!gameModeUI.includes('uid={state?.uid}'));
assert.ok(shellScreen.includes("useToolVisible('Shell')")&&shellScreen.includes('shizukuOnly')&&shellScreen.includes('Shizuku disconnected'));
assert.ok(networkScreen.includes('title="NR Lock"')&&networkScreen.includes('title="Band Lock"')&&networkScreen.includes("onPress={()=>open('rat')}")&&networkScreen.includes("onPress={()=>open('band')}")&&networkScreen.includes("native.launch(target,true)"));
assert.ok(networkModule.includes('NetworkLockTargets.recoveryAllowed(temporary)')&&daemonMain.includes('NetworkLockTargets.launchAllowed(target)'));
const homeDashboard=screens.slice(screens.indexOf('function Home('),screens.indexOf('const LiveGraph='));
const rootDashboard=screens.slice(screens.indexOf('export function RootPage'));
assert.ok(homeDashboard.includes('title="Access Domain"')&&homeDashboard.indexOf('title="Access Domain"')<homeDashboard.indexOf('title="Hardware"'));
assert.ok(!homeDashboard.includes('Battery temp')&&!homeDashboard.includes('subtitle={privilege.')&&homeDashboard.includes("accessibilityLabel={'Access Domain, '+privilege.status}"));
assert.ok(homeDashboard.includes("onPress={()=>nav.navigate('PrivilegeProvider')}")&&!homeDashboard.includes('Privilege provider ·'));
assert.ok(rootDashboard.includes("providerReady?'Active':providerStatus==='Checking'?'Checking':'Inactive'")&&!rootDashboard.includes('Providers ›')&&!rootDashboard.includes('manage privilege providers'));
assert.ok(screens.includes('function useHomePrivilege()')&&screens.includes('providerStatus?.connected===true&&providerStatus?.authorized===true'));
assert.ok(overlayView.includes('p.alpha = 1f')&&overlayView.includes('OverlayPolicy.backgroundAlpha(style.opacity)')&&overlayView.includes('paint.alpha = 255')&&!overlayView.includes('config.opacity == 0'));
assert.ok(screens.includes('Background opacity')&&!screens.includes('opacity:preview.opacity/100'));
console.log('PASS: Alpha 6 provider status, direct OEM activities, recovery compatibility and background-only opacity');

assert.ok(controller.includes('providerPending.current=true')&&controller.includes('providerGeneration.current')&&controller.includes("['Home','GameMode','PrivilegeProvider'].includes(tab)"));
assert.ok(gameModeUI.includes('readyRef.current&&target.current')&&gameModeUI.includes('providerRef.current===startedProvider'));
assert.ok(shellScreen.includes('q.connection?.connected&&q.connection.authorized')&&shellScreen.includes('shizukuOnly'));
assert.ok(networkScreen.includes('Network changes may interrupt calls')&&networkScreen.includes("onPress:()=>void run(target)"));
assert.ok(providerUI.includes('shizukuStatus')&&providerUI.includes('void q.refreshProviderStatus()'));


const ramModule=read('native/RamMonitorModule.kt'),ramEngine=read('native/RamEngine.kt'),ramUI=read('src/RamMonitorScreen.tsx');
assert.ok(app.includes('name="RamMonitor"')&&screens.includes("nav.navigate('RamMonitor')"));
assert.ok(read('native/QToolsPackage.kt').includes('RamMonitorModule(context)'));
assert.ok(daemonWire.includes('"ram.processes","ram.boost"')&&daemonMain.includes('"ram.boost"->'));
assert.ok(ramEngine.includes('listOf("/system/bin/am","kill-all")')&&!ramEngine.includes('force-stop')&&!ramEngine.includes('trim-caches'));
assert.ok(ramModule.includes('check(consent)')&&ramModule.includes('foreground();idleMonitor()')&&ramModule.includes('DaemonProvider.beginGame()'));
assert.ok(ramUI.includes('memLoop.dispose()')&&ramUI.includes('procLoop.dispose()')&&ramUI.includes('native.quickBoost(true)'));
assert.ok(ramUI.includes('memLoop.setActive(state===\'active\')')&&ramUI.includes('procLoop.setActive(state===\'active\')'));
const visiblePollingSource=read('src/VisiblePolling.ts');
assert.ok(visiblePollingSource.includes('if(!next)clear()')&&visiblePollingSource.includes('function dispose(){closed=true;active=false;clear();}'));
console.log('PASS: eighth tool route, bounded native RAM operations and explicit Quick Boost');

assert.ok(ramUI.includes('confirming.current=true')&&ramUI.includes('||confirming.current)return')&&ramUI.includes('onPress={confirmBoost}'));


const apkEditor=read('native/ApkEditorModule.kt'),apkPolicy=read('native/ApkArchivePolicy.kt'),apkEngine=read('native/ApkEditorEngine.kt'),apkSigning=read('native/ApkSigningEngine.kt');
assert.ok(app.includes('name="ApkEditor"')&&screens.includes("nav.navigate('ApkEditor')")&&read('native/QToolsPackage.kt').includes('ApkEditorModule(context)'));
assert.ok(!apkEditor.includes('DaemonClient')&&!apkEditor.includes('Shizuku')&&!apkEngine.includes('ProcessBuilder'));
assert.ok(apkEditor.includes('DaemonFileTransfer.copy(react,')&&apkEditor.includes('importDaemonFile'));
const readOnlyFileTransfer=read('native/FileManagerModule.kt').split('internal object DaemonFileTransfer{')[1].split('class FileManagerModule')[0];
assert.ok(readOnlyFileTransfer.includes('client.call("file.stat"')&&readOnlyFileTransfer.includes('client.call("file.chunk"'));
assert.ok([...readOnlyFileTransfer.matchAll(/client\.call\("([^"]+)"/g)].every(m=>['file.stat','file.chunk'].includes(m[1])));
assert.ok(!readOnlyFileTransfer.includes('ProcessBuilder')&&!readOnlyFileTransfer.includes('Shizuku'));
assert.ok(apkPolicy.includes('Overlapping ZIP entries')&&apkPolicy.includes('Final APK alignment failed')&&apkSigning.includes('ApkVerifier.Builder'));
assert.ok(apkEditor.includes('signed.state')&&apkEditor.includes('workspace.original(d)')&&apkEditor.includes('cancelCheck()'));
console.log('PASS: APK Editor navigation, privilege isolation, archive policy and signing verification wiring');

const apkSet=read('native/ApkSetModule.kt'),apkSetEngine=read('native/ApkMergeEngine.kt');
assert.ok(app.includes('name="ApkSetEditor"')&&read('native/QToolsPackage.kt').includes('ApkSetModule(context)'));
assert.ok(!apkSet.includes('DaemonClient')&&apkSet.includes('DaemonFileTransfer.copy(react,')&&apkSet.includes('importDaemonArchive'));
assert.ok(apkSet.includes('ApkSetValidator.inspect')&&apkSet.includes('ApkSigningEngine.sign')&&apkSet.includes('ToolInstaller.install')&&apkSet.includes('ApkEditorGate.enter()'));
assert.ok(apkSetEngine.includes('result.merge(a,true)')&&apkSetEngine.includes('Merged executable contents do not match inputs'));
console.log('PASS: split editor route, shared gate, validation and installer wiring');

const recovery=read('native/MonitorRecovery.kt');
assert.ok(read('scripts/bootstrap.sh').includes('android:stopWithTask="false"'));
assert.ok(module.includes('QToolsRuntime.get(react)')&&module.includes('runtime.detach(react)')&&module.includes('recoverExisting')&&overlayView.includes('START_STICKY'));
assert.ok(!module.includes('try { stopSession(); historyStore.close() }')&&daemonMain.includes('monitorId=java.util.UUID.randomUUID()')&&recovery.includes('now-saved<=15000L'));
assert.ok(read('native/ApkRenameEngine.kt').includes('declaredAuthorities')&&read('native/ApkDexInspector.kt').includes('Duplicate executable class')&&apkSet.includes('analyzeMerge'));
console.log('PASS: persistent native monitoring and upgraded APK compatibility wiring');

const fileManagerUI=read('src/FileManagerScreen.tsx'),fileManagerBridge=read('native/FileManagerModule.kt'),fileManagerEngine=read('native/DaemonFiles.kt'),fileManagerPolicy=read('native/FileManagerPolicy.kt');
assert.ok(app.includes('name="FileManager"')&&screens.includes("nav.navigate('FileManager')")&&read('native/QToolsPackage.kt').includes('FileManagerModule(context)'));
assert.ok(fileManagerUI.includes("['Storage','HatchZip','Bookmarks','Transfer','Settings']")&&fileManagerUI.includes('quickAccess.map')&&fileManagerUI.includes('Open in APK Editor'));
assert.ok(fileManagerBridge.includes('DaemonClient(react)')&&!fileManagerBridge.includes('ToolsAccess')&&!fileManagerBridge.includes('Shizuku.')&&fileManagerEngine.includes('Executors.newSingleThreadExecutor()'));
assert.ok(daemonWire.includes('"file.list"')&&daemonMain.includes('synchronized(fileEngine){validate();fileEngine.dispatch')&&fileManagerPolicy.includes('Relative path segments are forbidden')&&fileManagerEngine.includes('Copy verification failed'));
console.log('PASS: tenth tool route, daemon-only operations, separate job worker and restricted filesystem scope');

// Detect duplicate glyph keys before the generated Android TypeScript check.
const glyphRegistry=read('src/Design.tsx').split('const paths:Record<string,string>={')[1].split('\n};')[0];
const glyphKeys=[...glyphRegistry.matchAll(/\b([A-Za-z][A-Za-z0-9_]*)\s*:\s*'[^']*'/g)].map(m=>m[1]);
assert.ok(glyphKeys.length>30&&new Set(glyphKeys).size===glyphKeys.length,'Duplicate or missing glyph registry keys');
for(const key of ['folder','file','image','archive','bookmark','transfer','search'])assert.ok(glyphKeys.includes(key),'Missing file manager glyph: '+key);

// Kotlin tests compile against Android's Java API surface, not the host JDK 17 API surface.
assert.ok(!/\bFiles\.(?:readString|writeString)\s*\(/.test(read('tests/DaemonFilesTest.kt')),'File Manager fixtures must use Android-compatible file APIs');

assert.ok(!fileManagerUI.includes('prefs.dual')&&!fileManagerUI.includes('categories.map(')&&!fileManagerUI.includes('title="Remove bookmark"'));
assert.ok(fileManagerUI.includes('HatchZipPanel')&&fileManagerUI.includes('Open in HatchZip'));
assert.ok(read('native/HatchZipWorker.kt').includes('ProcessBuilder(binary.absolutePath,state.absolutePath)')&&read('rust/qtools-hatch-worker.rs').includes('session::begin(&job,&paths,out.clone(),keep,None)'));

assert.ok(providerUI.includes('title="Recovery"')&&providerUI.includes('title="Reset"')&&providerUI.includes('bridge.rotateDaemonKey()'));
assert.ok(!providerUI.includes('title="UID"')&&!providerUI.includes('title="Authentication"')&&!networkScreen.includes('title="Secure settings"'));
assert.ok(screens.includes("const groups=[{name:'Monitoring'")&&screens.includes("matches=cards.filter")&&!screens.includes("name:'File Manager',icon:'folder',tag:'BETA'"));

const hatchPanelRefined=read('src/HatchZipPanel.tsx');
assert.ok(hatchPanelRefined.includes('Experimental')&&hatchPanelRefined.includes('chooseDestination')&&hatchPanelRefined.includes('autoPlan.current!==planKey'));
assert.ok(read('rust/qtools-hatch-worker.rs').includes('Storage does not enforce exclusive archive locks')&&read('scripts/patch-hatchzip-android.py').includes('qtools_ofd_lock'));

assert.ok(app.includes("consumeUpgradeNotice()")&&module.includes('noticed_app_version')&&app.includes('QTools updated'));
// Keep the worker result typed and preserve the native Boolean across the RN bridge.
assert.ok(module.includes('fun consumeUpgradeNotice(promise:Promise)=submitCheckpoint<Boolean>(promise)'));
assert.ok(module.includes('private fun <T : Any> submitCheckpoint(promise: Promise, action: () -> T)'));
assert.ok(module.includes('promise.resolve(action())')&&app.includes('(updated:boolean)'));

// Keep overlay controls on their own route and reserve space for the lifted dock.
assert.ok(fpsPage.includes("onPress={()=>nav.navigate('Overlay')}")&&!fpsPage.includes('<OverlayControls')&&!fpsPage.includes('overlayOpen'));
assert.ok(screens.includes("useVisible('Overlay')")&&screens.includes('<OverlayControls onDrag={setDragging}/>'));
assert.ok(screens.includes("card.tag==='BETA'?(p.light?'#B91C1C':'#EF5350')"));
assert.ok(floating.includes('DOCK_BOTTOM_GAP=20')&&floating.includes('bottom=DOCK_BOTTOM_GAP')&&floating.includes('DOCK_CONTENT_PADDING=122'));
assert.ok(history.includes('paddingBottom:docked?DOCK_CONTENT_PADDING:24')&&history.includes('paddingBottom:inset.bottom+(docked?DOCK_CONTENT_PADDING:28)'));
console.log('PASS: red beta labels, raised dock clearance, dedicated overlay customization');

assert.ok(fileManagerUI.includes('<FloatingDock items={tabs}')&&fileManagerUI.includes('bottom={insets.bottom+DOCK_BOTTOM_GAP}'));
assert.ok(fileManagerUI.includes('directoryParent(currentPath)')&&fileManagerUI.includes('breadcrumbs(currentPath)')&&fileManagerUI.includes('Go to parent folder'));
assert.ok(!fileManagerUI.includes('>Quick access<')&&!fileManagerUI.includes('>Parent folder<')&&!fileManagerUI.includes('title="HatchZip" onPress={()=>setTab'));
assert.ok(fileManagerUI.includes("style:'destructive',onPress:()=>queue('delete'")&&fileManagerUI.includes("{consent:true}")&&fileManagerUI.includes("'file-menu'"));
assert.ok(fileManagerUI.includes('if(!needsPolling)return')&&fileManagerUI.includes('jobs.some(activeJob)||pendingInstall')&&fileManagerUI.includes('loop.dispose()'));
assert.ok(fileManagerUI.includes('installerMessage(install.message)')&&fileManagerUI.includes('View error details'));
assert.ok(design.includes("request.layout==='file-menu'")&&design.includes('quick.map')&&design.includes('!fileMenu?<Glyph name="next"'));
console.log('PASS: File Manager dock, breadcrumbs, compact menu, mandatory delete consent, activity-scoped job polling and installer details');

assert.ok(fileManagerUI.includes('await pollTask.current')&&!fileManagerUI.includes('poll.current=true'));
// Directory changes must not change sticky-header indices or issue native scroll commands during layout.
assert.ok(fileManagerUI.includes('{directoryToolbar}<FlatList')&&!fileManagerUI.includes('stickyHeaderIndices=')&&!fileManagerUI.includes('scrollToEnd('));
assert.ok(fileManagerUI.includes("key={(prefs.grid?'grid':'list')+':'+currentPath}")&&fileManagerUI.includes('if(r.kind===\'folder\'){browse(r.path);return;}'));
console.log('PASS: directory toolbar stays outside the list and each directory has a fresh list identity');

const wirelessService=read('native/WirelessAdbPairingService.kt'),wirelessTransport=read('native/WirelessAdbTransport.kt'),wirelessCredentials=read('native/WirelessAdbCredentials.kt'),wirelessLauncher=read('native/QToolsAdbLauncher.kt'),wirelessPolicy=read('native/WirelessAdbPolicy.kt');
assert.ok(providerUI.indexOf('title="QTools Domain"')<providerUI.indexOf('title="Wireless ADB"')&&providerUI.indexOf('title="Wireless ADB"')<providerUI.indexOf('title="Shizuku"'));
assert.ok(providerUI.includes("await wireless.beginPairing()")&&providerUI.includes('openedStep.current===1||openedStep.current===3')&&providerUI.includes('bridge.startWirelessDaemon(true)'));
assert.ok(wirelessService.includes('RemoteInput.Builder(CODE)')&&wirelessService.includes('SERVICE_TYPE_TLS_PAIRING')&&wirelessService.includes('START_NOT_STICKY')&&wirelessService.includes('stopForeground(STOP_FOREGROUND_REMOVE)'));
assert.ok(wirelessService.includes('WirelessAdbTransport.exclusive')&&wirelessService.includes('client.start()')&&wirelessService.indexOf('client.start()')<wirelessService.indexOf('WirelessAdbCredentials.save(this,identity)'));
assert.ok(wirelessTransport.includes('WirelessAdbPolicy.LOOPBACK')&&wirelessTransport.includes('SERVICE_TYPE_TLS_CONNECT')&&wirelessTransport.includes('uid=="2000"'));
assert.ok(wirelessCredentials.includes('AndroidKeyStore')&&wirelessCredentials.includes('AES/GCM/NoPadding')&&wirelessCredentials.includes('noBackupFilesDir'));
assert.ok(wirelessLauncher.includes('readFully(key)')&&wirelessLauncher.includes('child.outputStream.use')&&wirelessLauncher.includes('DaemonRecovery.stopAll()'));
assert.ok(module.includes('WirelessAdbTransport.connected(context)')&&module.includes('cleanupComplete')&&module.includes('val verified=awaitDaemon()'));
assert.ok(wirelessPolicy.includes('const val LOOPBACK="127.0.0.1"')&&wirelessPolicy.includes('require(mode in setOf("--launch","--recover","--cleanup"))'));
assert.ok(read('scripts/bootstrap.sh').includes('com.qtools.WirelessAdbPairingService" android:exported="false"')&&read('scripts/prepare-wireless-adb.sh').includes('c849886ebc6d48e7b46d967e78a6bb65c90c3b74'));
console.log('PASS: Wireless ADB guided setup, notification pairing, local-only transport, encrypted identity, fixed launch/recovery and Shizuku fallback');

const wirelessModule=read('native/WirelessAdbModule.kt'),wirelessSettings=read('native/WirelessAdbSettings.kt');
assert.ok(wirelessModule.includes('WirelessAdbSettings.candidates(react,step)')&&wirelessModule.includes('Toast.makeText'));
assert.ok(wirelessSettings.includes('DevelopmentSettingsDisabled')&&wirelessSettings.includes('ACTION_DEVICE_INFO_SETTINGS')&&wirelessSettings.includes('QS_TILE_PREFERENCES')&&wirelessSettings.includes('FLAG_SYSTEM'));
assert.ok(wirelessService.includes('WirelessAdbSettings.notificationIntent(c,step)'));
assert.ok(providerUI.includes('onShow={()=>setModalShown(true)}')&&providerUI.includes('if(!adb.developer)void openStep(1)')&&providerUI.includes('openedStep.current===1||openedStep.current===3'));
assert.ok(!providerUI.includes('title="1. Enable Developer Options" subtitle=')&&!providerUI.includes('title="2. Enable Wireless Debugging" subtitle='));
console.log('PASS: two-step modal first, system Settings routing, Device Info fallback, Toast instructions and foreground transition');

assert.ok(!providerUI.includes('manualPort')&&!providerUI.includes('Manual connection port')&&!providerUI.includes('portValue()'));
assert.ok(!wirelessPolicy.includes('manual:Int')&&!wirelessService.includes('Enter port + code')&&wirelessService.includes('phase=="code"&&WirelessAdbPolicy.validPort(port)'));
assert.ok(wirelessTransport.includes('platformPort()==port')&&wirelessTransport.includes('verifiedConnection(c,identity).use')&&wirelessTransport.includes('WirelessAdbPolicy.connectionPort(port)'));
console.log('PASS: code-only pairing, bounded rediscovery, verified automatic connection, no manual port input');
