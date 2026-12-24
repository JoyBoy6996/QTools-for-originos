import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {customOverlayHex,overlayColorHex,overlayPresets,hexToHsv,hsvToHex} from '../src/OverlayColorModel.ts';
import {ramGroups,ramBytes} from '../src/RamModel.ts';
import {appPrefs,filters,risks,sorts,selectApps} from '../src/ToolsModel.ts';
import {defaults,palette,ROOT_HEADER_FADE_HEIGHT,shortcutIds} from '../src/UIModel.ts';
import {modernIcon,modernIconPaths} from '../src/ModernIcons.ts';

const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const apk=read('src/ApkEditorScreen.tsx'),design=read('src/Design.tsx'),common=read('src/ToolCommon.tsx'),screens=read('src/Screens.tsx'),tweaks=read('src/SystemTweaksScreen.tsx'),manager=read('src/AppManager.tsx'),ram=read('src/RamMonitorScreen.tsx'),refresh=read('src/RefreshRateScreen.tsx');
assert.ok(apk.includes('<SegmentedPill items={tabs} selected={tab} disabled={busy} onSelect={switchTab}/>'));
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
assert.ok(nativeSettings.includes('OverlayPolicy.normalizeColor')&&read('native/FpsOverlayService.kt').includes('val accent = fpsAccent'));
const picker=read('src/OverlayColorPicker.tsx');
for(const field of ['Hue','Saturation','Brightness','HEX overlay colour','Apply colour','Cancel'])assert.ok(picker.includes(field));
assert.ok(screens.includes('return saved;')&&screens.includes('overlayColorHex(preview.color)'));
for(const sample of ['62°C','64°C','38°C'])assert.ok(screens.includes(sample),'Overlay preview must show Celsius units');
console.log('PASS: APK UI, legacy recovery boundaries, permissions and custom-overlay colour compatibility');

assert.ok(manager.includes('<SegmentedPill items={filters} selected={prefs.filter}')&&manager.includes('<FloatingPanel title="Filter & sort"')&&manager.includes('<FloatingPanel title="App Manager"'));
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
for(const name of ['JoyBoy','Mahesh','Aditya','##UNKNOWN','Atom','Soum'])assert.ok(screens.includes(name));
assert.ok(common.includes('borderRadius:999')&&design.includes('borderRadius:999'));
for(const tint of ['rgba(255,255,255,0.92)','rgba(20,20,20,0.86)','rgba(34,34,34,0.90)'])assert.ok(design.includes(tint)&&!read('src/FloatingNav.tsx').includes(tint));
assert.equal(defaults.mode,'AMOLED');assert.equal(defaults.accent,'Ice');assert.equal(palette(defaults,false).bg,'#000000');assert.equal(ROOT_HEADER_FADE_HEIGHT,24);
console.log('PASS: App Manager, refresh-rate states, auto-visible RAM, contributor names and shared theme controls');

// Unified selection dock and separated contributor identities.
const {segmentedLayout,segmentedScrollOffset}=await import('../src/SegmentedPillModel.ts');
const segmentUI=read('src/SegmentedPill.tsx');
assert.ok(segmentUI.includes('Animated.timing(position')&&segmentUI.includes('useNativeDriver:true')&&segmentUI.includes('if(reduce)'));
assert.ok(segmentUI.includes('numberOfLines={1}')&&segmentUI.includes('setLabelWidths')&&segmentUI.includes('items.map(item=>'));
assert.ok(ram.includes('<SegmentedPill items={filters} selected={filter} onSelect={setFilter}/>'));
assert.ok(![manager,ram,apk,common].some(s=>s.includes('PillRow')));
const appFilters=['All','User','System','Disabled','Removed'];
const ramFilters=['All','Apps','System'];
const apkTabs=['Common','Permissions','Manifest','Resources','Files','Signing'];
for(const items of [appFilters,ramFilters,apkTabs])for(const width of [160,240,272,320,360,418,480,800])for(const scale of [1,1.15,1.5,2]){
 const layout=segmentedLayout(width,items,scale);
 assert.ok(layout.cell>=48&&layout.contentWidth>=width-.01);
 assert.equal(layout.scrollable,layout.contentWidth>width+.5);
 for(let index=0;index<items.length;index++){
  const x=segmentedScrollOffset(index,layout.cell,width,items.length);
  assert.ok(x>=0&&x<=Math.max(0,layout.contentWidth-width)+.01);
  if(layout.cell<=width)assert.ok(index*layout.cell>=x-.01&&(index+1)*layout.cell<=x+width+.01);
 }
}
assert.equal(segmentedLayout(320,appFilters,1).scrollable,false);
assert.equal(segmentedLayout(418,appFilters,1).scrollable,false);
assert.equal(segmentedLayout(418,apkTabs,1).scrollable,true);
assert.equal(segmentedLayout(320,appFilters,2).scrollable,true);
assert.equal(segmentedLayout(320,appFilters,1,80).cell,90);
assert.equal(segmentedScrollOffset(-10,60,200,5),0);
assert.equal(segmentedScrollOffset(100,60,200,5),100);
const about=screens.slice(screens.indexOf('export function AboutPage'),screens.indexOf('export function DiagnosticsPage'));
assert.ok(about.includes("['Mahesh','Aditya','##UNKNOWN','Atom','Soum']")&&!about.includes('Mahesh & Aditya'));
assert.ok(about.includes('<Section>Contributors</Section>')&&about.includes("textAlign:'left'")&&about.includes('name="user"'));
for(const item of ['JoyBoy','Developer','Version {version}','communityLinks.support','communityLinks.donate'])assert.ok(about.includes(item));
assert.equal((about.match(/title="Source code"/g)??[]).length,1);
assert.ok(about.includes('subtitle="Star us on GitHub to support QTools"')&&about.includes('onPress={()=>open(repositoryPage)}')&&!about.includes('title="Star the repository"'));
console.log('PASS: adaptive equal-width animated selection dock, measured custom fonts and five independent contributor rows');

