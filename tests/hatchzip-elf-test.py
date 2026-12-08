import importlib.util
import struct
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("elf", Path(__file__).resolve().parents[1] / "scripts/verify-hatchzip-elf.py")
elf = importlib.util.module_from_spec(spec)
spec.loader.exec_module(elf)


def fixture():
    data = bytearray(1024)
    data[:7] = b"\x7fELF\x02\x01\x01"
    struct.pack_into("<HHIQQQIHHHHHH", data, 16, 3, 183, 1, 512, 64, 0, 0, 64, 56, 2, 0, 0, 0)
    struct.pack_into("<IIQQQQQQ", data, 64, 1, 5, 0, 0, 0, 1024, 1024, 16384)
    interp = b"/system/bin/linker64\x00"
    struct.pack_into("<IIQQQQQQ", data, 120, 3, 4, 256, 256, 0, len(interp), len(interp), 1)
    data[256:256 + len(interp)] = interp
    return data


class ElfTests(unittest.TestCase):
    def test_valid(self):
        self.assertEqual(elf.verify(fixture()), 1)

    def test_invalid(self):
        cases = [
            ("wrong architecture", 18, "<H", 62),
            ("not PIE", 16, "<H", 2),
            ("4 KiB pages", 112, "<Q", 4096),
            ("non-power-of-two alignment", 112, "<Q", 24576),
            ("misaligned virtual address", 80, "<Q", 1),
            ("out-of-bounds file segment", 96, "<Q", 2048),
            ("invalid memory size", 104, "<Q", 1),
            ("invalid entry point", 24, "<Q", 2048),
            ("non-executable segment", 68, "<I", 4),
            ("invalid header count", 56, "<H", 65535),
            ("truncated headers", 32, "<Q", 1000),
            ("wrong interpreter", 256, "<B", 65),
            ("bad ELF class", 4, "<B", 1),
        ]
        for label, offset, fmt, value in cases:
            with self.subTest(label=label):
                data = fixture()
                struct.pack_into(fmt, data, offset, value)
                with self.assertRaises(ValueError):
                    elf.verify(data)

    def test_truncated_file(self):
        with self.assertRaises(ValueError):
            elf.verify(fixture()[:63])


if __name__ == "__main__":
    unittest.main()
