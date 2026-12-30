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
assert.ok(screens.includes('pointerEvents={tab===t&&pager.interactive?'));
assert.ok(app.includes("animation:reduce?'none'"));
assert.ok(controller.includes("visible.current==='FPS'?500:1500"));
assert.ok(controller.includes("startSystemMonitoring()"));
assert.ok(controller.includes("controlRecording(minutes)"));
console.log('PASS: native route registration, independent session/graph/compare routes, retained root tabs and controller boundaries (static checks)');

const report=read('src/PerformanceReport.tsx'), charts=read('src/ReportCharts.tsx'), main=report.slice(report.indexOf('export function PerformanceReport'),report.indexOf('export function AdvancedReport'));
const summary=read('src/SessionSummary.tsx'),model=read('src/ReportModel.ts'),visual=read('native/VisualReport.kt');
assert.ok(report.includes("import {SessionSummary} from './SessionSummary'"));
assert.ok(main.includes('<SessionSummary item={item}'));
assert.ok(summary.includes('sessionSummary(item)')&&model.includes('export function sessionSummary'));
assert.ok(summary.includes('title="PERFORMANCE"')&&summary.includes('title="THERMAL & POWER"'));
assert.ok(summary.includes('summary.circles.map')&&summary.includes('<SummaryCircle')&&summary.includes('fontScale<=1.15'));
assert.ok(summary.includes("flexDirection:wide?'row':'column'")&&summary.includes('available>=318'));
assert.ok(summary.includes('summaryCircleColors(metric,p.light,p.muted)')&&read('src/ReportPresentation.ts').includes('FPS inferred cap'));
assert.ok(!summary.includes('heroWide')&&!summary.includes('summary.average+'));
assert.ok(visual.split('val blocks=blocks(context,Data(item),false)').length===3);
assert.ok(visual.includes('y+=b.height+12')&&visual.includes('private fun drawReport'));
assert.ok(main.includes('primaryKinds.filter'));
assert.ok(main.includes('<FlatList'));
assert.ok(main.includes('ListHeaderComponentStyle={{marginBottom:chartKinds.length?12:0}}'));
assert.ok(main.includes('ItemSeparatorComponent={()=> <View style={{height:12}}/>}')&&main.includes('ListFooterComponent={<Surface style={{marginTop:12,padding:12}}>'));
assert.ok(!main.includes('<Fold'));
assert.ok(main.includes('More metrics'));
assert.ok(!charts.includes('Chart options')&&charts.includes('Reset zoom')&&charts.includes('tall&&'));
assert.ok(charts.includes('onMoveShouldSetResponder'));
assert.ok(history.includes("navigation.navigate('ReportDetails'"));
assert.ok(read('native/ReportExport.kt').includes('VisualReport.pdf(context,file,item)'));
assert.ok(read('native/ReportExport.kt').includes('VisualReport.png(context,file,item)'));
console.log('PASS: compact session layout, separate diagnostics route and visual export integration (static checks)');

const module=read('native/QToolsModule.kt'),local=read('native/LocalReports.kt');
assert.ok(screens.includes('label="PROCESSOR"')&&screens.includes('subtitle="Total utilisation"'));
assert.ok(screens.includes('label="BATTERY"')&&screens.includes('color={p.good}')&&!screens.includes('<Meter '));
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
assert.ok(!screens.includes("<Section>Reports</Section>")&&!screens.includes("Reset chart preferences"));
assert.ok(!screens.includes("Legal &amp; information")&&!screens.includes("Third-party notices"));
assert.ok(!screens.includes('GitHub · QTools-for-OriginOS'));
assert.ok(!screens.includes('<Switch '));
assert.ok(!report.includes('<Switch '));
console.log('PASS: shared themed dialogs and switches, flat session actions, Reports and About cleanup');

const manager=read('src/AppManager.tsx'),shellScreen=read('src/ShellScreen.tsx'),toolModule=read('native/QToolsUtilities.kt'),policy=read('native/PackagePolicy.kt'),packageService=read('native/PackageService.kt'),shellEngine=read('native/ShellEngine.kt'),toolStorage=read('native/ToolStorage.kt'),installer=read('native/ToolInstaller.kt');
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
assert.ok(shellEngine.includes('proc.waitFor(30,TimeUnit.SECONDS)'));
assert.ok(shellEngine.includes('drain(j,"stdout"')&&shellEngine.includes('drain(j,"stderr"'));
assert.ok(shellScreen.includes('const fixedFont=14'));
assert.ok(!shellScreen.includes('Shell preferences')&&!shellScreen.includes('setFontSize'));
assert.ok(toolModule.includes('packages=ToolsAccess')&&toolModule.includes('domainShell("shell.start"'));
assert.ok(!toolModule.includes('releaseShellInternal()')&&toolModule.includes('domainShell("shell.ack"'));
assert.ok(read('native/QToolsPackage.kt').includes('QToolsUtilities(context)'));
assert.ok(read('scripts/bootstrap.sh').includes('assets/uad/'));
assert.ok(read('src/UIModel.ts').includes("'-'")&&read('native/VisualReport.kt').includes('"-"'));
console.log('PASS: advanced tool routes, native policy, verified APK backups, installer sessions, fixed shell limits and display-only missing values (static checks)');

