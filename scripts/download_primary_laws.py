#!/usr/bin/env python3
"""Fetch and verify the current reviewed Verkhovna Rada primary-law archive snapshot."""
from hashlib import md5
from pathlib import Path, PurePosixPath
from urllib.request import Request, urlopen
import os
import re
import sys
import zipfile

URL = "https://data.rada.gov.ua/ogd/zak/perv/text/texts.zip"
DATASET_PAGE = "https://data.rada.gov.ua/open/data/laws-texts/page?lang=uk"
EXPECTED_MD5 = "1a9ecfdfc9a7baecf520b7410fb97867"
EXPECTED_SIZE = 47190381
MIN_CURRENT_DOCUMENTS = 3000
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
TARGET = ASSETS / "primary-laws.zip"
CHECKSUM = ASSETS / "primary-laws.md5"
COUNT = ASSETS / "primary-laws-count.txt"

def digest(path: Path) -> str:
    h = md5()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()

def count_current_documents(path: Path) -> int:
    with zipfile.ZipFile(path) as archive:
        names = {
            PurePosixPath(item.filename).name
            for item in archive.infolist()
            if not item.is_dir()
            and re.fullmatch(r"d\d+\.htm", PurePosixPath(item.filename).name)
        }
    return len(names)

def main() -> int:
    ASSETS.mkdir(parents=True, exist_ok=True)
    if TARGET.exists() and TARGET.stat().st_size == EXPECTED_SIZE and digest(TARGET) == EXPECTED_MD5:
        current_documents = count_current_documents(TARGET)
        if current_documents >= MIN_CURRENT_DOCUMENTS:
            CHECKSUM.write_text(EXPECTED_MD5 + "\\n", encoding="ascii")
            COUNT.write_text(str(current_documents) + "\\n", encoding="ascii")
            print(f"Verified cached official corpus: {current_documents} current documents")
            return 0

    temporary = TARGET.with_suffix(".zip.part")
    request = Request(URL, headers={"User-Agent": "UKRAINE-LAW-AI-build/1.0"})
    print(f"Downloading official archive: {DATASET_PAGE}", flush=True)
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
                f"Official archive differs from the reviewed snapshot: "
                f"size={actual_size}, md5={actual_md5}; expected "
                f"size={EXPECTED_SIZE}, md5={EXPECTED_MD5}. Review the official dataset page "
                "before changing the pinned manifest."
            )

        current_documents = count_current_documents(temporary)
        if current_documents < MIN_CURRENT_DOCUMENTS:
            raise RuntimeError(
                f"Archive structure looks incomplete: only {current_documents} current HTML documents found."
            )

        os.replace(temporary, TARGET)
        CHECKSUM.write_text(EXPECTED_MD5 + "\n", encoding="ascii")
        COUNT.write_text(str(current_documents) + "\n", encoding="ascii")
        print(
            f"Verified archive: {actual_size} bytes, MD5 {actual_md5}, "
            f"{current_documents} current primary-law documents"
        )
        return 0
    except Exception as error:
        temporary.unlink(missing_ok=True)
        print(f"Primary-law corpus download failed: {error}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
