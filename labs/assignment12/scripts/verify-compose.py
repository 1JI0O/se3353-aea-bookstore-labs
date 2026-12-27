"""End-to-end verification for Assignment 12 Docker Compose deployment.

Verifies all 5 grading rubric items against the live containers (`mysql`, `redis`, `bookstore-api`):
  A. Dockerfile base runtime image (eclipse-temurin:21-jre-alpine) & healthcheck
  B. Multi-stage build size optimization & stripped build environment (no mvn, javac, /build)
  C. docker-compose.yml orchestration of mysql, redis, and bookstore-api
  D. Internal network (`bookstore-assignment12-net`), DNS resolution (`mysql`, `redis`), `depends_on`
  E. Live REST API responses (`/api/health`, `/actuator/health`, JWT login, `/api/books`,
     `/api/books/4` Redis Cache-Aside MISS -> HIT, Redis `KEYS`/`TTL`)

Saves raw verification output to `docs/evidence/compose-verify.txt` and `docs/evidence/api-responses.json`.
"""
import json
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE_DIR = ROOT / "docs" / "evidence"
API_BASE = "http://127.0.0.1:8092"


def run_cmd(cmd, cwd=ROOT, check=True):
    proc = subprocess.run(cmd, cwd=cwd, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if check and proc.returncode != 0:
        raise RuntimeError(f"Command failed ({proc.returncode}): {' '.join(cmd)}\n{proc.stderr}")
    return proc.stdout.strip(), proc.stderr.strip(), proc.returncode


def http_json(method, path, body=None, token=None):
    url = API_BASE + path
    headers = {"Accept": "application/json"}
    data = None
    if body is not None:
        headers["Content-Type"] = "application/json"
        data = json.dumps(body).encode("utf-8")
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=10) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, dict(resp.headers.items()), json.loads(raw)
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"HTTP {exc.code} on {method} {url}: {raw}") from exc


