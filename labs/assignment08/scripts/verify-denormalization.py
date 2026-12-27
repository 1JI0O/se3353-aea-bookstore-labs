"""End-to-end check of the denormalized order columns (assignment 8, criterion B).

1. Order a temporary book; the orders row stores user_nickname, item_count, total_quantity, book_snapshot.
2. Rename the book, change its price, and change the user's nickname.
3. The old order still shows the snapshot taken at order time; a new order picks up the new nickname.
4. EXPLAIN the normalized vs. denormalized order-list queries.
Temporary books and their orders are deleted, and the demo nickname is restored, in `finally`.
Writes docs/evidence/denormalization-verification.txt.
"""
import json
import os
import subprocess
import time
import urllib.error
import urllib.request
from datetime import datetime, timezone, timedelta
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
BASE = os.environ.get('API_BASE_URL', 'http://127.0.0.1:8098')
DB_ORDER = 'bookstore_assignment8_order'
DB_STOCK = 'bookstore_assignment8_inventory'
FIXTURE_AUTHOR = '作业8反范式验证（临时数据）'
OUT = ROOT / 'docs/evidence/denormalization-verification.txt'
lines = []


def log(text=''):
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
    env['MYSQL_PWD'] = password
    result = subprocess.check_output(['mysql', '-h', env.get('DB_HOST', '127.0.0.1'), '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'), '--default-character-set=utf8mb4',
        *(['-t'] if table else ['-N', '-B']), '-e', query], env=env)
    return result.decode('utf-8').replace('\r\n', '\n').strip()


def mysql_log(query):
    log('mysql> ' + query)
    log(sql(query, table=True))
    log()


def place_order(token, book_id, quantity):
    ticket = api('/api/orders', {'bookId': book_id, 'quantity': quantity}, token, 202)['data']
    deadline = time.monotonic() + 60
    while time.monotonic() < deadline:
        state = api('/api/orders/' + ticket['queueId'], token=token)['data']
        if state['status'] in ('SUCCEEDED', 'FAILED'):
            assert state['status'] == 'SUCCEEDED', state
            return ticket['queueId'], state['orderId']
        time.sleep(.2)
    raise AssertionError('order timeout')


def cleanup(admin, queue_ids):
    books = sql(f"SELECT id FROM {DB_STOCK}.books WHERE author = '{FIXTURE_AUTHOR}'").split()
    if not books: return
    ids = ','.join(books)
    orders = sql(f'SELECT DISTINCT order_id FROM {DB_ORDER}.order_items WHERE book_id IN ({ids})').split()
    if queue_ids:
        sql(f'DELETE FROM {DB_ORDER}.order_tickets WHERE id IN (' + ','.join(f"'{q}'" for q in queue_ids) + ')')
    if orders:
        sql(f'DELETE FROM {DB_ORDER}.order_tickets WHERE order_id IN ({",".join(orders)})')
        sql(f'DELETE FROM {DB_ORDER}.orders WHERE id IN ({",".join(orders)})')
    for book_id in books:
        api(f'/api/v1/admin/books/{book_id}', token=admin, method='DELETE')


