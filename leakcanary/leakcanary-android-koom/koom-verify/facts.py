"""Reads what the rebuild has to match from a published koom-fast-dump AAR.

    facts.py <koom-fast-dump.aar>

Prints the source root the publisher built in, then the NDK release and build number.
"""
import re, sys, zipfile
aar = sys.argv[1]
with zipfile.ZipFile(aar) as z:
    so = z.read("jni/arm64-v8a/libkoom-fast-dump.so")
# Source root, from the __FILE__ strings the KCHECK macros embed.
roots = {m.group(1).decode() for m in re.finditer(rb"(/[\x21-\x7e]+?)/koom-fast-dump/src/main/cpp/", so)}
if len(roots) != 1:
    sys.exit(f"expected one source root in the binary, found {sorted(roots)}")
# NDK build number, from .note.android.ident (8 digit build number after the r-version).
ndk = re.search(rb"Android\x00.{4}(r\d+[a-z]?)\x00+(\d{6,})\x00", so, re.S)
if not ndk:
    sys.exit("no .note.android.ident in the binary")
print(roots.pop())
print(ndk.group(1).decode(), ndk.group(2).decode())
