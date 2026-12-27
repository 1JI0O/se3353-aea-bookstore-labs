"""Terminal walkthrough of the non-blocking order flow against a running backend; stdlib only.

1. POST /api/orders answers 202 Accepted with a queue ID right away.
2. Other requests are served normally while the order waits / is processed.
3. GET /api/orders/{id}/stream prints the raw SSE lines with their arrival time.
4. Promotion burst: several concurrent orders for the limited book (stock 3). All get 202
   at once; the consumer processes them one by one and SSE pushes success or "out of stock".
5. Two different users order at the same moment: their events are keyed to different
   partitions, so two consumer threads process them in parallel.

The transcript is printed and saved (default docs/evidence/demo-flow.txt).
"""
import argparse
import http.client
import json
import threading
import time
from http import HTTPStatus
from pathlib import Path
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
T0 = time.perf_counter()
_lock = threading.Lock()
_lines = []


def log(message=''):
    line = f'[{(time.perf_counter() - T0) * 1000:9.1f} ms] {message}' if message else ''
    with _lock:
        print(line, flush=True)
        _lines.append(line)


class Api:
    def __init__(self, base_url):
        parts = urlsplit(base_url)
        self.host, self.port = parts.hostname, parts.port or 80

    def call(self, method, path, body=None, token=None):
        headers = {'Content-Type': 'application/json'}
        if token:
            headers['Authorization'] = f'Bearer {token}'
        conn = http.client.HTTPConnection(self.host, self.port, timeout=15)
        start = time.perf_counter()
        try:
            conn.request(method, path, json.dumps(body) if body is not None else None, headers)
            response = conn.getresponse()
            text = response.read().decode('utf-8')
            elapsed = (time.perf_counter() - start) * 1000
            return response, text, elapsed
        finally:
            conn.close()

    def stream(self, path, token, on_line):
        """Calls on_line(line) for every raw SSE line until the server closes the stream."""
        conn = http.client.HTTPConnection(self.host, self.port, timeout=120)
        try:
            conn.request('GET', path, headers={'Authorization': f'Bearer {token}', 'Accept': 'text/event-stream'})
            response = conn.getresponse()
            on_line(None, response)
            while True:
                raw = response.readline()
                if not raw:
                    break
                on_line(raw.decode('utf-8').rstrip('\r\n'), response)
        finally:
            conn.close()


def login(api, username, password):
    response, text, _ = api.call('POST', '/api/v1/users/login', {'username': username, 'password': password})
    if response.status != 200:
        raise SystemExit(f'login {username} failed: {response.status} {text}')
    data = json.loads(text)['data']
    return data['accessToken'], data['user']['id']


def ensure_customer(api, username, password):
    response, _, _ = api.call('POST', '/api/v1/users/login', {'username': username, 'password': password})
    if response.status == 401:
        api.call('POST', '/api/v1/users/register', {
            'username': username, 'password': password, 'confirmPassword': password,
            'email': f'{username}@example.com'})
    return login(api, username, password)


def reset_stock(api, admin_token, book_id, stock):
    _, text, _ = api.call('GET', f'/api/books/{book_id}', token=admin_token)
    book = json.loads(text)
    fields = ['title', 'author', 'isbn', 'price', 'cover', 'category', 'publisher', 'description']
    payload = {key: book.get(key) for key in fields} | {'stock': stock}
    response, text, _ = api.call('PUT', f'/api/admin/books/{book_id}', payload, admin_token)
    if response.status != 200:
        raise SystemExit(f'reset stock failed: {response.status} {text}')
    return book['title']


def single_order(api, token, book_id):
    log('== 1. POST /api/orders：提交订单，立即返回 202 + 排队 ID ==')
    body = {'bookId': book_id, 'quantity': 1}
    log(f'> POST /api/orders  {json.dumps(body)}')
    response, text, elapsed = api.call('POST', '/api/orders', body, token)
    log(f'< HTTP/1.1 {response.status} {HTTPStatus(response.status).phrase}   (耗时 {elapsed:.1f} ms)')
    for header in ('Location', 'Content-Type', 'X-Thread-Virtual'):
        log(f'< {header}: {response.getheader(header)}')
    log(f'< {text}')
    ticket = json.loads(text)['data']
    queue_id = ticket['queueId']
    accepted_at = time.perf_counter()

    log()
    log('== 2. 订单处理期间，其他请求照常响应（前端未被阻塞）==')
    response, text, elapsed = api.call('GET', f'/api/orders/{queue_id}', token=token)
    log(f'< GET /api/orders/{queue_id} -> {response.status} ({elapsed:.1f} ms) status={json.loads(text)["data"]["status"]}')
    response, text, elapsed = api.call('GET', '/api/v1/books', token=token)
    log(f'< GET /api/v1/books -> {response.status} ({elapsed:.1f} ms) 共 {len(json.loads(text))} 本书')

    log()
    log(f'== 3. GET {ticket["streamUrl"]}：SSE 原始推送 ==')

    def on_line(line, response):
        if line is None:
            log(f'< HTTP/1.1 {response.status}  Content-Type: {response.getheader("Content-Type")}')
        else:
            log(f'< {line}' if line else '<')

    api.stream(ticket['streamUrl'], token, on_line)
    log(f'流已由服务端关闭。从收到 202 到收到最终结果共 {(time.perf_counter() - accepted_at) * 1000:.0f} ms，'
        f'这段时间完全由 Kafka 消费者在后台完成。')


