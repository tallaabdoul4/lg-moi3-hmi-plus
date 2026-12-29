"""Reseal the pinned MU1940 reconnect candidate as a final local USB release."""

import argparse
from copy import copy
import hashlib
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo


INPUT_SHA = "0ce9d83b4c8852fa57a1164ec388e3ec11b72a710c756c65eea5c39e0c218146"
OUTPUT_NAME = "HMIPlus-1.3-MOI3-1940-1988-1989-final-r3.zip"
RELEASE = "20261228-mu1940-smartlink-reconnect-final-r3"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def encoded(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


def finalize(source, destination):
    if sha(source.read_bytes()) != INPUT_SHA:
        raise ValueError("Pinned input ZIP hash differs")
    destination.mkdir(parents=True, exist_ok=True)
    target = destination / OUTPUT_NAME
    if target.exists():
        raise FileExistsError(target)
    with ZipFile(source) as archive:
        if archive.testzip() is not None:
            raise ValueError("Input ZIP has a damaged member")
        package = json.loads(archive.read("HMI+/package.json"))
        manifest = json.loads(archive.read("HMI+/system/hmi/manifest.json"))
        if package["release"] != "20261228-mu1940-smartlink-reconnect":
            raise ValueError("Unexpected input release")
        if package["sequence"] != 2026122803:
            raise ValueError("Unexpected input sequence")
        if set(package["native_variants"]) != {"1940", "1988", "1989"}:
            raise ValueError("Unexpected native variants")
        package["native_variant_1940"] = package["native_variants"].pop("1940")
        package["release"] = RELEASE
        package["sequence"] = 2026122805
        manifest["release"] = RELEASE
        manifest["status"] = "Final USB release; parked vehicle acceptance pending"
        changes = {
            "HMI+/system/hmi/manifest.json": encoded(manifest),
            "HMI+/installer/engine.py": (Path(__file__).with_name("engine.py")).read_bytes(),
            "CHANGELOG.md": archive.read("CHANGELOG.md").replace(
                b"## MU1940 offline candidate", b"## HMI+ 1.3 final USB release", 1),
            "START_HERE.html": archive.read("START_HERE.html").replace(
                b"Parked vehicle validation is pending for MU1940.",
                b"Parked vehicle validation is pending for MU1940 and the reconnect guard.", 1),
        }
        additions = {
            "HMI+/Resources/README.txt": b"HMI+ Skin resources export and import files are stored here.\n",
            "HMI+/Startscreen/README.txt": b"HMI+ Start screen export and import files are stored here.\n",
        }
        package["files"]["system/hmi/manifest.json"] = sha(changes["HMI+/system/hmi/manifest.json"])
        package["files"]["installer/engine.py"] = sha(changes["HMI+/installer/engine.py"])
        changes["HMI+/package.json"] = encoded(package)
        with ZipFile(target, "w") as output:
            for item in archive.infolist():
                output.writestr(copy(item), changes.get(item.filename, archive.read(item)))
            for name, value in additions.items():
                item = ZipInfo(name)
                item.compress_type = ZIP_DEFLATED
                item.external_attr = 0o644 << 16
                output.writestr(item, value)
    with ZipFile(source) as before, ZipFile(target) as after:
        if after.testzip() is not None or set(after.namelist()) != set(before.namelist()) | set(additions):
            raise ValueError("Final ZIP integrity or inventory differs")
        changed = [name for name in before.namelist() if before.read(name) != after.read(name)]
        if sorted(changed) != sorted(name for name, value in changes.items()
                                         if before.read(name) != value):
            raise ValueError("Final ZIP delta differs: " + repr(changed))
        if any(after.read(name) != value for name, value in additions.items()):
            raise ValueError("Export folder marker differs")
        for name in before.namelist():
            if name not in changes and before.read(name) != after.read(name):
                raise ValueError("Payload changed: " + name)
    digest = sha(target.read_bytes())
    (destination / (OUTPUT_NAME + ".sha256")).write_text(
        digest + "  " + OUTPUT_NAME + "\n", encoding="ascii")
    print(json.dumps({"zip": str(target), "sha256": digest, "changed_members": changed}, indent=2))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    finalize(args.source, args.destination)
