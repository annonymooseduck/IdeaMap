"""Restore pinned bundled renderer files and licenses from verified npm archives."""
from pathlib import Path
import base64, hashlib, io, json, tarfile, urllib.request
root=Path(__file__).resolve().parents[1]
out=root/'app/src/main/assets/mindmap/vendor'
out.mkdir(parents=True,exist_ok=True)
for entry in json.loads((root/'tools/markmap-vendor.json').read_text()):
    with urllib.request.urlopen(entry['url'],timeout=60) as response: blob=response.read()
    assert 'sha512-'+base64.b64encode(hashlib.sha512(blob).digest()).decode()==entry['integrity'], 'Archive integrity mismatch'
    with tarfile.open(fileobj=io.BytesIO(blob),mode='r:gz') as archive:
        data=archive.extractfile('package/'+entry['member']).read()
        assert hashlib.sha256(data).hexdigest()==entry['sha256'], 'Bundle checksum mismatch'
        (out/entry['asset']).write_bytes(data)
        license_name=next(n for n in archive.getnames() if n.lower() in ('package/license','package/license.txt','package/license.md'))
        (out/(entry['package']+'-LICENSE.txt')).write_bytes(archive.extractfile(license_name).read())
    print('Verified:',entry['package'],entry['version'])
