import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {MAIN_BATTERY_GROUP,MAIN_SEPARATOR,MAIN_PADDING_X,MAIN_ROW_HEIGHT,MAIN_PADDING_Y,mainHudSlot,mainRowWidth,mainRows,mainRadius,mainHudHeight} from '../src/OverlayLayoutModel.ts';
const ids=['fps','average','low','cpuUsage','gpuUsage','ramPercent','batteryC','batteryPowerW'];
for(let mask=1;mask<(1<<ids.length);mask++){
 const selected=ids.filter((_,i)=>mask&(1<<i));
 const display=selected.includes('batteryC')&&selected.includes('batteryPowerW')?selected.filter(id=>id!=='batteryPowerW').map(id=>id==='batteryC'?MAIN_BATTERY_GROUP:id):selected;
 for(const labels of [true,false])for(const layout of ['pill','stacked'])for(const width of [160,320,450,800]){
  const slot=id=>mainHudSlot(id,labels);
  const rows=mainRows(display,layout,width-2*MAIN_PADDING_X+MAIN_SEPARATOR,slot);
  assert.deepEqual(rows.flat().toSorted(),display.toSorted());
  assert.ok(rows.every(row=>mainRowWidth(row,slot)+2*MAIN_PADDING_X<=width));
  const w=Math.max(...rows.map(row=>mainRowWidth(row,slot)))+2*MAIN_PADDING_X;
  for(const row of rows)assert.ok((w-mainRowWidth(row,slot))/2>=MAIN_PADDING_X);
  const h=mainHudHeight(rows.length,0);
  assert.ok(h>=rows.length*MAIN_ROW_HEIGHT+2*MAIN_PADDING_Y);
  assert.ok(mainRadius(w,h,layout,rows.length,0)<=Math.min(w,h)/2);
 }
}
assert.equal(mainHudHeight(1,0),32);
assert.equal(mainHudHeight(3,1),108);
assert.equal(mainRadius(80,32,'pill',1,0),16);
assert.equal(mainRadius(220,76,'stacked',3,0),18);
assert.equal(mainRadius(100,42,'pill',0,1),18);
assert.equal(mainRowWidth([],()=>10),0);
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const native=read('native/HudPolicy.kt'),model=read('src/OverlayLayoutModel.ts'),service=read('native/FpsOverlayService.kt'),preview=read('src/Screens.tsx');
for(const name of ['MAIN_SEPARATOR','MAIN_PADDING_X','MAIN_PADDING_Y','MAIN_ROW_HEIGHT','MAIN_MIN_HEIGHT','MAIN_LABEL_GAP','MAIN_FPS_SIZE','MAIN_TEXT_SIZE','MAIN_LABEL_SIZE','MAIN_DIVIDER_HEIGHT','MAIN_MULTI_RADIUS']){
 assert.equal(Number(native.match(new RegExp(name+'=(\\d+)f'))?.[1]),Number(model.match(new RegExp(name+'=(\\d+)'))?.[1]),name);
}
const slotCode=native.slice(native.indexOf('fun mainSlot('),native.indexOf('fun mainWidthSample('));
const tables=[...slotCode.matchAll(/when\(id\)\{/g)].map(m=>slotCode.slice(m.index+m[0].length).split('else->')[0]);
for(const id of [...ids,MAIN_BATTERY_GROUP]){
 const find=(table,id)=>{
  for(const match of table.matchAll(/((?:"[^"]+"|BATTERY_GROUP)(?:,(?:"[^"]+"|BATTERY_GROUP))*)->(\d+)f/g)){
   if(match[1].split(',').map(v=>v==='BATTERY_GROUP'?MAIN_BATTERY_GROUP:JSON.parse(v)).includes(id))return Number(match[2]);
  }
  return 0;
 };
 const value=find(tables[0],id),label=find(tables[1],id);
 assert.equal(mainHudSlot(id,false),value+MAIN_SEPARATOR);
 assert.equal(mainHudSlot(id,true),value+label+3+MAIN_SEPARATOR);
}
assert.ok(service.includes('HudPolicy.mainRadius')&&service.includes('canvas.drawLine(dividerX')&&service.includes('val fitted=if(natural>budget)'));
assert.ok(!service.includes('text("·",')&&!service.includes('paint.style=Paint.Style.STROKE;paint.strokeWidth=0.8f'));
assert.ok(preview.includes('mainRadius(baseWidth,baseHeight')&&preview.includes('MAIN_DIVIDER_HEIGHT*scale')&&preview.includes('recordingPreview'));
console.log('PASS: 4,080 metric/layout/label/width combinations; geometry parity, capsule/dividers, stable slot widths and graph sizing');
