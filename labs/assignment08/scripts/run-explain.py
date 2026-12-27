"""Run database/explain-category-price.sql with the mysql client; save its raw output as evidence.

Output: docs/evidence/explain-output.txt (statements echoed with -v, tables with -t).
Fails if the key plan properties required by the assignment are missing.
"""
import os
import subprocess
from datetime import datetime, timezone, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'docs/evidence/explain-output.txt'

env = os.environ.copy()
password = env.get('DB_PASSWORD')
secret = ROOT.parent / 'passwd'
if not password and secret.exists(): password = secret.read_text(encoding='utf-8-sig').strip()
if not password: raise SystemExit('Set DB_PASSWORD (or assignment8/passwd outside deliverable).')
env['MYSQL_PWD'] = password
args = ['mysql', '-h', env.get('DB_HOST', '127.0.0.1'), '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'), '--default-character-set=utf8mb4', '-t', '-v']
result = subprocess.run(args, input=(ROOT / 'database/explain-category-price.sql').read_bytes(),
                        env=env, check=True, capture_output=True)
text = result.stdout.decode('utf-8').replace('\r\n', '\n')
version = subprocess.check_output(args[:-2] + ['-N', '-e', 'SELECT VERSION()'], env=env).decode().strip()
header = (f'-- executed at {datetime.now(timezone(timedelta(hours=8))).isoformat(timespec="seconds")}'
          f' on MySQL {version}\n\n')
OUT.parent.mkdir(parents=True, exist_ok=True)
OUT.write_text(header + text, encoding='utf-8')

for expected in ['| range | idx_books_category_price | idx_books_category_price | 263',
                 'Using index condition', 'Using where; Using index', '| ALL  |']:
    assert expected in text, 'missing in EXPLAIN output: ' + expected
assert 'Using filesort' not in text, 'ORDER BY price, id should be served by the index'
print(text)
print('Saved', OUT)
