"""Copy a verified full HMI+ release ZIP to an identified USB drive.

The release builder verifies the ZIP first. This module checks it again before
touching the drive, retains the previous package in HMIPlus-backups, and writes
HMI+/package.json last. It never removes unrelated USB files.
"""

from __future__ import annotations

import argparse
import ctypes
from datetime import datetime, timezone
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import stat
import uuid
from zipfile import ZipFile


OWNED = ("Data", "Meta", "fix_hw_partnumber.sh", "START_HERE.html",
         "CHANGELOG.md", "HMI+")
USER_MEDIA = ("HMI+/Pictures/", "HMI+/Sounds/", "HMI+/Startscreen/", "HMI+/Resources/")
BACKUP_ROOT = "HMIPlus-backups"
RECOVERY_MARKER = "HMI_PLUS_RECOVERY.txt"
RELEASE_ID = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,80}\Z")


def sha_file(path: Path) -> str:
    value = hashlib.sha256()
    with path.open("rb") as source:
        for block in iter(lambda: source.read(1024 * 1024), b""):
            value.update(block)
    return value.hexdigest()


def sha_member(source) -> str:
    value = hashlib.sha256()
    for block in iter(lambda: source.read(1024 * 1024), b""):
        value.update(block)
    return value.hexdigest()


def parse_serial(value: str | int) -> int:
    if isinstance(value, int):
        return value
    digits = value.replace("-", "").replace(":", "").strip()
    if len(digits) != 8:
        raise ValueError("USB serial must contain eight hexadecimal digits")
    return int(digits, 16)


def windows_volume(root: Path) -> tuple[str, int, str]:
    if os.name != "nt" or root != Path(root.anchor).resolve(strict=True):
        raise RuntimeError("USB target must be an existing Windows drive root")
    label = ctypes.create_unicode_buffer(261)
    serial = ctypes.c_ulong()
    maximum = ctypes.c_ulong()
    flags = ctypes.c_ulong()
    filesystem = ctypes.create_unicode_buffer(261)
    result = ctypes.windll.kernel32.GetVolumeInformationW(
        str(root), label, len(label), ctypes.byref(serial),
        ctypes.byref(maximum), ctypes.byref(flags), filesystem, len(filesystem))
    if not result:
        raise OSError("USB drive is unavailable")
    return label.value, serial.value, filesystem.value


class Drive:
    def __init__(self, path: Path, label: str, serial: str | int, volume_reader=None):
        supplied = Path(path)
        if supplied.is_symlink():
            raise RuntimeError("USB target is a link")
        self.root = supplied.resolve(strict=True)
        self.label = label
        self.serial = parse_serial(serial)
        self.volume_reader = volume_reader or windows_volume
        if not self.root.is_dir() or self.is_link(self.root):
            raise RuntimeError("USB target is not a regular directory")
        self.check_identity()

    @staticmethod
    def is_link(path: Path) -> bool:
        if path.is_symlink():
            return True
        info = path.stat(follow_symlinks=False)
        return bool(getattr(info, "st_file_attributes", 0) &
                    getattr(stat, "FILE_ATTRIBUTE_REPARSE_POINT", 0))

    def check_identity(self) -> None:
        actual = self.volume_reader(self.root)
        if (actual[0], actual[1]) != (self.label, self.serial):
            raise RuntimeError("USB volume identity differs: %r; expected %r" %
                               (actual, (self.label, self.serial)))
        if self.volume_reader is windows_volume and self.root != Path(self.root.anchor).resolve(strict=True):
            raise RuntimeError("USB target is not a drive root")

    def inside(self, path: Path, *, exists: bool) -> Path:
        resolved = path.resolve(strict=exists)
        try:
            resolved.relative_to(self.root)
        except ValueError:
            raise RuntimeError("Path escapes USB drive: " + str(path))
        current = path
        while current != self.root:
            if current.exists() or current.is_symlink():
                if self.is_link(current):
                    raise RuntimeError("Link/reparse path on USB drive: " + str(current))
            current = current.parent
        return resolved

    def regular_tree(self, path: Path) -> None:
        self.inside(path, exists=True)
        if path.is_dir():
            for base, directories, filenames in os.walk(path, followlinks=False):
                for name in directories + filenames:
                    self.inside(Path(base) / name, exists=True)
        elif not path.is_file():
            raise RuntimeError("Unexpected USB entry: " + str(path))

    def move(self, source: Path, destination: Path) -> None:
        self.check_identity()
        self.regular_tree(source)
        self.inside(destination, exists=False)
        if destination.exists() or destination.is_symlink():
            raise RuntimeError("USB destination already exists: " + str(destination))
        if source.parent == destination.parent and source == destination:
            raise RuntimeError("USB source and destination are identical")
        os.rename(source, destination)


