#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
# Pinned API/native pair; never load an arbitrary version from the host.
python3 - <<'PY'
import hashlib, pathlib, urllib.request, os
root = pathlib.Path('libs'); root.mkdir(exist_ok=True)
version = '2.1.0-39'
artifacts = {
 'libtorrent4j': 'f3cc58c318c7bcb680c9e20fd69695dd149602f33ccd953f932790dc771a4e35',
 'libtorrent4j-linux': '4b68d9fcc4e7a7599daec660e87382ea4edb958e19ddda791ca8e7d6c119e835'}
for name, checksum in artifacts.items():
    target = root / (name + '-' + version + '.jar')
    if target.exists() and hashlib.sha256(target.read_bytes()).hexdigest() == checksum: continue
    url = 'https://repo.maven.apache.org/maven2/org/libtorrent4j/{0}/{1}/{0}-{1}.jar'.format(name, version)
    print('Download', url, flush=True)
    with urllib.request.urlopen(url, timeout=90) as response: data = response.read(32 * 1024 * 1024)
    if hashlib.sha256(data).hexdigest() != checksum: raise SystemExit('Torrent dependency checksum mismatch: ' + name)
    temporary = target.with_suffix('.tmp')
    temporary.write_bytes(data); os.replace(str(temporary), str(target))
PY
