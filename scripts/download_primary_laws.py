#!/usr/bin/env python3
"""Fetch the latest official Verkhovna Rada primary-law archive and verify it against its dataset page."""
from hashlib import md5
from html.parser import HTMLParser
from pathlib import Path, PurePosixPath
from urllib.request import Request, urlopen
import os
import re
import sys
import zipfile

URL = "https://data.rada.gov.ua/ogd/zak/perv/text/texts.zip"
DATASET_PAGE = "https://data.rada.gov.ua/open/data/laws-texts/page?lang=uk"
MIN_CURRENT_DOCUMENTS = 3000
ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app" / "src" / "main" / "assets"
TARGET = ASSETS / "primary-laws.zip"
CHECKSUM = ASSETS / "primary-laws.md5"
COUNT = ASSETS / "primary-laws-count.txt"

class VisibleText(HTMLParser):
    def __init__(self):
        super().__init__()
        self.parts = []

    def handle_data(self, data):
        value = data.strip()
        if value:
            self.parts.append(value)

def official_snapshot():
    request = Request(DATASET_PAGE, headers={"User-Agent": "UKRAINE-LAW-AI-build/1.0"})
    with urlopen(request, timeout=60) as response:
        html = response.read().decode("utf-8", errors="replace")
    parser = VisibleText()
    parser.feed(html)
    page_text = " ".join(parser.parts)
    size_match = re.search(
        r"Розмір файлу\s+htm\s*\+\s*zip\s*:\s*([\d\s]+?)\s*байт",
        page_text,
        re.IGNORECASE,
    )
    md5_match = re.search(
        r"Контрольна сума\s*\(MD5\)\s+htm\s*\+\s*zip\s*:\s*([a-f0-9]{32})",
        page_text,
        re.IGNORECASE,
    )
    if not size_match or not md5_match:
        raise RuntimeError("Could not read archive size and MD5 from the official dataset page.")
    return int(re.sub(r"\s+", "", size_match.group(1))), md5_match.group(1).lower()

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
        constitution_name = next((name for name in names if name == "d12934.htm"), None)
        if constitution_name is None:
            raise RuntimeError("The current official archive does not contain the Constitution of Ukraine.")
        constitution_path = next(
            item.filename for item in archive.infolist()
            if not item.is_dir() and PurePosixPath(item.filename).name == constitution_name
        )
        constitution_text = archive.read(constitution_path).decode("utf-8", errors="replace").casefold()
        if "конституція україни" not in constitution_text or "стаття 1." not in constitution_text:
            raise RuntimeError("The bundled Constitution file is incomplete or does not match the expected official text.")
    return len(names)

def write_manifests(checksum: str, current_documents: int) -> None:
    CHECKSUM.write_text(checksum + "\n", encoding="ascii")
    COUNT.write_text(str(current_documents) + "\n", encoding="ascii")

def main() -> int:
    ASSETS.mkdir(parents=True, exist_ok=True)
    temporary = TARGET.with_suffix(".zip.part")
    try:
        expected_size, expected_md5 = official_snapshot()
        print(
            f"Official dataset snapshot: {expected_size} bytes, MD5 {expected_md5}",
            flush=True,
        )

        if TARGET.exists() and TARGET.stat().st_size == expected_size and digest(TARGET) == expected_md5:
            current_documents = count_current_documents(TARGET)
            if current_documents >= MIN_CURRENT_DOCUMENTS:
                write_manifests(expected_md5, current_documents)
                print(f"Verified cached official corpus: {current_documents} current documents")
                return 0

        request = Request(URL, headers={"User-Agent": "UKRAINE-LAW-AI-build/1.0"})
        print("Downloading latest official primary-law archive…", flush=True)
        with urlopen(request, timeout=180) as response, temporary.open("wb") as output:
            while True:
                chunk = response.read(1024 * 1024)
                if not chunk:
                    break
                output.write(chunk)

        actual_size = temporary.stat().st_size
        actual_md5 = digest(temporary)
        if actual_size != expected_size or actual_md5 != expected_md5:
            raise RuntimeError(
                f"Downloaded archive does not match official metadata: "
                f"size={actual_size}/{expected_size}, md5={actual_md5}/{expected_md5}."
            )

        current_documents = count_current_documents(temporary)
        if current_documents < MIN_CURRENT_DOCUMENTS:
            raise RuntimeError(
                f"Archive structure looks incomplete: only {current_documents} current HTML documents found."
            )

        os.replace(temporary, TARGET)
        write_manifests(expected_md5, current_documents)
        print(
            f"Verified latest archive: {actual_size} bytes, MD5 {actual_md5}, "
            f"{current_documents} current primary-law documents"
        )
        return 0
    except Exception as error:
        temporary.unlink(missing_ok=True)
        print(f"Primary-law corpus download failed: {error}", file=sys.stderr)
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
