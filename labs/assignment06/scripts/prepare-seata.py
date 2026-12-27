"""Fetch Apache Seata outside the deliverable. No third-party binaries enter the ZIP."""
from pathlib import Path
import tarfile
import urllib.request

root = Path(__file__).resolve().parents[2] / '.work'
root.mkdir(exist_ok=True)
server = root / 'seata-server'
if not (server / 'target/seata-server.jar').exists():
    archive = root / 'seata.tar.gz'
    if not archive.exists():
        url = 'https://archive.apache.org/dist/incubator/seata/2.2.0/apache-seata-2.2.0-incubating-bin.tar.gz'
        print('Downloading official Seata 2.2.0 (~180 MB)...', flush=True)
        temporary = archive.with_suffix('.download')
        urllib.request.urlretrieve(url, temporary)
        temporary.replace(archive)
    with tarfile.open(archive) as bundle:
        bundle.extractall(root, filter='data')
print(server)
