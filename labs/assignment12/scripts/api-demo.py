"""Concise live API & Docker verification helper invoked by capture-screenshots.py."""
import json
import subprocess
import sys
import urllib.request

BASE = "http://127.0.0.1:8092"


def call(method, path, body=None, token=None):
    headers = {"Accept": "application/json"}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(BASE + path, data=data, headers=headers, method=method)
    with urllib.request.urlopen(req, timeout=10) as resp:
        return resp.status, dict(resp.headers.items()), json.loads(resp.read().decode("utf-8"))


def run_image_audit():
    print('> docker images (Assignment 12 images)')
    out = subprocess.check_output(
        ["docker", "images", "--format", "table {{.Repository}}\t{{.Tag}}\t{{.Size}}"],
        text=True,
    )
    for line in out.splitlines():
        if any(k in line for k in ("REPOSITORY", "bookstore-assignment12-api", "eclipse-temurin", "maven", "mysql", "redis")):
            print(line)
    print()

    b = int(subprocess.check_output(["docker", "image", "inspect", "-f", "{{.Size}}", "bookstore-assignment12-api:builder-stage"], text=True).strip())
    r = int(subprocess.check_output(["docker", "image", "inspect", "-f", "{{.Size}}", "bookstore-assignment12-api:latest"], text=True).strip())
    print("> docker image inspect -f '{{.Size}}' (builder-stage vs final runtime)")
    print(f"Builder stage virtual size : {b / 1048576:.1f} MB ({b} bytes)")
    print(f"Final runtime virtual size : {r / 1048576:.1f} MB ({r} bytes)")
    print(f"Multi-stage size reduction : {(1 - r / b) * 100:.1f}%")
    print()

    print("> docker exec bookstore-assignment12-api sh -c 'id; ls -lh /app; which mvn javac; ls /build; java -version'")
    audit = subprocess.check_output(
        [
            "docker", "exec", "bookstore-assignment12-api", "sh", "-c",
            "id; ls -lh /app; "
            "which mvn >/dev/null 2>&1 && echo 'mvn: FOUND' || echo 'mvn: NOT FOUND (stripped)'; "
            "which javac >/dev/null 2>&1 && echo 'javac: FOUND' || echo 'javac: NOT FOUND (stripped)'; "
            "test -d /build && echo '/build: FOUND' || echo '/build: NOT FOUND (stripped)'; "
            "java -version 2>&1",
        ],
        text=True,
    ).strip()
    print(audit)


def run_network_audit():
    print("> docker network inspect bookstore-assignment12-net")
    net = subprocess.check_output(
        [
            "docker", "network", "inspect", "bookstore-assignment12-net",
            "--format",
            "Network={{.Name}}  Driver={{.Driver}}\n"
            "{{range $id, $c := .Containers}}  - {{$c.Name}} -> {{$c.IPv4Address}}\n{{end}}",
        ],
        text=True,
    ).strip()
    print(net)
    print()

    print("> docker exec bookstore-assignment12-api getent hosts mysql redis")
    dns = subprocess.check_output(
        ["docker", "exec", "bookstore-assignment12-api", "getent", "hosts", "mysql", "redis"],
        text=True,
    ).strip()
    print(dns)
    print()

    print("> docker logs --tail=7 bookstore-assignment12-api")
    logs = subprocess.check_output(
        ["docker", "logs", "--tail=7", "bookstore-assignment12-api"],
        text=True,
        encoding="utf-8",
        errors="replace",
    ).strip()
    for line in logs.splitlines():
        print(line)


def run_api_demo():
    subprocess.run(
        ["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "DEL", "a12:book:{4}"],
        capture_output=True,
    )

    print("> GET http://127.0.0.1:8092/api/health")
    status, _, health = call("GET", "/api/health")
    print(f"HTTP {status} OK  service={health['service']}  containerHost={health['containerHost']}  java={health['javaVersion']}")
    print("  mysql :", json.dumps(health["mysql"], ensure_ascii=False))
    print("  redis :", json.dumps(health["redis"], ensure_ascii=False))
    print()

    print("> GET http://127.0.0.1:8092/actuator/health")
    astatus, _, act = call("GET", "/actuator/health")
    print(f"HTTP {astatus} OK  status={act['status']}  db={act['components']['db']['status']} ({act['components']['db']['details']['database']})  redis={act['components']['redis']['status']} (v{act['components']['redis']['details']['version']})")
    print()

    print("> POST http://127.0.0.1:8092/api/v1/users/login  (user=demo)")
    status, _, login = call("POST", "/api/v1/users/login", {"username": "demo", "password": "123456"})
    token = login["data"]["accessToken"]
    print(f"HTTP {status} OK  user={login['data']['user']['username']}  role={login['data']['user']['role']}  jwt={token[:34]}...")
    print()

    print("> GET http://127.0.0.1:8092/api/books  (Authorization: Bearer <jwt>)")
    status, _, books = call("GET", "/api/books", token=token)
    print(f"HTTP {status} OK  totalBooks={len(books)}  samples=[#{books[0]['id']} {books[0]['title']}, #{books[3]['id']} {books[3]['title']}, #{books[6]['id']} {books[6]['title']}]")
    print()

    print("> GET http://127.0.0.1:8092/api/books/4  (1st call -> MySQL -> cache fill in Redis)")
    s1, h1, b1 = call("GET", "/api/books/4", token=token)
    print(f"HTTP {s1} OK  X-Cache-Status={h1.get('X-Cache-Status')}  X-Cache-Key={h1.get('X-Cache-Key')}  title=《{b1['title']}》  price={b1['price']}  stock={b1['stock']}")

    print("> GET http://127.0.0.1:8092/api/books/4  (2nd call -> Redis Cache Hit)")
    s2, h2, b2 = call("GET", "/api/books/4", token=token)
    print(f"HTTP {s2} OK  X-Cache-Status={h2.get('X-Cache-Status')}  X-Cache-Key={h2.get('X-Cache-Key')}  title=《{b2['title']}》  price={b2['price']}  stock={b2['stock']}")
    print()

    print('> docker exec bookstore-assignment12-redis redis-cli KEYS "a12:*" & TTL "a12:book:{4}"')
    k = subprocess.check_output(["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "KEYS", "a12:*"], text=True).strip()
    t = subprocess.check_output(["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "TTL", "a12:book:{4}"], text=True).strip()
    print(f"KEYS: {k}   |   TTL: {t} seconds")


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "api"
    if mode == "image":
        run_image_audit()
    elif mode == "network":
        run_network_audit()
    else:
        run_api_demo()
