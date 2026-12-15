#!/usr/bin/env python3
"""Reject resolved extended icon artifacts; Gradle BOM constraints alone are not artifacts."""
import re
import sys
from pathlib import Path

def audit(report):
    lines = report.splitlines()
    if not any("releaseRuntimeClasspath" in line for line in lines):
        raise ValueError("release runtime dependency report missing")
    if any(" FAILED" in line for line in lines):
        raise ValueError("unresolved Android dependency")
    actual = [line for line in lines if not re.search(r"\(c\)\s*$", line)]
    if any(re.search(r"androidx\.compose\.material:material-icons-extended(?:-android)?(?=[:\s]|$)", line) for line in actual):
        raise ValueError("Extended Material icon library is still in the runtime dependency graph")
    for module in ("androidx.activity:activity-compose", "androidx.compose.material3:material3", "androidx.compose.foundation:foundation", "androidx.compose.ui:ui"):
        if not any(re.search(re.escape(module) + r"(?:-android)?(?=[:\s]|$)", line) for line in actual):
            raise ValueError("Required Compose runtime dependency missing: " + module)

if __name__ == "__main__":
    audit(Path(sys.argv[1]).read_text())
    print("PASS: required Compose libraries retained; extended icon artifact absent")
