import argparse
import hashlib
import re
from pathlib import Path


def pin_assets(assets: Path) -> None:
    tool_dir = Path(__file__).resolve().parent
    checksum_file = tool_dir / "assets.sha256"
    patch_file = tool_dir / "lumen-ai.patch"
    patch = patch_file.read_text(encoding="utf-8")
    checksums = []

    for entry in checksum_file.read_text(encoding="utf-8").splitlines():
        expected, relative = entry.split("  ", 1)
        file = assets / relative
        with file.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        if file.parent.name == "SM8975":
            size = file.stat().st_size
            if size <= 0:
                raise ValueError(f"Empty compiled model {file}")
            prefix = f'+            "{file.stem}" to ('
            pattern = rf'^{re.escape(prefix)}[0-9_]+L to "[a-f0-9]{{64}}"\),$'
            replacement = f'{prefix}{size:_}L to "{digest}"),'
            patch, count = re.subn(pattern, replacement, patch, flags=re.MULTILINE)
            if count != 1:
                raise ValueError(f"Expected one catalog entry for {file.name}")
        elif digest != expected:
            raise ValueError(f"CPU reference checksum mismatch for {file}")
        checksums.append(f"{digest}  {relative}")

    patch_file.write_text(patch, encoding="utf-8", newline="\n")
    checksum_file.write_text("\n".join(checksums) + "\n", encoding="utf-8", newline="\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Pin a newly compiled SM8975 bundle for the debug APK")
    parser.add_argument("assets", type=Path, help="directory containing lumen-npu")
    pin_assets(parser.parse_args().assets)
