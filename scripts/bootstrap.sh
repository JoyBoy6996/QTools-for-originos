#!/usr/bin/env bash
set -euo pipefail
ROOT="$(pwd)"
npx --yes @react-native-community/cli@18.0.1 init QTools --version 0.79.5 --directory generated --skip-git-init --pm npm
cd generated
# Patch the RN 0.79-compatible CLI (GHSA-399j-vxmf-hjvr).
npm pkg set 'version=1.0.0' 'devDependencies.@react-native-community/cli=18.0.1'
npm install --save-exact react-native-safe-area-context@5.4.0 react-native-svg@15.13.0 @react-navigation/native@7.1.17 @react-navigation/native-stack@7.3.26 react-native-screens@4.14.0
mkdir -p android/app/src/test/java/com/qtools
for f in "$ROOT"/tests/*.kt; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "android/app/src/test/java/com/qtools/$(basename "$f")"; done
cp "$ROOT"/src/*.tsx "$ROOT"/src/*.ts .
mkdir -p android/app/src/main/res/drawable-nodpi
cp "$ROOT/assets/qtools_icon.png" android/app/src/main/res/drawable-nodpi/qtools_icon.png
mkdir -p assets
cp "$ROOT/assets/qtools_icon.png" assets/qtools_icon.png
mkdir -p android/app/src/main/assets/uad
cp "$ROOT"/assets/uad/* android/app/src/main/assets/uad/
mkdir -p android/app/src/main/assets/licenses
cp "$ROOT"/assets/licenses/forcehz-MIT.txt android/app/src/main/assets/licenses/
PKG=android/app/src/main/java/com/qtools
mkdir -p "$PKG" android/app/src/main/aidl/com/qtools
for f in "$ROOT"/native/*.kt; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "$PKG/$(basename "$f")"; done
for f in "$ROOT"/native/*.aidl; do sed 's/com.qtools.originos/com.qtools/g' "$f" > "android/app/src/main/aidl/com/qtools/$(basename "$f")"; done
python3 - <<'PY'
from pathlib import Path
p=Path('android/app/src/main/java/com/qtools/MainApplication.kt')
s=p.read_text()
needle='PackageList(this).packages.apply {'
assert needle in s
p.write_text(s.replace(needle,needle+'\n              add(QToolsPackage())'))
p=Path('android/app/src/main/java/com/qtools/MainActivity.kt')
s=p.read_text()
needle='class MainActivity : ReactActivity() {'
assert needle in s, 'MainActivity template changed'
s=s.replace(needle,needle+'\n  override fun onCreate(savedInstanceState: android.os.Bundle?) {\n    super.onCreate(null)\n  }\n  override fun onNewIntent(intent: android.content.Intent) {\n    setIntent(intent)\n    super.onNewIntent(intent)\n  }',1)
p.write_text(s)
p=Path('android/app/build.gradle')
s=p.read_text()
s=s.replace('dependencies {','dependencies {\n    testImplementation "junit:junit:4.13.2"\n    testImplementation "org.json:json:20240303"\n    implementation "dev.rikka.shizuku:api:13.1.5"\n    implementation "dev.rikka.shizuku:provider:13.1.5"\n    implementation "org.lsposed.hiddenapibypass:hiddenapibypass:6.1"',1)
s=s.replace('android {','android {\n    buildFeatures { aidl true }',1)
s=s.replace('applicationId "com.qtools"','applicationId "com.qtools.originos"')
assert 'applicationId "com.qtools.originos"' in s, 'Incorrect application ID'
import re
s, code_count = re.subn(r'(?m)^([ \t]*versionCode[ \t]+)\d+[ \t]*$', r'\g<1>2', s)
s, name_count = re.subn(r'(?m)^([ \t]*versionName[ \t]+)"[^"]+"[ \t]*$', r'\g<1>"1.0.0"', s)
assert code_count == 1 and name_count == 1, 'Android version template changed'
p.write_text(s)
p=Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text().replace('@mipmap/ic_launcher_round', '@drawable/qtools_icon').replace('@mipmap/ic_launcher', '@drawable/qtools_icon').replace(
    '<application',
    '<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />\n    <application',
    1,
)
permissions = '''    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
    <uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
'''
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
provider = '''        <provider
            android:name="rikka.shizuku.ShizukuProvider"
            android:authorities="${applicationId}.shizuku"
            android:enabled="true"
            android:exported="true"
            android:multiprocess="false"
            android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
'''
overlay = '''        <service
            android:name="com.qtools.FpsOverlayService"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="true">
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
paths.write_text('<paths xmlns:android="http://schemas.android.com/apk/res/android"><cache-path name="reports" path="session_exports/" /></paths>')
tool_receiver = '''        <receiver android:name="com.qtools.ToolInstallReceiver" android:exported="false" />
'''
refresh_receiver = '''        <receiver android:name="com.qtools.RefreshRateReceiver" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
closing_tag = '    </application>'
assert closing_tag in s, 'QTools Android manifest is missing its closing application tag'
p.write_text(s.replace(closing_tag, provider + overlay + export_provider + tool_receiver + refresh_receiver + closing_tag, 1))
PY
, r'\g<1>2', s)
s, name_count = re.subn(r'(?m)^(\s*versionName\s+)"[^"]+"\s*
p.write_text(s)
p=Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text().replace('@mipmap/ic_launcher_round', '@drawable/qtools_icon').replace('@mipmap/ic_launcher', '@drawable/qtools_icon').replace(
    '<application',
    '<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />\n    <application',
    1,
)
permissions = '''    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
    <uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
'''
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
provider = '''        <provider
            android:name="rikka.shizuku.ShizukuProvider"
            android:authorities="${applicationId}.shizuku"
            android:enabled="true"
            android:exported="true"
            android:multiprocess="false"
            android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
'''
overlay = '''        <service
            android:name="com.qtools.FpsOverlayService"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="true">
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
paths.write_text('<paths xmlns:android="http://schemas.android.com/apk/res/android"><cache-path name="reports" path="session_exports/" /></paths>')
tool_receiver = '''        <receiver android:name="com.qtools.ToolInstallReceiver" android:exported="false" />
'''
refresh_receiver = '''        <receiver android:name="com.qtools.RefreshRateReceiver" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
closing_tag = '    </application>'
assert closing_tag in s, 'QTools Android manifest is missing its closing application tag'
p.write_text(s.replace(closing_tag, provider + overlay + export_provider + tool_receiver + refresh_receiver + closing_tag, 1))
PY
, r'\g<1>"1.0.0"', s)
assert code_count == 1 and name_count == 1, 'Android version template changed'
p.write_text(s)
p=Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text().replace('@mipmap/ic_launcher_round', '@drawable/qtools_icon').replace('@mipmap/ic_launcher', '@drawable/qtools_icon').replace(
    '<application',
    '<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />\n    <application',
    1,
)
permissions = '''    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <uses-permission android:name="android.permission.QUERY_ALL_PACKAGES" />
    <uses-permission android:name="android.permission.PACKAGE_USAGE_STATS" />
    <uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" />
    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />
    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />
'''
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
provider = '''        <provider
            android:name="rikka.shizuku.ShizukuProvider"
            android:authorities="${applicationId}.shizuku"
            android:enabled="true"
            android:exported="true"
            android:multiprocess="false"
            android:permission="android.permission.INTERACT_ACROSS_USERS_FULL" />
'''
overlay = '''        <service
            android:name="com.qtools.FpsOverlayService"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="true">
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
paths.write_text('<paths xmlns:android="http://schemas.android.com/apk/res/android"><cache-path name="reports" path="session_exports/" /></paths>')
tool_receiver = '''        <receiver android:name="com.qtools.ToolInstallReceiver" android:exported="false" />
'''
refresh_receiver = '''        <receiver android:name="com.qtools.RefreshRateReceiver" android:exported="false">
            <intent-filter><action android:name="android.intent.action.BOOT_COMPLETED" /></intent-filter>
        </receiver>
'''
closing_tag = '    </application>'
assert closing_tag in s, 'QTools Android manifest is missing its closing application tag'
p.write_text(s.replace(closing_tag, provider + overlay + export_provider + tool_receiver + refresh_receiver + closing_tag, 1))
PY
