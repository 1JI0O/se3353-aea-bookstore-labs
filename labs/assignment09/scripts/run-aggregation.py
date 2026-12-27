"""Runs the aggregation pipeline and the check script in mongosh and saves the output as evidence.

    python scripts/run-aggregation.py              # bookId 4 《三体》
    python scripts/run-aggregation.py --book-id 1

Writes docs/evidence/:
  aggregation-output.txt    02-aggregate-book-stats.js: pipeline + result
  pipeline-checks.txt       03-pipeline-checks.js: per-review rows, $size cross-check, naive version,
                            explain(), all books, validator rejections
  reviews-export.json       every document of the collection, canonical Extended JSON (BSON types visible)
and checks that the $unwind pipeline agrees with the $size cross-check. stdlib only.
"""
import argparse
import os
import re
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / 'docs/evidence'
CONTAINER = 'bookstore-assignment9-mongo'
DB = 'bookstore_assignment9'


def mongosh(*args):
    env = os.environ | {'MSYS_NO_PATHCONV': '1'}
    result = subprocess.run(['docker', 'exec', CONTAINER, 'mongosh', '--quiet', *args],
                            env=env, capture_output=True, text=True, encoding='utf-8')
    if result.returncode != 0:
        raise SystemExit(f'mongosh failed ({result.returncode}):\n{result.stdout}{result.stderr}')
    return result.stdout


def numbers(text, field):
    return [float(value) for value in re.findall(rf'{field}: (?:Long\(\')?([\d.]+)', text)]


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--book-id', type=int, default=4)
    args = parser.parse_args()
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    book = f'var bookId = {args.book_id}'

    aggregation = mongosh('--eval', book, '/scripts/02-aggregate-book-stats.js')
    checks = mongosh('--eval', book, '/scripts/03-pipeline-checks.js')
    export = mongosh(DB, '--eval',
                     "print(EJSON.stringify(db.reviews.find().sort({ bookId: 1, createdAt: 1 }).toArray(),"
                     " null, 2, { relaxed: false }))")

    (EVIDENCE / 'aggregation-output.txt').write_text(aggregation, encoding='utf-8')
    (EVIDENCE / 'pipeline-checks.txt').write_text(checks, encoding='utf-8')
    (EVIDENCE / 'reviews-export.json').write_text(export, encoding='utf-8')
    print(aggregation)

    # The $unwind pipeline (02) and the $size cross-check (section 2 of 03) must agree.
    cross_check = checks.split('===== 2.')[1].split('===== 3.')[0]
    for field in ('reviewCount', 'averageRating', 'totalReplies'):
        unwind, size = numbers(aggregation, field), numbers(cross_check, field)
        if unwind != size:
            raise SystemExit(f'{field}: $unwind pipeline {unwind} != $size cross-check {size}')
    if 'IXSCAN' not in checks:
        raise SystemExit('explain(): $match did not use an index')
    rejected = checks.count('被拒绝')
    if rejected != 3:
        raise SystemExit(f'expected 3 documents rejected by the validator, got {rejected}')
    print(f'OK: $unwind pipeline == $size cross-check, $match uses IXSCAN, validator rejected {rejected} bad documents.')
    print(f'Saved to {EVIDENCE.relative_to(ROOT)}: aggregation-output.txt, pipeline-checks.txt, reviews-export.json')


if __name__ == '__main__':
    main()
