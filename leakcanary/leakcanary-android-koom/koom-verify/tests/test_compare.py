"""Tests for compare.py, on AARs built in memory. Run with python3 -m unittest discover -s tests."""
import io
import os
import struct
import sys
import tempfile
import unittest
import warnings
import zipfile
from contextlib import redirect_stdout

sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))
import compare  # noqa: E402


def elf_with_build_id(build_id, code=b"\x01\x02\x03\x04"):
    """A little-endian ELF64 with one SHT_NOTE section holding a GNU build ID, followed by code."""
    note = struct.pack("<III", 4, len(build_id), 3) + b"GNU\x00" + build_id
    note += bytes(-len(note) % 4)
    body = note + code
    shoff = 64 + len(body)
    header = bytearray(64)
    header[:6] = b"\x7fELF\x02\x01"
    struct.pack_into("<Q", header, 0x28, shoff)
    struct.pack_into("<HHH", header, 0x3A, 64, 2, 0)
    null_section = bytes(64)
    note_section = bytearray(64)
    struct.pack_into("<I", note_section, 4, 7)  # SHT_NOTE
    struct.pack_into("<QQ", note_section, 0x18, 64, len(note))
    return bytes(header) + body + null_section + bytes(note_section)


class CompareTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.TemporaryDirectory()
        self.addCleanup(self.dir.cleanup)

    def aar(self, name, entries):
        """Writes entries, a list of (name, data) pairs in order, repeated names included."""
        path = os.path.join(self.dir.name, name)
        with warnings.catch_warnings():
            warnings.simplefilter("ignore")  # zipfile warns on a duplicate name, which is the point
            with zipfile.ZipFile(path, "w") as z:
                for entry_name, data in entries:
                    z.writestr(entry_name, data)
        return path

    def compare(self, published, rebuilt):
        out = io.StringIO()
        with redirect_stdout(out):
            ok = compare.main(self.aar("published.aar", published), self.aar("rebuilt.aar", rebuilt), "test")
        return ok, out.getvalue()

    def test_identical_archives_match(self):
        entries = [("classes.jar", b"jar"), ("AndroidManifest.xml", b"manifest")]
        ok, out = self.compare(entries, entries)
        self.assertTrue(ok, out)

    def test_repeated_name_in_published_fails_even_when_one_copy_matches(self):
        ok, out = self.compare(
            [("classes.jar", b"jar"), ("classes.jar", b"other jar")],
            [("classes.jar", b"jar")],
        )
        self.assertFalse(ok)
        self.assertIn("classes.jar appears 2 times in the published AAR", out)

    def test_repeated_name_in_rebuilt_fails(self):
        ok, out = self.compare(
            [("classes.jar", b"jar")],
            [("classes.jar", b"jar"), ("classes.jar", b"jar")],
        )
        self.assertFalse(ok)
        self.assertIn("classes.jar appears 2 times in the rebuilt AAR", out)

    def test_directory_entry_with_data_fails(self):
        ok, out = self.compare(
            [("classes.jar", b"jar"), ("jni/", b"hidden")],
            [("classes.jar", b"jar")],
        )
        self.assertFalse(ok)
        self.assertIn("directory entry jni/ in the published AAR has data", out)

    def test_empty_directory_entry_is_fine(self):
        ok, out = self.compare([("jni/", b""), ("classes.jar", b"jar")], [("classes.jar", b"jar")])
        self.assertTrue(ok, out)

    def test_file_only_in_published_fails(self):
        ok, out = self.compare([("classes.jar", b"jar"), ("extra.so", b"x")], [("classes.jar", b"jar")])
        self.assertFalse(ok)
        self.assertIn("extra.so is published but not built from source", out)

    def test_file_only_in_rebuilt_fails(self):
        ok, out = self.compare([("classes.jar", b"jar")], [("classes.jar", b"jar"), ("extra.so", b"x")])
        self.assertFalse(ok)
        self.assertIn("extra.so is built from source but not published", out)

    def test_native_library_differing_in_build_id_only_matches(self):
        so = "jni/arm64-v8a/libkoom-fast-dump.so"
        ok, out = self.compare([(so, elf_with_build_id(b"\xaa" * 20))], [(so, elf_with_build_id(b"\xbb" * 20))])
        self.assertTrue(ok, out)
        self.assertIn("except build ID", out)

    def test_native_library_differing_in_code_fails(self):
        so = "jni/arm64-v8a/libkoom-fast-dump.so"
        ok, out = self.compare(
            [(so, elf_with_build_id(b"\xaa" * 20, code=b"\x01\x02\x03\x04"))],
            [(so, elf_with_build_id(b"\xbb" * 20, code=b"\x01\x02\x03\x05"))],
        )
        self.assertFalse(ok)
        self.assertIn(f"{so} differs", out)


if __name__ == "__main__":
    unittest.main()
