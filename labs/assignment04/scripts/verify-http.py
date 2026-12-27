"""Real HTTP verification and concurrent I/O smoke test; Python standard library only."""
import argparse
import base64
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
import hashlib
import hmac
import json
import os
from pathlib import Path
import time
from urllib.error import HTTPError
from urllib.request import Request, urlopen

ROOT = Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument('--base-url', default='http://127.0.0.1:8084')
parser.add_argument('--requests', type=int, default=100)
parser.add_argument('--concurrency', type=int, default=100)
args = parser.parse_args()
if args.requests <= 0 or args.concurrency <= 0:
    parser.error('requests and concurrency must be positive')

def call(path, token=None, method='GET', body=None, extra_headers=None):
    headers = {'Content-Type': 'application/json', **(extra_headers or {})}
    if token: headers['Authorization'] = 'Bearer ' + token
    request = Request(args.base_url.rstrip('/') + path, method=method, headers=headers,
                      data=json.dumps(body).encode('utf-8') if body is not None else None)
    started = time.perf_counter()
    try:
        response = urlopen(request, timeout=60)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read().decode('utf-8')
        safe_headers = {name: response.headers.get(name) for name in
                        ['Content-Type', 'X-Thread-Virtual', 'X-Thread-Name', 'WWW-Authenticate',
                         'Set-Cookie', 'Access-Control-Allow-Origin']}
        return {'status': response.status, 'headers': safe_headers,
                'body': json.loads(raw) if raw else None,
                'elapsedMs': round((time.perf_counter() - started) * 1000, 2)}

report = {'testedAt': datetime.now(timezone(timedelta(hours=8), 'Asia/Shanghai')).isoformat(),
          'baseUrl': args.base_url, 'cases': []}

def case(name, path, expected, **kwargs):
    result = call(path, **kwargs)
    result.update(name=name, path=path, expected=expected, passed=result['status'] == expected)
    # Login payloads contain bearer credentials, so do not persist them.
    if path.endswith('/login') and result['body'] and result['body'].get('success'):
        result['body'] = {'success': True, 'message': 'JWT issued; token deliberately omitted from evidence'}
    report['cases'].append(result)
    print(f"{'PASS' if result['passed'] else 'FAIL'} {name}: HTTP {result['status']} (expected {expected})")
    return result

login = call('/api/v1/users/login', method='POST', body={'username': 'demo', 'password': '123456'})
assert login['status'] == 200, 'Demo login failed'
token = login['body']['data']['accessToken']
assert login['headers']['Set-Cookie'] is None, 'Login unexpectedly created a session cookie'
case('missing-token', '/api/books/1', 401)
case('malformed-token', '/api/books/1', 401, token='not-a-jwt')
case('wrong-auth-scheme', '/api/books/1', 401, extra_headers={'Authorization': 'Basic abc'})
parts = token.split('.')
parts[2] = ('B' if parts[2].startswith('A') else 'A') + parts[2][1:]
case('tampered-signature', '/api/books/1', 401, token='.'.join(parts))
case('cookie-only', '/api/books/1', 401, extra_headers={'Cookie': 'JSESSIONID=fake'})
case('wrong-login-password', '/api/v1/users/login', 401, method='POST',
     body={'username': 'demo', 'password': 'wrong'})

secret = os.environ.get('JWT_SECRET')
secret_path = Path(os.environ.get('LOCALAPPDATA', str(Path.home()))) / 'BookstoreAssignment4/jwt-secret.txt'
if not secret and secret_path.is_file(): secret = secret_path.read_text(encoding='utf-8-sig').strip()
if secret:
    def signed_claims(issuer, expiry, include_expiry=True):
        def encode(value):
            return base64.urlsafe_b64encode(json.dumps(value, separators=(',', ':')).encode()).rstrip(b'=')
        claims = {'iss': issuer, 'sub': '1', 'username': 'demo', 'role': 'CUSTOMER', 'iat': int(time.time()) - 120}
        if include_expiry: claims['exp'] = expiry
        signing_input = encode({'alg': 'HS256', 'typ': 'JWT'}) + b'.' + encode(claims)
        signature = base64.urlsafe_b64encode(hmac.new(base64.b64decode(secret), signing_input, hashlib.sha256).digest()).rstrip(b'=')
        return (signing_input + b'.' + signature).decode()
    case('expired-token', '/api/books/1', 401, token=signed_claims('bookstore-assignment4', int(time.time()) - 60))
    case('wrong-issuer', '/api/books/1', 401, token=signed_claims('other-issuer', int(time.time()) + 60))
    case('missing-expiry', '/api/books/1', 401,
         token=signed_claims('bookstore-assignment4', int(time.time()) + 60, False))
else:
    report['notes'] = ['Expired/wrong-issuer/missing-expiry checks need JWT_SECRET; covered by Maven tests.']

case('valid-token-book', '/api/books/1', 200, token=token)
case('versioned-rest-route', '/api/v1/books/1', 200, token=token)
case('legacy-route', '/api/v1/book/1', 200, token=token)
case('book-not-found', '/api/books/999999', 404, token=token)
runtime = case('stateless-runtime', '/api/v1/runtime', 200, token=token)
assert runtime['body']['virtual'] is True and runtime['body']['sessionCreated'] is False
case('customer-admin-access', '/api/v1/admin/orders', 403, token=token)
case('customer-other-user', '/api/v1/users/2/orders', 403, token=token)
case('customer-own-orders', '/api/v1/users/1/orders', 200, token=token)
admin_login = call('/api/v1/users/login', method='POST', body={'username': 'admin', 'password': 'admin123'})
assert admin_login['status'] == 200
case('admin-authorized', '/api/v1/admin/orders', 200, token=admin_login['body']['data']['accessToken'])
case('cors-preflight', '/api/books/1', 200, method='OPTIONS', extra_headers={
    'Origin': 'http://localhost:5174', 'Access-Control-Request-Method': 'GET',
    'Access-Control-Request-Headers': 'Authorization,Content-Type'})

# Warm up then issue simultaneous blocking I/O requests; no platform-thread comparison is claimed.
call('/api/books/1', token)
started = time.perf_counter()
with ThreadPoolExecutor(max_workers=args.concurrency) as executor:
    responses = list(executor.map(lambda _: call('/api/books/1', token), range(args.requests)))
elapsed = time.perf_counter() - started
durations = sorted(r['elapsedMs'] for r in responses)
report['concurrency'] = {'requests': args.requests, 'clientConcurrency': args.concurrency,
    'success200': sum(r['status'] == 200 for r in responses),
    'virtualThreadResponses': sum(r['headers']['X-Thread-Virtual'] == 'true' for r in responses),
    'sessionCookies': sum(r['headers']['Set-Cookie'] is not None for r in responses),
    'distinctThreadNames': len({r['headers']['X-Thread-Name'] for r in responses}),
    'elapsedSeconds': round(elapsed, 3), 'requestsPerSecond': round(args.requests / elapsed, 2),
    'p50Ms': durations[len(durations)//2], 'p95Ms': durations[min(len(durations)-1, int(len(durations)*.95))]}
report['allPassed'] = (all(c['passed'] for c in report['cases'])
    and report['concurrency']['success200'] == args.requests
    and report['concurrency']['virtualThreadResponses'] == args.requests
    and report['concurrency']['sessionCookies'] == 0)
(ROOT / 'docs/http-verification.json').write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
print(json.dumps(report['concurrency'], ensure_ascii=False))
assert report['allPassed'], 'HTTP verification failed; inspect docs/http-verification.json'
print('PASS: all HTTP cases and concurrent virtual-thread requests.')