// Opaque navigation rather than translucent panels, and dedicated tool glyphs.
const dock=read('src/FloatingNav.tsx');
assert.ok(dock.includes('backgroundColor:p.surface')&&dock.includes('backgroundColor:p.raised')&&!dock.includes('rgba('));
for(const [name,icon] of [['Force Refresh Rate','hz'],['App Compiler','layers'],['Frame Interpolation & Super Resolution','frameGraph']]){
  assert.ok(screens.includes("name:'"+name+"',icon:'"+icon+"'")&&design.includes(icon+":'"));
}
assert.ok(screens.includes("RefreshRate:{label:'Refresh Rate',icon:'hz'}")&&screens.includes("FrameEngine:{label:'Frame Interpolation & Super Resolution',icon:'phosphor:chart-line-up'}"));
for(const group of ['processor','memory','battery','storage'])assert.ok(screens.includes("nav.navigate('Hardware',{group:'"+group+"'})"));
const tile=screens.slice(screens.indexOf('function HardwareTile('),screens.indexOf('const hardwareValue'));
assert.ok(tile.includes('borderRadius:16,backgroundColor:p.surface')&&tile.includes('minHeight:172')&&tile.includes('paddingHorizontal:12,paddingVertical:12')&&!tile.includes('borderBottom'));
const hardware=screens.slice(screens.indexOf('function LiveHardware('),screens.indexOf('const shortcutInfo'));
assert.ok(hardware.includes('color={p.good}')&&hardware.includes('size={12} color={tempColor}')&&hardware.includes("marginLeft:'auto'")&&hardware.includes("alignSelf:'flex-end'"));
assert.ok(hardware.includes('homeHardware(device)')&&hardware.includes('homeHardwareColumns(width,fontScale)')&&!hardware.includes('setInterval'));
console.log('PASS: opaque dock, three tool icons, access routes, battery green and bottom-right temperature');

// Quick access and relocated device information: exact shortcut coverage and a shared accent-aware vector renderer.
const shortcutRegistry=screens.slice(screens.indexOf('const shortcutInfo'),screens.indexOf('function QuickAccess'));
const shortcutUI=screens.slice(screens.indexOf('function QuickAccess'),screens.indexOf('function useHomePrivilege'));
const shortcutEntries=[...shortcutRegistry.matchAll(/(\w+):\{label:'[^']+',icon:'([^']+)'\}/g)];
assert.deepEqual(shortcutEntries.map(m=>m[1]).sort(),[...shortcutIds].sort());
assert.equal(new Set(shortcutEntries.map(m=>m[2])).size,shortcutIds.length);
for(const [,id,name] of shortcutEntries)if(name!=='hz')assert.equal(modernIcon(name)?.length,2,id);
for(const [name,paths] of Object.entries(modernIconPaths))assert.ok(paths.every(p=>p.startsWith('M')&&/^[\w.,+\-\s]+$/.test(p)),name);
assert.equal(modernIcon('phosphor:__proto__'),undefined);
assert.equal(modernIcon('hz'),undefined);
assert.ok(shortcutUI.includes('color={p.accent} size={28}')&&shortcutUI.includes('color={p.accent} size={24}'));
assert.ok(shortcutUI.includes('quickShortcuts(prefs.quickAccess)')&&shortcutUI.includes('save({quickAccess:[...draft]})')&&shortcutUI.includes('Array.from({length:4}'));
assert.ok(design.includes('tint=color??p.accent')&&design.includes('viewBox="0 0 256 256"')&&design.includes('opacity={0.2}'));
assert.ok(read('assets/licenses/phosphor-icons-MIT.txt').includes('Copyright (c) 2023 Phosphor Icons'));
const homeUI=screens.slice(screens.indexOf('function Home('),screens.indexOf('const LiveGraph='));
assert.ok(homeUI.includes('<Section>Connectivity</Section>')&&homeUI.includes('title="Access Domain"')&&homeUI.includes("nav.navigate('PrivilegeProvider')"));
for(const name of ['Hardware','Display','Network'])assert.ok(!homeUI.includes('title="'+name+'"'));
const deviceSettings=screens.slice(screens.indexOf('function Settings('),screens.indexOf('export function AppearancePage'));
const systemRows=deviceSettings.slice(deviceSettings.indexOf('<Section>System</Section>'));
assert.deepEqual([...systemRows.matchAll(/<Row title="([^"]+)"/g)].map(m=>m[1]),['Hardware','Display','Network','Permissions','About QTools']);
for(const group of ['processor','display','network'])assert.ok(systemRows.includes("nav.navigate('Hardware',{group:'"+group+"'})"));
for(const [,name] of systemRows.matchAll(/icon="(phosphor:[^"]+)"/g))assert.ok(modernIcon(name));
assert.ok(systemRows.includes("nav.navigate('Permissions')")&&systemRows.includes("nav.navigate('About')"));
console.log('PASS: modern shortcut icons, preserved Hz symbol, accent, Connectivity and settings navigation');
