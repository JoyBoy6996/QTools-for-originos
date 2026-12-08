"""Validate the exact Android executable without short-reading a tool's pipe."""
import struct
import sys
from pathlib import Path

MAX_SIZE = 128 * 1024 * 1024
PAGE = 16384


def verify(data):
    def require(condition, message):
        if not condition:
            raise ValueError(message)

    require(64 <= len(data) <= MAX_SIZE, "Invalid worker size")
    require(data[:7] == b"\x7fELF\x02\x01\x01", "Expected little-endian ELF64")
    kind, machine, version, entry, phoff, _, _, ehsize, phsize, phnum, _, _, _ = struct.unpack_from(
        "<HHIQQQIHHHHHH", data, 16
    )
    require(kind == 3 and machine == 183 and version == 1, "Expected AArch64 position-independent executable")
    require(ehsize == 64 and phsize == 56 and 0 < phnum < 65535, "Invalid program header layout")
    require(phoff >= ehsize and phoff + phsize * phnum <= len(data), "Truncated program headers")
    loads = []
    executable_entry = False
    interpreter = None
    for i in range(phnum):
        ptype, flags, offset, vaddr, _, filesz, memsz, align = struct.unpack_from(
            "<IIQQQQQQ", data, phoff + i * phsize
        )
        require(offset <= len(data) and filesz <= len(data) - offset, "Segment outside worker file")
        if ptype == 1:
            require(filesz <= memsz, "Invalid LOAD sizes")
            require(align >= PAGE and align & (align - 1) == 0, "Worker ELF alignment below 16 KiB or invalid")
            require(offset % align == vaddr % align, "Misaligned LOAD offset/address")
            loads.append(align)
            if flags & 1 and vaddr <= entry < vaddr + filesz:
                executable_entry = True
        elif ptype == 3:
            require(interpreter is None, "Duplicate ELF interpreter")
            interpreter = data[offset:offset + filesz]
            require(interpreter == b"/system/bin/linker64\x00", "Unexpected Android ELF interpreter")
    require(loads and executable_entry, "Missing executable LOAD segment or invalid entry point")
    return len(loads)


if __name__ == "__main__":
    path = Path(sys.argv[1])
    try:
        if path.stat().st_size > MAX_SIZE:
            raise ValueError("Worker exceeds runtime size limit")
        count = verify(path.read_bytes())
    except (OSError, ValueError, struct.error) as exc:
        raise SystemExit(f"HatchZip ELF validation failed: {exc}") from exc
    print(f"PASS: AArch64 PIE executable, {count} LOAD segments, 16 KiB compatible ({path.stat().st_size:,} bytes)")
