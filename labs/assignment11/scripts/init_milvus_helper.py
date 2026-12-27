"""Shared HTTP helpers for Milvus RESTful v2 API and Embedding API."""
import requests


def embed_query(text, provider, base_url, model, api_key=''):
    base_url = base_url.rstrip('/')
    if provider == 'openai':
        headers = {'Content-Type': 'application/json'}
        if api_key:
            headers['Authorization'] = f'Bearer {api_key}'
        resp = requests.post(
            f'{base_url}/v1/embeddings',
            headers=headers,
            json={'model': model, 'input': text},
            timeout=60,
        )
        resp.raise_for_status()
        return resp.json()['data'][0]['embedding']

    resp = requests.post(
        f'{base_url}/api/embed',
        json={'model': model, 'input': text},
        timeout=60,
    )
    resp.raise_for_status()
    return resp.json()['embeddings'][0]


def milvus_post(milvus_uri, path, body):
    url = f'{milvus_uri.rstrip("/")}{path}'
    resp = requests.post(url, json=body, timeout=30)
    resp.raise_for_status()
    payload = resp.json()
    code = payload.get('code', 0)
    if code not in (0, 200):
        raise RuntimeError(f'Milvus API {path} failed (code={code}): {payload}')
    return payload.get('data')
