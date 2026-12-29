"""Guarded USB-copy checks using a temporary fake drive, never D:."""

import hashlib
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch
from zipfile import ZipFile, ZipInfo, ZIP_STORED

from copy_release_to_usb import copy_verified_zip


def sha(value):
    return hashlib.sha256(value).hexdigest()


def package_zip(folder, release, sequence, declared_release=None):
    folder.mkdir()
    identity = declared_release or release
    module = (release + "-module").encode("ascii")
    config = ("format=1\nmodules=tile-runtime\ntile-runtime.jar=modules/tile-runtime.jar\n"
              "tile-runtime.sha256=" + sha(module) + "\n").encode("ascii")
    worker = (release + "-worker").encode("ascii")
    manifest = json.dumps({"release": identity, "config_sha256": sha(config),
                           "modules": [{"id": "tile-runtime", "jar": "modules/tile-runtime.jar",
                                        "sha256": sha(module)}]}).encode()
    members = {
        "Data/0.bin": b"signed-carrier",
        "Meta/0.xml": b"<factory/>",
        "fix_hw_partnumber.sh": b"#!/bin/sh\n",
        "START_HERE.html": b"<h1>HMI+</h1>",
        "CHANGELOG.md": release.encode(),
        "HMI+/action.txt": b"install\n",
        "HMI+/installer/engine.py": b"# installer\n",
        "HMI+/system/hmi/modules/tile-runtime.jar": module,
        "HMI+/system/hmi/modules.properties": config,
        "HMI+/system/hmi/manifest.json": manifest,
        "HMI+/system/cluster/worker": worker,
        "HMI+/system/cluster/SHA256SUMS":
            (sha(worker) + "  worker\n").encode("ascii"),
        "HMI+/result.txt": b"not installed\n",
        "HMI+/Pictures/README.txt": b"Pictures\n",
        "HMI+/Sounds/README.txt": b"Sounds\n",
    }
    package = {"release": identity, "sequence": sequence,
               "native_variants": {"1988": {}, "1989": {}},
               "files": {name.removeprefix("HMI+/"): sha(contents)
                         for name, contents in members.items()
                         if name.startswith("HMI+/installer/") or name.startswith("HMI+/system/")}}
    members["HMI+/package.json"] = json.dumps(package).encode()
    archive = folder / (release + ".zip")
    with ZipFile(archive, "w", ZIP_STORED) as target:
        for name, contents in members.items():
            info = ZipInfo(name)
            info.external_attr = (0o100755 if name == "fix_hw_partnumber.sh" else 0o100644) << 16
            target.writestr(info, contents)
    archive.with_name(archive.name + ".sha256").write_text(
        sha(archive.read_bytes()) + "  " + archive.name + "\n", encoding="ascii")
    return archive


