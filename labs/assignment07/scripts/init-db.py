"""Initialize two NEW databases only. Refuse to overwrite existing tables."""
import os
import subprocess
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
env = os.environ.copy()
password = env.get('DB_PASSWORD')
if not password: raise SystemExit('Set DB_PASSWORD in the current shell before initializing the database.')
env['MYSQL_PWD'] = password
args = ['mysql', '-h', env.get('DB_HOST', '127.0.0.1'), '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'), '--default-character-set=utf8mb4']
for name in ['order', 'inventory']:
    db = 'bookstore_assignment7_' + name
    probe = subprocess.check_output(args + ['-N', '-e',
        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='%s'" % db], env=env)
    if int(probe.strip()): raise SystemExit(db + ' has tables: initialization refused.')
for name in ['order', 'inventory']:
    subprocess.run(args, input=(ROOT / 'database' / (name + '.sql')).read_bytes(), env=env, check=True)
print('Created bookstore_assignment7_order and bookstore_assignment7_inventory.')
