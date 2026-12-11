import gzip
import hashlib
import io
import os
import re
import tarfile
from pathlib import Path
from urllib.request import urlopen


ROOT = "https://packages.termux.dev/apt/termux-main"
INDEX = ROOT + "/dists/stable/main/binary-{arch}/Packages.gz"
POOLS = {
    "proot": "pool/main/p/proot/",
    "libtalloc": "pool/main/libt/libtalloc/",
    "libandroid-shmem": "pool/main/liba/libandroid-shmem/",
}
ARCHES = {"arm": "armeabi-v7a"}
PREFIX = "./data/data/com.termux/files/usr/"
NEEDED = ("libproot.so", "libproot-loader.so", "libtalloc.so", "libandroid-shmem.so")
TALLOC_OLD = b"libtalloc.so.2\0"
TALLOC_NEW = b"libtalloc.so\0\0\0"


def version_key(version):
    return tuple(int(part) if part.isdigit() else part for part in re.findall(r"\d+|[A-Za-z]+", version))


def parse_packages(text):
    stanzas = []
    current = []
    for line in text.splitlines() + [""]:
        if line.strip():
            current.append(line)
            continue
        if not current:
            continue
        fields = {}
        key = None
        for raw in current:
            if raw.startswith(" ") and key:
                fields[key] += " " + raw.strip()
            else:
                key, _, value = raw.partition(":")
                fields[key] = value.strip()
        stanzas.append(fields)
        current = []
    return stanzas


def newest(stanzas, package):
    found = [item for item in stanzas if item.get("Package") == package and item.get("Filename") and item.get("SHA256")]
    if not found:
        raise ValueError(f"Termux index has no {package}")
    return max(found, key=lambda item: version_key(item.get("Version", "")))


def read_index(arch):
    with urlopen(INDEX.format(arch=arch), timeout=60) as response:
        data = response.read()
    return parse_packages(gzip.decompress(data).decode())


def pool_fallback(package, arch):
    url = ROOT + "/" + POOLS[package]
    with urlopen(url, timeout=60) as response:
        page = response.read().decode("utf-8", "replace")
    names = re.findall(rf'href="({re.escape(package)}_[^"]+_{re.escape(arch)}\.deb)"', page)
    if not names:
        raise ValueError(f"no {package} package for {arch} in {url}")
    names.sort(key=lambda name: version_key(name))
    return POOLS[package] + names[-1], None


def resolve(arch, package):
    try:
        chosen = newest(read_index(arch), package)
        return chosen["Filename"], chosen["SHA256"]
    except Exception as index_error:
        try:
            return pool_fallback(package, arch)
        except Exception as pool_error:
            raise ValueError(f"cannot resolve Termux {package} for {arch}: {index_error}; fallback: {pool_error}") from pool_error


def download(filename, sha256):
    with urlopen(ROOT + "/" + filename, timeout=120) as response:
        data = response.read()
    digest = hashlib.sha256(data).hexdigest()
    if sha256 and digest != sha256:
        raise ValueError(f"SHA-256 mismatch for {filename}: index {sha256}, download {digest}")
    if not sha256:
        print(f"{filename} SHA-256 {digest} (directory fallback, no index hash)")
    return data


def archive_member(blob, name):
    if blob[:8] != b"!<arch>\n":
        raise ValueError(f"{name}: not a Debian package")
    offset = 8
    while offset + 60 <= len(blob):
        header = blob[offset:offset + 60]
        size = int(header[48:58])
        offset += 60
        member = header[:16].strip().rstrip(b"/")
        if member == b"data.tar.xz":
            return blob[offset:offset + size], "r:xz"
        if member == b"data.tar.gz":
            return blob[offset:offset + size], "r:gz"
        offset += size + size % 2
    raise ValueError(f"{name}: no data.tar.xz")


def read_tar(tar, path):
    member = tar.getmember(path)
    seen = set()
    while member.issym() or member.islnk():
        if member.name in seen:
            raise ValueError(f"symlink loop at {member.name}")
        seen.add(member.name)
        target = member.linkname
        if not target.startswith("/"):
            target = os.path.normpath(str(Path(member.name).parent / target))
        else:
            target = "." + os.path.normpath(target)
        member = tar.getmember(target)
    extracted = tar.extractfile(member)
    if extracted is None:
        raise ValueError(f"cannot read {path}")
    return extracted.read()


