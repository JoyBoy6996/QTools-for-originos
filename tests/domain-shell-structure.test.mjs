import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const engine=read('native/ShellEngine.kt'),module=read('native/QToolsUtilities.kt'),wire=read('native/DaemonWire.kt'),server=read('native/QToolsDaemonMain.kt'),client=read('native/DaemonClient.kt'),screen=read('src/ShellScreen.tsx'),common=read('src/ToolCommon.tsx'),settings=read('src/Screens.tsx'),summary=read('src/SessionSummary.tsx'),presentation=read('src/ReportPresentation.ts'),renderer=read('native/SessionVisualReport.kt');
for(const op of ['shell.identity','shell.start','shell.read','shell.cancel','shell.ack'])assert.ok(wire.includes('"'+op+'"')&&server.includes('"'+op+'"'));
assert.ok(!wire.includes('"exec"')&&!wire.includes('"shell"'));
assert.ok(engine.includes('class ShellEngine')&&server.includes('private val shellEngine=ShellEngine()')&&server.includes('check(android.os.Process.myUid()==2000)')&&server.includes('DaemonWire.open(key,"request",sn,cn,encrypted)')&&server.includes('if(!s.inetAddress.isLoopbackAddress)return'));
assert.ok(engine.includes('proc.waitFor(30,TimeUnit.SECONDS)')&&!engine.includes('lastRead')&&!engine.includes('leased')&&engine.includes('Command already submitted'));
assert.ok(engine.includes('builder.environment().keys.removeAll')&&engine.includes('proc.destroyForcibly()')&&engine.includes('1024*1024'));
assert.ok(/\bval shellPool\s*=\s*ThreadPoolExecutor\(0,1,15,TimeUnit.SECONDS,SynchronousQueue<Runnable>\(\)/.test(client)&&client.includes('"shell.identity","shell.start","shell.read","shell.cancel","shell.ack"->shellPool')&&server.includes('shellLane.run')&&server.includes('ShellEngine()')&&server.includes('shellEngine.close()')&&server.includes('!shellEngine.busy()'));
assert.ok(module.includes('DaemonProvider.selected(context)')&&module.includes('check(provider=="daemon")')&&module.includes('shellForeground()'));
assert.ok(!module.includes('releaseShellInternal')&&!module.includes('cancelOwnedShell')&&module.includes('domainShell("shell.cancel"')&&module.includes('domainShell("shell.ack"'));
assert.ok(engine.includes('currentId():String?')&&engine.includes('cursor==j.sequence')&&server.includes('shellEngine.currentId()'));
assert.ok(screen.includes('tools.ackShell(result.id,result.cursor)')&&screen.includes('active.current?.id!==info.jobId')&&screen.includes('active.current={id:info.jobId,cursor:0}')&&!screen.includes('tools.releaseShell()'));
assert.ok(screen.includes("state!=='active')detach()")&&screen.includes('if(g!==generation.current)return')&&screen.includes("if(info.recoverable!==true)"));
assert.ok(screen.includes('tools.startShell(cmd,connectedProvider)')&&screen.includes('connectedProvider!==selected')&&!screen.includes('shizukuOnly')&&!common.includes('ADB Shell uses Shizuku independently'));
assert.ok(!settings.includes('<Row title="Diagnostics"')&&settings.includes('export function DiagnosticsPage'));
assert.ok(summary.includes('stroke={color.ring}')&&summary.includes('fill={color.value}')&&presentation.includes('valueColor:c.value')&&renderer.includes('m.optString("valueColor"'));
console.log('PASS: authenticated Domain shell, dedicated lane, fixed timeout, detached execution, provider ownership, resumable output, Settings cleanup and exact session palette export');

const app=read('src/App.tsx');
assert.ok(app.includes('name="Shell" component={ShellPage} options={{title:"ADB Shell",headerShown:false}}')&&app.includes("route.name==='Shell'||route.name==='AndroidShell'"));
assert.ok(screen.includes("connectedProvider!==expectedProvider")&&screen.includes("selectedRef.current!==expectedProvider")&&screen.includes("navigation.navigate('PrivilegeProvider')"));
assert.ok(!screen.includes('<ToolConnection')&&!screen.includes('QTools Shell · Non-PTY'));
assert.ok(screen.includes('paddingTop:inset.top')&&screen.includes('paddingBottom:keyboardVisible?4:inset.bottom+8')&&screen.includes('removeClippedSubviews={false}'));
assert.ok(screen.includes('tools.readShellClipboard()')&&module.includes('fun readShellClipboard')&&module.includes('clip.getItemAt(0).text')&&module.includes('shellForeground()'));
assert.ok(screen.includes('searchConsole(buffer,outputQuery)')&&screen.includes('buffer.lines.map(l=>l.text).join')&&screen.includes("tools.exportToolText('Shell Logs',transcript())"));
assert.ok(screen.includes('moveShellHistory(prefs.history')&&screen.includes("shortcut('History'")&&screen.includes("shortcut('Saved'")&&screen.includes("shortcut('Library'"));
assert.ok(screen.includes("busy?'Stop command':'Run command'")&&screen.includes('stopRef.current')&&!screen.includes('potentiallyMutating(cmd)'));
assert.ok(screen.includes('Exit expanded view')&&screen.includes('BackHandler.addEventListener')&&screen.includes('onSelectionChange'));
console.log('PASS: full-space terminal, Domain-only execution UI, explicit clipboard paste, retained transcript search/export, shortcuts, keyboard insets and cancellation');

// The terminal and command dock share a keyboard-aware flex viewport. Avoid
// adding raw IME height to the safe-area padding (double resize on Android).
assert.ok(screen.includes('<KeyboardAvoidingView behavior="padding" keyboardVerticalOffset={0} style={{flex:1')&&screen.includes('</KeyboardAvoidingView>'));
assert.ok(screen.includes('useState(()=>Keyboard.isVisible())')&&screen.includes("Keyboard.addListener('keyboardDidShow'")&&screen.includes("Keyboard.addListener('keyboardDidHide'")&&screen.includes('show.remove();hide.remove()'));
assert.ok(screen.indexOf('<KeyboardAvoidingView')<screen.indexOf('accessibilityLabel="Shell command"')&&screen.indexOf('accessibilityLabel="Shell command"')<screen.indexOf('</KeyboardAvoidingView>'));
assert.ok(screen.includes('<View style={{flex:1,minHeight:0}}>')&&!screen.includes('minHeight:40'));
console.log('PASS: IME-aware shell viewport, shrinking output, safe-area restoration and command dock placement');

const hardware=read('src/HardwareDetails.tsx');
const tile=settings.slice(settings.indexOf('function HardwareTile'),settings.indexOf('const shortcutInfo'));
assert.ok(!hardware.includes('Unavailable readings')&&!hardware.includes('Shizuku permissions')&&!hardware.includes('Hardware polling pauses outside this page.'));
assert.ok(hardware.includes('Thermal sensors')&&hardware.includes('graphAvailable')&&hardware.includes('available.map'));
assert.ok(!tile.includes('borderBottom')&&!tile.includes('Sampling…')&&tile.includes('HardwareBar amount={amount}')&&tile.includes("h.cpu==null?'-'"));
assert.ok(!screen.includes('Review shell command')&&!screen.includes('Clear terminal?')&&screen.includes("showDialog('Android shell access'"));
console.log('PASS: clean hardware detail and home tiles, instant shell commands and clear, one-time acknowledgement');