def member_name(name: str) -> PurePosixPath:
    part = PurePosixPath(name)
    if (not name or name.endswith("/") or part.is_absolute() or "\\" in name
            or ":" in name or name != part.as_posix() or part.parts[0] not in OWNED
            or any(piece in ("", ".", "..") for piece in part.parts)):
        raise RuntimeError("Unsafe or unexpected ZIP member: " + name)
    return part


def verified_archive(archive: ZipFile, zip_path: Path) -> tuple[dict, dict[str, str], str]:
    sidecar = zip_path.with_name(zip_path.name + ".sha256")
    checksum, name = sidecar.read_text(encoding="ascii").split()
    actual = sha_file(zip_path)
    if name != zip_path.name or checksum.lower() != actual:
        raise RuntimeError("ZIP checksum sidecar does not match the archive")
    names = archive.namelist()
    if (not names or len(names) != len(set(names)) or
            len(names) != len({name.casefold() for name in names}) or
            archive.testzip() is not None):
        raise RuntimeError("ZIP member uniqueness or CRC failed")
    for item in archive.infolist():
        member_name(item.filename)
        if stat.S_ISLNK(item.external_attr >> 16):
            raise RuntimeError("ZIP symlink is not accepted: " + item.filename)
    if {member_name(name).parts[0] for name in names} != set(OWNED):
        raise RuntimeError("Full factory USB layout is incomplete")
    if any(root in names or not any(name.startswith(root + "/") for name in names)
           for root in ("Data", "Meta", "HMI+")):
        raise RuntimeError("Factory USB directory layout is incomplete")
    digests = {}
    for name in names:
        with archive.open(name) as source:
            digests[name] = sha_member(source)
    package = json.loads(archive.read("HMI+/package.json"))
    if (not isinstance(package.get("sequence"), int) or
            not isinstance(package.get("release"), str) or
            RELEASE_ID.fullmatch(package["release"]) is None or
            set(package.get("native_variants", {})) not in ({"1988", "1989"}, {"1940", "1988", "1989"}) or
            archive.read("HMI+/action.txt") != b"install\n"):
        raise RuntimeError("Unexpected HMI+ package identity or install action")
    for relative, expected in package["files"].items():
        if digests.get("HMI+/" + relative) != expected:
            raise RuntimeError("Protected package member mismatch: " + relative)
    manifest = json.loads(archive.read("HMI+/system/hmi/manifest.json"))
    if manifest.get("release") != package["release"]:
        raise RuntimeError("HMI manifest release differs from USB package")
    if digests["HMI+/system/hmi/modules.properties"] != manifest["config_sha256"]:
        raise RuntimeError("HMI module inventory differs")
    for module in manifest["modules"]:
        if digests.get("HMI+/system/hmi/" + module["jar"]) != module["sha256"]:
            raise RuntimeError("HMI module checksum mismatch: " + module["id"])
    for line in archive.read("HMI+/system/cluster/SHA256SUMS").decode("ascii").splitlines():
        expected, relative = line.split()
        if digests.get("HMI+/system/cluster/" + relative) != expected:
            raise RuntimeError("Cluster payload checksum mismatch: " + relative)
    return package, digests, actual


def tree_hashes(drive: Drive, roots) -> dict[str, str]:
    hashes = {}
    for name in roots:
        root = drive.root / name
        drive.regular_tree(root)
        if root.is_file():
            hashes[name] = sha_file(root)
        else:
            for base, _, filenames in os.walk(root, followlinks=False):
                for filename in filenames:
                    member = Path(base) / filename
                    drive.inside(member, exists=True)
                    hashes[member.relative_to(drive.root).as_posix()] = sha_file(member)
    return hashes


