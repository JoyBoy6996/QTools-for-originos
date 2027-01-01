import assert from 'node:assert/strict';
import {toolColumnCount,toolRows,toolMatches,toolGridTitleLines,toolsSearchBottom,TOOLS_DOCK_GAP} from '../src/ToolsLayout.ts';
import {modes,accents,accentLabel,accentColor,defaults,preferences,palette,ROOT_HEADER_FADE_HEIGHT,appendLive,percent,numberText,duration,quickShortcuts,defaultShortcuts,homeHardware,homeTemperatureColor,homeHardwareColumns} from '../src/UIModel.ts';
function luminance(hex){
  const rgb=hex.slice(1).match(/../g).map(x=>parseInt(x,16)/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4);
  return .2126*rgb[0]+.7152*rgb[1]+.0722*rgb[2];
}
function contrast(a,b){const x=luminance(a),y=luminance(b);return (Math.max(x,y)+.05)/(Math.min(x,y)+.05);}
assert.deepEqual(preferences(null),defaults);
assert.equal(defaults.mode,'AMOLED');
assert.equal(defaults.accent,'Ice');
assert.equal(palette(defaults,false).accent,'#ABE0F6');
assert.equal(palette({...defaults,mode:'Light'},false).accent,'#28627A');
assert.equal(accentLabel('Ice'),'Sky Blue');
assert.equal(preferences({accent:'Ice'}).accent,'Ice');
for(const accent of accents.filter(a=>a!=='Ice'))assert.equal(accentLabel(accent),accent);
assert.deepEqual(preferences({mode:'Light',accent:'Monochrome',haptics:false}),{...defaults,mode:'Light',accent:'Monochrome',haptics:false});
assert.deepEqual(preferences({mode:'invalid',accent:'pink',haptics:false}),{...defaults,haptics:false});
let combos=0;
for(const mode of modes)for(const accent of accents)for(const systemLight of [false,true]){
  const p=palette({mode,accent,haptics:true},systemLight);
  for(const bg of [p.bg,p.surface,p.raised]){
    for(const fg of [p.ink,p.muted,p.accent,p.danger,p.good,p.warning])assert.ok(contrast(fg,bg)>=4.5,`${mode}/${accent}: ${fg} on ${bg} = ${contrast(fg,bg)}`);
  }
  assert.ok(contrast(p.onAccent,p.accent)>=4.5);
  combos++;
}
// The welcome version pill uses a 0x1A alpha accent over the current theme surface.
function blendWelcomeTint(accent,surface){
  const fg=accent.slice(1).match(/../g).map(x=>parseInt(x,16)),bg=surface.slice(1).match(/../g).map(x=>parseInt(x,16));
  return '#'+bg.map((x,i)=>Math.round(x+(fg[i]-x)*26/255).toString(16).padStart(2,'0')).join('');
}
for(const mode of modes)for(const accent of accents)for(const systemLight of [false,true]){
  const p=palette({mode,accent,haptics:true},systemLight);
  assert.ok(contrast(p.accent,blendWelcomeTint(p.accent,p.surface))>=4.5,mode+'/'+accent+' version pill contrast');
  assert.ok(contrast(p.danger,p.raised)>=4.5,mode+'/'+accent+' donate heart contrast');
  assert.ok(contrast(p.muted,p.surface)>=4.5,mode+'/'+accent+' Close contrast');
}
console.log('PASS: theme-adaptive welcome version pill, donate icon and Close contrast');
assert.equal(ROOT_HEADER_FADE_HEIGHT,24);
for(const mode of modes)for(const accent of accents)for(const systemLight of [false,true]){
 const p=palette({mode,accent,haptics:true},systemLight);
 assert.match(p.bg,/^#[0-9A-F]{6}$/i);
 for(const fg of [accentColor('Mint',p.light),p.light?'#B91C1C':'#EF5350',p.muted])
  assert.ok(contrast(fg,p.bg)>=4.5,mode+'/'+accent+' access status contrast');
}
console.log('PASS: root header fade height and access-status contrast for all 48 theme combinations');
assert.equal(palette(defaults,false).bg,'#000000');
assert.equal(palette({...defaults,mode:'System'},true).light,true);
assert.equal(palette({...defaults,mode:'System'},false).light,false);
let points=[];
points=appendLive(points,1000,60);points=appendLive(points,1500,null);points=appendLive(points,2000,0);
assert.deepEqual(points.map(x=>x.fps),[60,null,0]);
assert.deepEqual(appendLive(points,1500,120),points);
assert.equal(appendLive(points,2500,NaN).at(-1).fps,null);
assert.equal(appendLive(points,2500,-2).at(-1).fps,null);
assert.deepEqual(appendLive(points,3000,144,true),[{at:3000,fps:144}]);
for(let i=1;i<200;i++)points=appendLive(points,3000+i*500,120);
assert.ok(points.length<=61);assert.ok(points.at(-1).at-points[0].at<=30000);
assert.equal(percent(1,0),null);assert.equal(percent(null,100),null);assert.equal(percent(200,100),100);assert.equal(percent(30,100),30);
assert.equal(numberText(0),'0.0');assert.equal(numberText(null),'-');
assert.equal(duration(648575000),'7d 12h 9m 35s');assert.equal(duration(66000),'1m 6s');assert.equal(duration(undefined),'-');
console.log('PASS: '+combos+' theme/accent/system combinations, text contrast, validated preferences, bounded live series and formats');

const {accessMessage}=await import('../src/UIModel.ts');assert.equal(accessMessage('QTools Daemon disconnected'),'QTools Domain disconnected');assert.equal(accessMessage('Privilege provider changed'),'Access changed');

assert.deepEqual(quickShortcuts(undefined),defaultShortcuts);
assert.deepEqual(quickShortcuts([]),[]);
assert.deepEqual(quickShortcuts(['FPS','Games','FPS','bogus','Shell','RamMonitor','BatteryMonitor']),['FPS','Games','Shell','RamMonitor']);
assert.deepEqual(preferences({quickAccess:['Shell','FPS']}).quickAccess,['Shell','FPS']);

// Native File Manager receives both resolved palettes from this same model.
{
 const model=await import('../src/UIModel.ts');
 let combinations=0;
 for(const mode of model.modes)for(const accent of model.accents){
  const prefs=model.preferences({mode,accent,haptics:false});
  const packet=JSON.parse(JSON.stringify({light:model.palette(prefs,true),dark:model.palette(prefs,false),haptics:prefs.haptics,reduce:true}));
  for(const palette of [packet.light,packet.dark])for(const key of ['bg','surface','raised','ink','muted','line','accent','onAccent','danger','good','warning'])assert.match(palette[key],/^#[0-9a-fA-F]{6}$/);
  assert.equal(packet.light.light,mode==='Light'||mode==='System');
  assert.equal(packet.dark.light,mode==='Light');
  if(mode!=='System')assert.deepEqual(packet.light,packet.dark);
  assert.equal(packet.haptics,false);assert.equal(packet.reduce,true);combinations++;
 }
 assert.equal(combinations,24);
 console.log('PASS: 24 shared File Manager theme/accent combinations');
}

// Tools grid: equal columns at ordinary widths, one column at large fonts/narrow widths.
assert.equal(toolColumnCount(320,1),2);
assert.equal(toolColumnCount(319,1),1);
assert.equal(toolColumnCount(400,1.3),2);
assert.equal(toolColumnCount(400,1.31),1);
assert.deepEqual(toolRows([1,2,3,4,5],2),[[1,2],[3,4],[5]]);
assert.deepEqual(toolRows([1,2,3],1),[[1],[2],[3]]);
assert.deepEqual(toolRows([],2),[]);
assert.deepEqual(toolRows([1],2),[[1]]); // search returns a single half-width card
assert.equal(toolGridTitleLines(396,1,2),1);
assert.equal(toolGridTitleLines(320,1,2),2);
assert.equal(toolGridTitleLines(396,1.3,2),2);
assert.equal(toolGridTitleLines(319,1.5,1),1);
const searchableTool={name:'APK Editor',subtitle:'Edit resources · Rebuild & sign',tag:'BETA'};
for(const query of ['','   ','apk',' REBUILD ','beta'])assert.ok(toolMatches(searchableTool,query));
assert.ok(!toolMatches(searchableTool,'games'));
for(const mode of modes)for(const accent of accents)for(const systemLight of [false,true]){
 const p=palette({mode,accent,haptics:true},systemLight);
 // The 0x18 alpha semantic badge background composites over the header.
 const blend=(fg,bg)=>'#'+fg.slice(1).match(/../g).map((part,i)=>Math.round(parseInt(part,16)*24/255+parseInt(bg.slice(1+i*2,3+i*2),16)*231/255).toString(16).padStart(2,'0')).join('');
 for(const color of [p.danger,p.warning])assert.ok(contrast(color,blend(color,p.bg))>=4.5);
}
console.log('PASS: Tools responsive grid, odd/empty rows, search and semantic badge contrast');

import {featureIds,hiddenSlots,timeoutMs,validScale,durationText,toggleState,verifiedProviderUid} from '../src/TweaksModel.ts';
assert.deepEqual(featureIds,['boost','enhancedTouch','clock','icons','rotation','animation','brightness','timeout','dpi']);
assert.ok(!featureIds.includes('touch'));
assert.deepEqual([...hiddenSlots('future,wifi,wifi')],['future','wifi']);
assert.equal(timeoutMs('10','0'),600000);
assert.equal(timeoutMs('1','60'),null);
assert.equal(timeoutMs('99999999','0'),null);
assert.equal(validScale('0.25'),true);
assert.equal(validScale('1e2'),false);
assert.equal(durationText('600000'),'10 min');
assert.equal(toggleState({features:{boost:{supported:true}},values:{POWER_TYPE:'5',POWER_SECURE:'8'}},'boost'),'partial');
assert.equal(toggleState({features:{rotation:{supported:true}},values:{ROTATION:'0'}},'rotation'),'on');
assert.equal(quickShortcuts(['SystemTweaks'])[0],'SystemTweaks');
console.log('PASS: System Tweaks model, input validation, icon parsing and shortcut');

assert.deepEqual([...hiddenSlots('null')],[]);
assert.equal(verifiedProviderUid({provider:'daemon',connected:true,authorized:true,uid:2000},'daemon'),2000);
assert.equal(verifiedProviderUid({provider:'daemon',connected:false,authorized:true,uid:2000},'daemon'),undefined);
assert.equal(verifiedProviderUid({provider:'daemon',connected:true,authorized:true,uid:2000},'shizuku'),undefined);
console.log('PASS: independent System Tweaks connection state and null-like icon row');

assert.deepEqual(quickShortcuts(['RamBoost','RamMonitor','RamBoost']),['RamBoost','RamMonitor']);

const {TAB_SLIDE_MS,SWIPE_EDGE,swipeIntent,swipeInside,dragTab,releaseTab,trackPresentation,pairPresentation,pageTranslation}=await import('../src/TabSwipeModel.ts');
assert.equal(TAB_SLIDE_MS,280);
for(const [dx,dy,want] of [[0,0,'pending'],[8,3,'pending'],[-18,4,'horizontal'],[18,17,'vertical'],[6,20,'vertical'],[20,0,'horizontal']])assert.equal(swipeIntent(dx,dy),want);
for(const width of [240,360,450,800]){
 assert.equal(swipeInside(SWIPE_EDGE-1,width),false);
 assert.equal(swipeInside(width-SWIPE_EDGE+1,width),false);
 assert.equal(swipeInside(width/2,width),true);
 for(let i=0;i<4;i++){
  for(const direction of [-1,1]){
   const target=Math.max(0,Math.min(3,i+direction)),dx=-direction*width;
   assert.equal(dragTab(i,dx*2,width,4,'page'),target);
   assert.equal(releaseTab(i,dx*.24,0,width,4,'page'),i);
   assert.equal(releaseTab(i,dx*.26,0,width,4,'page'),target);
   assert.equal(releaseTab(i,dx*.08,-direction*.9,width,4,'page'),target);
   assert.equal(releaseTab(i,dx*.08,direction*.9,width,4,'page'),i);
   const track=trackPresentation(i,4,'page');
   assert.ok(track.indices.includes(target)&&track.indices.every(j=>Math.abs(i-j)<=1));
   if(i!==target){
    const range=pageTranslation(target,width,track);
    const at=x=>range.outputRange[0]+(range.outputRange[1]-range.outputRange[0])*(x-range.inputRange[0])/(range.inputRange[1]-range.inputRange[0]);
    assert.ok(Math.abs(at(i)-direction*width)<1e-8&&Math.abs(at(target))<1e-8);
   }
  }
  for(let j=0;j<4;j++)if(i!==j){
   const pair=pairPresentation(i,j),dir=Math.sign(j-i);
   assert.deepEqual(pair.indices,[i,j]);
   for(const page of [i,j]){
    const {inputRange:input,outputRange:output}=pageTranslation(page,width,pair);
    assert.ok(input[0]<input[1]);
    const at=x=>output[0]+(output[1]-output[0])*(x-input[0])/(input[1]-input[0]);
    assert.ok(Math.abs(at(i)-(page===i?0:dir*width))<1e-8);
    assert.ok(Math.abs(at(j)-(page===i?-dir*width:0))<1e-8);
   }
  }
 }
}
assert.deepEqual(trackPresentation(1,4,'dock').indices,[0,1,2,3]);
assert.equal(releaseTab(0,290,0,100,4,'dock'),3);
assert.equal(releaseTab(3,-290,0,100,4,'dock'),0);
assert.equal(releaseTab(2,NaN,NaN,0,4,'page'),2);
console.log('PASS: tab gesture direction, fling, snap-back, bounds, reserved edges and synchronized track/pair transforms across four screen widths');

// Home and every other root tab must recover the verified access status after
// returning from a separate native Activity (e.g. File Manager).
import {providerStatusMode,providerForegroundHandler} from '../src/ProviderStatusPolicy.ts';
for(const route of ['Home','Tools','FPS','Settings','GameMode'])assert.equal(providerStatusMode(route),'periodic');
assert.equal(providerStatusMode('PrivilegeProvider'),'once');
for(const route of ['FileManager','Shell','AppManager','Hardware','Session'])assert.equal(providerStatusMode(route),'idle');
const providerEvents=[];
const providerForeground=providerForegroundHandler(true,()=>providerEvents.push('invalidate'),()=>providerEvents.push('probe'));
for(const state of ['active','inactive','background','background','active','active'])providerForeground(state);
assert.deepEqual(providerEvents,['invalidate','probe']);
providerForeground('background');providerForeground('active');
assert.deepEqual(providerEvents,['invalidate','probe','invalidate','probe']);
const coldProviderEvents=[];
const coldProviderForeground=providerForegroundHandler(false,()=>coldProviderEvents.push('invalidate'),()=>coldProviderEvents.push('probe'));
coldProviderForeground('background');coldProviderForeground('active');
assert.deepEqual(coldProviderEvents,['probe']);
console.log('PASS: shared provider status on all main tabs, native activity return and foreground transition deduplication');

// Hardware dashboard uses actual GiB, MHz and battery fields; never invents missing values.
const h=homeHardware({cpuUsage:28,cpuFrequency:2840,ramUsed:4.2,ramTotal:8,storageUsed:112,storageTotal:256,batteryPercent:78,batteryCycles:69,batteryC:36.5});
assert.equal(h.cpu,28);assert.equal(h.clockGHz,2.84);assert.equal(h.memory.available,3.8);assert.equal(h.memory.percent,52.5);assert.equal(h.storage.available,144);assert.equal(h.battery,78);assert.equal(h.cycles,69);
const missing=homeHardware(null);assert.equal(missing.cpu,null);assert.equal(missing.memory.percent,null);assert.equal(missing.battery,null);assert.equal(missing.temperature,null);
const invalid=homeHardware({cpuUsage:101,cpuFrequency:-1,ramUsed:9,ramTotal:8,storageUsed:-1,storageTotal:0,batteryPercent:-1,batteryCycles:1.5,batteryC:NaN});
assert.equal(invalid.cpu,null);assert.equal(invalid.clockGHz,null);assert.equal(invalid.memory.used,null);assert.equal(invalid.storage.percent,null);assert.equal(invalid.battery,null);assert.equal(invalid.cycles,null);assert.equal(invalid.temperature,null);
const zero=homeHardware({cpuUsage:0,batteryPercent:0,batteryCycles:0,ramUsed:0,ramTotal:8});assert.equal(zero.cpu,0);assert.equal(zero.battery,0);assert.equal(zero.cycles,0);assert.equal(zero.memory.percent,0);
for(const light of [false,true]){
  const p=palette({...defaults,mode:light?'Light':'AMOLED'},light);
  for(const temp of [32,36.5,42])assert.equal(homeTemperatureColor(temp,light,p.ink,p.muted),p.ink);
  assert.equal(homeTemperatureColor(null,light,p.ink,p.muted),p.muted);
  assert.equal(homeTemperatureColor(31.9,light,p.ink,p.muted),light?'#005D9F':'#83C7FF');
  assert.equal(homeTemperatureColor(42.1,light,p.ink,p.muted),light?'#A92B36':'#F56969');
  for(const temp of [31.9,32,42,42.1])assert.ok(contrast(homeTemperatureColor(temp,light,p.ink,p.muted),p.bg)>=4.5);
}
assert.equal(homeHardwareColumns(360,1),2);assert.equal(homeHardwareColumns(320,1),1);assert.equal(homeHardwareColumns(420,1.5),1);
console.log('PASS: actual hardware units, missing and zero readings, validated capacity, inclusive temperature boundaries and responsive grid');
// The actual visible gap is independent of differing safe-area offsets and dock heights.
assert.equal(TOOLS_DOCK_GAP,2);
for(const [pagerBottom,dockTop] of [[760,675],[736,675],[800,710],[400,330],[760.5,683.25],[712,712]]){
 const bottom=toolsSearchBottom(pagerBottom,dockTop,88);
 assert.equal(dockTop-(pagerBottom-bottom),2);
}
assert.equal(toolsSearchBottom(null,null,88),90);
assert.equal(toolsSearchBottom(760,null,64),66);
assert.equal(toolsSearchBottom(null,675,64),66);
assert.equal(toolsSearchBottom(700,720,88),0);
assert.equal(toolsSearchBottom(null,null,-10),0);
console.log('PASS: Tools search pill measured 2dp dock gap and initial layout fallback');
