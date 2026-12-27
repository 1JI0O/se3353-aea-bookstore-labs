"""Real HTTP/Redis/MySQL verification. Only temporary fixture books are modified."""
import concurrent.futures
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone, timedelta

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / 'docs/evidence'
BASE = os.environ.get('API_BASE_URL', 'http://127.0.0.1:8098')
records = []


def call(path, token=None, body=None, method=None):
    headers = {'Content-Type': 'application/json'}
    if token: headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(BASE + path, headers=headers, method=method,
        data=None if body is None else json.dumps(body).encode('utf-8'))
    started = time.monotonic()
    try: response = urllib.request.urlopen(request, timeout=20)
    except urllib.error.HTTPError as error: response = error
    raw = response.read().decode('utf-8')
    return {'status': response.status, 'body': json.loads(raw) if raw else None,
        'retryAfter': response.headers.get('Retry-After'),
        'limit': response.headers.get('X-RateLimit-Limit'), 'elapsedMs': round((time.monotonic() - started) * 1000)}


def ok(path, token=None, body=None, method=None, status=200):
    result = call(path, token, body, method)
    assert result['status'] == status, result
    return result['body']


def redis(*args):
    return subprocess.check_output(['docker', 'compose', 'exec', '-T', 'redis', 'redis-cli', '--raw', *map(str, args)],
        cwd=ROOT).decode('utf-8').strip()


def record(name, **details):
    item = {'check': name, 'passed': True, **details}
    records.append(item)
    print(json.dumps(item, ensure_ascii=False), flush=True)


def main():
    demo = ok('/api/v1/users/login', body={'username': 'demo', 'password': '123456'})['data']['accessToken']
    admin = ok('/api/v1/users/login', body={'username': 'admin', 'password': 'admin123'})['data']['accessToken']
    def stats(): return ok('/api/admin/governance', admin)['cache']
    original = {'title': '【作业8缓存验证临时书】', 'author': 'assignment8-cache-verification', 'price': 10, 'stock': 20}
    book = ok('/api/v1/admin/books', admin, original)
    book_id = book['id']
    key = 'a8:book:{' + str(book_id) + '}'
    missing_id = 9_100_000_000 + book_id
    missing_key = 'a8:book:{' + str(missing_id) + '}'
    try:
        initial = stats()
        for _ in range(3):
            ok(f'/api/v1/books/{book_id}', demo)
            time.sleep(.3)
        after = stats()
        assert after['loads'] - initial['loads'] == 1
        assert after['hits'] - initial['hits'] == 2
        ttl = int(redis('TTL', key))
        assert 0 < ttl <= 80
        record('Cache-Aside: three reads, one authoritative RPC/DB load', before=initial, after=after, redisTTL=ttl, redisValue=json.loads(redis('GET', key)))

        initial = stats()
        for _ in range(3):
            ok(f'/api/v1/books/{missing_id}', demo, status=404)
            time.sleep(.3)
        after = stats()
        assert after['loads'] - initial['loads'] == 1 and after['nullHits'] - initial['nullHits'] == 2
        assert redis('GET', missing_key) == 'null'
        record('Negative caching: repeated nonexistent ID returns 404 with one load', before=initial, after=after, redisTTL=int(redis('TTL', missing_key)))

        ok(f'/api/v1/admin/books/{book_id}', admin, {**original, 'title': '【更新后】', 'stock': 17}, 'PUT')
        assert redis('EXISTS', key) == '0'
        time.sleep(.3)
        refreshed = ok(f'/api/v1/books/{book_id}', demo)
        assert refreshed['title'] == '【更新后】' and refreshed['stock'] == 17
        record('Database write invalidates cache; next read rebuilds with new title/stock')

        rule = ok('/api/admin/governance', admin)
        assert rule['rules'][0]['count'] == 5 and rule['rules'][0]['grade'] == 1
        ok('/api/admin/governance', demo, status=403)
        ok(f'/api/v1/books/{book_id}', status=401)
        time.sleep(1.2)
        paths = ['/api/v1/books/', '/api/books/', '/api/v1/book/', '/api/book/']
        with concurrent.futures.ThreadPoolExecutor(max_workers=20) as pool:
            futures = [pool.submit(call, paths[i % 4] + str(book_id), demo) for i in range(20)]
            burst = [future.result() for future in futures]
        passed = sum(row['status'] == 200 for row in burst)
        blocked = sum(row['status'] == 429 for row in burst)
        assert passed > 0 and blocked > 0 and passed + blocked == 20, burst
        sample = next(row for row in burst if row['status'] == 429)
        assert sample['retryAfter'] == '1' and sample['body']['code'] == 'RATE_LIMITED'
        record('Sentinel: 20 concurrent requests across four aliases share one rule', http200=passed, http429=blocked, sample429=sample, rules=rule['rules'])
        ok('/api/v1/books', demo)
        time.sleep(1.3)
        ok(f'/api/v1/books/{book_id}', demo)
        record('List endpoint unaffected; detail request recovers after the rate window')

        ok(f'/api/v1/admin/books/{book_id}', admin, method='DELETE')
        assert redis('EXISTS', key) == '0'
        ok(f'/api/v1/books/{book_id}', demo, status=404)
        record('Delete invalidates cached book; subsequent detail returns 404')
    finally:
        # No orders reference these temporary books, so normal admin deletion is sufficient.
        result = call(f'/api/v1/admin/books/{book_id}', admin, method='DELETE')
        assert result['status'] in (200, 400), result
        redis('DEL', key, key + ':lock', missing_key, missing_key + ':lock')


if __name__ == '__main__':
    OUT.mkdir(parents=True, exist_ok=True)
    main()
    payload = {'executedAt': datetime.now(timezone(timedelta(hours=8))).isoformat(), 'baseUrl': BASE, 'checks': records}
    (OUT / 'cache-verification.json').write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding='utf-8')
    print('ALL CACHE AND SENTINEL CHECKS PASSED')
