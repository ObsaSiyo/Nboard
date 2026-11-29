#!/usr/bin/env python3
"""Rebuild Nboard's offline sqlite-vec typo index and 16 KB-aligned Android extensions.

Requires Python with SQLite loadable-extension support, clang, and Android NDK r28c.
Run from the repository root: python3 tools/generate_vector_index.py /path/to/android-sdk/ndk/28.2.13676358
"""
import hashlib
import os
from pathlib import Path
import sqlite3
import struct
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
import tarfile

ROOT = Path(__file__).resolve().parent.parent
VEC_URL = "https://github.com/asg017/sqlite-vec/releases/download/v0.1.9/sqlite-vec-0.1.9-amalgamation.tar.gz"
VEC_SHA256 = "3acd67cb4aff080c7050926fd3cf8227905fe5b7ee3829d8ee5024ab1283cf61"
SQLITE_URL = "https://www.sqlite.org/2025/sqlite-amalgamation-3490100.zip"
SQLITE_SHA256 = "6cebd1d8403fc58c30e93939b246f3e6e58d0765a5cd50546f16c00fd805d2c3"
LICENSE_URL = "https://raw.githubusercontent.com/asg017/sqlite-vec/v0.1.9/LICENSE-APACHE"
LICENSE_SHA256 = "a38070a94d4afd9cd710e3ce67bd1de78097cfe1784c1f0109ac95d3c196bfdc"
ABIS = {"arm64-v8a": "aarch64-linux-android", "armeabi-v7a": "armv7a-linux-androideabi",
        "x86": "i686-linux-android", "x86_64": "x86_64-linux-android"}


def download(url, expected, path):
    data = urllib.request.urlopen(url, timeout=60).read()
    actual = hashlib.sha256(data).hexdigest()
    if actual != expected:
        raise ValueError(f"Unexpected source checksum: {url}: {actual}")
    path.write_bytes(data)


def vector(word):
    """512-bit FNV-1a feature set; byte-identical to CharacterVector.kt."""
    result = bytearray(64)
    def add(kind, gram):
        h = 2166136261
        for b in (kind + gram).encode("utf-8"):
            h = ((h ^ b) * 16777619) & 0xffffffff
        bit = h & 511
        result[bit >> 3] |= 1 << (bit & 7)
    for c in word:
        add("1", c)
    for i in range(len(word) - 1):
        add("2", word[i:i + 2])
    for i in range(len(word) - 2):
        add("3", word[i:i + 3])
        add("s", word[i] + word[i + 2])
    return bytes(result)


def assert_alignment(path):
    data = path.read_bytes()
    if data[:4] != b"\x7fELF":
        raise ValueError(f"Not ELF: {path}")
    bits = data[4]
    endian = "<" if data[5] == 1 else ">"
    header = endian + ("IIQQQQQQ" if bits == 2 else "IIIIIIII")
    start = struct.unpack_from(endian + ("Q" if bits == 2 else "I"), data, 32 if bits == 2 else 28)[0]
    size, count = struct.unpack_from(endian + "HH", data, 54 if bits == 2 else 42)
    loads = [struct.unpack_from(header, data, start + size * i) for i in range(count)]
    alignments = [p[-1] for p in loads if p[0] == 1]
    if not alignments or any(align < 16384 for align in alignments):
        raise ValueError(f"16 KB-incompatible PT_LOAD alignment: {path}: {alignments}")


def generate(ndk):
    tools = ndk / "toolchains/llvm/prebuilt/darwin-x86_64/bin"
    if not (tools / "clang").is_file():
        raise ValueError("Expected macOS Android NDK r28c toolchain")
    if not hasattr(sqlite3.Connection, "enable_load_extension"):
        raise ValueError("Python SQLite was built without extension loading; use Homebrew Python")
    with tempfile.TemporaryDirectory() as temporary:
        tmp = Path(temporary)
        download(VEC_URL, VEC_SHA256, tmp / "vec.tar.gz")
        download(SQLITE_URL, SQLITE_SHA256, tmp / "sqlite.zip")
        with tarfile.open(tmp / "vec.tar.gz") as archive:
            archive.extractall(tmp, filter="data")
        with zipfile.ZipFile(tmp / "sqlite.zip") as archive:
            archive.extractall(tmp)
        include = tmp / "sqlite-amalgamation-3490100"
        source = tmp / "sqlite-vec.c"
        host = tmp / "vec0.dylib"
        subprocess.run(["clang", "-dynamiclib", "-undefined", "dynamic_lookup", "-fPIC", "-O2",
                        f"-I{include}", "-o", str(host), str(source)], check=True)
        out = ROOT / "app/src/main"
        for abi, triple in ABIS.items():
            target = out / "jniLibs" / abi / "libvec0.so"
            target.parent.mkdir(parents=True, exist_ok=True)
            subprocess.run([str(tools / "clang"), f"--target={triple}26", "-fPIC", "-O2", "-shared",
                            "-Wl,-z,max-page-size=16384", f"-I{include}", "-o", str(target), str(source)], check=True)
            assert_alignment(target)
            print(f"{abi}: {target.stat().st_size} bytes, PT_LOAD >= 16 KB")
        license_file = out / "assets/licenses/sqlite-vec-LICENSE-APACHE.txt"
        license_file.parent.mkdir(parents=True, exist_ok=True)
        download(LICENSE_URL, LICENSE_SHA256, license_file)
        db_path = out / "assets/dictionaries/typo_vectors.sqlite"
        db_path.unlink(missing_ok=True)
        db = sqlite3.connect(db_path)
        try:
            db.enable_load_extension(True)
            db.load_extension(str(host))
            db.enable_load_extension(False)
            db.execute("CREATE VIRTUAL TABLE words USING vec0(embedding bit[512], language text partition key, length integer, +word text)")
            with db:
                for language, name in (("en", "english_50k.txt"), ("fr", "french_50k.txt")):
                    path = out / "assets/dictionaries" / name
                    for line in path.read_text(encoding="utf-8").splitlines():
                        word = line.split(" ", 1)[0]
                        if not word or len(word) > 24:
                            continue
                        db.execute("INSERT INTO words (embedding,language,length,word) VALUES (vec_bit(?),?,?,?)",
                                   (vector(word), language, len(word), word))
            db.execute("VACUUM")
            db.execute("PRAGMA optimize")
            for language, typo, expected in (("en", "difernt", "different"),
                                             ("fr", "conaisance", "connaissance")):
                nearest = [row[0] for row in db.execute(
                    "SELECT word FROM words WHERE embedding MATCH vec_bit(?) AND k = 32 "
                    "AND language = ? AND length >= ? AND length <= ?",
                    (vector(typo), language, len(typo) - 2, len(typo) + 2))]
                if expected not in nearest:
                    raise ValueError(f"Real-asset sqlite-vec recall failed: {typo} -> {expected}")
            (stored,) = db.execute("SELECT embedding FROM words WHERE word = 'école' AND language = 'fr'").fetchone()
            if stored != vector("école"):
                raise ValueError("French UTF-8 vector differs from generator features")
        finally:
            db.close()
        print(f"index: {db_path.stat().st_size} bytes")


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("Usage: python3 tools/generate_vector_index.py /path/to/ndk/28.2.13676358")
    generate(Path(sys.argv[1]))
