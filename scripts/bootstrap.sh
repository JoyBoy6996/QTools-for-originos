#!/usr/bin/env bash
set -euo pipefail
ROOT="$(pwd)"
npx --yes @react-native-community/cli@18.0.1 init QTools --version 0.79.5 --directory generated --skip-git-init --pm npm
cd generated
# Use patched RN 0.79-compatible CLI.
npm pkg set 'version=1.0.1' 'devDependencies.@react-native-community/cli=18.0.1'
# Patched parser releases; preserve RN 0.79.5 and all native library pins.
npm pkg set 'overrides.metro.image-size=2.0.3' 'overrides.react-native-svg.css-select=7.0.0' 'overrides.domutils=4.1.0' 'overrides.css-what=8.1.0' 'overrides.fast-xml-parser=5.12.1' 'overrides.@typescript-eslint/typescript-estree.minimatch=11.0.10'
npm install --save-exact react-native-safe-area-context@5.4.0 react-native-svg@15.13.0 @react-navigation/native@7.1.17 @react-navigation/native-stack@7.3.26 react-native-screens@4.14.0
node "$ROOT/scripts/patch-js-security-dependencies.cjs" "$PWD" "$ROOT/assets/qtools_icon.webp"
mkdir -p android/app/src/test/java/com/qtools
for f in "$ROOT"/tests/*.kt; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "android/app/src/test/java/com/qtools/$(basename "$f")"; done
cp "$ROOT"/src/*.tsx "$ROOT"/src/*.ts .
mkdir -p android/app/src/main/res/drawable-nodpi
# Android and Metro support static WebP assets directly; no image conversion needed.
mkdir -p assets
cp "$ROOT/assets/qtools_icon.webp" assets/qtools_icon.webp
cp "$ROOT/assets/qtools_icon.webp" android/app/src/main/res/drawable-nodpi/qtools_icon.webp
mkdir -p android/app/src/main/assets/uad
cp "$ROOT"/assets/uad/* android/app/src/main/assets/uad/
mkdir -p android/app/src/main/assets/fonts
cp "$ROOT"/assets/fonts/*.ttf android/app/src/main/assets/fonts/
python3 "$ROOT/scripts/prepare-personal-fonts.py" "$ROOT/Fonts.zip" android/app/src/main/assets/fonts
mkdir -p android/app/src/main/assets/licenses
cp "$ROOT"/assets/licenses/*.txt android/app/src/main/assets/licenses/
mkdir -p android/app/src/main/res/values
cp "$ROOT"/native-res/file_manager_strings.xml android/app/src/main/res/values/file_manager_strings.xml
PKG=android/app/src/main/java/com/qtools
mkdir -p "$PKG" android/app/src/main/aidl/com/qtools
for f in "$ROOT"/native/*.kt; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "$PKG/$(basename "$f")"; done
for f in "$ROOT"/native/*.aidl; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "android/app/src/main/aidl/com/qtools/$(basename "$f")"; done
bash "$ROOT/scripts/prepare-wireless-adb.sh" "$ROOT" "$PWD"
python3 - <<'PY'
from pathlib import Path
p=Path('android/app/src/main/java/com/qtools/MainApplication.kt')
s=p.read_text()
needle='PackageList(this).packages.apply {'
assert needle in s
s=s.replace(needle,needle+'\n              add(QToolsPackage())')
needle='override fun onCreate() {'
assert s.count(needle)==1, 'MainApplication onCreate template changed'
s=s.replace(needle,'''override fun attachBaseContext(base: android.content.Context) {
    super.attachBaseContext(base)
    if (android.os.Build.VERSION.SDK_INT >= 28 && android.app.Application.getProcessName() == base.packageName + ":browserprivate") return
    DaemonProvider.initialize(this)
  }
  '''+needle,1)
needle='super.onCreate()'
assert s.count(needle)==1, 'MainApplication super.onCreate template changed'
s=s.replace(needle,needle+'''
    if (android.os.Build.VERSION.SDK_INT >= 28 && android.app.Application.getProcessName() == packageName + ":browserprivate") {
      android.webkit.WebView.setDataDirectorySuffix("qtools_browser_private")
      return
    }
    if (QpeProcess.isEngine(this)) return
''',1)
p.write_text(s)
p=Path('android/app/src/main/java/com/qtools/MainActivity.kt')
s=p.read_text()
needle='class MainActivity : ReactActivity() {'
assert needle in s, 'MainActivity template changed'
s=s.replace(needle,needle+'\n  override fun onCreate(savedInstanceState: android.os.Bundle?) {\n    super.onCreate(null)\n  }\n  override fun onNewIntent(intent: android.content.Intent) {\n    setIntent(intent)\n    super.onNewIntent(intent)\n  }',1)
p.write_text(s)
p=Path('android/build.gradle')
s=p.read_text()
needle='dependencies {'
assert needle in s
s=s.replace(needle,needle+'\n        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:$kotlinVersion")',1)
p.write_text(s)
with p.open('a') as out:
    out.write('\nallprojects { repositories { maven { url "https://jitpack.io"; content { includeGroup "com.github.MuntashirAkon"; includeGroup "com.github.MuntashirAkon.spake2-java" } } } }\n')
p=Path('android/app/build.gradle')
s=p.read_text()
s=s.replace('dependencies {','dependencies {\n    testImplementation "junit:junit:4.13.2"\n    testImplementation "org.json:json:20240303"\n    implementation "org.lsposed.hiddenapibypass:hiddenapibypass:6.1"\n    implementation "io.github.reandroid:ARSCLib:1.4.0"\n    implementation "com.github.MuntashirAkon:apksig-android:4.4.0"\n    implementation "org.bouncycastle:bcprov-jdk15to18:1.81"\n    implementation "org.bouncycastle:bcpkix-jdk15to18:1.81"\n    implementation "com.github.MuntashirAkon.spake2-java:spake2-android:2.2.1"\n    implementation "org.conscrypt:conscrypt-android:2.5.3"',1)
# Explicit size modes permit same-source staged release APK comparisons.
needle='def enableProguardInReleaseBuilds = false'
assert s.count(needle)==1, 'React Native release shrinker template changed'
s=s.replace(needle,'''def qtoolsSizeMode = (project.findProperty("qtoolsSizeMode") ?: "full").toString()
if (!(qtoolsSizeMode in ["plain", "code", "full"])) {
    throw new GradleException("Unknown QTools APK size mode: " + qtoolsSizeMode)
}
def enableProguardInReleaseBuilds = qtoolsSizeMode != "plain"''',1)
needle='minifyEnabled enableProguardInReleaseBuilds'
assert s.count(needle)==1, 'React Native release build type changed'
s=s.replace(needle,needle+'\n            shrinkResources (qtoolsSizeMode == "full")',1)
s=s.replace('android {','android {\n    buildFeatures { aidl true; compose true }',1)
s=s.replace('apply plugin: "org.jetbrains.kotlin.android"','apply plugin: "org.jetbrains.kotlin.android"\napply plugin: "org.jetbrains.kotlin.plugin.compose"',1)
assert 'org.jetbrains.kotlin.plugin.compose' in s, 'Kotlin plugin template changed'
s=s.replace('dependencies {','dependencies {\n    implementation platform("androidx.compose:compose-bom:2025.05.01")\n    implementation "androidx.activity:activity-compose:1.10.1"\n    implementation "androidx.compose.material3:material3"\n    implementation "androidx.compose.foundation:foundation"\n    implementation "androidx.compose.ui:ui"',1)
s=s.replace('applicationId "com.qtools"','applicationId "com.qtools.originos"')
assert 'applicationId "com.qtools.originos"' in s, 'Incorrect application ID'
assert s.count('versionCode 1') == 1, 'Android versionCode template changed'
assert s.count('versionName "1.0"') == 1, 'Android versionName template changed'
s = s.replace('versionCode 1', 'versionCode 14', 1)
s = s.replace('versionName "1.0"', 'versionName "1.0.1"', 1)
p.write_text(s)
rules=Path('android/app/proguard-rules.pro')
with rules.open('a') as out:
    out.write('\n'+Path('../native-res/qtools-size.pro').read_text()+'\n-keep class com.qtools.QToolsAdbLauncher { public static void main(java.lang.String[]); }\n-keep class org.conscrypt.** { *; }\n-keep class io.github.muntashirakon.adb.** { *; }\n')
keep=Path('android/app/src/main/res/raw/qtools_size_keep.xml')
keep.parent.mkdir(parents=True,exist_ok=True)
keep.write_text(Path('../native-res/qtools_size_keep.xml').read_text())
p=Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text().replace('@mipmap/ic_launcher_round', '@drawable/qtools_icon').replace('@mipmap/ic_launcher', '@drawable/qtools_icon')
permissions = '''    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
    <uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
'''
# RN template normally includes INTERNET already. Add only if absent.
if 'android.permission.INTERNET' not in s:
    permissions += '    <uses-permission android:name="android.permission.INTERNET" />\n'
s = s.replace('    <application', permissions + '    <application', 1)
queries = '''    <queries>
        <package android:name="com.vivo.networkstate" />
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>
    </queries>
'''
s = s.replace('    <application', queries + '    <application', 1)
overlay = '''        <service
            android:name="com.qtools.FpsOverlayService"
            android:process=":engine"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="false">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="User-started real-time foreground app FPS monitoring with optional floating display" />
        </service>
'''
export_provider = '''        <provider
            android:name="androidx.core.content.FileProvider"
            android:authorities="${applicationId}.exports"
            android:exported="false"
            android:grantUriPermissions="true">
            <meta-data android:name="android.support.FILE_PROVIDER_PATHS" android:resource="@xml/qtools_export_paths" />
        </provider>
'''
paths=Path('android/app/src/main/res/xml/qtools_export_paths.xml')
paths.parent.mkdir(parents=True,exist_ok=True)
paths.write_text('<paths xmlns:android="http://schemas.android.com/apk/res/android"><cache-path name="reports" path="session_exports/" /><cache-path name="edited_apks" path="apk_editor_exports/" /><cache-path name="file_manager" path="file_manager_exports/" /></paths>')
tool_receiver = '''        <receiver android:name="com.qtools.ToolInstallReceiver" android:exported="false" />
'''
refresh_receiver = '''        <receiver android:name="com.qtools.RefreshRateReceiver" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
battery_service = '''        <service android:name="com.qtools.BatteryMonitorService" android:process=":engine" android:exported="false" android:foregroundServiceType="specialUse" android:stopWithTask="false">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="User-enabled battery and screen activity history tracking" />
        </service>
'''
frame_service = '''        <service android:name="com.qtools.FrameEngineMonitorService" android:process=":engine" android:exported="false" android:foregroundServiceType="specialUse" android:stopWithTask="false">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="User-enabled foreground application graphics enhancement requests" />
        </service>
        <receiver android:name="com.qtools.FrameEngineBootReceiver" android:process=":engine" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
qpe_provider = '''        <provider android:name="com.qtools.QpeStateProvider"
            android:authorities="${applicationId}.qpe" android:process=":engine" android:exported="false" />
'''
ram_tile = '''        <service android:name="com.qtools.RamBoostTileService" android:exported="true" android:permission="android.permission.BIND_QUICK_SETTINGS_TILE" android:label="RAM Boost" android:icon="@android:drawable/ic_menu_manage">
            <intent-filter><action android:name="android.service.quicksettings.action.QS_TILE" /></intent-filter>
        </service>
'''
witness_provider = '''        <provider android:name="com.qtools.WirelessWitnessProvider" android:authorities="${applicationId}.wireless-witness" android:process=":engine" android:exported="true" android:permission="android.permission.DUMP" android:grantUriPermissions="false" />
'''
wireless_service = '''        <service android:name="com.qtools.WirelessAdbPairingService" android:exported="false" android:foregroundServiceType="specialUse" android:stopWithTask="true">\n            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE" android:value="User-initiated temporary local Wireless Debugging pairing" />\n        </service>\n'''
download_service = '''        <activity android:name="com.qtools.MiniBrowserActivity" android:exported="false" android:configChanges="orientation|screenSize|keyboardHidden" />
        <activity android:name="com.qtools.PrivateMiniBrowserActivity" android:exported="false" android:process=":browserprivate" android:configChanges="orientation|screenSize|keyboardHidden" />
        <service android:name="com.qtools.DownloadService" android:exported="false" android:foregroundServiceType="dataSync" android:stopWithTask="false" />
        <receiver android:name="com.qtools.DownloadWakeReceiver" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
# The existing exported launcher receives standard text shares; no new exported service.
activity_close = '</activity>'
assert activity_close in s, 'Main activity manifest template changed'
s = s.replace(activity_close, '''    <intent-filter>
              <action android:name="android.intent.action.SEND" />
              <category android:name="android.intent.category.DEFAULT" />
              <data android:mimeType="text/plain" />
            </intent-filter>
          </activity>''', 1)
closing_tag = '    </application>'
assert closing_tag in s, 'QTools Android manifest is missing its closing application tag'
file_manager = '''        <activity android:name="com.qtools.FileManagerActivity" android:exported="false" />
        <provider android:name="com.qtools.DomainFileProvider" android:authorities="${applicationId}.files" android:exported="false" android:grantUriPermissions="true" />
'''
p.write_text(s.replace(closing_tag, qpe_provider + witness_provider + overlay + battery_service + frame_service + wireless_service + export_provider + tool_receiver + refresh_receiver + file_manager + ram_tile + download_service + closing_tag, 1))
PY
