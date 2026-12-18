import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {customOverlayHex,overlayColorHex,overlayPresets,hexToHsv,hsvToHex} from '../src/OverlayColorModel.ts';
import {ramGroups,ramBytes} from '../src/RamModel.ts';
import {appPrefs,filters,risks,sorts,selectApps} from '../src/ToolsModel.ts';
import {defaults,palette,ROOT_HEADER_FADE_HEIGHT} from '../src/UIModel.ts';

const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const apk=read('src/ApkEditorScreen.tsx'),design=read('src/Design.tsx'),common=read('src/ToolCommon.tsx'),screens=read('src/Screens.tsx'),tweaks=read('src/SystemTweaksScreen.tsx'),manager=read('src/AppManager.tsx'),ram=read('src/RamMonitorScreen.tsx'),refresh=read('src/RefreshRateScreen.tsx');
assert.match(apk,/<PillRow>\{tabs.map/);
for(const label of ['Common','Permissions','Manifest','Resources','Files','Signing'])assert.ok(apk.includes("'"+label+"'"));
for(const button of ['Undo','Redo','Refresh workspace','All projects','Build & sign APK'])assert.ok(apk.includes('title="'+button+'"'));
assert.ok(!tweaks.includes('Previous touch settings recovery')&&!tweaks.includes('Restore previous touch settings'));
assert.ok(tweaks.includes('Restore Original Settings')&&tweaks.includes('state.retiredTouchBackup')&&tweaks.includes("restore('all')"));
const permission=screens.slice(screens.indexOf('export function PermissionsPage'),screens.indexOf('export function AboutPage'));
for(const action of ["requestConnection('overlay')","requestConnection('notifications')","requestConnection('shizuku')","nav.navigate('PrivilegeProvider')",'openBatterySettings()','Linking.openSettings()','Background restrictions'])assert.ok(permission.includes(action),action);
assert.ok(permission.includes('q.providerStatus')&&permission.includes('background.active'));

assert.deepEqual(Object.keys(overlayPresets),['white','mint','cyan','amber']);
const native=read('native/OverlayPolicy.kt'),nativeSettings=read('native/OverlaySettings.kt');
for(const [name,hex] of Object.entries(overlayPresets)){
 assert.equal(overlayColorHex(name),hex);
 assert.ok(native.toLowerCase().includes('0xff'+hex.slice(1).toLowerCase()),name);
}
for(const value of [null,123,'red','__proto__','#123','#12345678','#ABCDEF\n',' #123456','#12345G','#123456 '])assert.equal(customOverlayHex(value),null);
assert.equal(customOverlayHex('#abcdef'),'#ABCDEF');
for(let i=0;i<65536;i+=19){
 const hex='#'+((i*257)%0x1000000).toString(16).padStart(6,'0').toUpperCase();
 assert.equal(hsvToHex(hexToHsv(hex)),hex);
}
assert.equal(hsvToHex({h:360,s:100,v:100}),'#FF0000');
assert.equal(hsvToHex({h:120,s:100,v:100}),'#00FF00');
assert.equal(hsvToHex({h:240,s:100,v:100}),'#0000FF');
assert.equal(hsvToHex({h:0,s:100,v:0}),'#000000');
assert.ok(nativeSettings.includes('OverlayPolicy.normalizeColor')&&read('native/FpsOverlayService.kt').includes('val accent = style.textColor'));
const picker=read('src/OverlayColorPicker.tsx');
for(const field of ['Hue','Saturation','Brightness','HEX overlay colour','Apply colour','Cancel'])assert.ok(picker.includes(field));
assert.ok(screens.includes('return saved;')&&screens.includes('overlayColorHex(preview.color)'));
console.log('PASS: APK UI, legacy recovery boundaries, permissions and custom-overlay colour compatibility');

assert.ok(manager.includes('<PillRow>{filters.map')&&manager.includes('<FloatingPanel title="Filter & sort"')&&manager.includes('<FloatingPanel title="App Manager"'));
for(const key of ['risk','sort','descending'])assert.ok(manager.includes('prefs.'+key));
assert.equal(filters.length,5);assert.equal(risks.length,8);assert.equal(sorts.length,4);
assert.deepEqual(appPrefs(null),{filter:'All',risk:'All risks',sort:'Name',descending:false});
const apps=[{pkg:'a',label:'Alpha',risk:'Recommended',system:false,installed:true,enabled:true,apkBytes:10},{pkg:'b',label:'Beta',risk:'Critical',system:true,installed:true,enabled:true,apkBytes:100}];
assert.deepEqual(selectApps(apps,'All','All risks','','APK size',true).map(a=>a.pkg),['b','a']);
assert.deepEqual(selectApps(apps,'All','Critical','','Name',false).map(a=>a.pkg),['b']);
assert.ok(manager.includes("ask('forceStop')")&&manager.includes('actionDenied(a,action)')&&manager.includes('prefsQueue.current'));
for(const label of ['Requested rate','Maximum','Restore on reboot','Reset to system default'])assert.ok(refresh.includes(label));
assert.ok(refresh.includes('status.pending')&&refresh.includes('native.apply(choice)')&&refresh.includes('native.setRestoreOnBoot')&&refresh.includes('native.reset()'));
assert.ok(!ram.includes('showProcesses')&&ram.includes('data={q.running?[]:groups}')&&ram.includes('onRefresh={refresh}')&&ram.includes('procLoop.dispose()'));
const rows=[{pid:1,uid:2000,name:'sys',rssKiB:50,pssKiB:null,packageName:null,label:'System',system:true},{pid:2,uid:10001,name:'app',rssKiB:250,pssKiB:200,packageName:'test.app',label:'App',system:false}];
assert.equal(ramGroups(rows,'All','')[0].label,'App');
assert.equal(ramGroups(rows,'System','')[0].label,'System');
assert.deepEqual(ramBytes(rows.slice(0,1)),{bytes:50*1024,metric:'RSS'});
for(const name of ['JoyBoy','Mahesh & Aditya','Legend Junior','Atom','Soum'])assert.ok(screens.includes(name));
assert.ok(common.includes('borderRadius:999')&&common.includes("flexGrow:1,justifyContent:'center'")&&design.includes('borderRadius:999'));
for(const tint of ['rgba(255,255,255,0.92)','rgba(20,20,20,0.86)','rgba(34,34,34,0.90)'])assert.ok(design.includes(tint)&&read('src/FloatingNav.tsx').includes(tint));
assert.equal(defaults.mode,'AMOLED');assert.equal(defaults.accent,'Ice');assert.equal(palette(defaults,false).bg,'#000000');assert.equal(ROOT_HEADER_FADE_HEIGHT,24);
console.log('PASS: App Manager, refresh-rate states, auto-visible RAM, contributor names and shared theme controls');
