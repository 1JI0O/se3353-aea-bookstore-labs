"""Temporarily stop only this project's Redis; always restart it in finally."""
import importlib.util
import json
from pathlib import Path
import subprocess
import time

root = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location('verification', root / 'scripts/verify-cache.py')
api = importlib.util.module_from_spec(spec)
spec.loader.exec_module(api)
token = api.ok('/api/v1/users/login', body={'username': 'admin', 'password': 'admin123'})['data']['accessToken']
before = api.ok('/api/admin/governance', token)['cache']['loads']
try:
    subprocess.run(['docker', 'compose', 'stop', 'redis'], cwd=root, check=True)
    result = api.call('/api/v1/books/1', token)
    after = api.ok('/api/admin/governance', token)['cache']['loads']
    assert result['status'] == 503, result
    assert after == before, (before, after)
finally:
    subprocess.run(['docker', 'compose', 'start', 'redis'], cwd=root, check=True)
for _ in range(20):
    try:
        if api.redis('PING') == 'PONG': break
    except subprocess.CalledProcessError: pass
    time.sleep(.25)
time.sleep(1.2)
api.ok('/api/v1/books/1', token)
evidence = {'check': 'Redis outage fails closed without new DB loads, then recovers', 'passed': True,
    'loadsBefore': before, 'loadsDuringOutage': after, 'outageResponse': result, 'recoveredStatus': 200}
(root / 'docs/evidence/redis-outage.json').write_text(json.dumps(evidence, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(evidence, ensure_ascii=False, indent=2))