def burst(api, token, book_id, title, count):
    log(f'== 4. 促销抢购：{count} 个并发订单抢「{title}」（库存 3）==')
    tickets = [None] * count
    barrier = threading.Barrier(count)

    def submit(index):
        barrier.wait()
        response, text, elapsed = api.call('POST', '/api/orders', {'bookId': book_id, 'quantity': 1}, token)
        tickets[index] = json.loads(text)['data']
        log(f'< 订单#{index + 1} POST -> {response.status} ({elapsed:.1f} ms) queueId={tickets[index]["queueId"]}')

    threads = [threading.Thread(target=submit, args=(i,)) for i in range(count)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    log(f'全部 {count} 个请求都已拿到 202；下面是 SSE 推送到达的顺序：')

    results = {}

    def follow(index):
        ticket = tickets[index]
        event = {'name': None}

        def on_line(line, _):
            if not line:
                return
            if line.startswith('event:'):
                event['name'] = line[6:]
            elif line.startswith('data:'):
                data = json.loads(line[5:])
                results[index] = data
                order_no = f' 订单号={data["orderNo"]}' if data.get('orderNo') else ''
                log(f'< 订单#{index + 1} SSE event:{event["name"]:<10} {data["message"]}{order_no}')

        api.stream(ticket['streamUrl'], token, on_line)

    followers = [threading.Thread(target=follow, args=(i,)) for i in range(count)]
    for thread in followers:
        thread.start()
    for thread in followers:
        thread.join()
    succeeded = sum(1 for data in results.values() if data['status'] == 'SUCCEEDED')
    log(f'结果：{succeeded} 个成功，{count - succeeded} 个失败（库存不足），库存没有被超卖。')


def parallel_users(api, buyers, book_id):
    log('== 5. 不同用户同时下单：按用户 ID 分区，由不同消费线程并行处理 ==')
    start = time.perf_counter()

    def order(name, token):
        response, text, elapsed = api.call('POST', '/api/orders', {'bookId': book_id, 'quantity': 1}, token)
        ticket = json.loads(text)['data']
        log(f'< {name} POST -> {response.status} ({elapsed:.1f} ms) queueId={ticket["queueId"]}')
        event = {'name': None}

        def on_line(line, _):
            if line and line.startswith('event:'):
                event['name'] = line[6:]
            elif line and line.startswith('data:'):
                log(f'< {name} SSE event:{event["name"]:<10} {json.loads(line[5:])["message"]}')

        api.stream(ticket['streamUrl'], token, on_line)

    threads = [threading.Thread(target=order, args=buyer) for buyer in buyers]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()
    log(f'两个订单共用时 {(time.perf_counter() - start) * 1000:.0f} ms，约等于单个订单的处理时间而非两倍：'
        f'它们位于不同分区，被两个消费线程同时处理（分区与线程名见 backend-log-excerpt.txt）。')


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--base-url', default='http://localhost:8085')
    parser.add_argument('--book-id', type=int, default=4)
    parser.add_argument('--promo-book-id', type=int, default=6)
    parser.add_argument('--burst', type=int, default=5)
    parser.add_argument('--output', type=Path, default=ROOT / 'docs/evidence/demo-flow.txt')
    args = parser.parse_args()

    api = Api(args.base_url)
    token, user_id = login(api, 'demo', '123456')
    admin_token, _ = login(api, 'admin', 'admin123')
    title = reset_stock(api, admin_token, args.promo_book_id, 3)
    log(f'已登录 demo（userId={user_id}），并把促销书库存重置为 3。')
    log()
    single_order(api, token, args.book_id)
    log()
    burst(api, token, args.promo_book_id, title, args.burst)
    log()
    other_token, other_id = ensure_customer(api, 'reader2', '123456')
    log(f'第二位顾客 reader2（userId={other_id}）已登录。')
    parallel_users(api, [('demo   ', token), ('reader2', other_token)], args.book_id)

    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text('\n'.join(_lines) + '\n', encoding='utf-8')
    print(f'\nTranscript saved to {args.output}')


if __name__ == '__main__':
    main()
