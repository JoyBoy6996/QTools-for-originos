import assert from 'node:assert/strict';
import {validPackage,validVersion,validAsset,validColor,valueError,versionDisplay} from '../src/ApkEditorModel.ts';
assert.ok(validPackage('com.example.test'));assert.ok(!validPackage('bad package'));assert.ok(!validPackage('com.1app'));
for(const v of ['2147483647','2147483648','4294967297','9223372036854775807'])assert.ok(validVersion(v));for(const v of ['0','-1','9223372036854775808','18446744073709551615','1e3','1.5',''])assert.ok(!validVersion(v));
assert.ok(validAsset('assets/theme.json'));for(const v of ['classes.dex','assets/../classes.dex','assets/program.dex','assets//x.txt','assets/a\\b.txt'])assert.ok(!validAsset(v));
assert.ok(validColor('#FAAB12'));assert.ok(validColor('#AABBCCDD'));assert.ok(!validColor('#FFF'));
assert.equal(valueError('BOOLEAN','true'),'');assert.ok(valueError('BOOLEAN','yes'));assert.ok(valueError('DEC','2147483648'));assert.ok(valueError('label',''));

assert.equal(versionDisplay(1,1),'4294967297');assert.equal(versionDisplay(null,0),'Not set');assert.equal(versionDisplay(12,0),'12');

assert.equal(versionDisplay(-1,-1),'18446744073709551615');assert.equal(versionDisplay(-1,0),'4294967295');
console.log('PASS: APK editor identity, resource values, allowed asset paths and unsigned version display');