def extract_libraries(blob, filename):
    payload, mode = archive_member(blob, filename)
    libraries = {}
    with tarfile.open(fileobj=io.BytesIO(payload), mode=mode) as tar:
        names = tar.getnames()
        proot = PREFIX + "bin/proot"
        if proot not in names:
            raise ValueError(f"{filename}: missing {proot}")
        libraries["libproot.so"] = read_tar(tar, proot)
        loaders = [name for name in names if name.startswith(PREFIX + "libexec/proot/loader") and not name.endswith("/")]
        if not loaders:
            raise ValueError(f"{filename}: no proot loader")
        for name in loaders:
            suffix = name.rsplit("/", 1)[-1]
            out = "libproot-loader.so" if suffix == "loader" else "libproot-" + suffix + ".so"
            libraries[out] = read_tar(tar, name)
    return libraries


def rename_talloc(libraries):
    for name in ("libproot.so", "libtalloc.so"):
        if TALLOC_OLD not in libraries[name]:
            raise ValueError(f"{name} has no libtalloc.so.2 dependency to rename")
        libraries[name] = libraries[name].replace(TALLOC_OLD, TALLOC_NEW)
    return libraries


def install(arch, abi):
    libraries = {}
    for package in ("proot", "libtalloc", "libandroid-shmem"):
        filename, sha256 = resolve(arch, package)
        print(f"{abi}: {filename}")
        blob = download(filename, sha256)
        if package == "proot":
            libraries.update(extract_libraries(blob, filename))
        elif package == "libtalloc":
            libraries["libtalloc.so"] = extract_libraries_one(blob, filename, "libtalloc.so")
        else:
            libraries["libandroid-shmem.so"] = extract_libraries_one(blob, filename, "libandroid-shmem.so")
    rename_talloc(libraries)
    missing = [name for name in NEEDED if name not in libraries or not libraries[name]]
    if missing:
        raise ValueError(f"{abi} is missing {missing}")
    out = Path(__file__).resolve().parents[1] / "app/src/main/jniLibs" / abi
    out.mkdir(parents=True, exist_ok=True)
    for name, data in libraries.items():
        if not data.startswith(b"\x7fELF"):
            raise ValueError(f"{abi}/{name} is not an ELF")
        (out / name).write_bytes(data)
        print(f"  {name} {len(data)}")


def extract_libraries_one(blob, filename, needle):
    payload, mode = archive_member(blob, filename)
    with tarfile.open(fileobj=io.BytesIO(payload), mode=mode) as tar:
        names = [name for name in tar.getnames() if needle in name and not name.endswith("/")]
        regular = [name for name in names if tar.getmember(name).isreg()]
        if not regular and not names:
            raise ValueError(f"{filename}: missing {needle}")
        chosen = max(regular or names, key=len)
        return read_tar(tar, chosen)


def self_test():
    text = """Package: proot
Version: 5.1.107.104
Filename: pool/main/p/proot/proot_5.1.107.104_arm.deb
SHA256: aaa

Package: proot
Version: 5.1.107.105
Filename: pool/main/p/proot/proot_5.1.107.105_arm.deb
SHA256: bbb

Package: other
Version: 9
Filename: pool/x
SHA256: ccc
"""
    chosen = newest(parse_packages(text), "proot")
    assert chosen["Version"] == "5.1.107.105", chosen
    assert version_key("5.1.107.105") > version_key("5.1.107.104")
    sample = {name: TALLOC_OLD + b"rest" for name in ("libproot.so", "libtalloc.so")}
    renamed = rename_talloc(sample)
    assert TALLOC_OLD not in renamed["libproot.so"]
    assert renamed["libproot.so"].startswith(TALLOC_NEW)
    print("self-test ok")


def main():
    import sys

    if "--self-test" in sys.argv:
        self_test()
        return
    for arch, abi in ARCHES.items():
        install(arch, abi)


if __name__ == "__main__":
    main()
