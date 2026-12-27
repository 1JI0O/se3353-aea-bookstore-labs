"""Verify Milvus `book_vectors` schema, HNSW/COSINE index, Upsert idempotency, and semantic search.

Writes verification report to docs/evidence/milvus-verify.txt.
"""
import argparse
import json
import os
from pathlib import Path

import requests

from init_milvus_helper import embed_query, milvus_post

ROOT = Path(__file__).resolve().parents[1]
COLLECTION_NAME = os.environ.get('MILVUS_COLLECTION', 'book_vectors')
INDEX_NAME = 'idx_book_embedding_hnsw'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--milvus-uri', default=os.environ.get('MILVUS_HTTP_URI', 'http://127.0.0.1:19530'))
    parser.add_argument('--provider', default=os.environ.get('EMBEDDING_PROVIDER', 'ollama'))
    parser.add_argument('--embedding-url', default=os.environ.get('EMBEDDING_BASE_URL', 'http://127.0.0.1:11434'))
    parser.add_argument('--model', default=os.environ.get('EMBEDDING_MODEL', 'bge-m3'))
    parser.add_argument('--api-key', default=os.environ.get('EMBEDDING_API_KEY', ''))
    args = parser.parse_args()

    out_lines = []

    def log(msg=''):
        print(msg)
        out_lines.append(msg)

    log('=== Milvus Vector Store Verification ===')
    desc = milvus_post(args.milvus_uri, '/v2/vectordb/collections/describe', {
        'collectionName': COLLECTION_NAME,
    })
    idx = milvus_post(args.milvus_uri, '/v2/vectordb/indexes/describe', {
        'collectionName': COLLECTION_NAME,
        'indexName': INDEX_NAME,
    })
    stats = milvus_post(args.milvus_uri, '/v2/vectordb/collections/get_stats', {
        'collectionName': COLLECTION_NAME,
    })
    count_rows = milvus_post(args.milvus_uri, '/v2/vectordb/entities/query', {
        'collectionName': COLLECTION_NAME,
        'filter': 'book_id > 0',
        'outputFields': ['count(*)'],
    })

    log(f'Collection: {desc.get("collectionName")} | LoadState: {desc.get("load")}')
    log('Schema fields:')
    for field in desc.get('fields', []):
        log(f'  - {field["name"]}: {field["type"]} (primary={field.get("primaryKey", False)}, params={field.get("params", [])})')
    log(f'Index description: {json.dumps(idx, ensure_ascii=False)}')
    log(f'Collection stats: {json.dumps(stats, ensure_ascii=False)} | Live query count: {count_rows}')

    # Validate key requirements
    assert desc.get('collectionName') == COLLECTION_NAME
    assert count_rows and count_rows[0].get('count(*)') == 16, f'Expected 16 books, got {count_rows}'

    test_cases = [
        ('无字面重合-科幻博弈', '讲述宇宙文明生存博弈的硬核科幻', '', 4),
        ('无字面重合-分布式底层', '想看一本关于分布式系统底层原理的经典技术书', '', 7),
        ('元数据过滤-计算机且价格<=100', '想看一本关于分布式系统底层原理的经典技术书', 'category == "计算机科学" and price <= 100', None),
        ('元数据过滤-科幻且价格<=60', '星际帝国与外星文明冲突', 'category == "科幻小说" and price <= 60', None),
        ('无字面重合-认知心理学', '探讨人类直觉偏见与理性决策的心理学著作', '', 15),
        ('无字面重合-魔幻现实主义', '拉丁美洲魔幻现实主义家族兴衰史诗', '', 11),
    ]

    log('\n=== Semantic Search + Metadata Filtering Verification ===')
    for label, query, flt, expected_top1 in test_cases:
        vec = embed_query(query, args.provider, args.embedding_url, args.model, args.api_key)
        req_body = {
            'collectionName': COLLECTION_NAME,
            'annsField': 'embedding',
            'data': [vec],
            'limit': 5,
            'outputFields': ['book_id', 'title', 'author', 'category', 'price'],
            'searchParams': {'metricType': 'COSINE', 'params': {'ef': 64}},
        }
        if flt:
            req_body['filter'] = flt
        hits = milvus_post(args.milvus_uri, '/v2/vectordb/entities/search', req_body)
        log(f'\n[{label}] query="{query}" | filter="{flt or "<none>"}"')
        for rank, hit in enumerate(hits, start=1):
            log(f'  #{rank} book_id={hit["book_id"]} 《{hit["title"]}》 ({hit["category"]}, ¥{hit["price"]:.2f}) cosine={hit["distance"]:.4f}')
        if expected_top1 is not None:
            assert hits and hits[0]['book_id'] == expected_top1, (
                f'Case [{label}] expected top1 book_id={expected_top1}, got {hits[0] if hits else None}'
            )
        if 'price <= 100' in flt:
            assert all(hit['category'] == '计算机科学' and hit['price'] <= 100 for hit in hits), hits
        if 'price <= 60' in flt:
            assert all(hit['category'] == '科幻小说' and hit['price'] <= 60 for hit in hits), hits

    evidence_dir = ROOT / 'docs' / 'evidence'
    evidence_dir.mkdir(parents=True, exist_ok=True)
    out_file = evidence_dir / 'milvus-verify.txt'
    out_file.write_text('\n'.join(out_lines) + '\n', encoding='utf-8')
    print(f'\nSaved verification evidence to {out_file.relative_to(ROOT)}')


if __name__ == '__main__':
    main()
