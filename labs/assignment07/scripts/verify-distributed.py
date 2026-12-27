"""Real HTTP + Kafka + Seata + two MySQL DBs. Run with DB_PASSWORD, and backend DEMO_FAILURE_ENABLED=true.
Only Python stdlib + mysql CLI. Temporary fixture books (author FIXTURE_AUTHOR) and the orders placed on them
are deleted when the run ends, so the catalog and pre-existing orders are left as they were.
"""
import concurrent.futures
import json
import os
from pathlib import Path
import subprocess
import time
import urllib.error
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
BASE = os.environ.get('API_BASE_URL', 'http://127.0.0.1:8088')
DB_ORDER = 'bookstore_assignment7_order'
DB_STOCK = 'bookstore_assignment7_inventory'
OUT = ROOT / 'docs/evidence'
OUT.mkdir(parents=True, exist_ok=True)
FIXTURE_AUTHOR = '作业7验证脚本（临时数据）'
records, lines, db_states, queue_ids = [], [], [], []


def log(text):
    print(text, flush=True)
    lines.append(text)


def api(path, payload=None, token=None, expected=200, method=None):
    headers = {'Content-Type': 'application/json'}
    if token: headers['Authorization'] = 'Bearer ' + token
    request = urllib.request.Request(BASE + path, headers=headers, method=method,
        data=None if payload is None else json.dumps(payload).encode())
    try: response = urllib.request.urlopen(request, timeout=30)
    except urllib.error.HTTPError as error: response = error
    raw = response.read().decode('utf-8')
    assert response.status == expected, (path, response.status, raw)
    return json.loads(raw) if raw else None


def sql(query, table=False):
    env = os.environ.copy()
    password = env.get('DB_PASSWORD')
    secret = ROOT.parent / 'passwd'
    if not password and secret.exists(): password = secret.read_text(encoding='utf-8-sig').strip()
    if not password: raise RuntimeError('Set DB_PASSWORD')
    env['MYSQL_PWD'] = password
    result = subprocess.check_output(['mysql', '-h', env.get('DB_HOST', '127.0.0.1'),
        '-P', env.get('DB_PORT', '3306'), '-u', env.get('DB_USERNAME', 'root'),
        '--default-character-set=utf8mb4', *(['-t'] if table else ['-N', '-B']), '-e', query], env=env)
    return result.decode('utf-8').replace('\r\n', '\n').strip()


def snapshot(book_id):
    values = sql(f'SELECT (SELECT stock FROM {DB_STOCK}.books WHERE id={int(book_id)}),'
        f'(SELECT COUNT(*) FROM {DB_ORDER}.order_items WHERE book_id={int(book_id)}),'
        f'(SELECT COUNT(*) FROM {DB_STOCK}.undo_log);').split('\t')
    return dict(zip(['stock', 'orderItems', 'inventoryUndoRows'], map(int, values)))


def record_db_state(label, book_id):
    """Raw mysql client output, from a connection independent of both services."""
    query = (f'SELECT NOW(3) AS queried_at, b.id AS book_id, b.title, b.stock,\n'
        f'  (SELECT COUNT(*) FROM {DB_ORDER}.order_items i WHERE i.book_id = b.id) AS order_items\n'
        f'  FROM {DB_STOCK}.books b WHERE b.id = {int(book_id)};\n'
        f'SELECT COUNT(*) AS undo_rows, GROUP_CONCAT(xid) AS xids FROM {DB_STOCK}.undo_log;')
    db_states.append(f'-- {label}\nmysql> {query}\n{sql(query, table=True)}\n')


def wait_ticket(queue_id, token):
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        ticket = api('/api/orders/' + queue_id, token=token)['data']
        if ticket['status'] in ['SUCCEEDED', 'FAILED']: return ticket
        time.sleep(.15)
    raise AssertionError('Ticket timeout: ' + queue_id)


def new_book(admin, name, stock=10):
    # No ISBN: these are temporary test records, not real publications.
    return api('/api/v1/admin/books', {'title': name, 'author': FIXTURE_AUTHOR,
        'price': 20, 'stock': stock, 'category': '测试数据'}, admin)['id']


