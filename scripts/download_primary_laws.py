#!/usr/bin/env python3
"""Fetch the pinned official Verkhovna Rada primary-law archive for Android packaging."""
from hashlib import md5
from pathlib import Path
from urllib.request import Request, urlopen
import os
import sys

URL = "https://data.rada.gov.ua/ogd/zak/perv/text/texts.zip"
EXPECTED_MD5 = "a04bae5fe0d3ee2a793a9be3b48b4e84"
EXPECTED_SIZE = 47188415
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
TARGET = ASSETS / "primary-laws.zip"
CHECKSUM = ASSETS / "primary-laws.md5"

def digest(path: Path) -> str:
    h = md5()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()

def main() -> int:
    ASSETS.mkdir(parents=True, exist_ok=True)
    if TARGET.exists() and TARGET.stat().st_size == EXPECTED_SIZE and digest(TARGET) == EXPECTED_MD5:
        CHECKSUM.write_text(EXPECTED_MD5 + "\\n", encoding="ascii")
        print(f"Verified cached official corpus: {TARGET.stat().st_size} bytes")
        return 0

    temporary = TARGET.with_suffix(".zip.part")
    request = Request(URL, headers={"User-Agent": "UKRAINE-LAW-AI-build/1.0"})
    print("Downloading official primary-law archive from Verkhovna Rada open data…", flush=True)
    try:
        with urlopen(request, timeout=180) as response, temporary.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)
        actual_size = temporary.stat().st_size
        actual_md5 = digest(temporary)
        if actual_size != EXPECTED_SIZE or actual_md5 != EXPECTED_MD5:
            raise RuntimeError(
                f"Official dataset snapshot changed or download is incomplete: "
                f"size={actual_size}, md5={actual_md5}; expected "
                f"size={EXPECTED_SIZE}, md5={EXPECTED_MD5}. Update the pinned manifest "
                "only after reviewing the new official dataset."
            )
        os.replace(temporary, TARGET)
        CHECKSUM.write_text(EXPECTED_MD5 + "\\n", encoding="ascii")
        print(f"Verified and packaged official corpus: {actual_size} bytes")
        return 0
    except Exception as error:
        temporary.unlink(missing_ok=True)
        print(f"Primary-law corpus download failed: {error}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
