"""Initialize the isolated homework DB without dropping any existing tables; stdlib only."""
import os
from pathlib import Path
import subprocess

ROOT = Path(__file__).resolve().parents[1]
env = os.environ.copy()
password = env.get('DB_PASSWORD')
if not password:
    raise SystemExit('Set DB_PASSWORD in the current shell before initializing the database.')
env['MYSQL_PWD'] = password  # Avoid command-line passwords and accidental log disclosure.
args = ['mysql', '-h', env.get('DB_HOST', '127.0.0.1'), '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'), '--default-character-set=utf8mb4']
probe = subprocess.run(args + ['-N', '-e',
    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='bookstore_assignment5';"],
    env=env, capture_output=True, check=True)
if int(probe.stdout.strip()) != 0:
    raise SystemExit('bookstore_assignment5 already has tables. Initialization refused to preserve existing data.')
subprocess.run(args, input=(ROOT / 'database/bookstore.sql').read_bytes(), env=env, check=True)
subprocess.run(args, input=(ROOT / 'database/assignment3-demo-book.sql').read_bytes(), env=env, check=True)
print('Initialized bookstore_assignment5; original bookstore database untouched.')
