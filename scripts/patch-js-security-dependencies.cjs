/* Keep the tested RN/Metro/SVG versions while using audited parser versions.
 * Run after npm install; fail closed if upstream code or the resolved packages change.
 */
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { createRequire, stripTypeScriptTypes } = require('node:module');

const root = path.resolve(process.argv[2] || '.');
const appRequire = createRequire(path.join(root, 'package.json'));
function packageRoot(resolveFrom, name, expected) {
  let dir = path.dirname(resolveFrom.resolve(name));
  while (dir !== path.dirname(dir)) {
    const manifest = path.join(dir, 'package.json');
    if (fs.existsSync(manifest)) {
      const pkg = JSON.parse(fs.readFileSync(manifest, 'utf8'));
      if (pkg.name === name) {
        assert.equal(pkg.version, expected, name + ' version mismatch');
        return dir;
      }
    }
    dir = path.dirname(dir);
  }
  throw Error('Cannot resolve package root for ' + name);
}
const metro = packageRoot(appRequire, 'metro', '0.82.5');
const assets = path.join(metro, 'src', 'Assets.js');
const metroRequire = createRequire(assets);
packageRoot(metroRequire, 'image-size', '2.0.3');
assert.equal(typeof metroRequire('image-size').imageSize, 'function');
const original = 'const getImageSize = require("image-size");';
const patched = 'const { imageSize } = require("image-size");\nfunction getImageSize(input) {\n  return imageSize(typeof input === "string" ? fs.readFileSync(input) : input);\n}';
const originalSource = fs.readFileSync(assets, 'utf8');
if (originalSource.includes(original)) {
  assert.equal(originalSource.split(original).length, 2, 'Unexpected Metro parser call site');
  fs.writeFileSync(assets, originalSource.replace(original, patched));
} else {
  assert.equal(originalSource.split(patched).length, 2, 'Metro parser call site changed');
}
const png = Buffer.from('iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+jQ1sAAAAASUVORK5CYII=', 'base64');
const assetApi = metroRequire(assets);
assert.deepEqual(assetApi.getAssetSize('png', png, 'probe.png'), { width: 1, height: 1 });
async function verifyAssetPaths() {
  const temp = fs.mkdtempSync(path.join(os.tmpdir(), 'qtools-image-probe-'));
  try {
    const file = path.join(temp, 'probe.png');
    fs.writeFileSync(file, png);
    const data = await assetApi.getAssetData(file, 'probe.png', [], 'android', '/assets');
    assert.equal(data.width, 1);
    assert.equal(data.height, 1);
    if (process.argv[3]) {
      const logo = path.resolve(process.argv[3]);
      const webp = await assetApi.getAssetData(logo, 'assets/qtools_icon.webp', [], 'android', '/assets');
      assert.ok(webp.width > 0 && webp.height > 0, 'QTools WebP logo dimensions invalid');
    }
  } finally {
    fs.rmSync(temp, {recursive: true, force: true});
  }
}

// Exercise the real SVG 15.13 adapter against the patched selector API.
const svg = packageRoot(appRequire, 'react-native-svg', '15.13.0');
const cssFile = path.join(svg, 'src', 'css', 'css.tsx');
const svgRequire = createRequire(cssFile);
const css = packageRoot(svgRequire, 'css-select', '7.0.0');
const cssRequire = createRequire(path.join(css, 'package.json'));
packageRoot(cssRequire, 'domutils', '4.1.0');
packageRoot(cssRequire, 'css-what', '8.1.0');
const select = svgRequire('css-select').default;
assert.equal(typeof select, 'function');
const svgSource = fs.readFileSync(cssFile, 'utf8');
const start = svgSource.indexOf('function isTag(');
const end = svgSource.indexOf('type FlatPseudoSelector =');
assert.ok(start >= 0 && end > start, 'SVG adapter source changed');
const adapter = stripTypeScriptTypes(svgSource.slice(start, end));
const opts = new Function(adapter + '\nreturn cssSelectOpts;')();
const doc = { tag: 'svg', props: {}, children: [], parent: null };
const group = { tag: 'g', props: {id: 'group'}, children: [], parent: doc };
const a = { tag: 'path', props: {class: 'target', fill: '#123456'}, children: [], parent: group };
const b = { tag: 'path', props: {}, children: [], parent: group };
doc.children = [group];
group.children = [a, b];
assert.deepEqual(select('path', doc, opts), [a, b]);
assert.deepEqual(select('g > path.target', doc, opts), [a]);
assert.deepEqual(select('[fill^="#"]', doc, opts), [a]);
assert.deepEqual(select('path:not([fill])', doc, opts), [b]);
assert.deepEqual(select('path:nth-child(2)', doc, opts), [b]);

// Verify the Android CLI's actual launcher-manifest read with the patched XML parser.
packageRoot(appRequire, '@react-native-community/cli', '18.0.1');
const cli = packageRoot(appRequire, '@react-native-community/cli-config-android', '18.0.0');
const mainActivity = path.join(cli, 'build', 'config', 'getMainActivity.js');
const cliRequire = createRequire(mainActivity);
packageRoot(cliRequire, 'fast-xml-parser', '5.12.1');
const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'qtools-xml-probe-'));
try {
  const manifest = path.join(tmp, 'AndroidManifest.xml');
  fs.writeFileSync(manifest, '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.qtools.originos"><application><activity android:name=".MainActivity"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter></activity></application></manifest>');
  assert.equal(cliRequire(mainActivity).default(manifest), '.MainActivity');
} finally {
  fs.rmSync(tmp, {recursive: true, force: true});
}
// The last development-only audit finding came through the TS ESLint project matcher.
const eslintRequire = createRequire(appRequire.resolve('@typescript-eslint/typescript-estree'));
packageRoot(eslintRequire, 'minimatch', '11.0.10');
const {minimatch} = eslintRequire('minimatch');
assert.equal(minimatch('src/App.tsx', 'src/**/*.tsx'), true);
assert.equal(minimatch('src/App.ts', 'src/**/*.tsx'), false);
verifyAssetPaths().then(() => {
  console.log('PASS: patched Metro buffer/file image parser, SVG selector and Android manifest parser compatibility');
}).catch(error => { console.error(error); process.exitCode = 1; });
