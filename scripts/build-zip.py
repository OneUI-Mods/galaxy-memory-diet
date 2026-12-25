#!/usr/bin/env python3
"""Galaxy Memory Diet の KernelSU モジュール ZIP・設定 APK・SHA256SUMS.txt を生成する。"""

from argparse import ArgumentParser
from hashlib import sha256
import json
from pathlib import Path
import shutil
from tempfile import TemporaryDirectory
import zipfile


def read_prop(prop_path: Path, key: str) -> str:
    """module.prop から指定キーの値を取得する。"""
    for line in prop_path.read_text(encoding="utf-8").splitlines():
        if line.startswith(f"{key}="):
            return line.split("=", 1)[1].strip()
    raise SystemExit(f"missing {key} in {prop_path}")


def package_module(mod_dir: Path, zip_path: Path) -> None:
    """配布用と APK 内蔵用で同じ内容・権限の ZIP を生成する。"""
    zip_path.parent.mkdir(parents=True, exist_ok=True)
    fixed_time = (2026, 12, 6, 0, 0, 0)

    def add_bytes(zf: zipfile.ZipFile, arcname: str, data: bytes, mode: int = 0o644) -> None:
        info = zipfile.ZipInfo(arcname, date_time=fixed_time)
        info.create_system = 3  # ビルド環境にかかわらず UNIX 権限を記録する
        info.compress_type = zipfile.ZIP_DEFLATED
        info.external_attr = (mode & 0xFFFF) << 16
        zf.writestr(info, data, compresslevel=9)

    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as zf:
        for path in sorted(mod_dir.rglob("*")):
            if not path.is_file():
                continue
            rel = path.relative_to(mod_dir).as_posix()
            mode = 0o755 if path.suffix == ".sh" else 0o644
            add_bytes(zf, rel, path.read_bytes(), mode)


def verify_apk(apk: Path, metadata_path: Path, prop: Path, archive: Path) -> None:
    """コピー元に対応する出力情報と、実際の APK 内蔵 ZIP を照合する。"""
    metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    entries = [entry for entry in metadata["elements"] if entry.get("outputFile") == apk.name]
    if (metadata.get("applicationId") != "net.ryuya_dev.galaxymemorydiet"
            or metadata.get("variantName") != "release" or len(entries) != 1):
        raise SystemExit("リリース APK の出力情報を特定できません")
    entry = entries[0]
    if (f"v{entry.get('versionName')}" != read_prop(prop, "version")
            or entry.get("versionCode") != int(read_prop(prop, "versionCode"))):
        raise SystemExit("APK のバージョンと module.prop が一致しません")

    asset = f"assets/module/{read_prop(prop, 'id')}.zip"
    with zipfile.ZipFile(apk) as package:
        if package.namelist().count(asset) != 1 or package.read(asset) != archive.read_bytes():
            raise SystemExit("APK 内蔵 ZIP と配布 ZIP が一致しません")


def publish_distribution(root: Path) -> None:
    """すべての検査を終えてから、検査済みのファイルを配布先に移す。"""
    release = root / "app/build/outputs/apk/release"
    apk = release / "app-release.apk"
    prop = root / "module/module.prop"
    version = read_prop(prop, "version")
    dist = root / "dist"
    with TemporaryDirectory(dir=root) as staging:
        directory = Path(staging)
        archive = directory / f"galaxy-memory-diet-{version}.zip"
        package_module(prop.parent, archive)
        staged_apk = directory / apk.name
        try:
            shutil.copy2(apk, staged_apk)
            verify_apk(staged_apk, release / "output-metadata.json", prop, archive)
        except (OSError, zipfile.BadZipFile, ValueError, KeyError) as error:
            raise SystemExit(f"リリース APK の検証に失敗しました: {error}") from error

        release_apk = staged_apk.rename(directory / f"galaxy-memory-diet-{version}-release.apk")
        checksums = directory / "SHA256SUMS.txt"
        lines = [f"{sha256(path.read_bytes()).hexdigest()}  {path.name}" for path in (archive, release_apk)]
        checksums.write_text("\n".join(lines) + "\n", encoding="utf-8")
        dist.mkdir(exist_ok=True)
        for path in (archive, release_apk, checksums):
            path.replace(dist / path.name)
        print("\n".join(lines))


def main() -> None:
    parser = ArgumentParser()
    parser.add_argument("--asset-output", type=Path, help="APK 内蔵用 ZIP のみを指定先に生成する")
    args = parser.parse_args()
    root = Path(__file__).resolve().parents[1]
    mod_dir = root / "module"
    if args.asset_output is not None:
        package_module(mod_dir, args.asset_output)
        return

    publish_distribution(root)


if __name__ == "__main__":
    main()