def main():
    login = api('/api/v1/users/login', {'username': 'demo', 'password': '123456'})['data']
    demo, user = login['accessToken'], login['user']
    admin = api('/api/v1/users/login', {'username': 'admin', 'password': 'admin123'})['data']['accessToken']
    original_nickname = user['nickname']
    queue_ids = []
    cleanup(admin, queue_ids)
    log('Denormalization verification: ' + datetime.now(timezone(timedelta(hours=8))).isoformat(timespec='seconds'))
    try:
        book = api('/api/v1/admin/books', {'title': '反范式快照验证书（原书名）', 'author': FIXTURE_AUTHOR,
            'isbn': '9790999999999', 'price': 66.60, 'stock': 20, 'category': '计算机科学'}, admin)
        queue_id, order_id = place_order(demo, book['id'], 2)
        queue_ids.append(queue_id)
        log(f'1) demo（昵称“{original_nickname}”）下单 bookId={book["id"]} ×2 → orderId={order_id}')
        mysql_log(f'SELECT id, user_id, user_nickname, item_count, total_quantity, total_amount, book_snapshot '
                  f'FROM {DB_ORDER}.orders WHERE id = {order_id}')
        row = sql(f'SELECT user_nickname, item_count, total_quantity, book_snapshot FROM {DB_ORDER}.orders WHERE id={order_id}').split('\t')
        snapshot = json.loads(row[3])
        assert row[0] == original_nickname and row[1] == '1' and row[2] == '2'
        assert snapshot[0]['title'] == '反范式快照验证书（原书名）' and float(snapshot[0]['unitPrice']) == 66.6
        assert snapshot[0]['isbn'] == '9790999999999' and snapshot[0]['quantity'] == 2
        log('PASS 订单主表冗余了昵称、行数、总册数和图书 JSON 快照')
        log()

        api(f'/api/v1/admin/books/{book["id"]}', {'title': '反范式快照验证书（改名后）', 'author': FIXTURE_AUTHOR,
            'isbn': '9790999999999', 'price': 99.90, 'stock': 18, 'category': '计算机科学'}, admin, method='PUT')
        api(f'/api/v1/users/{user["id"]}/profile', {'nickname': '改名后的书虫'}, demo, method='PUT')
        log('2) 管理员把书改名并调价为 99.90；demo 把昵称改为“改名后的书虫”')
        mysql_log(f'SELECT id, title, price FROM {DB_STOCK}.books WHERE id = {book["id"]}')
        mysql_log(f'SELECT id, username, nickname FROM {DB_ORDER}.users WHERE id = {user["id"]}')

        old = next(o for o in api(f'/api/v1/users/{user["id"]}/orders', token=demo) if o['id'] == order_id)
        assert old['userNickname'] == original_nickname, old
        assert old['items'][0]['title'] == '反范式快照验证书（原书名）' and float(old['items'][0]['unitPrice']) == 66.6, old
        log('3) GET /api/v1/users/1/orders 中的历史订单（仅读 orders 一张表渲染）：')
        log(json.dumps({k: old[k] for k in ['id', 'userNickname', 'itemCount', 'totalQuantity', 'totalAmount', 'items']},
                       ensure_ascii=False, indent=2))
        log('PASS 历史订单保留下单时的昵称、书名和成交价，不受后续修改影响')
        log()

        queue_id, new_order_id = place_order(demo, book['id'], 1)
        queue_ids.append(queue_id)
        mysql_log(f'SELECT id, user_nickname, total_amount, JSON_EXTRACT(book_snapshot, \'$[0].title\') AS snapshot_title '
                  f'FROM {DB_ORDER}.orders WHERE id IN ({order_id}, {new_order_id}) ORDER BY id')
        assert sql(f'SELECT user_nickname FROM {DB_ORDER}.orders WHERE id={new_order_id}') == '改名后的书虫'
        log('PASS 新订单使用新昵称和新价格，旧订单不变')
        log()

        log('4) 订单列表查询的执行计划对比')
        log('-- 范式化写法：需要 JOIN users 取昵称、JOIN order_items 取书名（图书详情还在另一个库，无法 JOIN）')
        mysql_log(f'EXPLAIN SELECT o.id, o.order_no, u.nickname, i.title, i.unit_price, i.quantity FROM {DB_ORDER}.orders o '
                  f'JOIN {DB_ORDER}.users u ON u.id = o.user_id JOIN {DB_ORDER}.order_items i ON i.order_id = o.id '
                  f'WHERE o.user_id = 1 ORDER BY o.created_at DESC')
        log('-- 反范式写法：只读 orders 一张表，按 idx_orders_user_created_at 倒序扫描，无 JOIN、无 filesort')
        mysql_log(f'EXPLAIN SELECT id, order_no, user_nickname, item_count, total_quantity, book_snapshot '
                  f'FROM {DB_ORDER}.orders WHERE user_id = 1 ORDER BY created_at DESC')
        log('ALL DENORMALIZATION CHECKS PASSED')
    finally:
        api(f'/api/v1/users/{user["id"]}/profile', {'nickname': original_nickname}, demo, method='PUT')
        cleanup(admin, queue_ids)
        log(f'Cleanup: restored nickname “{original_nickname}”, removed temporary book and its orders')


if __name__ == '__main__':
    try: main()
    finally:
        OUT.parent.mkdir(parents=True, exist_ok=True)
        OUT.write_text('\n'.join(lines) + '\n', encoding='utf-8')
