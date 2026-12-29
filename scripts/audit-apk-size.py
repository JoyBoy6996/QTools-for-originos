#!/usr/bin/env python3
"""Compare standalone APKs, not GitHub artifact ZIP sizes."""
import hashlib
import json
import re
import struct
import sys
from pathlib import Path
from zipfile import ZipFile

BASELINE = 36_942_136
PRE_FILE_MANAGER = 28_993_416
REQUIRED_CLASSES = {
    "MainApplication", "MainActivity", "QToolsDaemonMain", "DaemonActivationService",
    "QToolsPackage", "QToolsModule", "QToolsUtilities", "QpeStateProvider",
    "QToolsService", "HardwareService", "PackageService", "ShellEngine",
    "GameModeService", "RamMonitorModule", "BatteryUsageService", "FrameEngineService",
    "FpsOverlayService", "BatteryMonitorService", "FrameEngineMonitorService",
    "FrameEngineBootReceiver", "RefreshRateReceiver", "ToolInstallReceiver",
    "FileManagerActivity", "DomainFileProvider", "ApkEditorModule", "ApkSetModule",
    "CpuAppsModule", "CpuAppsService",
}
GENERATED_PROFILE_ASSETS = {"assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm"}
REQUIRED_ASSETS = {
    "assets/index.android.bundle", "assets/uad/uad_lists.json", "assets/uad/LICENSE",
    "assets/licenses/forcehz-MIT.txt", "assets/licenses/shizuku-next-Apache-2.0.txt",
}

def dex_classes(data):
    # Read class definitions, not just descriptor strings that could refer to absent classes.
    if len(data) < 112 or not data.startswith(b"dex\n") or data[7] != 0:
        raise ValueError("Invalid DEX header")
    def u32(offset):
        return struct.unpack_from("<I", data, offset)[0]
    if u32(40) != 0x12345678:
        raise ValueError("Unexpected DEX endian tag")
    string_count, string_off, type_count, type_off = struct.unpack_from("<4I", data, 56)
    class_count, class_off = struct.unpack_from("<2I", data, 96)
    result = set()
    for index in range(class_count):
        type_index = u32(class_off + 32 * index)
        if type_index >= type_count:
            raise ValueError("Invalid class type index")
        string_index = u32(type_off + 4 * type_index)
        if string_index >= string_count:
            raise ValueError("Invalid descriptor index")
        pos = u32(string_off + 4 * string_index)
        # Skip the string's ULEB128 UTF-16 length. Class descriptors of interest are ASCII.
        for _ in range(5):
            byte = data[pos]
            pos += 1
            if not byte & 128:
                break
        else:
            raise ValueError("Invalid DEX string length")
        end = data.index(0, pos)
        result.add(data[pos:end].decode("utf-8", errors="replace"))
    return result

def category(name):
    if re.fullmatch(r"classes\d*\.dex", name):
        return "dex"
    if name.startswith("lib/"):
        return "native_libraries"
    if name.startswith("assets/"):
        return "assets"
    if name.startswith("res/") or name in ("resources.arsc", "AndroidManifest.xml"):
        return "resources"
    return "other"

