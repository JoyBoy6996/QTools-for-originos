import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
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

assert.ok(policy.includes('const val DEFAULT="qtf_sfprodisplay"')&&policy.includes('fun preferredId(saved:String?)=saved?:DEFAULT'));
assert.ok(store.includes('AppFontPolicy.preferredId(prefs(c).getString("selected",null))')&&store.includes('catch(_:Exception){prefs(c).edit().putString("selected",AppFontPolicy.SYSTEM)'));
assert.ok(policy.includes('DEFAULT to "SF Pro Display Medium"')&&policy.includes('DEFAULT to "fonts/SFPRODISPLAYMEDIUM.ttf"'));
assert.equal(createHash('sha256').update(readFileSync(new URL('assets/fonts/SFPRODISPLAYMEDIUM.ttf',root))).digest('hex'),'d0e321e1e677862ecf09583c4ba9663dda5a0a4aba0f0185b731a406a24fcac6');
const fileActivity=read('native/FileManagerActivity.kt');
assert.ok(fileActivity.includes('AppFontStore.typeface(this,AppFontStore.restore(this))')&&fileActivity.includes('FontFamily(it)')&&fileActivity.includes('typography=typography')&&fileActivity.includes('copy(fontFamily=family)'));
const welcome=read('src/WelcomePopup.tsx'),ui=read('src/UIModel.ts');
assert.ok(ui.includes("mode:'AMOLED',accent:'Ice'")&&read('native/QToolsModule.kt').includes('input.optString("accent", "Ice")'));
assert.ok(welcome.includes("require('./assets/qtools_icon.webp')")&&welcome.includes('NativeModules.QTools.appVersion()')&&welcome.includes('<Copy')&&welcome.includes('<SafeAreaProvider')&&welcome.includes('<SafeAreaView'));
const stages=welcome.split("{phase==='welcome'?<>");assert.equal(stages.length,2,'Welcome and consent share one modal frame');
const [welcomeStage,consentStage]=stages[1].split('</>:<>');assert.ok(welcomeStage&&consentStage);
assert.equal((welcomeStage.match(/<WelcomeAction title=/g)||[]).length,3,'Welcome retains its three original actions');
for(const title of ['Join support group','Donate','Close'])assert.ok(welcomeStage.includes('<WelcomeAction title="'+title+'"'));
assert.equal((consentStage.match(/<WelcomeAction title=/g)||[]).length,2,'Consent has exactly two choices');
assert.ok(consentStage.includes("'Allow diagnostics'")&&consentStage.includes('title="Continue without sharing"'));
assert.ok(consentStage.includes('onPress={()=>void decide(true)}')&&consentStage.includes('onPress={()=>void decide(false)}'));
assert.ok(welcome.includes('communityLinks.support')&&welcome.includes('communityLinks.donate')&&settings.includes('open(communityLinks.support)')&&settings.includes('open(communityLinks.donate)'));
assert.ok(welcome.includes('onRequestClose={back}')&&welcome.includes("if(phaseRef.current==='consent')void decide(false);else void advanceWelcome()")&&welcome.includes('Linking.openURL(url)')&&welcome.includes('<ScrollView'));
assert.ok(app.includes('let welcomeOffered=false;')&&app.includes('const offer=!welcomeOffered;welcomeOffered=true;')&&app.includes('if(offer&&!blocked&&!recoverySeen.current')&&app.includes("navigationRef.getCurrentRoute()?.name==='Root'"));
assert.ok(app.includes('recoverySeen.current=true;setWelcomeVisible(false);showDialog')&&app.includes('await Promise.all([openCompleted(),openBattery(),openRamBoost()])'));
assert.ok(app.includes('<WelcomePopup onClose={()=>setWelcomeVisible(false)}/>'));
console.log('PASS: AMOLED/Ice defaults, native default font fallback, shared community links, welcome UI and launch gating');

assert.ok(welcome.includes("dialog:{width:'100%',maxWidth:340,maxHeight:'100%',flexShrink:1,borderRadius:28")&&welcome.includes("center:{flex:1,justifyContent:'center',alignItems:'center',padding:20}"));
assert.ok(welcome.includes("{backgroundColor:p.surface}")&&welcome.includes("statusBarTranslucent navigationBarTranslucent"));
assert.ok(welcome.includes('logo:{width:76,height:76')&&welcome.includes("fontSize:24,fontWeight:'700'")&&welcome.includes("fontSize:12,fontWeight:'600',color:p.accent"));
assert.ok(welcome.includes("versionPill:{maxWidth:'100%',borderRadius:999")&&welcome.includes("backgroundColor:p.accent+'1A'"));
assert.ok(welcome.includes("content:{padding:24,paddingVertical:28,gap:22}")&&welcome.includes("scroll:{flexGrow:0,flexShrink:1}")&&welcome.includes("minHeight:plain?48:52"));
assert.ok(welcome.includes("action:{alignSelf:'stretch',alignItems:'center',justifyContent:'center'")&&welcome.includes("actionGroup:{maxWidth:'100%',flexShrink:1,flexDirection:'row',justifyContent:'center',alignItems:'center',gap:10}")&&welcome.includes('actionIcon:{flexShrink:0}'));
assert.ok(!welcome.includes('iconSlot')&&welcome.includes("flexShrink:1,minWidth:0,textAlign:'center'")&&welcome.includes("accessibilityLabel={title}"));
assert.ok(welcome.includes("backgroundColor:primary?p.accent:plain?'transparent':p.raised")&&!welcome.includes("borderWidth:variant==='secondary'?1:0")&&welcome.includes("color={primary?p.onAccent:p.danger}"));
assert.ok(welcome.includes('title="Join support group" icon="send" variant="primary"')&&welcome.includes('title="Donate" icon="heart"')&&welcomeStage.includes('title="Close" variant="text" disabled={checking} onPress={()=>void advanceWelcome()}'));
assert.ok(!welcome.includes('Helloo')&&!welcome.includes('Maybe later')&&welcome.includes('Thanks for using QTools. Your support keeps it free and getting better.'));
console.log('PASS: reference-inspired theme-adaptive welcome, version pill, centered icon-label groups, plain Close and scrollable safe-area layout');
