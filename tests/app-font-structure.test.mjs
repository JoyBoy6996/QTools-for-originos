import assert from 'node:assert/strict';
import {readFileSync,readdirSync,existsSync} from 'node:fs';
const read=p=>readFileSync(new URL('../'+p,import.meta.url),'utf8');
const root=new URL('../',import.meta.url),src=new URL('../src/',import.meta.url);
const app=read('src/App.tsx'),fonts=read('src/Fonts.tsx'),picker=read('src/FontPickerScreen.tsx'),settings=read('src/Screens.tsx'),policy=read('native/AppFontPolicy.kt'),store=read('native/AppFontStore.kt'),module=read('native/AppFontsModule.kt'),visual=read('native/SessionVisualReport.kt'),presentation=read('src/ReportPresentation.ts');
assert.ok(app.includes('<FontProvider>')&&app.includes('headerTitleStyle:{fontWeight:\'600\',fontFamily}')&&app.includes('name="Fonts"'));
assert.ok(settings.includes("nav.navigate('Fonts')")&&picker.includes("System Default")&&picker.includes('fontApi.importFonts()'));
assert.ok(fonts.includes('useAppFont()')&&fonts.includes('style={[fontFamily?{fontFamily}:undefined,style]}'));
for(const name of readdirSync(src).filter(x=>x.endsWith('.tsx')&&x!=='Fonts.tsx')){
 const s=read('src/'+name);
 for(const line of s.split('\n').filter(l=>/from ['"]react-native['"]/.test(l)))assert.ok(!/\b(Text|TextInput)\b/.test(line),name+' bypasses font context');
 for(const line of s.split('\n').filter(l=>/from ['"]react-native-svg['"]/.test(l)))assert.ok(!/\bText as SvgText\b/.test(line),name+' bypasses SVG font context');
}
assert.ok(module.includes('ACTION_OPEN_DOCUMENT')&&module.includes('uri.scheme!="content"')&&store.includes('c.noBackupFilesDir')&&store.includes('ZipFile(temp)'));
assert.ok(store.includes('AppFontPolicy.inspect(bytes)')&&store.includes('AppFontPolicy.localId(bytes)')&&store.includes('MAX_TOTAL')&&policy.includes('Missing ordinary letters, digits or punctuation'));
assert.ok(store.includes('ReactFontManager.getInstance().addCustomFont(id,face)')&&store.includes('putString("selected",id).commit()')&&store.includes('fun restore(c:Context)'));
assert.ok(presentation.includes("fontId='system'")&&read('src/PerformanceReport.tsx').includes('screen.fontScale,font.id')&&visual.includes('AppFontStore.typeface(context,data.optString("fontId"'));
assert.ok(store.includes('if(forPdf&&!meta.optBoolean("pdfAllowed",false))return null'));
for(const family of ['LibreCaslonText','Splash']){
 assert.ok(existsSync(new URL('assets/fonts/'+family+'.ttf',root)));
 assert.match(read('assets/licenses/'+family+'-OFL.txt'),/SIL OPEN FONT LICENSE/i);
}
assert.ok(read('scripts/bootstrap.sh').includes('assets/fonts/*.ttf'));
assert.ok(!existsSync(new URL('native/RamCleanerEngine.kt',root))&&!existsSync(new URL('native/RamCleanPolicy.kt',root)));
console.log('PASS: app-wide font routing, picker, bounded private import, persistence, embedding guard, export font and licensed assets');

assert.ok(read('scripts/bootstrap.sh').includes('prepare-personal-fonts.py')&&read('scripts/prepare-personal-fonts.py').includes('Verified and prepared all 9 compatible personal fonts'));
assert.ok(!policy.includes('qtf_soda')&&!policy.includes('qtf_wingdings')&&!picker.includes('previewOnly'));
assert.ok(!read('scripts/prepare-personal-fonts.py').includes('soda.ttf')&&!read('scripts/prepare-personal-fonts.py').includes('wingding.ttf'));
