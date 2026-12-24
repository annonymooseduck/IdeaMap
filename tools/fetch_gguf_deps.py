"""Fetch the pinned sources used by the optional GGUF benchmark build."""
import hashlib
import io
from pathlib import Path
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1] / "app/src/main/cpp/third_party"
ARCHIVES = (
    ("llama", "llama.cpp-64812a72bed8cc8b4c7430771c0d69cac7f813ad",
     "https://codeload.github.com/ggml-org/llama.cpp/zip/64812a72bed8cc8b4c7430771c0d69cac7f813ad",
     "ca42ebe9d79a8d292910b855e5158cf7e0415073647051c400220ef5a507c71a"),
    ("opencl", "OpenCL-Headers-2024.10.24",
     "https://codeload.github.com/KhronosGroup/OpenCL-Headers/zip/refs/tags/v2024.10.24",
     "d6a6462588b913cbcd91e4ddc5cd85c53dcf59099e9a2962624fcf345896ea9b"),
)

for folder, name, url, digest in ARCHIVES:
    destination = ROOT / folder
    if (destination / name).is_dir():
        print(f"Already present: {destination / name}")
        continue
    with urllib.request.urlopen(url, timeout=120) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != digest:
        raise RuntimeError(f"Checksum mismatch for {folder}")
    destination.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(data)) as archive:
        for entry in archive.infolist():
            target = (destination / entry.filename).resolve()
            if not target.is_relative_to(destination.resolve()):
                raise RuntimeError("Unexpected archive path")
        archive.extractall(destination)
    print(f"Extracted {destination / name}")
