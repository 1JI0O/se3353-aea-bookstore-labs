"""Download official Apache JMeter outside the deliverable; no hash verification by default."""
from pathlib import Path
import urllib.request
import zipfile

root = Path(__file__).resolve().parents[2] / '.work'
root.mkdir(exist_ok=True)
home = root / 'apache-jmeter-5.6.3'
if not (home / 'bin/jmeter.bat').exists():
    archive = root / 'apache-jmeter-5.6.3.zip'
    if not archive.exists():
        temporary = archive.with_suffix('.download')
        urllib.request.urlretrieve('https://archive.apache.org/dist/jmeter/binaries/apache-jmeter-5.6.3.zip', temporary)
        temporary.replace(archive)
    with zipfile.ZipFile(archive) as bundle:
        bundle.extractall(root)
print(home)
