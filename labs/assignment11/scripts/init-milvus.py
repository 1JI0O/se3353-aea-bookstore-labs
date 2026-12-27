"""Initialize Milvus `book_vectors` collection, vectorize MySQL books via Embedding API, and batch Upsert.

Usage:
  python scripts/init-milvus.py [--recreate]

Supports both local Ollama (/api/embed, default bge-m3 1024d) and OpenAI-compatible
Embedding APIs (/v1/embeddings, e.g. OpenAI / DashScope / SiliconFlow) via env vars:
  MILVUS_HTTP_URI   (default: http://127.0.0.1:19530)
  MILVUS_COLLECTION (default: book_vectors)
  EMBEDDING_PROVIDER (default: ollama; options: ollama | openai)
  EMBEDDING_BASE_URL (default: http://127.0.0.1:11434)
  EMBEDDING_MODEL    (default: bge-m3)
  EMBEDDING_API_KEY  (required only when EMBEDDING_PROVIDER=openai)
"""
import argparse
import json
import os
import subprocess
import time
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parents[1]
COLLECTION_NAME = os.environ.get('MILVUS_COLLECTION', 'book_vectors')
INDEX_NAME = 'idx_book_embedding_hnsw'


def load_mysql_books():
    """Read book catalog directly from bookstore_assignment11.books via mysql CLI."""
    env = os.environ.copy()
    password = env.get('DB_PASSWORD')
    for candidate in (
        ROOT.parent / 'passwd',
        ROOT.parents[1] / 'assignment10' / 'passwd',
        ROOT.parents[1] / 'assignment9' / 'passwd',
    ):
        if not password and candidate.is_file():
            password = candidate.read_text(encoding='utf-8-sig').strip()
            break
    if not password:
        raise SystemExit('Set DB_PASSWORD or place passwd outside the submission directory.')

    env['MYSQL_PWD'] = password
    sql = (
        "SELECT JSON_OBJECT("
        "'id', id, "
        "'title', title, "
        "'author', author, "
        "'category', COALESCE(category, ''), "
        "'price', CAST(price AS DOUBLE), "
        "'description', COALESCE(description, '')"
        ") FROM bookstore_assignment11.books ORDER BY id;"
    )
    cmd = [
        'mysql',
        '-h', env.get('DB_HOST', '127.0.0.1'),
        '-P', env.get('DB_PORT', '3306'),
        '-u', env.get('DB_USERNAME', 'root'),
        '--default-character-set=utf8mb4',
        '-N', '-B', '-e', sql,
    ]
    res = subprocess.run(cmd, env=env, capture_output=True, check=True)
    lines = res.stdout.decode('utf-8').splitlines()
    books = [json.loads(line) for line in lines if line.strip()]
    if len(books) < 10:
        raise SystemExit(f'Expected at least 10 books in MySQL, found {len(books)}.')
    return books


def build_semantic_text(book):
    """Concatenate 书名 + 作者 + 分类 + 简介 into semantic representation text."""
    return (
        f"书名：{book['title']}\n"
        f"作者：{book['author']}\n"
        f"分类：{book['category']}\n"
        f"简介：{book['description']}"
    )


def embed_texts(texts, provider, base_url, model, api_key=''):
    """Call Ollama (/api/embed) or OpenAI-compatible (/v1/embeddings) to generate vectors."""
    base_url = base_url.rstrip('/')
    if provider == 'openai':
        headers = {'Content-Type': 'application/json'}
        if api_key:
            headers['Authorization'] = f'Bearer {api_key}'
        resp = requests.post(
            f'{base_url}/v1/embeddings',
            headers=headers,
            json={'model': model, 'input': texts},
            timeout=120,
        )
        resp.raise_for_status()
        payload = resp.json()
        data = sorted(payload['data'], key=lambda item: item['index'])
        return [item['embedding'] for item in data]

    # Default: local Ollama /api/embed (supports batch list input)
    resp = requests.post(
        f'{base_url}/api/embed',
        json={'model': model, 'input': texts},
        timeout=180,
    )
    resp.raise_for_status()
    payload = resp.json()
    embeddings = payload.get('embeddings')
    if not embeddings or len(embeddings) != len(texts):
        raise RuntimeError(f'Unexpected Ollama /api/embed response: {list(payload.keys())}')
    return embeddings


def milvus_post(milvus_uri, path, body):
    url = f'{milvus_uri.rstrip("/")}{path}'
    resp = requests.post(url, json=body, timeout=30)
    resp.raise_for_status()
    payload = resp.json()
    code = payload.get('code', 0)
    if code not in (0, 200):
        raise RuntimeError(f'Milvus API {path} failed (code={code}): {payload}')
    return payload.get('data')