def require_current(drive: Drive, new_sequence: int, *, allow_same=False) -> tuple[dict | None, dict[str, str]]:
    present = [name for name in OWNED if (drive.root / name).exists() or (drive.root / name).is_symlink()]
    if not present:
        return None, {}
    if present == ["HMI+"]:
        # A fresh stick may already contain the user's Picture Frame or sound
        # files. Treat only those media directories as clean-install input;
        # the ordinary staged copy below backs them up and carries them over.
        root = drive.root / "HMI+"
        drive.regular_tree(root)
        children = list(root.iterdir())
        if children and all(child.name in ("Pictures", "Sounds", "Startscreen", "Resources") and child.is_dir()
                            for child in children):
            return None, tree_hashes(drive, ["HMI+"])
    if set(present) != set(OWNED):
        raise RuntimeError("Existing USB factory package is incomplete; no files were changed")
    marker = drive.root / "HMI+" / "package.json"
    drive.inside(marker, exists=True)
    current = json.loads(marker.read_text(encoding="utf-8"))
    if (not isinstance(current.get("sequence"), int) or
            new_sequence < current["sequence"] or
            (new_sequence == current["sequence"] and not allow_same)):
        raise RuntimeError("New release sequence must exceed the installed USB package")
    for relative, expected in current["files"].items():
        path = drive.root / "HMI+" / relative
        drive.inside(path, exists=True)
        if not path.is_file() or sha_file(path) != expected:
            raise RuntimeError("Previous USB package changed: " + relative)
    return current, tree_hashes(drive, OWNED)


def verify_files(drive: Drive, root: Path, expected: dict[str, str], *, skip_marker=False) -> None:
    for relative, wanted in expected.items():
        if skip_marker and relative == "HMI+/package.json":
            continue
        member = root.joinpath(*PurePosixPath(relative).parts)
        drive.inside(member, exists=True)
        if not member.is_file() or sha_file(member) != wanted:
            raise RuntimeError("USB read-back failed: " + relative)


def stage_archive(drive: Drive, archive: ZipFile, stage: Path, expected: dict[str, str]) -> None:
    drive.check_identity()
    drive.inside(stage, exists=False)
    stage.mkdir()
    for item in archive.infolist():
        drive.check_identity()
        target = stage.joinpath(*member_name(item.filename).parts)
        drive.inside(target, exists=False)
        target.parent.mkdir(parents=True, exist_ok=True)
        with archive.open(item) as source, target.open("xb") as output:
            shutil.copyfileobj(source, output, 1024 * 1024)
            output.flush()
            os.fsync(output.fileno())
    verify_files(drive, stage, expected)


def stage_user_media(drive: Drive, stage: Path, media: dict[str, str]) -> None:
    for relative in media:
        drive.check_identity()
        source = drive.root.joinpath(*PurePosixPath(relative).parts)
        target = stage.joinpath(*PurePosixPath(relative).parts)
        drive.inside(source, exists=True)
        drive.inside(target, exists=False)
        target.parent.mkdir(parents=True, exist_ok=True)
        with source.open("rb") as existing, target.open("xb") as output:
            shutil.copyfileobj(existing, output, 1024 * 1024)
            output.flush()
            os.fsync(output.fileno())
    verify_files(drive, stage, media)


