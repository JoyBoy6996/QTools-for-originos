import assert from 'node:assert/strict';
import {baseModule,canMerge,moduleTitle} from '../src/ApkSetModel.ts';
const base={index:3,name:'',role:'Base'},config={index:1,name:'config.en',role:'Configuration'},feature={index:2,name:'camera',role:'Feature'};
assert.equal(baseModule([config,base]),3);assert.equal(baseModule([config]),-1);assert.equal(moduleTitle(base),'base.apk');
assert.ok(canMerge([base,config]));assert.ok(canMerge([base,feature]));assert.ok(!canMerge([config,feature]));assert.ok(!canMerge([base]));
console.log('PASS: split module identity and merge mode selection');
