"""Initialize the two assignment8 databases: DDL, demo rows, then 100,000 mock books.

Refuses to touch databases that already contain tables unless --reset is given; --reset drops
ONLY bookstore_assignment8_order / bookstore_assignment8_inventory (other assignments are untouched).
"""
import os
import subprocess
import sys
import time
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DATABASES = ['bookstore_assignment8_order', 'bookstore_assignment8_inventory']
SCRIPTS = ['schema.sql', 'seed-demo.sql', 'seed-books-100k.sql']

env = os.environ.copy()
password = env.get('DB_PASSWORD')
if not password: raise SystemExit('Set DB_PASSWORD in the current shell before initializing the database.')
env['MYSQL_PWD'] = password
args = ['mysql', '-h', env.get('DB_HOST', '127.0.0.1'), '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'), '--default-character-set=utf8mb4']

if '--reset' in sys.argv:
    subprocess.run(args + ['-e', ''.join(f'DROP DATABASE IF EXISTS {db};' for db in DATABASES)], env=env, check=True)
    print('Dropped ' + ', '.join(DATABASES))
for db in DATABASES:
    probe = subprocess.check_output(args + ['-N', '-e',
        "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='%s'" % db], env=env)
    if int(probe.strip()): raise SystemExit(db + ' has tables: initialization refused (use --reset to recreate).')
for name in SCRIPTS:
    started = time.monotonic()
    result = subprocess.run(args + ['-t'], input=(ROOT / 'database' / name).read_bytes(), env=env,
                            check=True, capture_output=True)
    print(f'{name}: OK in {time.monotonic() - started:.1f}s')
    if result.stdout: print(result.stdout.decode('utf-8').strip())
print('Created ' + ' and '.join(DATABASES) + '.')