def copy_verified_zip(zip_path: Path, usb_root: Path, expected_label: str,
                      expected_serial: str | int, *, volume_reader=None,
                      check_only: bool = False) -> dict:
    """Preflight or copy a sealed release; only the inspected drive is writable."""
    zip_path = Path(zip_path).resolve(strict=True)
    drive = Drive(Path(usb_root), expected_label, expected_serial, volume_reader)
    for name in OWNED:
        try:
            zip_path.relative_to((drive.root / name).resolve(strict=False))
        except ValueError:
            continue
        raise RuntimeError("Release ZIP must not be stored in a package-owned USB directory")
    if (drive.root / RECOVERY_MARKER).exists():
        raise RuntimeError("Remove HMI_PLUS_RECOVERY.txt before making an install stick")
    with ZipFile(zip_path) as archive:
        package, expected, zip_sha = verified_archive(archive, zip_path)
        current, previous_hashes = require_current(drive, package["sequence"], allow_same=check_only)
        report = {"release": package["release"], "sequence": package["sequence"],
                  "zip_sha256": zip_sha, "files": len(expected),
                  "previous_release": None if current is None else current["release"]}
        if current is not None and current["sequence"] == package["sequence"]:
            if current.get("release") != package["release"]:
                raise RuntimeError("USB has a different release at the same sequence")
            verify_files(drive, drive.root, expected)
            return dict(report, status="already-current")
        backup_root = drive.root / BACKUP_ROOT
        if backup_root.exists() or backup_root.is_symlink():
            drive.inside(backup_root, exists=True)
            if not backup_root.is_dir():
                raise RuntimeError("Invalid HMIPlus-backups USB entry")
        packaged = {name.casefold() for name in expected}
        media_prefixes = tuple(prefix.casefold() for prefix in USER_MEDIA)
        media = {name: digest for name, digest in previous_hashes.items()
                 if name.casefold().startswith(media_prefixes)
                 and name.casefold() not in packaged}
        required = (sum(item.file_size for item in archive.infolist()) + 64 * 1024 * 1024
                    + sum((drive.root / name).stat().st_size for name in media))
        if shutil.disk_usage(drive.root).free < required:
            raise RuntimeError("Insufficient space to stage the full USB package")
        if check_only:
            return dict(report, status="preflight-ok")

        drive.check_identity()
        backup_root.mkdir(exist_ok=True)
        drive.inside(backup_root, exists=True)
        token = uuid.uuid4().hex[:8]
        stamp = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
        backup = backup_root / ("before-" + package["release"] + "-" + stamp + "-" + token)
        stage = backup_root / (".stage-" + package["release"] + "-" + token)
        if (backup.parent.resolve(strict=True) != backup_root.resolve(strict=True) or
                stage.parent.resolve(strict=True) != backup_root.resolve(strict=True)):
            raise RuntimeError("USB backup/stage path escapes HMIPlus-backups")
        drive.inside(backup, exists=False)
        drive.inside(stage, exists=False)
        stage_archive(drive, archive, stage, expected)
        stage_user_media(drive, stage, media)
        drive.check_identity()
        if require_current(drive, package["sequence"])[1] != previous_hashes:
            raise RuntimeError("Existing USB package changed while staging")

        backup.mkdir()
        drive.check_identity()
        backup_manifest = backup / "backup-manifest.json"
        drive.inside(backup_manifest, exists=False)
        backup_manifest.write_text(json.dumps({"old_release": report["previous_release"],
                                               "new_release": package["release"],
                                               "new_zip_sha256": zip_sha,
                                               "old_files_sha256": previous_hashes}, indent=2) + "\n",
                                   encoding="utf-8")
        moved_old = []
        activated = []
        marker_activated = False
        marker_stage = stage / ".pending-package.json"
        drive.move(stage / "HMI+" / "package.json", marker_stage)
        try:
            for name in ("HMI+",) + OWNED[:-1]:
                old = drive.root / name
                if old.exists():
                    drive.move(old, backup / name)
                    moved_old.append(name)
            verify_files(drive, backup, previous_hashes)
            for name in OWNED:
                drive.move(stage / name, drive.root / name)
                activated.append(name)
            verify_files(drive, drive.root, expected, skip_marker=True)
            verify_files(drive, drive.root, media)
            drive.move(marker_stage, drive.root / "HMI+" / "package.json")
            marker_activated = True
            verify_files(drive, drive.root, expected)
            installed = json.loads((drive.root / "HMI+" / "package.json").read_text(encoding="utf-8"))
            if (installed["release"], installed["sequence"]) != (package["release"], package["sequence"]):
                raise RuntimeError("USB package identity differs after activation")
        except Exception as original:
            try:
                if marker_activated:
                    drive.move(drive.root / "HMI+" / "package.json", marker_stage)
                for name in reversed(activated):
                    drive.move(drive.root / name, stage / name)
                for name in moved_old:
                    drive.check_identity()
                    source = backup / name
                    target = drive.root / name
                    drive.regular_tree(source)
                    drive.inside(target, exists=False)
                    if source.is_dir():
                        shutil.copytree(source, target, symlinks=False)
                    else:
                        shutil.copy2(source, target)
                verify_files(drive, drive.root, previous_hashes)
            except Exception as recovery:
                raise RuntimeError("USB copy failed; automatic restore failed; backup at %s: %s" %
                                   (backup, recovery)) from original
            raise RuntimeError("USB copy failed; previous package restored; backup at " + str(backup)) from original

        drive.inside(stage, exists=True)
        try:
            stage.rmdir()  # All package entries and the commit marker were moved.
        except OSError:
            pass  # The release is already active and fully read back.
        return dict(report, status="copied-and-verified", backup=str(backup))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--zip", type=Path, required=True, help="sealed full factory-layout ZIP")
    parser.add_argument("--usb", type=Path, required=True, help="USB drive root, for example D:/")
    parser.add_argument("--label", required=True, help="expected USB volume label")
    parser.add_argument("--serial", required=True, help="expected eight-digit USB volume serial")
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument("--check", action="store_true", help="read-only drive preflight")
    mode.add_argument("--write", action="store_true", help="stage, backup, activate and read back")
    args = parser.parse_args()
    report = copy_verified_zip(args.zip, args.usb, args.label, args.serial,
                               check_only=args.check)
    print(json.dumps(report, indent=2, sort_keys=True))


if __name__ == "__main__":
    main()