def ensure_collection(milvus_uri, dim, recreate=False):
    has_data = milvus_post(milvus_uri, '/v2/vectordb/collections/has', {
        'collectionName': COLLECTION_NAME,
    })
    exists = bool(has_data and has_data.get('has'))

    if exists and recreate:
        print(f'Dropping existing collection `{COLLECTION_NAME}` (--recreate)...')
        milvus_post(milvus_uri, '/v2/vectordb/collections/drop', {
            'collectionName': COLLECTION_NAME,
        })
        exists = False

    if not exists:
        print(f'Creating Milvus collection `{COLLECTION_NAME}` (dim={dim}, HNSW + COSINE)...')
        milvus_post(milvus_uri, '/v2/vectordb/collections/create', {
            'collectionName': COLLECTION_NAME,
            'schema': {
                'autoId': False,
                'enableDynamicField': False,
                'fields': [
                    {'fieldName': 'book_id', 'dataType': 'Int64', 'isPrimary': True},
                    {'fieldName': 'title', 'dataType': 'VarChar', 'elementTypeParams': {'max_length': '256'}},
                    {'fieldName': 'author', 'dataType': 'VarChar', 'elementTypeParams': {'max_length': '256'}},
                    {'fieldName': 'category', 'dataType': 'VarChar', 'elementTypeParams': {'max_length': '128'}},
                    {'fieldName': 'price', 'dataType': 'Double'},
                    {'fieldName': 'embedding', 'dataType': 'FloatVector', 'elementTypeParams': {'dim': str(dim)}},
                ],
            },
            'indexParams': [
                {
                    'fieldName': 'embedding',
                    'indexName': INDEX_NAME,
                    'metricType': 'COSINE',
                    'indexType': 'HNSW',
                    'params': {'M': 16, 'efConstruction': 200},
                }
            ],
        })
    else:
        print(f'Collection `{COLLECTION_NAME}` already exists; will Upsert in place.')

    milvus_post(milvus_uri, '/v2/vectordb/collections/load', {
        'collectionName': COLLECTION_NAME,
    })


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--milvus-uri', default=os.environ.get('MILVUS_HTTP_URI', 'http://127.0.0.1:19530'))
    parser.add_argument('--provider', default=os.environ.get('EMBEDDING_PROVIDER', 'ollama'))
    parser.add_argument('--embedding-url', default=os.environ.get('EMBEDDING_BASE_URL', 'http://127.0.0.1:11434'))
    parser.add_argument('--model', default=os.environ.get('EMBEDDING_MODEL', 'bge-m3'))
    parser.add_argument('--api-key', default=os.environ.get('EMBEDDING_API_KEY', ''))
    parser.add_argument('--recreate', action='store_true', help='Drop and recreate collection before upserting')
    args = parser.parse_args()

    books = load_mysql_books()
    print(f'Loaded {len(books)} books from MySQL bookstore_assignment11.')

    texts = [build_semantic_text(book) for book in books]
    t0 = time.perf_counter()
    vectors = embed_texts(texts, args.provider, args.embedding_url, args.model, args.api_key)
    elapsed = (time.perf_counter() - t0) * 1000
    dim = len(vectors[0])
    print(f'Generated {len(vectors)} embeddings via {args.provider}/{args.model} (dim={dim}) in {elapsed:.0f} ms.')

    ensure_collection(args.milvus_uri, dim=dim, recreate=args.recreate)

    records = []
    for book, vec in zip(books, vectors):
        records.append({
            'book_id': int(book['id']),
            'title': str(book['title']),
            'author': str(book['author']),
            'category': str(book['category']),
            'price': float(book['price']),
            'embedding': [float(v) for v in vec],
        })

    upsert_res = milvus_post(args.milvus_uri, '/v2/vectordb/entities/upsert', {
        'collectionName': COLLECTION_NAME,
        'data': records,
    })
    print(f'Upserted {upsert_res.get("upsertCount", len(records))} book vectors into `{COLLECTION_NAME}`.')

    # Flush segments so Attu & get_stats immediately report the persisted entity count.
    try:
        milvus_post(args.milvus_uri, '/v2/vectordb/collections/flush', {
            'collectionName': COLLECTION_NAME,
        })
    except Exception:
        pass

    milvus_post(args.milvus_uri, '/v2/vectordb/collections/load', {
        'collectionName': COLLECTION_NAME,
    })

    # Verify live query count
    count_rows = milvus_post(args.milvus_uri, '/v2/vectordb/entities/query', {
        'collectionName': COLLECTION_NAME,
        'filter': 'book_id > 0',
        'outputFields': ['count(*)'],
    })
    print(f'Verified live entity count in `{COLLECTION_NAME}`: {count_rows}')


if __name__ == '__main__':
    main()