const overlayView=read('native/FpsOverlayService.kt'),overlaySettings=read('native/OverlaySettings.kt');
assert.ok(!overlayView.includes('ACTION_LOCK')&&!overlayView.includes('FLAG_NOT_TOUCHABLE'));
assert.ok(!screens.includes('accessibilityLabel="Touch-through"'));
assert.ok(overlaySettings.includes('false,\n                false, false,'));
assert.ok(overlayView.includes('HudPolicy.rows(style.metrics,style.layout,secondary,available,::slot)')&&overlayView.includes('OverlayPolicy.backgroundColor(style.opacity, recording&&!menu)')&&!overlayView.includes('recTime'));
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
const pager=read('src/TabPager.tsx'),swipe=read('src/TabSwipeModel.ts');
assert.ok(pager.includes('useNativeDriver:true')&&floating.includes('onPanResponderRelease')&&pager.includes('latest.current.reduce'));
assert.ok(screens.includes('<FloatingNav selected={tab}')&&screens.includes('<QuickAccess nav={nav}')&&screens.includes('quickShortcuts(prefs.quickAccess)'));
assert.ok(screens.includes('position={pager.position} gesture={pager.dock}')&&floating.includes('Animated.multiply(position,cell)')&&pager.includes('position.interpolate(pageTranslation(index,width,presentation))'));
assert.equal((pager.match(/Animated\.timing\(/g)||[]).length,1);
assert.ok(floating.includes('Animated.timing(progress,')&&floating.includes('useNativeDriver:true')&&!floating.includes('Animated.timing(position,')&&pager.includes('duration:TAB_SLIDE_MS,easing:Easing.out(Easing.cubic)')&&swipe.includes('TAB_SLIDE_MS=280'));
assert.ok(pager.includes("phase.current.kind==='idle'")&&pager.includes("drag.source!==source")&&pager.includes('serial.current!==id')&&pager.includes('if(finished)complete(target);else reset()'));
assert.ok(pager.includes('if(!focused)reset()')&&pager.includes("if(s!=='active')reset()")&&pager.includes("widthRef.current>0&&phase.current.kind!=='idle'"));
assert.ok(pager.includes('swipeInside(touch.current.x,latest.current.windowWidth)')&&pager.includes("intent==='vertical'")&&pager.includes('g.numberActiveTouches!==1')&&pager.includes("finish('page',0,0,true)")&&pager.includes("dragTab(committed.current,g.dx,widthRef.current,count,'page')!==committed.current"));
assert.ok(floating.includes('blocked.current')&&floating.includes('gesture.finish(0,0,true)'));
assert.ok(screens.includes('<TabSwipeGuard><View')&&screens.includes('<TabSwipeGuard><ThemedSwitch')&&screens.includes('<TabSwipeGuardContext.Provider value={pager.block}>'));
assert.ok(screens.includes('pager.mounted.map(t=><Animated.View key={t}')&&pager.includes('visited.includes(i)||presentation?.indices.includes(i)')&&pager.includes('setVisited(old=>old.includes(target)?old:[...old,target])'));
assert.ok(screens.includes("enabled={focused&&tab==='FPS'}")&&screens.includes('if(focused){setTab(tab);')&&pager.includes('committed.current=target;Keyboard.dismiss();setVisited'));
assert.ok(screens.includes("accessibilityElementsHidden={tab!==t||!pager.interactive}")&&screens.includes("overflow:'hidden'"));
console.log('PASS: one shared tab/pill animation, main-page swipe protection, serialized settle, retained pages and committed monitoring lifecycle');
const rootHeader=screens.slice(screens.indexOf('export function RootPage('));
const rootFade=screens.slice(screens.indexOf('function RootHeaderFade('),screens.indexOf('export function RootPage('));
assert.ok(rootFade.includes('pointerEvents="none"')&&rootFade.includes('accessibilityElementsHidden')&&rootFade.includes('height:ROOT_HEADER_FADE_HEIGHT'));
assert.ok(rootFade.includes('<LinearGradient id={id} x1="0%" y1="0%" x2="0%" y2="100%">')&&rootFade.includes('stopOpacity={1}')&&rootFade.includes('stopOpacity={0}'));
assert.ok(rootHeader.includes('<RootHeaderFade tab={t} color={p.bg}/>')&&rootHeader.includes("backgroundColor:p.bg,paddingHorizontal:22")&&rootHeader.indexOf('<RootHeaderFade tab={t}')<rootHeader.indexOf('</Animated.View>'));
assert.ok(history.includes('paddingTop:Math.max(20,ROOT_HEADER_FADE_HEIGHT)')&&history.includes('paddingTop:Math.max(padding,ROOT_HEADER_FADE_HEIGHT)'));
assert.ok(app.includes("screenLayout={({children,route})=>route.name==='Root'")&&app.includes('<RootHeaderFade tab={route.key} color={p.bg}/>'));
for(const path of ['src/AppManager.tsx','src/RamMonitorScreen.tsx','src/PerformanceReport.tsx'])assert.ok(read(path).includes('paddingTop:ROOT_HEADER_FADE_HEIGHT'),path+' fade clearance');
assert.equal((history.match(/showsVerticalScrollIndicator=\{!docked\}/g)||[]).length,2);
assert.equal((screens.match(/<PageScroll docked/g)||[]).length,2);
assert.ok(screens.includes('<SessionList header={header} enabled={enabled} onOpen={openSession} docked/>'));
assert.ok(rootHeader.includes("accessibilityLabel={'Access '+providerLabel.toLowerCase()}"));
assert.ok(rootHeader.includes("t==='Home'&&{backgroundColor:p.surface,marginHorizontal:20")&&rootHeader.includes("borderRadius:16,paddingHorizontal:12,paddingTop:10,paddingBottom:10,flexWrap:'wrap'"));
assert.ok(rootHeader.includes("t==='Home'?<View")&&rootHeader.includes("require('./assets/qtools_icon.webp')")&&rootHeader.includes('width:44,height:44,borderRadius:10')&&rootHeader.includes('>QTools</Copy>'));
assert.ok(rootHeader.includes("{t==='FPS'?'FPS Monitor':t}")&&rootHeader.includes("t==='Home'&&{marginLeft:'auto'}"));
assert.equal((rootHeader.match(/accessibilityLabel=\{'Access '\+providerLabel\.toLowerCase\(\)\}/g)||[]).length,1);
assert.ok(rootHeader.includes("fontWeight:'600',flexShrink:1,minWidth:0")&&rootHeader.includes("flexShrink:0,flexDirection:'row'")&&rootHeader.includes('color:providerColor'));
assert.equal((rootHeader.match(/useHomePrivilege\(\)/g)||[]).length,1);
assert.equal((rootHeader.match(/refreshProviderStatus\(\)/g)||[]).length,1);
console.log('PASS: touch-transparent theme header fade, docked scroll indicator removal, shared access status and synchronized page transitions');


assert.ok(screens.includes("tag:'BETA'")&&screens.includes("tag:'EXCLUSIVE'")&&!monster.includes('Open video again'));
assert.ok(screens.includes("['Mahesh','Aditya','##UNKNOWN','Atom','Soum']"),'All five distinct contributors and requested name order must be preserved');
const communityModel=read('src/UIModel.ts'),communityReadme=read('README.md'),communityWelcome=read('src/WelcomePopup.tsx');
assert.ok(communityModel.includes("support:'https://t.me/+nTutbLVD6fo3NTZl'")&&communityModel.includes("channel:'https://t.me/+kvlRCoPVxHVlOTA1'")&&communityModel.includes("donate:'https://t.me/c/2112511839/1235'"));
for(const name of ['support','donate'])assert.ok(screens.includes('open(communityLinks.'+name+')')&&communityWelcome.includes('open(communityLinks.'+name+')'));
assert.equal(communityReadme.split('https://t.me/+nTutbLVD6fo3NTZl').length-1,3);
assert.equal(communityReadme.split('https://t.me/+kvlRCoPVxHVlOTA1').length-1,2);
assert.equal(communityReadme.split('https://t.me/c/2112511839/1235').length-1,2);
assert.ok(screens.includes('open(communityLinks.channel)'));
assert.ok(communityReadme.includes('https://t.me/iqoo_neo10_channel/700')&&screens.includes("require('./assets/qtools_icon.webp')"));
assert.ok(module.includes('DashboardCpuPolicy.valid(processorSample')&&controller.includes('cpuLoading'));
assert.ok(gameMode.includes('GameModePolicy::validHelp')&&gameMode.includes('GameModePolicy.customMatches'));
console.log('PASS: About tab, tool tags, prank cleanup, dashboard CPU cache and Game Mode help/readback wiring');

const fpsPage=screens.slice(screens.indexOf('function FPS('),screens.indexOf('function Tools('));
assert.ok(fpsPage.includes('Tap the FPS overlay to record or stop recording.'));
assert.ok(!fpsPage.includes('q.record(')&&!fpsPage.includes('<Modal')&&fpsPage.includes('Stop monitoring'));
assert.ok(overlayView.includes('sendRecording(listOf(5,10,15,20)[option])')&&overlayView.includes('sendRecording(-1)'));
const releaseBootstrap=read('scripts/bootstrap.sh'),releaseWorkflow=read('.github/workflows/android.yml');
assert.ok(releaseBootstrap.includes('18.0.1 init')&&releaseBootstrap.includes("npm pkg set 'version=1.0.0'"));
assert.ok(releaseBootstrap.includes("'versionCode 13'")&&releaseBootstrap.includes('versionName "1.0.0"'));
assert.ok(releaseWorkflow.includes("package: name='com.qtools.originos' versionCode='13' versionName='1.0.0'"));
assert.equal(releaseWorkflow.split('QTools-v1.0.0-arm64.apk').length,4);
assert.ok(!releaseBootstrap.includes('0.1.70-beta')&&!releaseWorkflow.includes('0.1.70-beta'));
assert.ok(releaseWorkflow.includes("inputs.production_sign")&&releaseWorkflow.includes("unresolved high or critical npm runtime advisories"));
const patchedDependencies=read('scripts/patch-js-security-dependencies.cjs');
for(const override of ['overrides.metro.image-size=2.0.3','overrides.react-native-svg.css-select=7.0.0','overrides.domutils=4.1.0','overrides.css-what=8.1.0','overrides.fast-xml-parser=5.12.1','overrides.@typescript-eslint/typescript-estree.minimatch=11.0.10'])assert.ok(releaseBootstrap.includes(override));
assert.ok(releaseBootstrap.includes('patch-js-security-dependencies.cjs')&&patchedDependencies.includes('getAssetSize')&&patchedDependencies.includes('getMainActivity'));
assert.ok(releaseWorkflow.includes('QTOOLS_RELEASE_CERT_SHA256')&&releaseWorkflow.includes('Production signing certificate mismatch')&&releaseWorkflow.includes('apksigner'));
console.log('PASS: overlay-only FPS recording UI and release version wiring');

const daemonWire=read('native/DaemonWire.kt'), daemonMain=read('native/QToolsDaemonMain.kt'), daemonClient=read('native/DaemonClient.kt');
assert.ok(app.includes('name="PrivilegeProvider"')&&screens.includes("nav.navigate('PrivilegeProvider')"));
assert.ok(daemonMain.includes('InetAddress.getByAddress(byteArrayOf(127,0,0,1))')&&daemonMain.includes('Process.myUid()!=2000'));
assert.ok(daemonClient.includes('Proxy.NO_PROXY')&&daemonClient.includes('DaemonWire.equal(proof')&&daemonClient.includes('DaemonWire.open(key,"response"'));
assert.ok(daemonMain.includes('DaemonWire.open(key,"request"')&&daemonMain.includes('SynchronousQueue<Runnable>()')&&!daemonMain.includes('LocalServerSocket'));
assert.ok(!daemonWire.includes('"exec"')&&!daemonWire.includes('"shell"'));
assert.ok(module.includes('remoteReady(remote)')&&module.includes('monitorConnectionStatus')&&module.includes('selectDaemon'));
const sizeKeepRules=read('native-res/qtools-size.pro');
assert.ok(read('scripts/bootstrap.sh').includes("Path('../native-res/qtools-size.pro').read_text()"),'Size keep rules must be appended to generated Android project');
assert.ok(sizeKeepRules.includes('-keep class com.qtools.QToolsDaemonMain { public static void main(java.lang.String[]); }'),'Domain app_process entry must survive shrinking');
assert.ok(sizeKeepRules.includes('-keep class com.qtools.DaemonActivationService { public <init>(android.content.Context); }'),'Domain activation constructor must survive shrinking');
assert.ok(sizeKeepRules.includes('-keep class com.qtools.** { *; }'),'Native engine and Shizuku user services must survive shrinking');
console.log('PASS: opt-in daemon route, loopback binding, authenticated operation allowlist and provider checks');

const activationService=read('native/DaemonActivationService.kt'), activationPolicy=read('native/DaemonActivationPolicy.kt'), providerUI=read('src/PrivilegeProviderScreen.tsx');
assert.ok(activationService.includes('Binder.getCallingUid()==context.applicationInfo.uid')&&activationService.includes('Process.myUid()==2000'));
assert.ok(activationService.includes('proc.outputStream.use')&&activationService.includes('key.fill(0)')&&!activationService.includes('sh","-c'));
assert.ok(activationPolicy.includes('"--key-stdin"')&&daemonMain.includes('FileDescriptor.`in`'));
assert.ok(module.includes('service.launch(key)')&&module.includes('DaemonProvider.selectActivated(context)')&&module.includes('activationAccess.disconnectAndWait()')&&module.includes('activationAccess.disconnect()'));
assert.ok(!module.includes('fun showDaemonKey')&&!providerUI.includes('showDaemonKey')&&!providerUI.includes('Clipboard'));
assert.ok(providerUI.includes('bridge.startDaemon()')&&providerUI.includes('Grant Shizuku permission'));
console.log('PASS: one-tap activation, fixed launcher, native credential pipe and themed controls');
// Access Domain subpages share the header and hardware back handler; no extra in-card Back.
assert.ok(!providerUI.includes('<Action title="Back"'));
assert.ok(providerUI.includes("headerLeft:subpage==='dashboard'?undefined:")&&providerUI.includes('onPress={backToParent}'));
assert.ok(providerUI.includes("BackHandler.addEventListener('hardwareBackPress',()=>{backToParent();return true;})"));
assert.ok(providerUI.includes("subpage==='details'?'troubleshoot':subpage==='shizuku'?shizukuParent:'dashboard'"));
assert.ok(providerUI.includes("setShizukuParent('dashboard');setSubpage('shizuku')")&&providerUI.includes("setShizukuParent('provider');setSubpage('shizuku')"));
for(const [title,icon] of [['Check connection','refresh'],['Recover Domain','wrench'],['Reset Domain','reset'],['Connection details','info']]){
 assert.ok(providerUI.includes('title="'+title+'" icon="'+icon+'" iconColor={p.accent}'),title);
}
for(const row of providerUI.matchAll(/<Row [^\n]*? icon="[^"]+"/g)){
 assert.ok(providerUI.slice(row.index+row[0].length).startsWith(' iconColor={p.accent}'),row[0]);
}
assert.ok(read('src/Design.tsx').includes("reset:'")&&read('src/Design.tsx').includes("wrench:'"));
assert.ok(providerUI.includes('onPress={reset}')&&providerUI.includes('recovery();'));
console.log('PASS: accent icons, independent recovery/reset glyphs, one back control and correct subpage parents');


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
assert.ok(shellScreen.includes("useToolVisible('Shell')")&&shellScreen.includes("connectedProvider==='daemon'&&selected==='daemon'")&&shellScreen.includes('!q.providerStatus.connected||!q.providerStatus.authorized))detach()'));
assert.ok(networkScreen.includes('title="NR Lock"')&&networkScreen.includes('title="Band Lock"')&&networkScreen.includes("onPress={()=>open('rat')}")&&networkScreen.includes("onPress={()=>open('band')}")&&networkScreen.includes("native.launch(target,true)"));
assert.ok(networkModule.includes('NetworkLockTargets.recoveryAllowed(temporary)')&&daemonMain.includes('NetworkLockTargets.launchAllowed(target)'));
const homeDashboard=screens.slice(screens.indexOf('function Home('),screens.indexOf('const LiveGraph='));
const rootDashboard=screens.slice(screens.indexOf('export function RootPage'));
assert.ok(homeDashboard.includes("privilege.ready?accentColor('Mint',p.light)"));
assert.ok(homeDashboard.includes('title="Access Domain"')&&homeDashboard.includes('<Section>Connectivity</Section>'));
for(const title of ['Hardware','Display','Network'])assert.ok(!homeDashboard.includes('title="'+title+'"'));
assert.ok(homeDashboard.includes('<LiveHardware device={device}')&&!homeDashboard.includes('subtitle={privilege.')&&homeDashboard.includes("accessibilityLabel={'Access Domain, '+privilege.status}"));
assert.ok(homeDashboard.includes("onPress={()=>nav.navigate('PrivilegeProvider')}")&&!homeDashboard.includes('Privilege provider ·'));
assert.ok(rootDashboard.includes("providerReady?'Active':providerStatus==='Checking'?'Checking':providerStatus==='Unverified'?'Unverified':'Inactive'")&&!rootDashboard.includes('Providers ›')&&!rootDashboard.includes('manage privilege providers'));
assert.ok(screens.includes('function useHomePrivilege()')&&screens.includes('providerStatus?.connected===true&&providerStatus?.authorized===true'));
assert.ok(overlayView.includes('p.alpha = 1f')&&overlayView.includes('OverlayPolicy.backgroundAlpha(style.opacity)')&&overlayView.includes('paint.alpha = 255')&&!overlayView.includes('config.opacity == 0'));
assert.ok(screens.includes('Background opacity')&&!screens.includes('opacity:preview.opacity/100'));
console.log('PASS: Alpha 6 provider status, direct OEM activities, recovery compatibility and background-only opacity');

assert.ok(controller.includes('await current.promise')&&controller.includes('providerGeneration.current')&&controller.includes('providerStatusMode(tab)'));
assert.ok(controller.includes("providerMode==='periodic'?visiblePolling(refreshProviderStatus,statusMs")&&controller.includes("if(providerMode==='idle')return"));
assert.ok(controller.includes("providerForegroundHandler(AppState.currentState==='active'")&&controller.includes('invalidateProviderStatus,()=>{void refreshProviderStatus();}')&&controller.includes("AppState.addEventListener('change',onForeground)"));
assert.ok(rootDashboard.includes('if(focused){setTab(tab);void refreshProviderStatus();}')&&!rootDashboard.includes("if(tab==='Home')void refreshProviderStatus()"));
assert.ok(controller.includes('current.generation!==providerGeneration.current')&&controller.includes('return probe(force)')&&controller.includes("AppState.currentState!=='active'"),'Resume must join stale probes and retry after generation changes, never poll in background');

assert.ok(gameModeUI.includes('readyRef.current&&target.current')&&gameModeUI.includes('providerRef.current===startedProvider'));
assert.ok(shellScreen.includes('q.providerStatus.connected&&q.providerStatus.authorized')&&!shellScreen.includes('shizukuOnly'));
assert.ok(networkScreen.includes('Network changes may interrupt calls')&&networkScreen.includes("if(canOpen&&(target==='rat'?status?.rat:status?.band))void run(target)")&&!networkScreen.includes("Open NR Lock?")&&!networkScreen.includes("Open Band Lock?")&&networkScreen.includes("Restore assistant?"));
assert.ok(providerUI.includes('shizukuStatus')&&providerUI.includes('void q.refreshProviderStatus()'));
assert.ok(controller.includes('const invalidateProviderStatus=useCallback')&&providerUI.includes('q.invalidateProviderStatus()'));
assert.ok(!controller.includes('providerGeneration.current++;providerPending.current=false;setProviderStatus(null);\n    providerVisible.current='),'Navigation must not erase verified provider status');
const ramLoading=read('src/RamMonitorScreen.tsx');
assert.ok(ramLoading.includes('summaryGeneration=useRef(0)')&&ramLoading.includes('token===summaryGeneration.current')&&ramLoading.includes("summaryError?'Unavailable':'Loading…'"));
assert.ok(!ramLoading.includes('q.providerStatus')&&!ramLoading.includes('q.refreshProviderStatus')&&gameModeUI.includes('provider?.provider??q.connection?.provider'));
assert.ok(ramLoading.includes('Checking provider…')&&ramLoading.includes('updateReady(true)')&&ramLoading.includes('async function reserve')&&ramLoading.includes("while(task.current==='read'")&&!ramLoading.includes("setWorking('read')"));
assert.ok(read('src/ToolCommon.tsx').includes('uid!==2000&&!checking'));
assert.ok(read('src/ReportCharts.tsx').includes('tooltipPointAt(s,cursor)')&&!read('src/ReportCharts.tsx').includes('Missing samples appear as zero'));
assert.ok(read('native/VisualReport.kt').includes('old.segment==p.segment'));


const ramModule=read('native/RamMonitorModule.kt'),ramEngine=read('native/RamEngine.kt'),ramUI=read('src/RamMonitorScreen.tsx');
assert.ok(app.includes('name="RamMonitor"')&&screens.includes("nav.navigate('RamMonitor')"));
assert.ok(read('native/QToolsPackage.kt').includes('RamMonitorModule(context)'));
assert.ok(daemonWire.includes('"ram.processes","ram.boost"')&&daemonMain.includes('"ram.boost"->'));
assert.ok(ramEngine.includes('listOf("/system/bin/am","kill-all")')&&!ramEngine.includes('force-stop')&&!ramEngine.includes('trim-caches'));
assert.ok(ramModule.includes('check(consent)')&&ramModule.includes('foreground();idleMonitor()')&&ramModule.includes('DaemonProvider.beginGame()'));
assert.ok(ramModule.includes('val domain=DaemonProvider.selected(react)')&&ramModule.includes('ToolsAccess(react,RamMonitorService::class.java')&&ramModule.includes('if(domain)DaemonClient(react).call("ram.processes")else access.get().processes()')&&ramModule.includes('if(domain)DaemonClient(react).call("ram.boost")else access.get().boost()'));
assert.ok(daemonMain.includes('ramReadBusy.compareAndSet(false,true)')&&daemonMain.includes('try{RamEngine.processes()}')&&daemonMain.includes('finally{ramReadBusy.set(false)}'));
assert.ok(daemonClient.includes('"ram.processes"->ramReadPool'));
assert.ok(ramUI.includes("navigation.navigate('PrivilegeProvider')")&&ramUI.includes('!domainReady||q.running||working!==null'));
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
assert.ok(daemonWire.includes('"file.list"')&&daemonMain.includes('fileBusy=true')&&daemonMain.includes('try{validate();fileEngine.dispatch')&&daemonMain.includes('finally{synchronized(lock){fileBusy=false}}')&&fileManagerPolicy.includes('Relative path segments are forbidden')&&fileManagerEngine.includes('Copy verification failed'));

// Detect duplicate glyph keys before the generated Android TypeScript check.
const glyphRegistry=read('src/Design.tsx').split('const paths:Record<string,string>={')[1].split('\n};')[0];
const glyphKeys=[...glyphRegistry.matchAll(/\b([A-Za-z][A-Za-z0-9_]*)\s*:\s*'[^']*'/g)].map(m=>m[1]);
assert.ok(glyphKeys.length>30&&new Set(glyphKeys).size===glyphKeys.length,'Duplicate or missing glyph registry keys');
for(const key of ['folder','file','image','archive','bookmark','transfer','search','gauge'])assert.ok(glyphKeys.includes(key),'Missing file manager glyph: '+key);

// Kotlin tests compile against Android's Java API surface, not the host JDK 17 API surface.
assert.ok(!/\bFiles\.(?:readString|writeString)\s*\(/.test(read('tests/DaemonFilesTest.kt')),'File Manager fixtures must use Android-compatible file APIs');


assert.ok(providerUI.includes('title="Recover Domain"')&&providerUI.includes('title="Reset Domain"')&&providerUI.includes('bridge.rotateDaemonKey()'));
assert.ok(providerUI.includes('title="UID"')&&providerUI.includes("subpage==='details'")&&!providerUI.includes('title="Authentication"')&&!networkScreen.includes('title="Secure settings"'));
const redesignedTools=screens.slice(screens.indexOf('function Tools('),screens.indexOf('export function GamesPage'));
assert.ok(redesignedTools.includes("layout:'featured',names:['Ultra Monster Mode']")&&redesignedTools.includes("name:'Monitoring',layout:'grid'")&&redesignedTools.includes("name:'Gaming & performance',layout:'list'")&&redesignedTools.includes("name:'System utilities',layout:'grid'"));
assert.ok(redesignedTools.includes('matches=cards.filter(c=>toolMatches(c,query))')&&!redesignedTools.includes("name:'File Manager',icon:'folder',tag:'BETA'"));
assert.ok(!redesignedTools.includes("nav.navigate('Games')")&&screens.includes("Games:{label:'Games',icon:'phosphor:game-controller'}")&&app.includes('<Stack.Screen name="Games"'));
assert.ok(redesignedTools.includes('<PageScroll padding={16} docked={false} bottomPadding={searchBottom+searchHeight+12}>')&&redesignedTools.indexOf('</PageScroll>')<redesignedTools.indexOf('accessibilityLabel="Search tools"')&&history.includes('docked=false,padding=20')&&history.includes('paddingBottom:inset.bottom+(docked?DOCK_CONTENT_PADDING:28)'));
assert.ok(screens.includes('const searchBottom=toolsSearchBottom(pagerBottom,dockTop,DOCK_BOTTOM_GAP+dockHeight-insets.bottom)')&&redesignedTools.includes("position:'absolute',left:16,right:16,bottom:searchBottom")&&redesignedTools.includes('borderRadius:999')&&redesignedTools.includes('onLayout={e=>setSearchHeight(e.nativeEvent.layout.height)}'));
assert.ok(!redesignedTools.includes('paddingBottom:DOCK_CONTENT_PADDING-22')&&screens.includes('onHeightChange={setDockHeight}')&&screens.includes('searchBottom={searchBottom}')&&screens.includes('setPagerBottom(y+height)')&&screens.includes('onTopChange={setDockTop}')&&floating.includes('onTopChange(e.nativeEvent.layout.y)')&&floating.includes('onHeightChange(e.nativeEvent.layout.height)'));
assert.ok(redesignedTools.includes('backgroundColor:p.accent')&&redesignedTools.includes('color:p.onAccent')&&app.includes("status==='BETA'?p.danger:p.warning"));
assert.ok(redesignedTools.includes('toolRows(items,columns)')&&redesignedTools.includes("alignItems:'stretch',gap:12")&&redesignedTools.includes('padding:16,gap:14'));
assert.ok(redesignedTools.includes('toolColumnCount(')&&redesignedTools.includes('fontScale')&&redesignedTools.includes('minWidth:0'));
// Real cards and odd-row placeholders must share an unpadded, zero-basis column wrapper.
assert.ok(redesignedTools.includes('const gridColumn={flexGrow:1,flexBasis:0,minWidth:0}')&&redesignedTools.includes('<View key={card.name} style={gridColumn}><Pressable')&&redesignedTools.includes('<View pointerEvents="none" style={gridColumn}/>'));
const toolDescription=redesignedTools.slice(redesignedTools.indexOf(' const description='),redesignedTools.indexOf(' const listBody='));
assert.ok(toolDescription.includes('gridTitleLines')&&toolDescription.includes('columns===2?2:1'));
assert.ok(!redesignedTools.includes('tag(card)')&&!redesignedTools.includes('stackListBadge')&&!redesignedTools.includes('const tag=')&&redesignedTools.includes('{description(card,true)}'));
assert.equal((redesignedTools.match(/\{card\.tag\}/g)||[]).length,1,'Only featured EXCLUSIVE may appear on the Tools tab');
assert.ok(redesignedTools.includes("card.tag==='EXCLUSIVE'?', EXCLUSIVE':''"));
for(const [route,status] of [['GameMode','BETA'],['ApkEditor','BETA'],['FrameEngine','EXPERIMENTAL']]){
 const entry=app.split('\n').find(line=>line.includes('<Stack.Screen name="'+route+'"'));
 assert.ok(entry?.includes('headerRight:()=> <ToolHeaderBadge status="'+status+'"/>'),route+' status must move to header');
}
assert.equal((app.match(/<ToolHeaderBadge status=/g)||[]).length,3);
assert.ok(app.includes('function FrameEngineHeaderTitle()')&&app.includes("?'FI & SR':'Frame Interpolation & Super Resolution'")&&app.includes('numberOfLines={2}'));



assert.ok(app.includes("consumeUpgradeNotice()")&&module.includes('noticed_app_version')&&app.includes('QTools updated'));
// Keep the worker result typed and preserve the native Boolean across the RN bridge.
assert.ok(module.includes('fun consumeUpgradeNotice(promise:QpeResult)=submitCheckpoint<Boolean>(promise)'));
assert.ok(module.includes('private fun <T : Any> submitCheckpoint(promise: QpeResult, action: () -> T)'));
assert.ok(module.includes('promise.resolve(action())')&&app.includes('(updated:boolean)'));

// Keep overlay controls on their own route and reserve space for the lifted dock.
assert.ok(fpsPage.includes("onPress={()=>nav.navigate('Overlay')}")&&!fpsPage.includes('<OverlayControls')&&!fpsPage.includes('overlayOpen'));
assert.ok(screens.includes("useVisible('Overlay')")&&screens.includes('<OverlayControls onDrag={setDragging}/>'));
assert.ok(floating.includes('DOCK_BOTTOM_GAP=20')&&floating.includes('bottom=DOCK_BOTTOM_GAP')&&floating.includes('DOCK_CONTENT_PADDING=122'));
assert.ok(history.includes('paddingBottom:docked?DOCK_CONTENT_PADDING:24')&&history.includes('paddingBottom:inset.bottom+(docked?DOCK_CONTENT_PADDING:28)'));
console.log('PASS: raised dock clearance, dedicated overlay customization');

assert.ok(design.includes("request.layout==='file-menu'")&&design.includes('quick.map')&&design.includes('!fileMenu?<Glyph name="next"'));

// Directory changes must not change sticky-header indices or issue native scroll commands during layout.

// Optional overlay metrics are appended in a fixed order; polling is gated by visible demand.
const pillPolicy=read('native/OverlayPolicy.kt');
assert.ok(pillPolicy.indexOf('group("CPU",usage,cpuTemp)')<pillPolicy.indexOf('group("GPU",gpuUsage')&&pillPolicy.indexOf('group("GPU",gpuUsage')<pillPolicy.indexOf('group("Battery",battery,power)'));
assert.ok(pillPolicy.includes('gpuUsage?.takeUnless{it=="—"}')&&read('native/HudPolicy.kt').includes('"gpuUsage","gpuFrequency"')&&read('native/HudPolicy.kt').includes('"batteryPowerW"'));
assert.ok(overlayView.includes('OverlayRuntime.demand(token, wanted)')&&overlayView.includes('OverlayRuntime.demand(token,emptySet())'));
assert.ok(module.includes('overlayHardwareQueued.compareAndSet(false,true)')&&module.includes('if(telemetry.currentId()!=null)recordingHardwareCache else overlayCache'));
assert.ok(screens.includes('Metrics ·')&&screens.includes('Show metric labels')&&controller.includes('gpuUsage:true, gpuTemperature:true, batteryPower:true'));
assert.ok(overlayView.includes('OverlayPolicy.durationOption(x / scale, y / scale)')&&overlayView.includes('sendRecording(listOf(5,10,15,20)[option])'));
console.log('PASS: optional fixed-order overlay metrics, shared sampling and compact duration selector');

const port=read('native/FilesScreen.kt'),transport=read('native/PrivilegedFiles.kt'),provider=read('native/DomainFileProvider.kt');
assert.ok(fileManagerUI.includes('QToolsFileManager.launch(appearance)')&&port.includes('fun FilesScreen(')&&port.includes('LazyColumn('));
assert.ok(fileManagerBridge.includes('FileManagerActivity::class.java')&&transport.includes('DaemonClient(')&&!transport.includes('Shizuku.bindUserService'));
assert.ok(provider.includes('openProxyFileDescriptor')&&provider.includes('MODE_READ_ONLY')&&provider.includes('fingerprint'));
assert.ok(fileManagerEngine.includes('Copy verification failed')&&!fileManagerEngine.includes('HatchZipWorker'));
assert.ok(read('scripts/bootstrap.sh').includes('org.jetbrains.kotlin.plugin.compose')&&read('scripts/bootstrap.sh').includes('android:exported="false" android:grantUriPermissions="true"'));
console.log('PASS: native file browser, Domain-only backend and read-only proxy descriptors');

assert.ok(fileManagerEngine.includes('AppDataArchive.readManifest')&&fileManagerEngine.includes('Prior data retained')&&port.includes('Stop & restore'));
assert.ok(fileManagerEngine.includes('Staged manifest differs')&&fileManagerEngine.includes('Archive changed before restore'));
const nativeInstaller=read('native/NativeFileInstaller.kt');
assert.ok(nativeInstaller.includes('ApkSetValidator.inspect')&&nativeInstaller.includes('ToolInstaller.install')&&nativeInstaller.includes('ToolInstaller.confirmation')&&port.includes('NativeFileInstaller.supported(full)'));

const fileTheme=read('native/FileManagerActivity.kt'),fileThemeSpec=read('native/FileThemeSpec.kt');
assert.ok(fileManagerUI.includes('palette(prefs,true)')&&fileManagerUI.includes('palette(prefs,false)')&&fileManagerUI.includes('prefs.haptics')&&fileManagerUI.includes('if(!ready||opening.current)'));
assert.ok(fileTheme.includes('FileCardShape = RoundedCornerShape(28.dp)')&&fileTheme.includes('FileActionShape = CircleShape')&&fileTheme.includes('spec.resolve(!isSystemInDarkTheme())'));
assert.ok(fileManagerBridge.includes('FileThemeSpec.parse(appearance)')&&fileThemeSpec.includes('fun resolve(systemLight:Boolean)'));
assert.ok(port.includes('StorageSummary(storage!!)')&&port.includes('itemsIndexed(shown')&&port.includes('FileSelectionBar(')&&port.includes('Breadcrumbs(path)')&&port.includes('FileOptionsDialog('));
assert.ok(transport.includes('page.optLong("total",-1)')&&transport.includes('page.optLong("free",-1)'));
assert.ok(port.includes('confirmingDelete = false')&&port.includes('FileOperations.remove(targets, report, cancelled)'));
const fileGlyphs=read('native/FileGlyphs.kt');const sharedGlyphs=Object.fromEntries([...glyphRegistry.matchAll(/\b([A-Za-z][A-Za-z0-9_]*)\s*:\s*'([^']*)'/g)].map(m=>[m[1],m[2]]));
for(const m of fileGlyphs.matchAll(/"([a-z]+)" to "([^"]+)"/g))assert.equal(m[2],sharedGlyphs[m[1]],'File Manager glyph drift: '+m[1]);
console.log('PASS: shared QTools palettes, glyph geometry, native rounded list and safe action dock');
assert.ok(port.includes('listingPath==path')&&port.includes('val destination=path')&&port.includes('deletionTargets=targets;confirmingDelete=true')&&port.includes('screenHeightDp<480'));
assert.ok(port.includes('Brush.verticalGradient(')&&port.includes('1f to background.copy(alpha=0f)')&&port.includes('top = 24.dp'));
assert.ok(port.includes('BoxWithConstraints(Modifier.fillMaxWidth().weight(1f))')&&port.includes('modifier=Modifier.align(Alignment.BottomCenter).onSizeChanged{measuredDockHeight=it.height}'));
// Compose's symmetric (horizontal, vertical) and individual-side padding overloads cannot be mixed.
assert.ok(port.includes('padding(start=16.dp,end=16.dp,bottom=gap)'),'Floating dock must use the individual-side Compose padding overload');
for(const call of port.matchAll(/\.padding\(([^()]*?)\)/g)){
 const args=call[1];
 assert.ok(!(/\b(?:horizontal|vertical)\s*=/.test(args)&&/\b(?:start|end|top|bottom)\s*=/.test(args)),'Mixed Compose padding overload: '+args);
}
assert.ok(port.includes('val listBottomPadding=bottomPadding+dockClearance')&&port.includes('bottom = listBottomPadding')&&port.includes('bottomPadding = listBottomPadding'));
assert.ok(port.includes('Color.White.copy(alpha=.92f)')&&port.includes('Color(0xFF141414).copy(alpha=.86f)')&&port.includes('Color(0xFF222222).copy(alpha=.90f)')&&port.includes('color=dockColor'));
assert.ok(floating.includes('backgroundColor:p.surface')&&floating.includes('backgroundColor:p.raised')&&!floating.includes('rgba('));
const fileSelectionPolicy=read('native/FileSelectionUiPolicy.kt');
assert.ok(port.includes('controls.chunked(5)')&&port.includes('enabled=control.action in allowed')&&port.includes('clickable(enabled=enabled,role=Role.Button')&&!port.includes('actionsMenu')&&!port.includes('FileActionMenu('));
assert.ok(port.includes('parentPath(path)?.let { parent ->')&&port.indexOf('Text("Back directory"')<port.indexOf('val current = entries')&&port.includes('Arrangement.spacedBy(6.dp,Alignment.CenterHorizontally)'));
assert.ok(port.includes('FileOptionChoice(label,sort==option')&&port.includes('Switch(checked=showHidden')&&port.includes('FileOptionChoice(stringResource(R.string.files_sort_ascending),!descending')&&!port.includes('Text("${shown.size}"'));
assert.ok(fileSelectionPolicy.includes('if(readable&&changeable&&withinTransferLimit)add(FileSelectionAction.CUT)')&&fileSelectionPolicy.includes('if(changeable&&withinTransferLimit)add(FileSelectionAction.DELETE)')&&fileSelectionPolicy.includes('val single=items.singleOrNull()'));
assert.ok(fileSelectionPolicy.includes('MAX_TRANSFER_ITEMS=100')&&fileManagerEngine.includes('arr.length() in 1..100'));
assert.ok(port.includes('targets.toSet()!=selectedPaths().toSet()')&&port.includes('FileSelectionAction.DELETE !in allowed'));


// The expanded and FPS-only overlays share pill geometry and metric text sizing.
assert.ok(overlayView.includes('val radius=if(secondary)6f')&&overlayView.includes('HudPolicy.rows(style.metrics,style.layout,secondary,available,::slot)')&&overlayView.includes('HudPolicy.cells(id,secondary)')&&overlayView.includes('if (!dragging && (mainBounds!=bounds() || appliedSize != config.size'));
assert.ok(pillPolicy.includes('const val METRIC_TEXT_SIZE = 14f')&&pillPolicy.includes('const val PILL_HEIGHT = 32f')&&pillPolicy.includes('const val SEPARATOR = " · "'));
assert.ok(screens.includes('preview.layout')&&screens.includes('baseWidth')&&screens.includes('Secondary overlay')&&screens.includes('Accent color'));
assert.ok(screens.includes("modeColor=accentColor(mode==='eco'?'Mint':mode==='balanced'?'Ice':'Rose',p.light)")&&screens.includes("backgroundColor:active?modeColor:'transparent'"));

// Quick Boost retains the provider gate and is never executed directly by a tile.
const ramTile=read('native/RamBoostTileService.kt');
assert.ok(!daemonWire.includes('"ram.scan"')&&!daemonWire.includes('"ram.clean"')&&!ramModule.includes('fun clean('));
assert.ok(ramTile.includes('unlockAndRun')&&ramTile.includes('startActivityAndCollapse')&&!ramTile.includes('RamEngine')&&!ramTile.includes('DaemonClient'));
assert.ok(app.includes('consumeOpenRamBoost')&&ramUI.includes('navigation.setParams({boost:false});confirmBoost();')&&!ramUI.includes('Smart Boost')&&!ramUI.includes('Deep Boost')&&!ramUI.includes('Protected apps'));
assert.ok(read('scripts/bootstrap.sh').includes('android.permission.BIND_QUICK_SETTINGS_TILE'));
console.log('PASS: Quick Boost, retired targeted operations, review-only quick access and tile (static checks)');

assert.ok(!ramUI.includes('Boost history')&&!ramModule.includes('appendHistory')&&ramUI.includes('RAM usage')&&ramUI.includes('Swap usage'));

assert.ok(!gameModeUI.includes('title="Current configuration"')&&!main.includes('label="Share report image"'));
assert.ok(!read('src/SystemTweaksScreen.tsx').includes('title="Status Bar Icons"')&&read('native/TweaksModule.kt').includes('require(feature!="icons")')&&read('native/TweaksModule.kt').includes('TweaksPolicy.features.keys.toList()'));
const wirelessService=read('native/WirelessAdbPairingService.kt'),wirelessTransport=read('native/WirelessAdbTransport.kt'),wirelessCredentials=read('native/WirelessAdbCredentials.kt'),wirelessLauncher=read('native/QToolsAdbLauncher.kt'),wirelessPolicy=read('native/WirelessAdbPolicy.kt');
assert.ok(providerUI.includes('accessibilityLabel="QTools logo"')&&providerUI.indexOf('title="Wireless ADB"')<providerUI.indexOf('title="Shizuku"'));
assert.ok(providerUI.includes("await wireless.beginPairing()")&&providerUI.includes('openedStep.current===1||openedStep.current===3')&&providerUI.includes('bridge.startWirelessDaemon()'));
assert.ok(wirelessService.includes('RemoteInput.Builder(CODE)')&&wirelessService.includes('SERVICE_TYPE_TLS_PAIRING')&&wirelessService.includes('START_NOT_STICKY')&&wirelessService.includes('stopForeground(STOP_FOREGROUND_REMOVE)'));
assert.ok(wirelessService.includes('WirelessAdbTransport.exclusive(this)')&&wirelessService.includes('client.start()')&&wirelessService.indexOf('client.start()')<wirelessService.indexOf('WirelessAdbCredentials.save(this,identity)'));
assert.ok(wirelessTransport.includes('WirelessAdbPolicy.LOOPBACK')&&wirelessTransport.includes('SERVICE_TYPE_TLS_CONNECT')&&wirelessTransport.includes('uid=="2000"'));
assert.ok(wirelessCredentials.includes('AndroidKeyStore')&&wirelessCredentials.includes('AES/GCM/NoPadding')&&wirelessCredentials.includes('noBackupFilesDir'));
assert.ok(wirelessLauncher.includes('readFully(key)')&&wirelessLauncher.includes('child.outputStream.use')&&wirelessLauncher.includes('DaemonRecovery.stopAll()'));
assert.ok(module.includes('WirelessAdbTransport.connected(context)')&&module.includes('fun disableDebugging(target:String,consent:Boolean')&&!module.includes('WirelessAdbTransport.cleanup')&&module.includes('val verified=awaitDaemon()'));
assert.ok(wirelessPolicy.includes('const val LOOPBACK="127.0.0.1"')&&wirelessPolicy.includes('require(mode in setOf("--launch","--recover","--verify"))'));
assert.ok(read('scripts/bootstrap.sh').includes('com.qtools.WirelessAdbPairingService" android:exported="false"')&&read('scripts/prepare-wireless-adb.sh').includes('c849886ebc6d48e7b46d967e78a6bb65c90c3b74'));
console.log('PASS: Wireless ADB guided setup, notification pairing, local-only transport, encrypted identity, fixed launch/recovery and Shizuku fallback');

const wirelessModule=read('native/WirelessAdbModule.kt'),wirelessSettings=read('native/WirelessAdbSettings.kt');
assert.ok(wirelessModule.includes('WirelessAdbSettings.candidates(react,step,shutdown)')&&wirelessModule.includes('Toast.makeText'));
assert.ok(wirelessSettings.includes('DevelopmentSettingsDisabled')&&wirelessSettings.includes('ACTION_DEVICE_INFO_SETTINGS')&&wirelessSettings.includes('directWireless(c,dev)')&&!wirelessSettings.includes('QS_TILE_PREFERENCES')&&wirelessSettings.includes('PackageManager.GET_ACTIVITIES')&&wirelessSettings.includes('FLAG_SYSTEM'));
assert.ok(wirelessService.includes('WirelessAdbSettings.notificationIntent(c,step)'));
assert.ok(wirelessSettings.includes('com.vivo.settings.VivoSubSettings')&&wirelessSettings.includes('com.android.settings.development.AdbWirelessDebuggingFragment')&&wirelessSettings.includes('resolve(c,origin)')&&wirelessSettings.indexOf('resolve(c,origin)')<wirelessSettings.indexOf('for(pkg in packages)'));
assert.ok(providerUI.includes('onPress={startWireless}')&&providerUI.includes("void beginSetup('activate')")&&providerUI.includes("setSetup(active?'inspect':'activate')")&&providerUI.includes('onPress={completeSetup}'));
assert.ok(providerUI.includes('onShow={()=>setModalShown(true)}')&&providerUI.includes('if(!adb.developer)void openStep(1)')&&providerUI.includes('openedStep.current===1||openedStep.current===3'));
assert.ok(!providerUI.includes('title="1. Enable Developer Options" subtitle=')&&!providerUI.includes('title="2. Enable Wireless Debugging" subtitle='));
console.log('PASS: two-step modal first, system Settings routing, Device Info fallback, Toast instructions and foreground transition');

assert.ok(!providerUI.includes('manualPort')&&!providerUI.includes('Manual connection port')&&!providerUI.includes('portValue()'));
assert.ok(!wirelessPolicy.includes('manual:Int')&&!wirelessService.includes('Enter port + code')&&wirelessService.includes('phase=="code"&&WirelessAdbPolicy.validPort(port)'));
assert.ok(wirelessTransport.includes('current==port')&&wirelessTransport.includes('verifiedConnection(c,identity).use')&&wirelessTransport.includes('WirelessAdbPolicy.connectionPort(platformPort(),discovered)')&&wirelessTransport.includes('verifyShell(c,opened)')&&wirelessTransport.indexOf('verifyShell(c,opened)')<wirelessTransport.indexOf('return opened')&&wirelessTransport.includes('witness.verify(receipt')&&wirelessLauncher.includes('manualCall("verifyWireless"'));
assert.ok(read('native/DebuggingDisablePolicy.kt').includes('listOf(WIRELESS,DEVELOPER)')&&read('native/QToolsDaemonMain.kt').includes('DebuggingDisablePolicy.OP->')&&module.includes('client.status(2500);true')&&!wirelessLauncher.includes('--disable-debugging'));
assert.ok(read('native/DebuggingDisablePolicy.kt').includes('unset CLASSPATH QTOOLS_DAEMON_APK QTOOLS_DAEMON_TOKEN')&&read('native/DebuggingDisablePolicy.kt').includes('settings put global')&&module.includes('optJSONArray("results")')&&module.includes('put("detail"'));
console.log('PASS: code-only pairing, bounded rediscovery, verified automatic connection, no manual port input');

// Persistent-engine integration: activation proof is checked in the engine, and
// the UI and engine cannot race pairing credential writes or APK handovers.
const engineRpc=read('native/QpeMonitorRpc.kt');
assert.ok(engineRpc.includes('"startWirelessDaemon"->r.startDaemon(p,foreground,true')&&engineRpc.includes('"recoverWirelessDaemon"->r.forceStopDaemons(a.getBoolean("consent"),p,foreground,true)'));
assert.ok(module.includes('setOf("startDaemon","forceStopDaemons","startWirelessDaemon","recoverWirelessDaemon","prepareCommandActivation","disableDebugging")')&&module.includes('activationForeground(foreground)'));
assert.ok(wirelessTransport.includes('qtools-wireless-adb.lock')&&wirelessTransport.includes('file.channel.tryLock()')&&wirelessTransport.includes('exclusive(c)'));
assert.ok(daemonClient.includes('qtools-domain-handover.lock')&&daemonClient.includes('ensureCurrentDomain()'));
assert.ok(daemonMain.includes('check(compiler?.busy()!=true){"Waiting for the ART compilation job to finish"}')&&daemonMain.includes('hardwareLane.run { cpuAppsLane.run { tweaksLane.run {'));
assert.ok(!daemonWire.includes('file.hatch.')&&daemonWire.includes('"compiler.start"')&&daemonWire.includes('"frame.heartbeat"')&&daemonWire.includes('"tweaks.exchange"'));
console.log('PASS: Wireless ADB and Domain continuity integrated with private native engine, cross-process locks and active-work guards');

// Shell command activation: explicit foreground ticket issuance, exact UID check,
// no permanent Domain key in copied command or shell arguments, single claim,
// verified selection before opening the installed QTools activity.
const manualPolicy=read('native/ManualActivationPolicy.kt'),manualProvider=read('native/ManualDomainActivation.kt');
assert.ok(manualPolicy.includes('const val MODE="--manual-activate-stdin"')&&manualPolicy.includes('adb shell -T')&&manualPolicy.includes('pm path --user 0'));
assert.ok(manualPolicy.includes('now<deadline')&&manualPolicy.includes('used=true')&&manualPolicy.includes('token.fill(0)'));
assert.ok(manualProvider.includes('Binder.getCallingUid()==2000')&&manualProvider.includes('Binder.clearCallingIdentity()')&&manualProvider.includes('method in setOf("claim","complete","abort","verifyWireless")'));
assert.ok(manualProvider.includes('DaemonWire.seal(token,"response"')&&manualProvider.includes('DaemonProvider.beginGame();gateHeld=true')&&manualProvider.includes('DaemonProvider.selectActivated(c)'));
assert.ok(wirelessLauncher.includes('DaemonWire.open(token,"response"')&&wirelessLauncher.includes('manualCall("complete"')&&wirelessLauncher.indexOf('manualCall("complete"')<wirelessLauncher.indexOf('"/system/bin/am","start"'));
assert.ok(module.includes('android.content.ClipData.newPlainText("QTools activation command",command)')&&module.includes('android.content.extra.IS_SENSITIVE'));
assert.ok(engineRpc.includes('"prepareCommandActivation"->r.prepareCommandActivation(str("mode"),p,foreground)'));
assert.ok(read('scripts/bootstrap.sh').includes('android:permission="android.permission.DUMP" android:grantUriPermissions="false"'));
assert.ok(providerUI.includes('title="Activate Domain"')&&providerUI.includes('title="Manual activation"')&&providerUI.includes('bridge.prepareCommandActivation(manualMode)')&&providerUI.includes('bridge.cancelCommandActivation()'));
assert.ok(providerUI.includes('onRequestClose={dismissManual}')&&providerUI.includes('title="Cancel command"')&&providerUI.includes('Math.ceil(commandState.remainingMs/1000)')&&!providerUI.includes('{manualCommand}'));
assert.ok(manualPolicy.includes('class Failure')&&manualProvider.includes('putString("status",(e as? ManualActivationPolicy.Failure)')&&wirelessLauncher.includes('ManualActivationPolicy.stage("input_invalid")'));
assert.ok(providerUI.includes('shutdownSnapshot.connected&&')&&providerUI.includes('setShutdownSnapshot(null);setShutdownLaunching(true)')&&providerUI.includes("if(setup==='pair'||adb?.running)try"));
assert.ok(providerUI.includes('visible={shutdown!==null}')&&providerUI.includes('openShutdownSettings(step)')&&providerUI.includes("shutdown.target==='both'&&shutdownSnapshot.debugging")&&providerUI.includes('epoch===shutdownEpoch.current')&&wirelessSettings.includes('Turn off Developer Options, then return to QTools.'));
assert.ok(providerUI.includes('title="QTools Domain"')&&providerUI.includes('showDebugging=active&&adb?.supported===true')&&providerUI.includes('bridge.disableDebugging(target,true)')&&providerUI.includes('Turn off both')&&providerUI.includes('ModalFrame sheet onDismiss={dismissManual}')&&!providerUI.includes('<ScreenContext')&&!providerUI.includes('title="Advanced"'));
console.log('PASS: manual command activation, shell-only ticket handoff, encrypted credentials, native clipboard, and verified QTools auto-open');

assert.ok(sizeKeepRules.includes('-dontwarn com.android.org.conscrypt.SSLParametersImpl')&&sizeKeepRules.includes('-dontwarn org.apache.harmony.xnet.provider.jsse.SSLParametersImpl'));
console.log('PASS: exact legacy Conscrypt R8 compatibility rules');

 // Explicit activation paths are independent; Shizuku permission must resolve before starting.
 assert.ok(providerUI.includes('title="Wireless ADB"')&&providerUI.includes('onPress={startWireless}')&&providerUI.includes('title="Shizuku"')&&providerUI.includes("onPress={()=>void action('start')}")&&providerUI.includes('title="Manual activation"')&&providerUI.includes('onPress={openManual}'));
 assert.ok(providerUI.includes("disabled={blocked||!state||state.updatePending||!adb?.supported}")&&!providerUI.includes('onPress={()=>adb?.supported?start()'));
 const shizukuStart=providerUI.slice(providerUI.indexOf("if(kind==='start'){"),providerUI.indexOf("const s=JSON.parse(kind==='wirelessStart'"));
 assert.ok(shizukuStart.includes('await bridge.authorizeDomainActivation()')&&shizukuStart.includes('if(!granted)throw Error')&&shizukuStart.includes("activationBridge==='wrong_uid'")&&shizukuStart.includes("activationBridge==='offline'")&&shizukuStart.includes("activationBridge!=='ready'")&&!shizukuStart.includes('beginSetup'));
 assert.ok(providerUI.includes('if(s.connected!==true)throw Error')&&providerUI.includes('if(startConfirmed&&!s.connected)')&&providerUI.includes('Promise.allSettled'));
 assert.ok(module.includes('fun authorizeDomainActivation(promise: Promise)')&&module.includes('Shizuku.OnRequestPermissionResultListener')&&module.includes('if(requestCode==code)')&&module.includes('Shizuku.removeRequestPermissionResultListener(listener)')&&module.includes('main.postDelayed(timeout,30_000L)')&&module.includes('domainPermissionCancel?.invoke()'));
 console.log('PASS: separate Domain activation methods, explicit permission result, bounded cleanup, ADB UID guard and authenticated success');

// Decorative container outlines are removed without deleting interactive boundaries.
const designSurface=read('src/Design.tsx').split('export function Surface(')[1].split('export function ')[0];
assert.ok(designSurface.includes('backgroundColor:p.surface')&&!designSurface.includes('borderWidth'));
for(const path of ['src/FloatingNav.tsx','src/SegmentedPill.tsx','src/WelcomePopup.tsx'])assert.ok(!read(path).includes('borderWidth'),path);
assert.ok(!read('native/FilesScreen.kt').includes('BorderStroke')&&!read('native/SessionVisualReport.kt').includes('box(canvas,x,y,w,h,line,r,true)'));
assert.ok(screens.includes('borderColor:checked?p.accent:p.muted')&&read('src/FrameEngineScreen.tsx').includes('borderColor:p.line,borderRadius:10,paddingHorizontal:12'));
console.log('PASS: borderless cards, nav, sheets, native file surfaces and export; input and checkbox boundaries preserved');

// Dual HUD positioning and selection constraints are enforced below the UI.
const hudPolicy=read('native/HudPolicy.kt');
assert.ok(hudPolicy.includes('const val SECONDARY_LIMIT=10')&&hudPolicy.includes('take(SECONDARY_LIMIT)'));
assert.ok(hudPolicy.includes('fun mainMetrics')&&hudPolicy.includes('fun mainValue'));
assert.ok(overlayView.includes('FpsView(true)')&&overlayView.includes('getInsets(WindowInsets.Type.systemBars())')&&overlayView.includes('p.setFitInsetsTypes(0)'));
assert.ok(overlayView.includes('secondaryBounds!=bounds()')&&screens.includes('style.metrics.length>=10'));
assert.ok(screens.includes('sensorOptions')&&screens.includes('secondary?labelWidth+4+valueWidth'));

// Main HUD: the two battery toggles form one display group; secondary is unchanged.
assert.ok(hudPolicy.includes('const val BATTERY_GROUP="batteryGroup"')&&hudPolicy.includes('fun mainDisplayIds'));
assert.ok(overlayView.includes('Typeface.create("sans-serif",Typeface.NORMAL)')&&overlayView.includes('HudPolicy.mainSlot(id,labels)'));
assert.ok(overlayView.includes("canvas.drawLine(dividerX")&&overlayView.includes("HudPolicy.mainRowWidth(row,::slot)")&&overlayView.includes("val fitted=if(natural>budget)")&&!overlayView.includes('text("·",')&&!overlayView.includes("paint.style=Paint.Style.STROKE;paint.strokeWidth=0.8f"));
const previewModel=read("src/OverlayLayoutModel.ts");
assert.ok(previewModel.includes("MAIN_BATTERY_GROUP='batteryGroup'")&&screens.includes('mainHudSlot(id,labels)')&&screens.includes("MAIN_FPS_SIZE:MAIN_TEXT_SIZE")&&screens.includes("MAIN_DIVIDER_HEIGHT*scale"));
assert.ok(screens.includes("m[0]==='fps'&&labels?<NativeText")&&screens.includes("const combineBattery=!secondary"));

// Fixed spacing constants and per-metric width table must agree across native and preview.
for(const name of ['MAIN_SEPARATOR','MAIN_PADDING_X','MAIN_PADDING_Y','MAIN_ROW_HEIGHT','MAIN_MIN_HEIGHT','MAIN_LABEL_GAP','MAIN_FPS_SIZE','MAIN_TEXT_SIZE','MAIN_LABEL_SIZE','MAIN_DIVIDER_HEIGHT','MAIN_MULTI_RADIUS']){
 const native=Number(hudPolicy.match(new RegExp(name+'=(\\d+)f'))?.[1]);
 const preview=Number(previewModel.match(new RegExp(name+'=(\\d+)'))?.[1]);
 assert.ok(Number.isFinite(native)&&native===preview,name);
}
const slotCode=hudPolicy.slice(hudPolicy.indexOf('fun mainSlot('),hudPolicy.indexOf('fun mainWidthSample('));
const previewSlot=previewModel.slice(previewModel.indexOf('function mainHudSlot('),previewModel.indexOf('function mainRowWidth('));
const nativeTables=[...slotCode.matchAll(/when\(id\)\{/g)].map(m=>slotCode.slice(m.index+m[0].length).split('else->')[0]);
const previewTables=[...previewSlot.matchAll(/Record<string,number>=\{([^}]+)\}/g)].map(m=>JSON.parse('{'+m[1].replace(/(\w+):/g,'"$1":')+'}'));
for(let i=0;i<2;i++){
 const table={};
 for(const m of nativeTables[i].matchAll(/((?:"[^"]+"|BATTERY_GROUP)(?:,(?:"[^"]+"|BATTERY_GROUP))*)->(\d+)f/g)){
  for(const id of m[1].split(','))table[id==='BATTERY_GROUP'?'batteryGroup':JSON.parse(id)]=Number(m[2]);
 }
 assert.deepEqual(table,previewTables[i]);
}
assert.ok(overlayView.includes('mainFontWidths.getOrPut(id to labels)')&&overlayView.includes('measure.measureText(HudPolicy.mainWidthSample(id))'));
assert.ok(!overlayView.includes('measure.measureText(values'));
console.log('PASS: compact HUD geometry parity, fixed font bounds, stable slots and narrow-screen wrapping');

// Device-wide hardware demand survives FPS warm-up; actual FPS content still obeys the original live gate.
const cadence=read('native/PerformanceCadence.kt'),runtime=read('native/OverlayRuntime.kt');
assert.ok(cadence.includes('const val MEMORY_MS=2000L')&&cadence.includes('const val NETWORK_MS=2000L')&&cadence.includes('"storage" to 5000L'));
assert.ok(cadence.includes('const val CHECKPOINT_MS=1000L')&&cadence.includes('const val OVERLAY_MS=1000L'));
assert.ok(overlayView.includes('OverlayPolicy.hardwareMetrics(mode,config.metrics,secondaryMode,config.secondary.metrics)'));
assert.ok(overlayView.includes('view.update(if (live) json else JSONObject()')&&overlayView.includes('view.update(if (secondaryLive) json else JSONObject()'));
assert.ok(overlayView.includes('val raw=hardware')&&!overlayView.includes('if(sample!=0L)hardware'));
assert.ok(pillPolicy.includes('if(main!=DisplayMode.HIDDEN)mainMetrics')&&pillPolicy.includes('if(secondary!=DisplayMode.HIDDEN)secondaryMetrics'));
assert.ok(runtime.includes('hardwareValues=retainHardware(next,hardwareValues)')&&runtime.includes('values.token==demand.token'));
assert.ok(runtime.includes('at>=old.optLong("sampledAt",-1)'));
assert.ok(module.includes('overlayCache[group]=hardware.snapshot(group,recording=true)')&&module.includes('hardware.recordingSnapshots(groups,reportSampling=true)'));
assert.ok(read('native/DeviceMetrics.kt').includes('NetworkRatePolicy.rates(old,current,networkMaxGapMs)'));
assert.ok(hudPolicy.includes('group=="memory"||group=="network"->PerformanceCadence.FAST_GROUP_FRESHNESS_MS'));
assert.ok(read('native/ReportExport.kt').includes('"swapUsed","zramMemory"->1.073741824')&&read('native/VisualReport.kt').includes('Triple("zramMemory","ZRAM memory","GiB")'));
console.log('PASS: 2s memory/network cadence, shared counter baseline, retained hardware demand, original FPS gating and ZRAM exports');
