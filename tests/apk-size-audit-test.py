#!/usr/bin/env python3
import importlib.util
import struct
import re
import subprocess
from pathlib import Path

root = Path(__file__).resolve().parents[1]
def module(name, path):
    spec = importlib.util.spec_from_file_location(name, root / path)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod
size = module("size", "scripts/audit-apk-size.py")
deps = module("deps", "scripts/audit-compose-dependencies.py")
def fails(fn):
    try:
        fn()
    except ValueError:
        return
    raise AssertionError("Expected validation failure")

# Tiny synthetic DEX: a real class definition and one string-only descriptor.
descriptors = [b"Lcom/qtools/QToolsDaemonMain;", b"Lcom/qtools/Absent;"]
data = bytearray(256)
data[:8] = b"dex\n035\0"
struct.pack_into("<I", data, 40, 0x12345678)
struct.pack_into("<4I", data, 56, 2, 112, 2, 120)
struct.pack_into("<2I", data, 96, 1, 128)
offset = 160
for i, descriptor in enumerate(descriptors):
    struct.pack_into("<I", data, 112 + i * 4, offset)
    struct.pack_into("<I", data, 120 + i * 4, i)
    value = bytes([len(descriptor)]) + descriptor + b"\0"
    data[offset:offset + len(value)] = value
    offset += len(value)
assert size.dex_classes(bytes(data)) == {"Lcom/qtools/QToolsDaemonMain;"}
fails(lambda: size.dex_classes(b"not a dex"))
assert size.category("classes2.dex") == "dex"
assert size.category("lib/arm64-v8a/libhermes.so") == "native_libraries"
assert size.category("assets/index.android.bundle") == "assets"
assert size.category("resources.arsc") == "resources"
def stage(n, payload="same"):
    return {"apk_bytes": n, "class_count": 100, "categories": {}, "protected_sha256": {"x": payload},
            "required_classes_verified": len(size.REQUIRED_CLASSES)}
result = size.compare(stage(30_000_000), stage(29_000_000), stage(28_500_000))
assert result["r8_savings_bytes"] == 1_000_000
assert result["resource_savings_bytes"] == 500_000
fails(lambda: size.compare(stage(30_000_000), stage(29_000_000, "changed"), stage(28_500_000)))
fails(lambda: size.compare(stage(30_000_000), stage(29_000_000), stage(37_000_000)))
# Generated baseline profiles may differ after R8 changes the DEX layout.
def profiled(n, profile, metadata, payload="same"):
    item = stage(n, payload)
    item["protected_sha256"].update({
        "assets/dexopt/baseline.prof": profile,
        "assets/dexopt/baseline.profm": metadata,
    })
    return item
p = profiled(30_000_000, "a", "b")
c = profiled(29_000_000, "c", "d")
f = profiled(28_500_000, "e", "f")
size.compare(p, c, f)
fails(lambda: size.compare(p, stage(29_000_000), f))
fails(lambda: size.compare(p, profiled(29_000_000, "c", "d", "changed"), f))
report = """releaseRuntimeClasspath
+--- androidx.activity:activity-compose:1.10.1
+--- androidx.compose.material3:material3:1.3.2
+--- androidx.compose.foundation:foundation:1.8.1
+--- androidx.compose.ui:ui:1.8.1
+--- androidx.compose.material:material-icons-extended:1.7.8 (c)
"""
deps.audit(report)
fails(lambda: deps.audit(report + "\n+--- androidx.compose.material:material-icons-extended-android:1.7.8"))
fails(lambda: deps.audit(report + "\n+--- example:missing:1 FAILED"))
fails(lambda: deps.audit("releaseRuntimeClasspath"))
print("PASS: size categories, defined DEX classes, payload identity, regression guard and dependency checks")

# Exercise the actual workflow parser against legacy and current apksigner output.
workflow = (root / ".github/workflows/android.yml").read_text()
parser = re.search(r"actual=\$\((awk .+?) production/SIGNING-CERTIFICATE\.txt \| sort -u\)", workflow).group(1)
assert "set -euo pipefail" in workflow.split("- name: Compare APK size phases and protected payload", 1)[1].split("- uses:", 1)[0]
def digests(output):
    return subprocess.run(parser + " | sort -u", shell=True, input=output, text=True, check=True, capture_output=True).stdout.strip()
expected = "a" * 64
legacy = "Signer #1 certificate SHA-256 digest: " + expected + "\n"
current = "V3.0 Signer: certificate SHA-256 digest: " + expected.upper() + "\n"
assert digests(legacy) == expected
assert digests(current) == expected
assert digests(legacy + current) == expected
assert digests(legacy + "V2 Signer: certificate SHA-256 digest: " + "b" * 64 + "\n") != expected
assert digests("No certificate\n") != expected
print("PASS: legacy/current signing certificate output, duplicate and mismatch handling, audit failure propagation")