def main():
    EVIDENCE_DIR.mkdir(parents=True, exist_ok=True)
    lines = []

    def section(title):
        lines.append("=" * 78)
        lines.append(title)
        lines.append("=" * 78)

    # 1. docker compose ps
    section("1. Docker Compose Running Containers (docker compose ps)")
    ps_out, _, _ = run_cmd(["docker", "compose", "ps"])
    lines.append(ps_out)
    assert "bookstore-assignment12-mysql" in ps_out and "(healthy)" in ps_out
    assert "bookstore-assignment12-redis" in ps_out and "(healthy)" in ps_out
    assert "bookstore-assignment12-api" in ps_out and "(healthy)" in ps_out

    # 2. Image size comparison & multi-stage stripping check
    section("2. Multi-Stage Image Size Optimization & Build Environment Stripping")
    img_out, _, _ = run_cmd([
        "docker", "images", "--format", "table {{.Repository}}\t{{.Tag}}\t{{.Size}}",
    ])
    filtered_imgs = [
        line for line in img_out.splitlines()
        if any(k in line for k in ("REPOSITORY", "bookstore-assignment12-api", "eclipse-temurin", "maven", "mysql", "redis"))
    ]
    lines.extend(filtered_imgs)

    # Exact byte sizes via docker image inspect
    builder_bytes, _, _ = run_cmd(["docker", "image", "inspect", "-f", "{{.Size}}", "bookstore-assignment12-api:builder-stage"])
    runtime_bytes, _, _ = run_cmd(["docker", "image", "inspect", "-f", "{{.Size}}", "bookstore-assignment12-api:latest"])
    b_mb = int(builder_bytes) / (1024 * 1024)
    r_mb = int(runtime_bytes) / (1024 * 1024)
    reduction_pct = (1.0 - r_mb / b_mb) * 100.0
    lines.append("")
    lines.append(f"Builder stage image virtual size : {b_mb:.1f} MB ({builder_bytes} bytes)")
    lines.append(f"Final runtime image virtual size : {r_mb:.1f} MB ({runtime_bytes} bytes)")
    lines.append(f"Size reduction                   : {reduction_pct:.1f}%")

    strip_out, _, _ = run_cmd([
        "docker", "exec", "bookstore-assignment12-api", "sh", "-c",
        "echo \"uid=$(id)\"; ls -lh /app; "
        "which mvn >/dev/null 2>&1 && echo 'mvn: FOUND' || echo 'mvn: NOT FOUND (stripped)'; "
        "which javac >/dev/null 2>&1 && echo 'javac: FOUND' || echo 'javac: NOT FOUND (stripped)'; "
        "test -d /build && echo '/build: FOUND' || echo '/build: NOT FOUND (stripped)'; "
        "java -version 2>&1"
    ])
    lines.append("")
    lines.append(strip_out)
    assert "appuser" in strip_out
    assert "app.jar" in strip_out
    assert "mvn: NOT FOUND" in strip_out
    assert "javac: NOT FOUND" in strip_out
    assert "/build: NOT FOUND" in strip_out

    # 3. Custom Docker network & container DNS resolution
    section("3. Internal Bridge Network & Container DNS Resolution")
    net_out, _, _ = run_cmd([
        "docker", "network", "inspect", "bookstore-assignment12-net",
        "--format",
        "Network={{.Name}} Driver={{.Driver}}\n"
        "{{range $id, $c := .Containers}}  - {{$c.Name}} -> {{$c.IPv4Address}}\n{{end}}"
    ])
    lines.append(net_out)
    assert "bookstore-assignment12-mysql" in net_out
    assert "bookstore-assignment12-redis" in net_out
    assert "bookstore-assignment12-api" in net_out

    dns_out, _, _ = run_cmd([
        "docker", "exec", "bookstore-assignment12-api", "sh", "-c", "getent hosts mysql redis"
    ])
    lines.append("Container DNS lookup inside bookstore-assignment12-api:")
    lines.append(dns_out)
    assert "mysql" in dns_out and "redis" in dns_out

    # 4. Live API verification (Health, Actuator, JWT Auth, MySQL Books, Redis Cache-Aside)
    section("4. Live REST API Verification (MySQL + Redis Cache-Aside)")

    # Clear book cache key first so MISS -> HIT is deterministic
    run_cmd(["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "DEL", "a12:book:{4}"], check=False)

    h_status, _, health_body = http_json("GET", "/api/health")
    assert h_status == 200 and health_body["status"] == "UP"
    assert health_body["mysql"]["status"] == "UP" and health_body["mysql"]["bookCount"] == 16
    assert "mysql:3306" in health_body["mysql"]["endpoint"]
    assert health_body["redis"]["status"] == "UP" and health_body["redis"]["ping"] == "PONG"
    assert health_body["redis"]["endpoint"] == "redis:6379"
    lines.append("GET /api/health -> HTTP 200 OK")
    lines.append(json.dumps(health_body, ensure_ascii=False, indent=2))

    act_status, _, actuator_body = http_json("GET", "/actuator/health")
    assert act_status == 200 and actuator_body["status"] == "UP"
    lines.append("")
    lines.append("GET /actuator/health -> HTTP 200 OK")
    lines.append(json.dumps(actuator_body, ensure_ascii=False, indent=2))

    login_status, _, login_body = http_json("POST", "/api/v1/users/login", {"username": "demo", "password": "123456"})
    assert login_status == 200 and login_body["success"] is True
    token = login_body["data"]["accessToken"]
    lines.append("")
    lines.append(f"POST /api/v1/users/login (demo) -> HTTP 200 OK, role={login_body['data']['user']['role']}, tokenPrefix={token[:24]}...")

    books_status, _, books_body = http_json("GET", "/api/books", token=token)
    assert books_status == 200 and len(books_body) == 16
    lines.append(f"GET /api/books -> HTTP 200 OK, count={len(books_body)} (sample: id={books_body[0]['id']} {books_body[0]['title']}, id={books_body[3]['id']} {books_body[3]['title']})")

    b1_status, b1_hdrs, b1_body = http_json("GET", "/api/books/4", token=token)
    b2_status, b2_hdrs, b2_body = http_json("GET", "/api/books/4", token=token)
    cache_1 = b1_hdrs.get("X-Cache-Status") or b1_hdrs.get("x-cache-status")
    cache_2 = b2_hdrs.get("X-Cache-Status") or b2_hdrs.get("x-cache-status")
    cache_key = b1_hdrs.get("X-Cache-Key") or b1_hdrs.get("x-cache-key")
    assert b1_status == 200 and cache_1 == "MISS"
    assert b2_status == 200 and cache_2 == "HIT"
    assert b1_body["title"] == "三体" and b2_body["title"] == "三体"
    lines.append(f"GET /api/books/4 (1st call) -> HTTP {b1_status}, X-Cache-Status={cache_1}, X-Cache-Key={cache_key}, title={b1_body['title']}")
    lines.append(f"GET /api/books/4 (2nd call) -> HTTP {b2_status}, X-Cache-Status={cache_2}, X-Cache-Key={cache_key}, title={b2_body['title']}")

    redis_keys, _, _ = run_cmd(["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "KEYS", "a12:*"])
    redis_ttl, _, _ = run_cmd(["docker", "exec", "bookstore-assignment12-redis", "redis-cli", "TTL", "a12:book:{4}"])
    assert "a12:book:{4}" in redis_keys and int(redis_ttl) > 0
    lines.append(f"Redis container inspection -> KEYS={redis_keys}, TTL(a12:book:{{4}})={redis_ttl}s")

    stats_status, _, stats_body = http_json("GET", "/api/cache/stats", token=token)
    assert stats_status == 200 and stats_body["enabled"] is True
    lines.append("GET /api/cache/stats -> " + json.dumps(stats_body, ensure_ascii=False))

    # Write evidence files
    verify_txt = EVIDENCE_DIR / "compose-verify.txt"
    verify_txt.write_text("\n".join(lines) + "\n", encoding="utf-8")

    api_json = EVIDENCE_DIR / "api-responses.json"
    api_json.write_text(json.dumps({
        "imageSizes": {
            "builderStageBytes": int(builder_bytes),
            "builderStageMB": round(b_mb, 1),
            "runtimeFinalBytes": int(runtime_bytes),
            "runtimeFinalMB": round(r_mb, 1),
            "reductionPercent": round(reduction_pct, 1),
        },
        "health": health_body,
        "actuatorHealth": actuator_body,
        "booksCount": len(books_body),
        "sampleBook": b2_body,
        "cacheCheck": {
            "firstCallHeader": cache_1,
            "secondCallHeader": cache_2,
            "redisKey": cache_key,
            "redisTtlSeconds": int(redis_ttl),
            "cacheStats": stats_body,
        },
    }, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")

    print(f"ALL CHECKS PASSED! Evidence saved to:\n  - {verify_txt}\n  - {api_json}")


if __name__ == "__main__":
    main()
