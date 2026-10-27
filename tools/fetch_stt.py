"""Fetch pinned build-time STT files. No recording or transcript is read or uploaded."""
from pathlib import Path
from concurrent.futures import ThreadPoolExecutor
import hashlib
import json
import time
import urllib.request

root = Path(__file__).resolve().parents[1]
manifest = json.loads((root/'tools/stt-dependencies.json').read_text(encoding='utf-8'))
def digest(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()
def fetch(entry):
    path = root/entry['path']
    assert path.resolve().is_relative_to(root)
    if path.is_file() and digest(path) == entry['sha256']:
        print('Verified:', entry['path'], flush=True)
        return
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_name(path.name+'.part')
    for attempt in range(3):
        try:
            request = urllib.request.Request(entry['url'], headers={'User-Agent':'IdeaMap-build/0.2'})
            with urllib.request.urlopen(request, timeout=90) as response, partial.open('wb') as out:
                while chunk := response.read(1024*1024): out.write(chunk)
            if digest(partial) != entry['sha256']:
                raise ValueError('Checksum mismatch: '+entry['path'])
            partial.replace(path)
            print('Downloaded and verified:', entry['path'], flush=True)
            return
        except Exception:
            partial.unlink(missing_ok=True)
            if attempt == 2: raise
            time.sleep(2 ** attempt)
with ThreadPoolExecutor(max_workers=2) as pool:
    list(pool.map(fetch, [entry for entry in manifest['files'] if entry['path'].endswith('.aar')]))
print('Offline STT dependencies ready.')
