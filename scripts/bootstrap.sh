#!/usr/bin/env bash
set -euo pipefail
ROOT="$(pwd)"
npx --yes @react-native-community/cli@18.0.0 init QStats --version 0.79.5 --directory generated --skip-git-init --pm npm
cd generated
cp "$ROOT/src/App.tsx" App.tsx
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
s=s.replace('dependencies {','dependencies {\n    implementation "dev.rikka.shizuku:api:13.1.5"\n    implementation "dev.rikka.shizuku:provider:13.1.5"',1)
s=s.replace('android {','android {\n    buildFeatures { aidl true }',1)
s=s.replace('applicationId "com.qstats"','applicationId "com.qstats.originos"')
p.write_text(s)
p=Path('android/app/src/main/AndroidManifest.xml')
s=p.read_text().replace('<application','<uses-permission android:name="moe.shizuku.manager.permission.API_V23" />\n    <application',1)
p.write_text(s)
PY
