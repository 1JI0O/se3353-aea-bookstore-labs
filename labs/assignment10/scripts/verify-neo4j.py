"""Verify Neo4j constraints, MERGE idempotency, and multi-hop Cypher recommendations."""
import os
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
EVIDENCE = ROOT / 'docs' / 'evidence'
CONTAINER = os.environ.get('NEO4J_CONTAINER', 'bookstore-assignment10-neo4j')
USER = os.environ.get('NEO4J_USERNAME', 'neo4j')
PASSWORD = os.environ.get('NEO4J_PASSWORD', 'bookstore123456')


def cypher(query: str = None, script: str = None, check: bool = True) -> subprocess.CompletedProcess:
    cmd = ['docker', 'exec', '-i', CONTAINER, 'cypher-shell', '-u', USER, '-p', PASSWORD]
    if script:
        cmd.extend(['-f', script])
        return subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', check=check)
    return subprocess.run(cmd, input=query, capture_output=True, text=True, encoding='utf-8', check=check)


def main():
    EVIDENCE.mkdir(parents=True, exist_ok=True)
    sections = []

    # 1. Re-run 01-init-graph.cypher to prove MERGE idempotency
    cypher(script='/scripts/01-init-graph.cypher')
    counts_1 = cypher(
        'MATCH (u:User) WITH count(u) AS userCount '
        'MATCH (b:Book) WITH userCount, count(b) AS bookCount '
        'MATCH ()-[f:FRIEND_OF]->() WITH userCount, bookCount, count(f) AS friendEdgeCount '
        'MATCH ()-[p:PURCHASED]->() '
        'RETURN userCount, bookCount, friendEdgeCount, count(p) AS purchasedEdgeCount;'
    ).stdout.strip()
    cypher(script='/scripts/01-init-graph.cypher')
    counts_2 = cypher(
        'MATCH (u:User) WITH count(u) AS userCount '
        'MATCH (b:Book) WITH userCount, count(b) AS bookCount '
        'MATCH ()-[f:FRIEND_OF]->() WITH userCount, bookCount, count(f) AS friendEdgeCount '
        'MATCH ()-[p:PURCHASED]->() '
        'RETURN userCount, bookCount, friendEdgeCount, count(p) AS purchasedEdgeCount;'
    ).stdout.strip()
    assert counts_1 == counts_2, f'MERGE not idempotent:\n{counts_1}\nvs\n{counts_2}'
    assert '7, 6, 7, 13' in counts_1, f'Unexpected counts:\n{counts_1}'
    sections.append('=== 1. MERGE 幂等性验证（连续执行两次 01-init-graph.cypher 节点与关系数完全一致）===\n' + counts_1)

    # 2. Run 02-verify-graph.cypher
    verify_out = cypher(script='/scripts/02-verify-graph.cypher').stdout.strip()
    sections.append('=== 2. 约束检查与多跳推荐查询输出（02-verify-graph.cypher）===\n' + verify_out)

    # 3. Verify uniqueness constraints reject duplicate CREATE
    dup_user = cypher("CREATE (:User {username: 'demo'});", check=False)
    dup_book = cypher("CREATE (:Book {bookId: 4, title: 'duplicate'});", check=False)
    assert dup_user.returncode != 0 and 'already exists' in (dup_user.stderr + dup_user.stdout)
    assert dup_book.returncode != 0 and 'already exists' in (dup_book.stderr + dup_book.stdout)
    sections.append(
        '=== 3. 唯一性约束拦截测试 ===\n'
        f'重复创建 User(username="demo") 被拒绝: {dup_user.stderr.strip().splitlines()[-1]}\n'
        f'重复创建 Book(bookId=4) 被拒绝: {dup_book.stderr.strip().splitlines()[-1]}'
    )

    output = '\n\n'.join(sections) + '\n'
    out_file = EVIDENCE / 'neo4j-verify.txt'
    out_file.write_text(output, encoding='utf-8')
    print(output)
    print(f'Saved {out_file.relative_to(ROOT)}')


if __name__ == '__main__':
    main()
