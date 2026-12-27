"""Creates the MongoDB reviews collection (validator + indexes) and inserts the sample reviews.

Runs database/mongo/01-init-reviews.js with the mongosh shipped in the MongoDB container, so no
local mongosh is needed. The script rebuilds bookstore_assignment9.reviews only; stdlib only.

    python scripts/init-mongo.py            # refuses if reviews already contains data
    python scripts/init-mongo.py --reset    # rebuild reviews from the sample data
"""
import argparse
import os
import subprocess

CONTAINER = 'bookstore-assignment9-mongo'
DB = 'bookstore_assignment9'


def mongosh(*args):
    # MSYS_NO_PATHCONV stops Git Bash from rewriting /scripts/... into a Windows path.
    env = os.environ | {'MSYS_NO_PATHCONV': '1'}
    return subprocess.run(['docker', 'exec', CONTAINER, 'mongosh', '--quiet', *args],
                          env=env, capture_output=True, text=True, encoding='utf-8', check=True).stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--reset', action='store_true', help='drop reviews and reload the sample data')
    args = parser.parse_args()

    try:
        existing = int(mongosh(DB, '--eval', 'db.reviews.countDocuments()').strip() or 0)
    except subprocess.CalledProcessError as error:
        raise SystemExit(f'MongoDB container not reachable; run ./scripts/start-mongo.ps1 first.\n{error.stderr}')
    if existing and not args.reset:
        raise SystemExit(f'{DB}.reviews already has {existing} documents; pass --reset to rebuild it.')
    print(mongosh('/scripts/01-init-reviews.js'), end='')


if __name__ == '__main__':
    main()
