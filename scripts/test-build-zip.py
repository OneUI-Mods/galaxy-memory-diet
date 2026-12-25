#!/usr/bin/env python3
"""配布前検証と内蔵 ZIP の再現性を一時ディレクトリ内で確認する。"""

from hashlib import sha256
import json
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import unittest
import zipfile


class DistributionTest(unittest.TestCase):
    def setUp(self):
        temporary = TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        root = Path(temporary.name)
        original = Path(__file__).resolve().parents[1]
        shutil.copytree(original / "module", root / "module")
        (root / "scripts").mkdir()
        self.script = root / "scripts/build-zip.py"
        shutil.copyfile(original / "scripts/build-zip.py", self.script)
        self.dist = root / "dist"
        self.release = root / "app/build/outputs/apk/release"
        self.release.mkdir(parents=True)
        self.asset = root / "bundled.zip"
        self.run_script("--asset-output", str(self.asset))
        self.props = dict(line.split("=", 1) for line in (root / "module/module.prop").read_text().splitlines())
        self.version = self.props["version"]
        self.entry = dict(outputFile="app-release.apk", versionName=self.version[1:],
                          versionCode=int(self.props["versionCode"]))
        self.write_metadata()
        self.write_apk(self.asset.read_bytes())

    def run_script(self, *arguments, success=True):
        result = subprocess.run([sys.executable, str(self.script), *arguments], capture_output=True, text=True)
        self.assertEqual(success, result.returncode == 0, result.stderr)

    def write_metadata(self):
        metadata = dict(applicationId="net.ryuya_dev.galaxymemorydiet", variantName="release", elements=[self.entry])
        (self.release / "output-metadata.json").write_text(json.dumps(metadata))

    def write_apk(self, content):
        with zipfile.ZipFile(self.release / "app-release.apk", "w") as apk:
            if content is not None:
                apk.writestr(f"assets/module/{self.props['id']}.zip", content)

    def test_distribution(self):
        self.run_script()
        archive = self.dist / f"galaxy-memory-diet-{self.version}.zip"
        self.assertEqual(archive.read_bytes(), self.asset.read_bytes())
        with zipfile.ZipFile(archive) as module:
            self.assertIn("common.sh", module.namelist())
            self.assertIn("zram.sh", module.namelist())
            self.assertFalse(any(name.startswith("META-INF/") for name in module.namelist()))
        for line in (self.dist / "SHA256SUMS.txt").read_text().splitlines():
            digest, name = line.split("  ")
            self.assertEqual(digest, sha256((self.dist / name).read_bytes()).hexdigest())

    def test_rejects_wrong_metadata(self):
        for key, value in (("versionName", "0.0.1"), ("versionCode", 1), ("outputFile", "other.apk")):
            previous = self.entry[key]
            self.entry[key] = value
            self.write_metadata()
            self.run_script(success=False)
            self.entry[key] = previous
            self.assertFalse(self.dist.exists())

    def test_invalid_apk_does_not_replace_existing_distribution(self):
        self.run_script()
        previous = {path: path.read_bytes() for path in self.dist.iterdir()}
        for content in (None, b"old zip"):
            self.write_apk(content)
            self.run_script(success=False)
            self.assertEqual(previous, {path: path.read_bytes() for path in self.dist.iterdir()})

    def test_missing_release_fails(self):
        (self.release / "app-release.apk").unlink()
        self.run_script(success=False)
        self.assertFalse(self.dist.exists())


if __name__ == "__main__":
    unittest.main()
