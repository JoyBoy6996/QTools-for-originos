import assert from 'node:assert/strict';
import {readFileSync,existsSync} from 'node:fs';
import {domainSetupStep} from '../src/DomainSetupModel.ts';
const inactive={connected:false},active={connected:true};
for(const developer of [false,true])for(const debugging of [false,true])for(const saved of [false,true])for(const running of [false,true]){
 const adb={developer,debugging,saved,running};
 assert.equal(domainSetupStep(active,adb),4);
 assert.equal(domainSetupStep(inactive,adb),!developer?0:!debugging?1:!saved||running?2:3);
}
assert.equal(domainSetupStep(inactive,null),0);
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const screen=read('src/PrivilegeProviderScreen.tsx'),native=read('native/QToolsModule.kt'),launcher=read('native/QToolsAdbLauncher.kt'),boot=read('scripts/bootstrap.sh');
for(const path of ['native/ManualActivationPolicy.kt','native/ManualDomainActivation.kt','native/DaemonActivationService.kt','native/ToolsAccess.kt','scripts/start-qtools-daemon.sh'])assert.ok(!existsSync(new URL('../'+path,import.meta.url)),path);
assert.ok(!/Shizuku|Manual activation|setSubpage/.test(screen));
assert.ok(!/dev\.rikka\.shizuku|command-activation/.test(boot));
assert.ok(screen.includes('bridge.resetWirelessDomain(true)')&&screen.includes('bridge.recoverWirelessDaemon(true)'));
assert.ok(native.indexOf('check(result.getInt("remaining")==0)')<native.indexOf('if(reset)DaemonKey.clearAfterStop(context)'));
assert.ok(native.indexOf('if(existing!=null)')<native.indexOf('WirelessAdbTransport.launch(context,conn,key)'));
assert.ok(launcher.includes('println(WirelessAdbPolicy.START_MARKER)'));
assert.ok(native.includes('check(!checkpoint.isActive()&&monitorRemote==null)'));
console.log('PASS: all 16 setup combinations, active Domain reuse, wireless-only activation, exact recovery and reset ordering');
