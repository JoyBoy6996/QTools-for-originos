#!/usr/bin/env bash
set -euo pipefail
ROOT="$(pwd)"
npx --yes @react-native-community/cli@18.0.0 init QStats --version 0.79.5 --directory generated --skip-git-init --pm npm
cd generated
npm install --save-exact react-native-safe-area-context@5.4.0
mkdir -p android/app/src/test/java/com/qstats
for f in "$ROOT"/tests/*.kt; do sed 's/com.qstats.originos/com.qstats/g' "$f" > "android/app/src/test/java/com/qstats/$(basename "$f")"; done
cp "$ROOT"/src/*.tsx .
PKG=android/app/src/main/java/com/qstats
mkdir -p "$PKG" android/app/src/main/aidl/com/qstats
for f in "$ROOT"/native/*.kt; do sed 's/com.qstats.originos/com.qstats/g' "$f" > "$PKG/$(basename "$f")"; done
sed 's/com.qstats.originos/com.qstats/g' "$ROOT/native/IQStatsService.aidl" > android/app/src/main/aidl/com/qstats/IQStatsService.aidl
python3 - <<'PY'
from pathlib import Path
p=Path('android/app/src/main/java/com/qstats/MainApplication.kt')
s=p.read_text()
needle='PackageList(this).packages.apply {'
assert needle in s
p.write_text(s.replace(needle,needle+'\n              add(QStatsPackage())'))
p=Path('android/app/build.gradle')
s=p.read_text()
s=s.replace('dependencies {','dependencies {\n    testImplementation "junit:junit:4.13.2"\n    testImplementation "org.json:json:20240303"\n    implementation "dev.rikka.shizuku:api:13.1.5"\n    implementation "dev.rikka.shizuku:provider:13.1.5"',1)
s=s.replace('android {','android {\n    buildFeatures { aidl true }',1)
s=s.replace('applicationId "com.qstats"','applicationId "com.qstats.originos"')
p.write_text(s)
p=Path('android/app/src/main/AndroidManifest.xml')
s = p.read_text().replace(
    '<application',
    '<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />\n    <application',
    1,
)
permissions = '''    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_SPECIAL_USE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
'''
s = s.replace('    <application', permissions + '    <application', 1)
queries = '''    <queries>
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
            android:name="com.qstats.FpsOverlayService"
            android:exported="false"
            android:foregroundServiceType="specialUse"
            android:stopWithTask="true">
            <property android:name="android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE"
                android:value="User-started real-time game FPS monitoring with optional floating display" />
        </service>
'''
closing_tag = '    </application>'
assert closing_tag in s, 'QStats Android manifest is missing its closing application tag'
p.write_text(s.replace(closing_tag, provider + overlay + closing_tag, 1))
PY