class CopyReleaseTest(unittest.TestCase):
    def setUp(self):
        scratch = tempfile.TemporaryDirectory()
        self.addCleanup(scratch.cleanup)
        self.root = Path(scratch.name)
        self.drive = self.root / "drive"
        self.drive.mkdir()
        self.reader = lambda root: ("JILLE", 0x8E9C411A, "FAT32")
        self.old = package_zip(self.root / "old", "usb33", 33)
        self.new = package_zip(self.root / "new", "usb34", 34)

    def copy(self, archive, *, check_only=False):
        return copy_verified_zip(archive, self.drive, "JILLE", "8E9C-411A",
                                 volume_reader=self.reader, check_only=check_only)

    def current(self):
        return json.loads((self.drive / "HMI+" / "package.json").read_text())

    def test_preflight_has_no_side_effect_and_clean_copy_preserves_unrelated(self):
        (self.drive / "photo.jpg").write_bytes(b"my photo")
        result = self.copy(self.new, check_only=True)
        self.assertEqual(result["status"], "preflight-ok")
        self.assertFalse((self.drive / "HMI+").exists())
        report = self.copy(self.new)
        self.assertEqual(report["status"], "copied-and-verified")
        self.assertEqual(self.current()["release"], "usb34")
        self.assertEqual((self.drive / "photo.jpg").read_bytes(), b"my photo")
        self.assertTrue((self.drive / "Data" / "0.bin").exists())

    def test_media_only_root_becomes_complete_package_and_preserves_media(self):
        pictures = self.drive / "HMI+" / "Pictures"
        pictures.mkdir(parents=True)
        (pictures / "car.jpg").write_bytes(b"my picture")
        sounds = self.drive / "HMI+" / "Sounds"
        sounds.mkdir()
        (sounds / "welcome.wav").write_bytes(b"my sound")
        self.assertEqual(self.copy(self.new, check_only=True)["status"], "preflight-ok")
        self.assertFalse((self.drive / "Data").exists())
        report = self.copy(self.new)
        self.assertEqual(report["status"], "copied-and-verified")
        self.assertEqual(self.current()["release"], "usb34")
        for path, data in ((pictures / "car.jpg", b"my picture"),
                           (sounds / "welcome.wav", b"my sound")):
            self.assertEqual(path.read_bytes(), data)
            self.assertEqual((Path(report["backup"]) / path.relative_to(self.drive)).read_bytes(), data)

    def test_media_only_allowance_rejects_partial_installer_or_unknown_child(self):
        root = self.drive / "HMI+"
        root.mkdir()
        (root / "Pictures").mkdir()
        for name in ("installer", "Unknown"):
            (root / name).mkdir()
            with self.assertRaisesRegex(RuntimeError, "incomplete"):
                self.copy(self.new, check_only=True)
            (root / name).rmdir()

    def test_update_retains_prior_package_backup_and_publishes_marker_last(self):
        self.copy(self.old)
        (self.drive / "screenshots").mkdir()
        (self.drive / "screenshots" / "1.png").write_bytes(b"personal")
        media = {"HMI+/Pictures/photo.jpg": b"picture", "HMI+/Sounds/welcome.wav": b"welcome",
                 "HMI+/Startscreen/export.png": b"start screen",
                 "HMI+/Resources/skin2/image.png": b"skin image"}
        for name, content in media.items():
            (self.drive / name).parent.mkdir(parents=True, exist_ok=True)
            (self.drive / name).write_bytes(content)
        real_rename = os.rename
        destinations = []

        def record(source, destination):
            destinations.append(Path(destination))
            return real_rename(source, destination)

        with patch("copy_release_to_usb.os.rename", side_effect=record):
            report = self.copy(self.new)
        self.assertEqual(destinations[-1], self.drive / "HMI+" / "package.json")
        self.assertEqual(self.current()["release"], "usb34")
        backup = Path(report["backup"])
        self.assertEqual(json.loads((backup / "HMI+" / "package.json").read_text())["release"], "usb33")
        self.assertEqual((self.drive / "screenshots" / "1.png").read_bytes(), b"personal")
        for name, content in media.items():
            self.assertEqual((self.drive / name).read_bytes(), content)
            self.assertEqual((backup / name).read_bytes(), content)

    def test_check_reports_exact_current_release_without_writing(self):
        self.copy(self.new)
        before = (self.drive / "HMI+" / "package.json").read_bytes()
        backup_names = {path.name for path in (self.drive / "HMIPlus-backups").iterdir()}
        self.assertEqual(self.copy(self.new, check_only=True)["status"], "already-current")
        self.assertEqual((self.drive / "HMI+" / "package.json").read_bytes(), before)
        self.assertEqual({path.name for path in (self.drive / "HMIPlus-backups").iterdir()}, backup_names)
        other = package_zip(self.root / "other", "other", 34)
        with self.assertRaisesRegex(RuntimeError, "different release at the same sequence"):
            self.copy(other, check_only=True)
        with self.assertRaisesRegex(RuntimeError, "sequence must exceed"):
            self.copy(self.new)
        (self.drive / "Data" / "0.bin").write_bytes(b"corrupt")
        with self.assertRaisesRegex(RuntimeError, "read-back failed"):
            self.copy(self.new, check_only=True)

    def test_wrong_volume_and_recovery_marker_refuse_copy(self):
        with self.assertRaisesRegex(RuntimeError, "identity differs"):
            copy_verified_zip(self.new, self.drive, "OTHER", "8E9C411A",
                              volume_reader=self.reader)
        self.assertFalse((self.drive / "HMI+").exists())
        (self.drive / "HMI_PLUS_RECOVERY.txt").write_text("START_FACTORY_HMI\n")
        with self.assertRaisesRegex(RuntimeError, "Remove HMI_PLUS_RECOVERY"):
            self.copy(self.new)
        self.assertFalse((self.drive / "HMI+").exists())

    def test_release_id_cannot_escape_backup_directory(self):
        malicious = package_zip(self.root / "malicious", "malicious", 35,
                                declared_release="../../outside")
        with self.assertRaisesRegex(RuntimeError, "Unexpected HMI\\+ package identity"):
            self.copy(malicious)
        self.assertFalse((self.drive / "HMIPlus-backups").exists())
        self.assertFalse((self.drive / "HMI+").exists())

    def test_failed_activation_restores_old_root_and_keeps_backup(self):
        self.copy(self.old)
        sound = self.drive / "HMI+" / "Sounds" / "goodbye.wav"
        sound.write_bytes(b"my goodbye")
        real_rename = os.rename
        failed = [False]

        def fail_new_hmi(source, destination):
            destination = Path(destination)
            if destination == self.drive / "HMI+" and not failed[0]:
                failed[0] = True
                raise OSError("simulated activation failure")
            return real_rename(source, destination)

        with patch("copy_release_to_usb.os.rename", side_effect=fail_new_hmi):
            with self.assertRaisesRegex(RuntimeError, "previous package restored"):
                self.copy(self.new)
        self.assertTrue(failed[0])
        self.assertEqual(self.current()["release"], "usb33")
        backups = list((self.drive / "HMIPlus-backups").glob("before-usb34-*"))
        self.assertEqual(len(backups), 1)
        self.assertEqual(json.loads((backups[0] / "HMI+" / "package.json").read_text())["release"], "usb33")
        self.assertEqual(sound.read_bytes(), b"my goodbye")


if __name__ == "__main__":
    unittest.main()
