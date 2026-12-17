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

assert.ok(policy.includes('const val DEFAULT="qtf_librecaslon"')&&policy.includes('fun preferredId(saved:String?)=saved?:DEFAULT'));
assert.ok(store.includes('AppFontPolicy.preferredId(prefs(c).getString("selected",null))')&&store.includes('catch(_:Exception){prefs(c).edit().putString("selected",AppFontPolicy.SYSTEM)'));
const welcome=read('src/WelcomePopup.tsx'),ui=read('src/UIModel.ts');
assert.ok(ui.includes("mode:'AMOLED',accent:'Ice'")&&read('native/QToolsModule.kt').includes('input.optString("accent", "Ice")'));
assert.ok(welcome.includes("require('./assets/qtools_icon.webp')")&&welcome.includes('NativeModules.QTools.appVersion()')&&welcome.includes('<Copy')&&welcome.includes('<SafeAreaProvider')&&welcome.includes('<SafeAreaView'));
assert.equal((welcome.match(/<WelcomeAction title=/g)||[]).length,3);
for(const title of ['Support Group','Donate','Close'])assert.ok(welcome.includes('<WelcomeAction title="'+title+'"'));
assert.ok(welcome.includes('communityLinks.support')&&welcome.includes('communityLinks.donate')&&settings.includes('open(communityLinks.support)')&&settings.includes('open(communityLinks.donate)'));
assert.ok(welcome.includes('onRequestClose={onClose}')&&welcome.includes('Linking.openURL(url)')&&welcome.includes('<ScrollView'));
assert.ok(app.includes('let welcomeOffered=false;')&&app.includes('const offer=!welcomeOffered;welcomeOffered=true;')&&app.includes('if(offer&&!blocked&&!recoverySeen.current')&&app.includes("navigationRef.getCurrentRoute()?.name==='Root'"));
assert.ok(app.includes('recoverySeen.current=true;setWelcomeVisible(false);showDialog')&&app.includes('await Promise.all([openCompleted(),openBattery(),openRamBoost()])'));
assert.ok(app.includes('<WelcomePopup onClose={()=>setWelcomeVisible(false)}/>'));
console.log('PASS: AMOLED/Ice defaults, native default font fallback, shared community links, welcome UI and launch gating');

assert.ok(welcome.includes("dialog:{width:'100%',maxWidth:340,maxHeight:'100%',flexShrink:1")&&welcome.includes("center:{flex:1,justifyContent:'center',alignItems:'center',padding:20}"));
assert.ok(welcome.includes("backgroundColor:p.bg,borderColor:p.line")&&welcome.includes("statusBarTranslucent navigationBarTranslucent"));
assert.ok(welcome.includes('logo:{width:64,height:64')&&welcome.includes('fontSize:22')&&welcome.includes('fontSize:12,color:p.accent')&&welcome.includes('fontSize:18'));
assert.ok(welcome.includes("content:{padding:20,gap:10}")&&welcome.includes("scroll:{flexGrow:0,flexShrink:1}")&&welcome.includes("minHeight:48"));
assert.equal((welcome.match(/style=\{styles.iconSlot\}/g)||[]).length,2);
assert.ok(welcome.includes("flex:1,minWidth:0,textAlign:'center',fontWeight:'600',color")&&welcome.includes("accessibilityLabel={title}"));
console.log('PASS: compact safe-area-centered welcome, AMOLED surface, symmetric button slots and scrollable font-safe layout');