def inspect(apk):
    apk = Path(apk)
    groups = {}
    protected = {}
    classes = set()
    with ZipFile(apk) as archive:
        names = set(archive.namelist())
        if not REQUIRED_ASSETS <= names or any(n.startswith("assets/" + "hatch" + "zip/") for n in names):
            raise ValueError("Required assets missing or old archive worker present")
        abis = {n.split("/")[1] for n in names if n.startswith("lib/") and n.endswith(".so")}
        if abis != {"arm64-v8a"}:
            raise ValueError("Expected ARM64-only native libraries")
        for item in archive.infolist():
            if item.is_dir():
                continue
            group = category(item.filename)
            totals = groups.setdefault(group, {"compressed_bytes": 0, "uncompressed_bytes": 0, "entries": 0})
            totals["compressed_bytes"] += item.compress_size
            totals["uncompressed_bytes"] += item.file_size
            totals["entries"] += 1
            if group == "dex":
                classes.update(dex_classes(archive.read(item)))
            elif group in ("assets", "native_libraries"):
                with archive.open(item) as stream:
                    protected[item.filename] = hashlib.file_digest(stream, "sha256").hexdigest()
        if archive.getinfo("assets/index.android.bundle").file_size == 0:
            raise ValueError("Empty JS bundle")
    missing = sorted(name for name in REQUIRED_CLASSES if "Lcom/qtools/" + name + ";" not in classes)
    if missing:
        raise ValueError("Required runtime classes missing: " + ", ".join(missing))
    if any(name.startswith(("Lcom/qtools/ShellService", "Lcom/qtools/IShellService")) for name in classes):
        raise ValueError("Retired Shizuku shell adapter present")
    return {"apk_bytes": apk.stat().st_size, "categories": groups, "class_count": len(classes),
            "protected_sha256": protected, "required_classes_verified": len(REQUIRED_CLASSES)}

def compare(plain, code, full):
    stages = {"icons_and_dependencies": plain, "code_shrinking": code, "resource_shrinking": full}
    for label, current in stages.items():
        reference, candidate = plain["protected_sha256"], current["protected_sha256"]
        # AGP regenerates baseline profiles against each mode's DEX layout.
        # Preserve the entry set; permit byte differences only for generated profiles.
        if reference.keys() != candidate.keys():
            raise ValueError("Assets or native library entries changed in " + label)
        changed = {name for name in reference if reference[name] != candidate[name]}
        unexpected = changed - GENERATED_PROFILE_ASSETS
        if unexpected:
            raise ValueError("Assets or native libraries changed in " + label + ": " + ", ".join(sorted(unexpected)))
        if current["required_classes_verified"] != len(REQUIRED_CLASSES):
            raise ValueError("Runtime class verification incomplete: " + label)
    result = {"baseline_bytes": BASELINE, "pre_file_manager_bytes": PRE_FILE_MANAGER,
              "stages": {label: {k: v for k, v in current.items() if k != "protected_sha256"} for label, current in stages.items()},
              "icon_dependency_savings_bytes": BASELINE - plain["apk_bytes"],
              "r8_savings_bytes": plain["apk_bytes"] - code["apk_bytes"],
              "resource_savings_bytes": code["apk_bytes"] - full["apk_bytes"],
              "total_savings_bytes": BASELINE - full["apk_bytes"]}
    if result["total_savings_bytes"] <= 0 or full["apk_bytes"] > plain["apk_bytes"]:
        raise ValueError("Final APK did not improve on baseline and icon-only build")
    return result

def main():
    mode = sys.argv[1]
    if mode == "inspect":
        result = inspect(sys.argv[2])
        Path(sys.argv[3]).write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
        print(f"Verified {result['apk_bytes']:,} bytes; {result['required_classes_verified']} required runtime classes")
    elif mode == "compare":
        result = compare(*(json.loads(Path(p).read_text()) for p in sys.argv[2:5]))
        Path(sys.argv[5]).write_text(json.dumps(result, indent=2, sort_keys=True) + "\n")
        print("## Standalone ARM64 APK size audit\n")
        print("| Stage | APK bytes |")
        print("|---|---:|")
        print(f"| V1 #297 baseline | {BASELINE:,} |")
        for label, stage in result["stages"].items():
            print(f"| {label.replace('_', ' ')} | {stage['apk_bytes']:,} |")
        print(f"\nTotal reduction: {result['total_savings_bytes']:,} bytes ({result['total_savings_bytes']/BASELINE:.1%}).")
        print("\nAssets and native libraries identical across comparison modes except generated DEX baseline profiles; required runtime class definitions present. Device smoke tests still required.")
    else:
        raise ValueError("Unknown mode")

if __name__ == "__main__":
    main()
