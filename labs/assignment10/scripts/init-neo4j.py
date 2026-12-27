"""Initialize Neo4j constraints and sample graph using database/neo4j/01-init-graph.cypher."""
import argparse
import os
import subprocess
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CONTAINER = os.environ.get('NEO4J_CONTAINER', 'bookstore-assignment10-neo4j')
USER = os.environ.get('NEO4J_USERNAME', 'neo4j')
PASSWORD = os.environ.get('NEO4J_PASSWORD', 'bookstore123456')


def run_cypher(cypher: str = None, script_path: str = None) -> str:
    cmd = ['docker', 'exec', '-i', CONTAINER, 'cypher-shell', '-u', USER, '-p', PASSWORD]
    if script_path:
        cmd.extend(['-f', script_path])
        res = subprocess.run(cmd, capture_output=True, text=True, encoding='utf-8', check=True)
    else:
        res = subprocess.run(cmd, input=cypher, capture_output=True, text=True, encoding='utf-8', check=True)
    return res.stdout


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--reset', action='store_true',
                        help='Delete all existing nodes and relationships before running 01-init-graph.cypher')
    args = parser.parse_args()

    if args.reset:
        print('Clearing existing graph data (--reset)...')
        run_cypher('MATCH (n) DETACH DELETE n;')

    print('Executing /scripts/01-init-graph.cypher ...')
    run_cypher(script_path='/scripts/01-init-graph.cypher')

    # Verify idempotency by running MERGE script a second time when requested or checking counts.
    summary = run_cypher(
        'MATCH (u:User) WITH count(u) AS users '
        'MATCH (b:Book) WITH users, count(b) AS books '
        'MATCH ()-[f:FRIEND_OF]->() WITH users, books, count(f) AS friendEdges '
        'MATCH ()-[p:PURCHASED]->() '
        'RETURN users, books, friendEdges, count(p) AS purchasedEdges;'
    )
    print(summary.strip())
    print('Neo4j graph initialized cleanly.')


if __name__ == '__main__':
    main()