def remove_fixtures(admin):
    """Delete fixture books plus the orders, queue tickets and cart rows that reference them."""
    book_ids = sql(f"SELECT id FROM {DB_STOCK}.books WHERE author = '{FIXTURE_AUTHOR}'").split()
    if not book_ids: return
    books = ','.join(book_ids)
    order_ids = sql(f'SELECT DISTINCT order_id FROM {DB_ORDER}.order_items WHERE book_id IN ({books})').split()
    conditions = []
    if queue_ids: conditions.append('id IN (' + ','.join(f"'{q}'" for q in queue_ids) + ')')
    if order_ids: conditions.append('order_id IN (' + ','.join(order_ids) + ')')
    if conditions: sql(f'DELETE FROM {DB_ORDER}.order_tickets WHERE ' + ' OR '.join(conditions))
    if order_ids: sql(f'DELETE FROM {DB_ORDER}.orders WHERE id IN ({",".join(order_ids)})')
    sql(f'DELETE FROM {DB_ORDER}.cart_items WHERE book_id IN ({books})')
    for book_id in book_ids:
        api(f'/api/v1/admin/books/{book_id}', token=admin, method='DELETE')
    log(f'Cleanup: removed fixture books [{books}] and {len(order_ids)} orders placed on them')


def scenario(name, book_id, payload, token, expected, delta, observe=False, evidence=False):
    before = snapshot(book_id)
    # Warm the display cache before stock changes; the global completion hook must evict it.
    displayed_before = api(f'/api/v1/books/{book_id}', token=token)
    assert displayed_before['stock'] == before['stock']
    if evidence: record_db_state(name + '：执行前', book_id)
    started = time.monotonic()
    ticket = api('/api/orders', payload, token, 202)['data']
    queue_ids.append(ticket['queueId'])
    accepted_ms = round((time.monotonic() - started) * 1000)
    observed = None
    if observe:
        deadline = time.monotonic() + 30
        while time.monotonic() < deadline:
            state = snapshot(book_id)
            if state['stock'] < before['stock']:
                observed = state
                if evidence: record_db_state(name + '：库存分支已本地提交，订单库尚未提交', book_id)
                break
            time.sleep(.08)
        assert observed is not None, 'Did not observe the locally committed inventory branch'
        assert observed['inventoryUndoRows'] > 0, 'AT undo log must exist before rollback'
    result = wait_ticket(ticket['queueId'], token)
    after = snapshot(book_id)
    displayed_after = api(f'/api/v1/books/{book_id}', token=token)
    assert displayed_after['stock'] == after['stock'], ('stale cache after global completion', displayed_after, after)
    if evidence: record_db_state(name + '：最终状态', book_id)
    assert result['status'] == expected, result
    assert after['stock'] == before['stock'] + delta, (before, after)
    assert after['orderItems'] == before['orderItems'] + (1 if expected == 'SUCCEEDED' else 0)
    record = dict(name=name, bookId=book_id, queueId=ticket['queueId'], acceptedMs=accepted_ms,
        before=before, during=observed, after=after, result=result)
    records.append(record)
    log(json.dumps(record, ensure_ascii=False))
    return result


