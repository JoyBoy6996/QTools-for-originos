import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const engine=read('native/ShellService.kt'),module=read('native/QToolsUtilities.kt'),wire=read('native/DaemonWire.kt'),server=read('native/QToolsDaemonMain.kt'),client=read('native/DaemonClient.kt'),screen=read('src/ShellScreen.tsx'),common=read('src/ToolCommon.tsx'),settings=read('src/Screens.tsx'),summary=read('src/SessionSummary.tsx'),presentation=read('src/ReportPresentation.ts'),renderer=read('native/SessionVisualReport.kt');
for(const op of ['shell.identity','shell.start','shell.read','shell.cancel'])assert.ok(wire.includes('"'+op+'"')&&server.includes('"'+op+'"'));
assert.ok(!wire.includes('"exec"')&&!wire.includes('"shell"'));
assert.ok(engine.includes('class ShellEngine')&&engine.includes('private val engine=ShellEngine()')&&engine.includes('Binder.getCallingUid()==context.applicationInfo.uid'));
assert.ok(engine.includes('proc.waitFor(30,TimeUnit.SECONDS)')&&engine.includes('30_000L')&&engine.includes('8_000L')&&engine.includes('Command already submitted'));
assert.ok(engine.includes('builder.environment().keys.removeAll')&&engine.includes('proc.destroyForcibly()')&&engine.includes('1024*1024'));
assert.ok(/\bval shellPool\s*=\s*ThreadPoolExecutor\(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>\(\)/.test(client)&&client.includes('"shell.identity","shell.start","shell.read","shell.cancel"->shellPool')&&server.includes('shellLane.run')&&server.includes('ShellEngine(leased=true)')&&server.includes('shellEngine.close()')&&server.includes('!shellEngine.busy()'));
assert.ok(module.includes('DaemonProvider.selected(context)')&&module.includes('check(provider==(if(domain)"daemon" else "shizuku"))')&&module.includes('shellGeneration.incrementAndGet()')&&module.includes('shellForeground()'));
assert.ok(module.includes('shellId=id')&&module.includes('domainShell("shell.cancel"')&&module.includes('check(DaemonProvider.selected(context)==domain)'));
assert.ok(screen.includes('tools.startShell(cmd,connectedProvider)')&&screen.includes('connectedProvider!==selected')&&!screen.includes('shizukuOnly')&&!common.includes('ADB Shell uses Shizuku independently'));
assert.ok(!settings.includes('<Row title="Diagnostics"')&&settings.includes('export function DiagnosticsPage'));
assert.ok(summary.includes('stroke={color.ring}')&&summary.includes('fill={color.value}')&&presentation.includes('valueColor:c.value')&&renderer.includes('m.optString("valueColor"'));
console.log('PASS: authenticated Domain shell, dedicated lane, fixed timeout, read lease, provider ownership, lifecycle cancellation, Settings cleanup and exact session palette export');

const app=read('src/App.tsx');
assert.ok(app.includes('name="Shell" component={ShellPage} options={{title:"ADB Shell",headerShown:false}}')&&app.includes("route.name==='Shell'?"));
assert.ok(screen.includes("connectedProvider!=='daemon'")&&screen.includes("selectedRef.current!=='daemon'")&&screen.includes("navigation.navigate('PrivilegeProvider')"));
assert.ok(!screen.includes('<ToolConnection')&&!screen.includes('QTools Shell · Non-PTY'));
assert.ok(screen.includes('paddingTop:inset.top')&&screen.includes('paddingBottom:keyboardVisible?4:inset.bottom+8')&&screen.includes('removeClippedSubviews={false}'));
assert.ok(screen.includes('tools.readShellClipboard()')&&module.includes('fun readShellClipboard')&&module.includes('clip.getItemAt(0).text')&&module.includes('shellForeground()'));
assert.ok(screen.includes('searchConsole(buffer,outputQuery)')&&screen.includes('buffer.lines.map(l=>l.text).join')&&screen.includes("tools.exportToolText('Shell Logs',transcript())"));
assert.ok(screen.includes('moveShellHistory(prefs.history')&&screen.includes("shortcut('History'")&&screen.includes("shortcut('Saved'")&&screen.includes("shortcut('Library'"));
assert.ok(screen.includes("busy?'Stop command':'Run command'")&&screen.includes('stopRef.current')&&screen.includes('potentiallyMutating(cmd)'));
assert.ok(screen.includes('Exit expanded view')&&screen.includes('BackHandler.addEventListener')&&screen.includes('onSelectionChange'));
console.log('PASS: full-space terminal, Domain-only execution UI, explicit clipboard paste, retained transcript search/export, shortcuts, keyboard insets and cancellation');

// The terminal and command dock share a keyboard-aware flex viewport. Avoid
// adding raw IME height to the safe-area padding (double resize on Android).
assert.ok(screen.includes('<KeyboardAvoidingView behavior="padding" keyboardVerticalOffset={0} style={{flex:1')&&screen.includes('</KeyboardAvoidingView>'));
assert.ok(screen.includes('useState(()=>Keyboard.isVisible())')&&screen.includes("Keyboard.addListener('keyboardDidShow'")&&screen.includes("Keyboard.addListener('keyboardDidHide'")&&screen.includes('show.remove();hide.remove()'));
assert.ok(screen.indexOf('<KeyboardAvoidingView')<screen.indexOf('accessibilityLabel="Shell command"')&&screen.indexOf('accessibilityLabel="Shell command"')<screen.indexOf('</KeyboardAvoidingView>'));
assert.ok(screen.includes('<View style={{flex:1,minHeight:0}}>')&&!screen.includes('minHeight:40'));
console.log('PASS: IME-aware shell viewport, shrinking output, safe-area restoration and command dock placement');