def main(token, admin):
    log('Real integration verification: ' + time.strftime('%Y-%m-%d %H:%M:%S'))
    log('Inventory schema: ' + DB_STOCK + '; Order schema: ' + DB_ORDER)
    book = new_book(admin, '【测试】正常与回滚')
    good = scenario('正常下单', book, {'bookId': book, 'quantity': 2}, token, 'SUCCEEDED', -2, evidence=True)
    scenario('订单入库 RuntimeException 自动回滚', book,
        {'bookId': book, 'quantity': 3, 'simulateOrderFailure': True}, token, 'FAILED', 0,
        observe=True, evidence=True)
    scenario('库存不足', book, {'bookId': book, 'quantity': 999}, token, 'FAILED', 0)
    # Late SSE subscription must immediately replay the final state (assignment5 behavior).
    request = urllib.request.Request(BASE + '/api/orders/' + records[1]['queueId'] + '/stream',
        headers={'Authorization': 'Bearer ' + token, 'Accept': 'text/event-stream'})
    with urllib.request.urlopen(request, timeout=10) as response: stream = response.read().decode()
    assert 'event:failed' in stream and 'FAILED' in stream, stream
    (OUT / 'failure-sse.txt').write_text(stream, encoding='utf-8')
    log('PASS late SSE subscription receives the failed result')
    # Ownership/authentication and invalid quantities.
    api('/api/orders', {'bookId': book, 'quantity': 1}, expected=401)
    api('/api/orders', {'bookId': book, 'quantity': 0}, token, 400)
    api('/api/orders/' + records[0]['queueId'], token=admin, expected=404)
    log('PASS authentication, ownership and quantity validation')
    # Cancellation must also restore remote stock exactly once.
    api(f'/api/v1/users/1/orders/{good["orderId"]}/cancel', {}, token)
    assert snapshot(book)['stock'] == 10
    api(f'/api/v1/users/1/orders/{good["orderId"]}/cancel', {}, token, 400)
    assert snapshot(book)['stock'] == 10
    log('PASS cancellation restores remote stock once')
    # Cart failure keeps selected rows; success deletes them with the order transaction.
    cart_book = new_book(admin, '【测试】购物车结算')
    cart = api('/api/v1/users/1/cart/items', {'bookId': cart_book, 'quantity': 2}, token)
    item_id = next(item['id'] for item in cart['items'] if item['bookId'] == cart_book)
    scenario('购物车异常回滚', cart_book, {'cartItemIds': [item_id], 'simulateOrderFailure': True},
        token, 'FAILED', 0, observe=True)
    cart = api('/api/v1/users/1/cart', token=token)
    assert any(item['id'] == item_id for item in cart['items'])
    scenario('购物车正常结算', cart_book, {'cartItemIds': [item_id]}, token, 'SUCCEEDED', -2)
    assert all(item['id'] != item_id for item in api('/api/v1/users/1/cart', token=token)['items'])
    # Different users allow parallel Kafka partitions / competing global transactions.
    limited = new_book(admin, '【测试】并发扣减', stock=2)
    tokens = [token, admin]
    with concurrent.futures.ThreadPoolExecutor(max_workers=4) as pool:
        futures = [pool.submit(api, '/api/orders', {'bookId': limited, 'quantity': 1}, tokens[i % 2], 202)
            for i in range(4)]
        queued = [future.result()['data'] for future in futures]
    queue_ids.extend(ticket['queueId'] for ticket in queued)
    results = [wait_ticket(ticket['queueId'], tokens[i % 2]) for i, ticket in enumerate(queued)]
    assert sum(item['status'] == 'SUCCEEDED' for item in results) == 2, results
    assert snapshot(limited)['stock'] == 0
    log('PASS concurrent orders: 4 requests, 2 successes, 2 failures; final stock=0')
    # The injected failure writes an order AND its items; neither may survive the rollback.
    assert sql(f'SELECT COUNT(*) FROM {DB_ORDER}.orders o LEFT JOIN {DB_ORDER}.order_items i ON i.order_id=o.id WHERE i.id IS NULL') == '0'
    log('PASS no orphan orders after failure injection')
    log('ALL DISTRIBUTED CHECKS PASSED')


if __name__ == '__main__':
    demo = api('/api/v1/users/login', {'username': 'demo', 'password': '123456'})['data']['accessToken']
    admin = api('/api/v1/users/login', {'username': 'admin', 'password': 'admin123'})['data']['accessToken']
    remove_fixtures(admin)  # leftovers of an interrupted earlier run
    try: main(demo, admin)
    finally:
        remove_fixtures(admin)
        (OUT / 'distributed-results.json').write_text(json.dumps(records, ensure_ascii=False, indent=2), encoding='utf-8')
        (OUT / 'distributed-verification.txt').write_text('\n'.join(lines) + '\n', encoding='utf-8')
        (OUT / 'database-states.txt').write_text('\n'.join(db_states), encoding='utf-8')
